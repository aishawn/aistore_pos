package com.orithos.modules.ai.forecast;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.report.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only store-level sales outlook. It never calls the per-product model
 * and never derives revenue by multiplying forecast units by a shelf price.
 */
@Service
public class StoreSalesForecastService {
    private static final Logger log = LoggerFactory.getLogger(StoreSalesForecastService.class);
    private static final int MAX_HORIZON_DAYS = 90;
    private static final int MAX_LOOKBACK_DAYS = 730;
    private static final int RECENT_CATEGORY_DAYS = 28;
    private static final int MAX_CATEGORY_ROWS = 6;
    private static final List<String> LIMITATIONS = List.of(
            "No public holiday, school holiday, event or promotion calendar is applied; only explicit store closures in the Orithos trading calendar become zero forecast days.",
            "No annual seasonality or growth trend is fitted. The median is the average of the last four non-closed observations for each weekday.",
            "Daily and horizon planning bounds are heuristic upper ranges based on recent rolling-origin errors; they are not guarantees and are not additive across days.",
            "Net sales are ex-GST AUD from reportable Orithos ledger sales. Units are net sold quantity, forecast independently of revenue.",
            "Today is still in progress and is excluded from both training and the completed-day accuracy check.");
    private static final String MODEL_NOTE =
            "Store-level net revenue and units forecast; independent of per-SKU replenishment.";

    private final JdbcTemplate jdbc;
    private final BusinessTimezoneService businessTimezone;
    private final ObjectMapper mapper;
    private final int maxHistoryDays;

    public StoreSalesForecastService(JdbcTemplate jdbc, BusinessTimezoneService businessTimezone,
                                     ObjectMapper mapper,
                                     @Value("${app.ai.forecast.max-history-days:365}") int maxHistoryDays) {
        this.jdbc = jdbc;
        this.businessTimezone = businessTimezone;
        this.mapper = mapper;
        this.maxHistoryDays = Math.max(StoreSalesForecastEngine.MIN_HISTORY_DAYS, Math.min(maxHistoryDays, MAX_LOOKBACK_DAYS));
    }

