package com.orithos.modules.ai.forecast;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.report.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only-to-operations shadow of the validated v2 SKU residual model.
 *
 * <p>The only extra business-adjacent effect is reading the existing v8
 * forecast through {@link ForecastService#forecast} to anchor the residual and
 * recording both P50 sets in the separate shadow tables. Nothing in
 * ReplenishmentWorkspaceService reads those tables and no stock, price, PO,
 * receipt or suggested quantity is written.</p>
 */
@Service
public class SkuDemandShadowService {
    private static final Logger log = LoggerFactory.getLogger(SkuDemandShadowService.class);
    public static final List<Integer> HORIZONS = List.of(7, 28);

    private final JdbcTemplate jdbc;
    private final ForecastService forecasts;
    private final SkuDemandShadowFeatureBuilder features;
    private final SkuDemandShadowModel model;
    private final BusinessTimezoneService businessTimezone;
    private final TransactionTemplate transactions;

    public SkuDemandShadowService(JdbcTemplate jdbc, ForecastService forecasts,
                                  SkuDemandShadowFeatureBuilder features, SkuDemandShadowModel model,
                                  BusinessTimezoneService businessTimezone, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.forecasts = forecasts;
        this.features = features;
        this.model = model;
        this.businessTimezone = businessTimezone;
        this.transactions = transactions;
    }

    public List<RunOutcome> runSupportedHorizons(TenantContext tenant) {
        List<RunOutcome> outcomes = new ArrayList<>();
        for (int horizon : HORIZONS) {
            try {
                outcomes.add(runHorizon(tenant, horizon));
            } catch (RuntimeException error) {
                log.warn("SKU shadow run failed vendorId={} outletId={} horizonDays={} causeType={}",
                        tenant.vendorId(), tenant.requireOutletId(), horizon, error.getClass().getSimpleName());
                outcomes.add(new RunOutcome(null, tenant.requireOutletId(), null, horizon, "FAILED",
                        null, null, 0, 0));
            }
        }
        return List.copyOf(outcomes);
    }

    public RunOutcome runHorizon(TenantContext tenant, int horizon) {
        long outletId = tenant.requireOutletId();
        SkuDemandShadowModel.LoadedModel loaded = model.model(outletId, horizon);
        if (loaded == null) {
            return new RunOutcome(null, outletId, null, horizon, "UNSUPPORTED", null, null, 0, 0);
        }
        LocalDate today = businessTimezone.today(tenant.vendorId());
        LocalDate origin = today.minusDays(1);
        Optional<RunOutcome> existing = findRun(outletId, origin, horizon);
        if (existing.isPresent()) return existing.get();

        ForecastDtos.Response baseline = forecasts.forecast(tenant, horizon);
        Map<Long, Double> baselineTotals = new LinkedHashMap<>();
        for (ForecastDtos.Item item : baseline.items() == null ? List.<ForecastDtos.Item>of() : baseline.items()) {
            if (item == null || item.forecast() == null || item.forecast().size() < horizon) continue;
            double total = 0d;
            boolean valid = true;
            for (ForecastDtos.Point point : item.forecast().subList(0, horizon)) {
                if (point == null || !Double.isFinite(point.p50()) || point.p50() < 0d) { valid = false; break; }
                total += point.p50();
            }
            if (valid && total > 0d) baselineTotals.put(item.productId(), total);
        }
        List<SkuDemandShadowFeatureBuilder.FeatureRow> rows = features.build(
                outletId, origin, horizon, baselineTotals);
        List<ShadowItem> items = new ArrayList<>();
        for (var row : rows) {
            SkuDemandShadowModel.Correction correction = loaded.correction(row.features());
            if (!Double.isFinite(correction.blendedMultiplier())) continue;
            items.add(new ShadowItem(row.productId(), row.baselineP50Total(),
                    row.baselineP50Total() * correction.blendedMultiplier(),
                    correction.modelMultiplier(), correction.blendedMultiplier(), row.segment()));
        }
        if (items.isEmpty()) {
            log.warn("SKU shadow produced no scorable rows outletId={} horizonDays={} baselineItems={}",
                    outletId, horizon, baselineTotals.size());
            return new RunOutcome(null, outletId, origin, horizon, "NO_APPLICABLE_ITEMS",
                    null, null, baselineTotals.size(), 0);
        }
        Instant generatedAt = Instant.now();
        UUID runId = UUID.randomUUID();
        Boolean inserted = transactions.execute(status -> {
            List<UUID> id = jdbc.query("""
                    INSERT INTO ai_forecast_sku_shadow_run
                      (id, vendor_id, outlet_id, origin_date, horizon_days, model_name, model_version,
                       baseline_model, baseline_version, generated_at, item_count, candidate_applied_count, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'COMPLETE')
                    ON CONFLICT (outlet_id, origin_date, horizon_days, model_version) DO NOTHING
                    RETURNING id
                    """, (rs, rn) -> rs.getObject(1, UUID.class), runId, tenant.vendorId(), outletId,
                    origin, horizon, SkuDemandShadowModel.MODEL, SkuDemandShadowModel.VERSION,
                    baseline.model(), baseline.modelVersion(), java.sql.Timestamp.from(generatedAt),
                    baselineTotals.size(), items.size());
            if (id.isEmpty()) return false;
            List<Object[]> batch = new ArrayList<>();
            for (ShadowItem item : items) {
                batch.add(new Object[]{runId, item.productId, item.baselineP50Total(), item.candidateP50Total(),
                        item.modelMultiplier(), item.blendedMultiplier(), item.segment()});
            }
            jdbc.batchUpdate("""
                    INSERT INTO ai_forecast_sku_shadow_item
                      (run_id, product_id, baseline_p50_total, candidate_p50_total, model_multiplier,
                       blended_multiplier, segment)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, batch);
            return true;
        });
        if (!Boolean.TRUE.equals(inserted)) return findRun(outletId, origin, horizon).orElseThrow();
        log.info("SKU shadow run stored vendorId={} outletId={} origin={} horizon={} baselineItems={} applied={}",
                tenant.vendorId(), outletId, origin, horizon, baselineTotals.size(), items.size());
        return new RunOutcome(runId, outletId, origin, horizon, "COMPLETE", generatedAt,
                SkuDemandShadowModel.VERSION, baselineTotals.size(), items.size());
    }

    private Optional<RunOutcome> findRun(long outletId, LocalDate origin, int horizon) {
        List<RunOutcome> found = jdbc.query("""
                SELECT id, outlet_id, origin_date, horizon_days, status, generated_at,
                       model_version, item_count, candidate_applied_count
                FROM ai_forecast_sku_shadow_run
                WHERE outlet_id = ? AND origin_date = ? AND horizon_days = ? AND model_version = ?
                """, (rs, n) -> new RunOutcome(rs.getObject("id", UUID.class), rs.getLong("outlet_id"),
                rs.getDate("origin_date").toLocalDate(), rs.getInt("horizon_days"), rs.getString("status"),
                rs.getTimestamp("generated_at").toInstant(), rs.getString("model_version"),
                rs.getInt("item_count"), rs.getInt("candidate_applied_count")),
                outletId, origin, horizon, SkuDemandShadowModel.VERSION);
        return found.stream().findFirst();
    }

    /** Daily monitoring view. This only reads shadow evidence and recorded sales. */
    public Report report(TenantContext tenant, int limit) {
        int max = Math.max(1, Math.min(limit, 200));
        List<RunRow> runs = jdbc.query("""
                SELECT id, outlet_id, origin_date, horizon_days, generated_at, item_count,
                       candidate_applied_count, baseline_model, baseline_version
                FROM ai_forecast_sku_shadow_run WHERE vendor_id = ?
                ORDER BY origin_date DESC, outlet_id, horizon_days LIMIT ?
                """, (rs, n) -> new RunRow(rs.getObject("id", UUID.class), rs.getLong("outlet_id"),
                rs.getDate("origin_date").toLocalDate(), rs.getInt("horizon_days"),
                rs.getTimestamp("generated_at").toInstant(), rs.getInt("item_count"),
                rs.getInt("candidate_applied_count"), rs.getString("baseline_model"), rs.getString("baseline_version")),
                tenant.vendorId(), max);
        List<RunScore> rows = new ArrayList<>();
        for (RunRow run : runs) rows.add(score(run));
        Map<String, ScoreAccumulator> summary = new LinkedHashMap<>();
        for (RunScore row : rows) {
            if (!row.scored()) continue;
            String key = row.outletId() + "|" + row.horizonDays();
            ScoreAccumulator acc = summary.computeIfAbsent(key, ignored -> new ScoreAccumulator());
            acc.add(row);
        }
        List<Summary> summaries = new ArrayList<>();
        for (Map.Entry<String, ScoreAccumulator> entry : summary.entrySet()) {
            String[] parts = entry.getKey().split("\\|");
            summaries.add(entry.getValue().finish(Long.parseLong(parts[0]), Integer.parseInt(parts[1])));
        }
        summaries.sort(Comparator.comparingLong(Summary::outletId).thenComparingInt(Summary::horizonDays));
        return new Report(SkuDemandShadowModel.MODEL, SkuDemandShadowModel.VERSION, rows, summaries);
    }

    private RunScore score(RunRow run) {
        LocalDate actualEnd = run.originDate().plusDays(run.horizonDays());
        LocalDate completeThrough = jdbc.query(
                "SELECT MAX(COALESCE(business_date, local_sold_at::date))::text AS day FROM sale WHERE outlet_id = ? AND status = 'COMPLETED'",
                rs -> rs.next() && rs.getString("day") != null ? LocalDate.parse(rs.getString("day")) : null,
                run.outletId());
        if (completeThrough == null || actualEnd.isAfter(completeThrough)) {
            return new RunScore(run.id(), run.outletId(), run.originDate(), run.horizonDays(), "PENDING_ACTUAL",
                    run.generatedAt(), run.itemCount(), run.candidateAppliedCount(), run.baselineModel(), run.baselineVersion(),
                    null, null, null, null, null, null);
        }
        List<ScoredItem> items = jdbc.query("""
                WITH actual AS (
                    SELECT day_units.product_id, SUM(GREATEST(day_units.units, 0)) AS units
                    FROM (
                        SELECT si.product_id, COALESCE(s.business_date, s.local_sold_at::date) AS day,
                               SUM(si.quantity) AS units
                        FROM sale s JOIN sale_item si ON si.sale_id=s.id AND si.outlet_id=s.outlet_id
                        WHERE s.outlet_id=? AND s.status='COMPLETED' AND s.refund_reason IS NULL
                          AND s.linked_sale_id IS NULL AND COALESCE(s.total_price,0)>=0
                          AND si.product_id IS NOT NULL
                          AND COALESCE(s.business_date,s.local_sold_at::date) BETWEEN ? AND ?
                        GROUP BY 1,2
                    ) day_units
                    GROUP BY day_units.product_id
                )
                SELECT i.product_id, i.baseline_p50_total, i.candidate_p50_total,
                       COALESCE(a.units,0) AS actual_units
                FROM ai_forecast_sku_shadow_item i
                LEFT JOIN actual a ON a.product_id=i.product_id
                WHERE i.run_id=?
                """, (rs, n) -> new ScoredItem(rs.getLong("product_id"), rs.getDouble("baseline_p50_total"),
                rs.getDouble("candidate_p50_total"), rs.getDouble("actual_units")), run.outletId(),
                run.originDate().plusDays(1), actualEnd, run.id());
        if (items.isEmpty()) return pending(run);
        double actual = 0d, baselineAbsolute = 0d, candidateAbsolute = 0d;
        double baselineSigned = 0d, candidateSigned = 0d;
        for (ScoredItem item : items) {
            actual += item.actualUnits();
            baselineAbsolute += Math.abs(item.baselineP50Total() - item.actualUnits());
            candidateAbsolute += Math.abs(item.candidateP50Total() - item.actualUnits());
            baselineSigned += item.baselineP50Total() - item.actualUnits();
            candidateSigned += item.candidateP50Total() - item.actualUnits();
        }
        if (actual <= 0d) return pending(run);
        return new RunScore(run.id(), run.outletId(), run.originDate(), run.horizonDays(), "SCORED",
                run.generatedAt(), run.itemCount(), run.candidateAppliedCount(), run.baselineModel(), run.baselineVersion(),
                baselineAbsolute / actual, candidateAbsolute / actual, baselineSigned / actual, candidateSigned / actual,
                actual, (long) items.size());
    }

    private static RunScore pending(RunRow run) {
        return new RunScore(run.id(), run.outletId(), run.originDate(), run.horizonDays(), "PENDING_ACTUAL",
                run.generatedAt(), run.itemCount(), run.candidateAppliedCount(), run.baselineModel(), run.baselineVersion(),
                null, null, null, null, null, null);
    }

    public record RunOutcome(UUID runId, long outletId, LocalDate originDate, int horizonDays, String status,
                             Instant generatedAt, String modelVersion, int itemCount, int candidateAppliedCount) { }

    private record RunRow(UUID id, long outletId, LocalDate originDate, int horizonDays, Instant generatedAt,
                          int itemCount, int candidateAppliedCount, String baselineModel, String baselineVersion) { }

    private record ShadowItem(long productId, double baselineP50Total, double candidateP50Total,
                              double modelMultiplier, double blendedMultiplier, String segment) { }

    private record ScoredItem(long productId, double baselineP50Total, double candidateP50Total, double actualUnits) { }

    public record RunScore(UUID runId, long outletId, LocalDate originDate, int horizonDays, String status,
                           Instant generatedAt, int itemCount, int candidateAppliedCount, String baselineModel,
                           String baselineVersion, Double baselineWape, Double candidateWape, Double baselineBias,
                           Double candidateBias, Double actualUnits, Long scoredItemCount) {
        public boolean scored() { return "SCORED".equals(status); }
    }

    public record Summary(long outletId, int horizonDays, int scoredRuns, Double baselineWape, Double candidateWape,
                          Double baselineBias, Double candidateBias, Double actualUnits) { }

    public record Report(String model, String modelVersion, List<RunScore> runs, List<Summary> summaries) { }

    private static final class ScoreAccumulator {
        double baselineAbsolute, candidateAbsolute, actual, baselineSigned, candidateSigned;
        int runs;
        void add(RunScore row) {
            double a = row.actualUnits();
            actual += a; runs++;
            baselineAbsolute += row.baselineWape() * a;
            candidateAbsolute += row.candidateWape() * a;
            baselineSigned += row.baselineBias() * a;
            candidateSigned += row.candidateBias() * a;
        }
        Summary finish(long outlet, int horizon) {
            if (actual <= 0d) return new Summary(outlet, horizon, runs, null, null, null, null, null);
            return new Summary(outlet, horizon, runs, baselineAbsolute / actual, candidateAbsolute / actual,
                    baselineSigned / actual, candidateSigned / actual, actual);
        }
    }
}
