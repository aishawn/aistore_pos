package com.orithos.modules.ai.forecast;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Immutable daily store-sales publications, separate from the older
 * best-effort {@code ai_forecast_snapshot} audit trail.
 *
 * <p>A publication is keyed by store, store business date, horizon and
 * revision. Only one row per series can be current. A forced publication
 * appends a revision; it never updates the old response or its inputs.</p>
 */
@Repository
public class StoreSalesForecastPublicationRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final TransactionTemplate transactions;

    public StoreSalesForecastPublicationRepository(JdbcTemplate jdbc, ObjectMapper mapper,
                                                    TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.transactions = transactions;
    }

    /** The current publication for this exact store business date and horizon. */
    public Optional<StoredForecast> current(long vendorId, long outletId, int horizonDays,
                                            LocalDate publicationDate) {
        List<StoredForecast> rows = jdbc.query("""
                SELECT response_json::text AS response_json, evidence_json::text AS evidence_json
                FROM ai_forecast_store_sales_final
                WHERE vendor_id = ? AND outlet_id = ? AND horizon_days = ?
                  AND publication_date = ? AND is_current = TRUE
                """, (rs, rowNum) -> read(rs.getString("response_json"), rs.getString("evidence_json")),
                vendorId, outletId, horizonDays, publicationDate);
        return rows.stream().findFirst();
    }

    /**
     * Persist a computed forecast as today's final. Non-forced calls are
     * idempotent and return the existing current version if another worker won
     * a race. Forced calls append exactly one revision under an advisory lock.
     */
    public StoredForecast publish(long vendorId, long outletId, int horizonDays, LocalDate publicationDate,
                                  StoreSalesForecastService.ForecastBundle base, String trigger,
                                  String actor, boolean forceRevision) {
        StoredForecast result = transactions.execute(status -> publishInTransaction(
                vendorId, outletId, horizonDays, publicationDate, base, trigger, actor, forceRevision));
        if (result == null) throw new IllegalStateException("Daily forecast publication returned no stored version");
        return result;
    }

    private StoredForecast publishInTransaction(long vendorId, long outletId, int horizonDays,
                                                 LocalDate publicationDate,
                                                 StoreSalesForecastService.ForecastBundle base,
                                                 String trigger, String actor, boolean forceRevision) {
        String lockKey = "store-sales-final|" + vendorId + "|" + outletId + "|" + publicationDate + "|" + horizonDays;
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtext(?)) IS NULL AS locked",
                Boolean.class, lockKey);
        List<StoredForecast> existing = jdbc.query("""
                SELECT response_json::text AS response_json, evidence_json::text AS evidence_json
                FROM ai_forecast_store_sales_final
                WHERE vendor_id = ? AND outlet_id = ? AND horizon_days = ?
                  AND publication_date = ? AND is_current = TRUE
                FOR UPDATE
                """, (rs, rowNum) -> read(rs.getString("response_json"), rs.getString("evidence_json")),
                vendorId, outletId, horizonDays, publicationDate);
        if (!existing.isEmpty() && !forceRevision) return existing.getFirst();

        Integer nextRevision = jdbc.queryForObject("""
                SELECT COALESCE(MAX(revision), 0) + 1
                FROM ai_forecast_store_sales_final
                WHERE vendor_id = ? AND outlet_id = ? AND horizon_days = ? AND publication_date = ?
                """, Integer.class, vendorId, outletId, horizonDays, publicationDate);
        if (nextRevision == null) nextRevision = 1;
        StoreSalesForecastDtos.Publication publication = new StoreSalesForecastDtos.Publication(
                true, publicationDate, nextRevision, Instant.now(), trigger);
        StoreSalesForecastDtos.Response response = base.response().withPublication(publication);
        StoreSalesForecastService.ForecastBundle frozen = new StoreSalesForecastService.ForecastBundle(
                response, base.completedHistory(), base.holidayTypes());
        String responseJson;
        String evidenceJson;
        try {
            responseJson = mapper.writeValueAsString(response);
            evidenceJson = mapper.writeValueAsString(EvidenceInputs.from(frozen));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Could not serialize the daily forecast publication", error);
        }
        jdbc.update("""
                UPDATE ai_forecast_store_sales_final
                SET is_current = FALSE
                WHERE vendor_id = ? AND outlet_id = ? AND horizon_days = ?
                  AND publication_date = ? AND is_current = TRUE
                """, vendorId, outletId, horizonDays, publicationDate);
        jdbc.update("""
                INSERT INTO ai_forecast_store_sales_final
                  (id, vendor_id, outlet_id, publication_date, horizon_days, revision, is_current,
                   trigger_code, finalized_by, source_version, model_name, model_version, status,
                   data_quality, generated_at, finalized_at, evidence_json, response_json)
                VALUES (?, ?, ?, ?, ?, ?, TRUE, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb)
                """, UUID.randomUUID(), vendorId, outletId, publicationDate, horizonDays, nextRevision,
                trigger, actor, response.sourceVersion(), response.model(), response.modelVersion(),
                response.status(), response.dataQuality(), Timestamp.from(response.generatedAt()),
                Timestamp.from(publication.finalizedAt()), evidenceJson, responseJson);
        return new StoredForecast(frozen);
    }

    private StoredForecast read(String responseJson, String evidenceJson) {
        try {
            StoreSalesForecastDtos.Response response = mapper.readValue(responseJson,
                    StoreSalesForecastDtos.Response.class);
            if (response.publication() == null || !response.publication().finalized()) {
                throw new IllegalStateException("Stored daily forecast has no final publication metadata");
            }
            EvidenceInputs inputs = mapper.readValue(evidenceJson, EvidenceInputs.class);
            Map<LocalDate, StoreSalesForecastDtos.DailyHistory> history = new LinkedHashMap<>();
            for (StoreSalesForecastDtos.DailyHistory item : inputs.completedHistory()) history.put(item.date(), item);
            Map<LocalDate, String> holidays = new LinkedHashMap<>();
            for (HolidayType item : inputs.holidayTypes()) holidays.put(item.date(), item.type());
            return new StoredForecast(new StoreSalesForecastService.ForecastBundle(
                    response, Map.copyOf(history), Map.copyOf(holidays)));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Stored daily forecast could not be read", error);
        }
    }

    record StoredForecast(StoreSalesForecastService.ForecastBundle bundle) { }

    private record HolidayType(LocalDate date, String type) { }

    private record EvidenceInputs(List<StoreSalesForecastDtos.DailyHistory> completedHistory,
                                  List<HolidayType> holidayTypes) {
        static EvidenceInputs from(StoreSalesForecastService.ForecastBundle bundle) {
            List<StoreSalesForecastDtos.DailyHistory> history = new ArrayList<>(bundle.completedHistory().values());
            history.sort(java.util.Comparator.comparing(StoreSalesForecastDtos.DailyHistory::date));
            List<HolidayType> holidays = new ArrayList<>();
            bundle.holidayTypes().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> holidays.add(new HolidayType(entry.getKey(), entry.getValue())));
            return new EvidenceInputs(history, holidays);
        }
    }
}