    public StoreSalesForecastDtos.Response forecast(TenantContext tenant, int requestedHorizon) {
        int horizonDays = Math.max(1, Math.min(requestedHorizon, MAX_HORIZON_DAYS));
        long vendorId = tenant.vendorId();
        long outletId = tenant.requireOutletId();
        try {
            // Preserve what today's promotion schedule looked like before the
            // next sync overwrites the latest-only source snapshot. This is
            // history capture only; it does not change the baseline forecast.
            PromotionCalendarSnapshots.captureLatestIfMissing(jdbc, mapper, outletId);
        } catch (RuntimeException error) {
            log.warn("Promotion calendar history capture skipped outletId={} causeType={}",
                    outletId, error.getClass().getSimpleName());
        }
        ZoneId zone = businessTimezone.zoneForVendor(vendorId);
        LocalDate today = businessTimezone.today(vendorId);
        LocalDate completeThrough = today.minusDays(1);
        int lookbackDays = Math.min(MAX_LOOKBACK_DAYS, Math.max(maxHistoryDays, 364 + horizonDays));
        LocalDate loadedFrom = today.minusDays(lookbackDays - 1L);

        Map<LocalDate, DailyRow> loaded = loadDailyRows(tenant, loadedFrom, today);
        LocalDate earliestActual = loaded.keySet().stream().min(LocalDate::compareTo).orElse(null);
        List<LocalDate> allCompletedDates = new ArrayList<>();
        Map<LocalDate, StoreSalesForecastDtos.DailyHistory> allCompleted = new LinkedHashMap<>();
        if (earliestActual != null && !earliestActual.isAfter(completeThrough)) {
            for (LocalDate day = earliestActual; !day.isAfter(completeThrough); day = day.plusDays(1)) {
                DailyRow row = loaded.get(day);
                double net = netRevenue(row);
                double units = row == null ? 0d : row.units();
                allCompletedDates.add(day);
                allCompleted.put(day, new StoreSalesForecastDtos.DailyHistory(day,
                        StoreSalesForecastEngine.round(net, true), StoreSalesForecastEngine.round(units, false)));
            }
        }

        List<LocalDate> modelDates = allCompletedDates.size() > maxHistoryDays
                ? allCompletedDates.subList(allCompletedDates.size() - maxHistoryDays, allCompletedDates.size())
                : allCompletedDates;
        List<Double> revenue = new ArrayList<>(modelDates.size());
        List<Double> units = new ArrayList<>(modelDates.size());
        int missingTaxDays = 0;
        for (LocalDate day : modelDates) {
            DailyRow row = loaded.get(day);
            revenue.add(netRevenue(row));
            units.add(row == null ? 0d : row.units());
            if (row != null && row.taxMissingSales() > 0) missingTaxDays++;
        }

        LocalDate horizonStart = completeThrough.plusDays(1);
        LocalDate horizonEnd = horizonStart.plusDays(horizonDays - 1L);
        Set<LocalDate> closures = tradingClosures(tenant, loadedFrom, horizonEnd);
        String sourceVersion = loadSourceVersion(tenant);
        String timezone = zone.getId();
        Instant generatedAt = Instant.now();
        List<StoreSalesForecastDtos.DailyHistory> chartHistory = allCompleted.values().stream()
                .skip(Math.max(0, allCompleted.size() - StoreSalesForecastEngine.CHART_HISTORY_DAYS)).toList();
        DailyRow todayRow = loaded.get(today);
        StoreSalesForecastDtos.TodaySales todaySales = new StoreSalesForecastDtos.TodaySales(
                today, StoreSalesForecastEngine.round(netRevenue(todayRow), true),
                StoreSalesForecastEngine.round(todayRow == null ? 0d : todayRow.units(), false));

        if (modelDates.size() < StoreSalesForecastEngine.MIN_HISTORY_DAYS) {
            return new StoreSalesForecastDtos.Response(
                    "INSUFFICIENT_HISTORY", StoreSalesForecastEngine.MODEL, StoreSalesForecastEngine.MODEL_VERSION,
                    sourceVersion, "AUD", timezone, generatedAt, completeThrough, horizonStart, horizonEnd,
                    horizonDays, modelDates.size(), "INSUFFICIENT_HISTORY", "LOW",
                    chartHistory, todaySales, List.of(), List.of(), List.of(), null,
                    new StoreSalesForecastDtos.Backtest(0, StoreSalesForecastEngine.MIN_BACKTEST_TRAIN_DAYS,
                            null, null, emptyMetric(), emptyMetric()),
                    emptyComparisons(horizonStart, horizonEnd), LIMITATIONS);
        }

        StoreSalesForecastEngine.Computation computation = StoreSalesForecastEngine.compute(
                modelDates, revenue, units, closures, horizonDays);
        boolean incompleteTax = missingTaxDays > 0;
        String dataQuality = incompleteTax ? "INCOMPLETE" : "VALID";
        String confidence = incompleteTax ? "LOW"
                : StoreSalesForecastEngine.confidence(modelDates.size(), computation.backtest());
        List<StoreSalesForecastDtos.CategoryContribution> categories = categoryContributions(
                tenant, completeThrough.minusDays(RECENT_CATEGORY_DAYS - 1L), completeThrough,
                computation.totals() == null ? 0d : computation.totals().netRevenue().p50());
        StoreSalesForecastDtos.Comparisons comparisons = StoreSalesForecastEngine.comparisons(
                allCompleted, computation.forecast(), computation.totals());

        StoreSalesForecastDtos.Response response = new StoreSalesForecastDtos.Response(
                "VALID", StoreSalesForecastEngine.MODEL, StoreSalesForecastEngine.MODEL_VERSION, sourceVersion,
                "AUD", timezone, generatedAt, completeThrough, horizonStart, horizonEnd, horizonDays,
                modelDates.size(), dataQuality, confidence, chartHistory, todaySales,
                computation.forecast(), computation.weeks(), categories, computation.totals(),
                computation.backtest(), comparisons, LIMITATIONS);
        persistSnapshot(tenant, response, modelDates.size());
        log.info("Store sales forecast vendorId={} outletId={} horizonDays={} historyDays={} missingTaxDays={} quality={} confidence={}",
                vendorId, outletId, horizonDays, modelDates.size(), missingTaxDays, dataQuality, confidence);
        return response;
    }

    private Map<LocalDate, DailyRow> loadDailyRows(TenantContext tenant, LocalDate from, LocalDate to) {
        Map<LocalDate, DailyRow> rows = new HashMap<>();
        String zone = businessTimezone.zoneForVendor(tenant.vendorId()).getId();
        jdbc.query("""
                WITH sale_days AS (
                    SELECT s.id,
                           s.total_price,
                           s.total_tax,
                           s.source_system,
                           COALESCE(s.business_date, DATE(s.local_sold_at),
                                    DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) AS business_date,
                           line.line_count,
                           line.missing_tax_count,
                           line.tax,
                           line.units
                    FROM sale s
                    JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                    LEFT JOIN LATERAL (
                        SELECT COUNT(*) AS line_count,
                               SUM(si.tax) AS tax,
                               COUNT(*) FILTER (WHERE si.tax IS NULL) AS missing_tax_count,
                               COALESCE(SUM(si.quantity), 0) AS units
                        FROM sale_item si
                        WHERE si.sale_id = s.id AND si.outlet_id = s.outlet_id
                    ) line ON TRUE
                    WHERE s.outlet_id = ?
                      AND (s.status = 'COMPLETED' OR s.status = 'INCOMPLETE')
                      AND COALESCE(s.business_date, DATE(s.local_sold_at),
                                   DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) BETWEEN ? AND ?
                )
                SELECT business_date,
                       COALESCE(SUM(total_price), 0)::double precision AS revenue,
                       COALESCE(SUM(COALESCE(
                           CASE WHEN source_system = 'shopfront' AND line_count > 0 AND missing_tax_count = 0
                                THEN tax END, total_tax, 0)), 0)::double precision AS tax,
                       COALESCE(SUM(units), 0)::double precision AS units,
                       COALESCE(SUM(CASE WHEN total_tax IS NULL
                                          AND (line_count = 0 OR missing_tax_count > 0) THEN 1 ELSE 0 END), 0) AS tax_missing_sales
                FROM sale_days
                GROUP BY business_date
                ORDER BY business_date
                """, (RowCallbackHandler) rs -> rows.put(rs.getDate("business_date").toLocalDate(), new DailyRow(
                        rs.getDouble("revenue"), rs.getDouble("tax"), rs.getDouble("units"),
                        rs.getLong("tax_missing_sales"))),
                zone, tenant.vendorId(), tenant.requireOutletId(), zone, from, to);
        return rows;
    }

    private List<StoreSalesForecastDtos.CategoryContribution> categoryContributions(
            TenantContext tenant, LocalDate from, LocalDate to, double forecastNetRevenueP50) {
        String zone = businessTimezone.zoneForVendor(tenant.vendorId()).getId();
        List<CategoryRow> rows = new ArrayList<>();
        jdbc.query("""
                SELECT COALESCE(c.name, 'Uncategorised') AS category,
                       COALESCE(SUM(si.total_price - COALESCE(si.tax, 0)), 0)::double precision AS net_revenue
                FROM sale s
                JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                LEFT JOIN product p ON p.id = si.product_id AND p.outlet_id = s.outlet_id AND p.deleted_at IS NULL
                LEFT JOIN category c ON c.id = p.category_id AND c.outlet_id = s.outlet_id
                WHERE s.outlet_id = ?
                  AND (s.status = 'COMPLETED' OR s.status = 'INCOMPLETE')
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) BETWEEN ? AND ?
                GROUP BY COALESCE(c.name, 'Uncategorised')
                HAVING SUM(si.total_price - COALESCE(si.tax, 0)) > 0
                ORDER BY net_revenue DESC
                """, (RowCallbackHandler) rs -> rows.add(new CategoryRow(rs.getString("category"), rs.getDouble("net_revenue"))),
                tenant.vendorId(), tenant.requireOutletId(), zone, from, to);
        if (rows.isEmpty()) return List.of();
        double total = rows.stream().mapToDouble(CategoryRow::netRevenue).sum();
        if (!(total > 0d)) return List.of();
        List<StoreSalesForecastDtos.CategoryContribution> result = new ArrayList<>();
        double shownRevenue = 0d;
        for (int index = 0; index < Math.min(rows.size(), MAX_CATEGORY_ROWS); index++) {
            CategoryRow row = rows.get(index);
            double share = row.netRevenue() / total;
            result.add(new StoreSalesForecastDtos.CategoryContribution(row.category(), round4(share),
                    StoreSalesForecastEngine.round(row.netRevenue(), true),
                    StoreSalesForecastEngine.round(forecastNetRevenueP50 * share, true)));
            shownRevenue += row.netRevenue();
        }
        if (rows.size() > MAX_CATEGORY_ROWS && shownRevenue < total) {
            double share = (total - shownRevenue) / total;
            result.add(new StoreSalesForecastDtos.CategoryContribution("Other categories", round4(share),
                    StoreSalesForecastEngine.round(total - shownRevenue, true),
                    StoreSalesForecastEngine.round(forecastNetRevenueP50 * share, true)));
        }
        return result;
    }

    private Set<LocalDate> tradingClosures(TenantContext tenant, LocalDate from, LocalDate to) {
        Set<LocalDate> closures = new HashSet<>();
        jdbc.query("""
                SELECT c.calendar_date
                FROM ai_forecast_trading_closure c
                JOIN outlet o ON o.id = c.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                WHERE c.outlet_id = ? AND c.calendar_date BETWEEN ? AND ?
                """, (RowCallbackHandler) rs -> closures.add(rs.getDate("calendar_date").toLocalDate()),
                tenant.vendorId(), tenant.requireOutletId(), from, to);
        return closures;
    }

    private String loadSourceVersion(TenantContext tenant) {
        String source = jdbc.query("""
                SELECT MAX(s.updated_at)::text
                FROM sale s
                JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                WHERE s.outlet_id = ? AND (s.status = 'COMPLETED' OR s.status = 'INCOMPLETE')
                """, rs -> rs.next() ? rs.getString(1) : null, tenant.vendorId(), tenant.requireOutletId());
        return source == null || source.isBlank() ? "unknown" : "orithos-ledger-" + source;
    }

    private void persistSnapshot(TenantContext tenant, StoreSalesForecastDtos.Response response, int historyDays) {
        try {
            String json = mapper.writeValueAsString(response);
            jdbc.update("""
                    INSERT INTO ai_forecast_snapshot
                      (id, vendor_id, outlet_id, forecast_type, model_name, model_version,
                       source_version, horizon_days, data_as_of, status, forecast_json)
                    VALUES (?, ?, ?, 'STORE_SALES', ?, ?, ?, ?, ?, 'COMPLETED', ?::jsonb)
                    """, UUID.randomUUID(), tenant.vendorId(), tenant.requireOutletId(),
                    response.model(), response.modelVersion() + "/" + response.horizonDays() + "d/" + historyDays + "d",
                    response.sourceVersion(), response.horizonDays(), Timestamp.from(Instant.now()), json);
        } catch (RuntimeException | JsonProcessingException error) {
            // The read-only outlook must remain usable when audit storage is unavailable.
            log.warn("Store sales forecast snapshot persistence failed vendorId={} outletId={} causeType={}",
                    tenant.vendorId(), tenant.requireOutletId(), error.getClass().getSimpleName());
        }
    }

    private static double netRevenue(DailyRow row) {
        return row == null ? 0d : StoreSalesForecastEngine.round(row.revenue() - row.tax(), true);
    }

    private static double round4(double value) {
        return Math.round(value * 10000d) / 10000d;
    }

    private static StoreSalesForecastDtos.MetricBacktest emptyMetric() {
        return new StoreSalesForecastDtos.MetricBacktest(null, null);
    }

    private static StoreSalesForecastDtos.Comparisons emptyComparisons(LocalDate start, LocalDate end) {
        StoreSalesForecastDtos.PeriodComparison none = new StoreSalesForecastDtos.PeriodComparison(
                false, null, null, null, null, null, null);
        return new StoreSalesForecastDtos.Comparisons(none, none);
    }

    private record DailyRow(double revenue, double tax, double units, long taxMissingSales) { }

    private record CategoryRow(String category, double netRevenue) { }
}
