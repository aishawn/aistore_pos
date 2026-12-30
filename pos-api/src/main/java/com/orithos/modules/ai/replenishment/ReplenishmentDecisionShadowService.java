package com.orithos.modules.ai.replenishment;

import com.orithos.modules.ai.report.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Counterfactual coverage-order quantities using SKU shadow P50 totals.
 * Production replenishment plan is unchanged.
 */
@Service
public class ReplenishmentDecisionShadowService {
    private static final Logger log = LoggerFactory.getLogger(ReplenishmentDecisionShadowService.class);
    private static final int MAX_COVERAGE = 180;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final int defaultCoverageDays;

    public ReplenishmentDecisionShadowService(JdbcTemplate jdbc, TransactionTemplate transactions,
            @Value("${app.ai.forecast.replenishment-shadow.coverage-days:21}") int defaultCoverageDays) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.defaultCoverageDays = clampCoverage(defaultCoverageDays);
    }

    public int coverageDays() {
        return defaultCoverageDays;
    }

    public List<RunOutcome> backfillForOutlet(long outletId) {
        List<UUID> pending = jdbc.query("""
                SELECT r.id
                FROM ai_forecast_sku_shadow_run r
                LEFT JOIN ai_forecast_replenishment_shadow_run rs
                    ON rs.sku_shadow_run_id = r.id AND rs.coverage_days = ?
                WHERE r.outlet_id = ? AND r.status = 'COMPLETE' AND rs.id IS NULL
                ORDER BY r.origin_date, r.horizon_days
                """, (rs, rowNum) -> rs.getObject("id", UUID.class), defaultCoverageDays, outletId);
        List<RunOutcome> outcomes = new ArrayList<>();
        for (UUID runId : pending) {
            try {
                outcomes.add(computeForSkuShadowRun(runId).orElseThrow());
            } catch (RuntimeException error) {
                log.warn("Replenishment shadow failed skuShadowRunId={} outletId={} causeType={}",
                        runId, outletId, error.getClass().getSimpleName());
            }
        }
        return List.copyOf(outcomes);
    }

    public Optional<RunOutcome> computeForSkuShadowRun(UUID skuShadowRunId) {
        List<SkuShadowRun> runs = jdbc.query("""
                SELECT id, vendor_id, outlet_id, origin_date, horizon_days, model_version
                FROM ai_forecast_sku_shadow_run
                WHERE id = ? AND status = 'COMPLETE'
                """, (rs, rowNum) -> new SkuShadowRun(rs.getObject("id", UUID.class), rs.getLong("vendor_id"),
                rs.getLong("outlet_id"), rs.getDate("origin_date").toLocalDate(), rs.getInt("horizon_days"),
                rs.getString("model_version")), skuShadowRunId);
        if (runs.isEmpty()) return Optional.empty();
        SkuShadowRun skuRun = runs.getFirst();
        Optional<RunOutcome> existing = findBySkuShadowRun(skuShadowRunId, defaultCoverageDays);
        if (existing.isPresent()) return existing;

        List<ShadowLine> lines = jdbc.query(
                inventorySql(),
                (rs, rowNum) -> mapLine(rs, skuRun.horizonDays()),
                skuShadowRunId, skuRun.outletId());
        if (lines.isEmpty()) {
            log.warn("Replenishment shadow skipped empty inventory join skuShadowRunId={}", skuShadowRunId);
            return Optional.empty();
        }
        double baselineUnits = 0d;
        double candidateUnits = 0d;
        int baselinePositive = 0;
        int candidatePositive = 0;
        int compared = 0;
        for (ShadowLine line : lines) {
            if (line.onHand() == null || line.onHand() < 0) continue;
            compared++;
            baselineUnits += line.baselineSuggested();
            candidateUnits += line.candidateSuggested();
            if (line.baselineSuggested() > 0) baselinePositive++;
            if (line.candidateSuggested() > 0) candidatePositive++;
        }
        if (compared == 0) return Optional.empty();

        final int comparedCount = compared;
        final double baselineTotal = baselineUnits;
        final double candidateTotal = candidateUnits;
        final int baselinePositiveCount = baselinePositive;
        final int candidatePositiveCount = candidatePositive;
        final List<ShadowLine> persistedLines = List.copyOf(lines);
        UUID runId = UUID.randomUUID();
        Instant generatedAt = Instant.now();
        Boolean inserted = transactions.execute(status -> {
            List<UUID> id = jdbc.query("""
                    INSERT INTO ai_forecast_replenishment_shadow_run
                      (id, sku_shadow_run_id, vendor_id, outlet_id, origin_date, horizon_days,
                       coverage_days, sku_shadow_model_version, generated_at, product_count, compared_count,
                       baseline_suggested_units, candidate_suggested_units, baseline_positive_lines,
                       candidate_positive_lines)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (sku_shadow_run_id, coverage_days) DO NOTHING
                    RETURNING id
                    """, (rs, rowNum) -> rs.getObject(1, UUID.class), runId, skuShadowRunId, skuRun.vendorId(),
                    skuRun.outletId(), skuRun.originDate(), skuRun.horizonDays(), defaultCoverageDays,
                    skuRun.modelVersion(), java.sql.Timestamp.from(generatedAt), persistedLines.size(), comparedCount,
                    baselineTotal, candidateTotal, baselinePositiveCount, candidatePositiveCount);
            if (id.isEmpty()) return false;
            List<Object[]> batch = new ArrayList<>();
            for (ShadowLine line : persistedLines) {
                if (line.onHand() == null || line.onHand() < 0) continue;
                batch.add(new Object[]{runId, line.productId(), line.baselineDailyDemand(), line.candidateDailyDemand(),
                        line.effectiveCoverage(), line.onHand(), line.onOrder(), line.baselineSuggested(),
                        line.candidateSuggested()});
            }
            jdbc.batchUpdate("""
                    INSERT INTO ai_forecast_replenishment_shadow_item
                      (replenishment_shadow_run_id, product_id, baseline_daily_demand, candidate_daily_demand,
                       effective_coverage_days, on_hand, on_order, baseline_suggested, candidate_suggested)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, batch);
            return true;
        });
        if (!Boolean.TRUE.equals(inserted)) {
            return findBySkuShadowRun(skuShadowRunId, defaultCoverageDays);
        }
        log.info("Replenishment shadow stored skuShadowRunId={} outletId={} origin={} horizon={} coverage={} compared={}",
                skuShadowRunId, skuRun.outletId(), skuRun.originDate(), skuRun.horizonDays(),
                defaultCoverageDays, compared);
        return Optional.of(new RunOutcome(runId, skuShadowRunId, skuRun.outletId(), skuRun.originDate(),
                skuRun.horizonDays(), defaultCoverageDays, generatedAt, persistedLines.size(), comparedCount,
                baselineTotal, candidateTotal, baselinePositiveCount, candidatePositiveCount));
    }

    public Report report(TenantContext tenant, int limit) {
        int max = Math.max(1, Math.min(limit, 200));
        List<RunRow> runs = jdbc.query("""
                SELECT id, outlet_id, origin_date, horizon_days, coverage_days, generated_at, product_count,
                       compared_count, baseline_suggested_units, candidate_suggested_units, baseline_positive_lines,
                       candidate_positive_lines, sku_shadow_model_version
                FROM ai_forecast_replenishment_shadow_run
                WHERE vendor_id = ?
                ORDER BY origin_date DESC, outlet_id, horizon_days LIMIT ?
                """, (rs, rowNum) -> new RunRow(rs.getObject("id", UUID.class), rs.getLong("outlet_id"),
                rs.getDate("origin_date").toLocalDate(), rs.getInt("horizon_days"), rs.getInt("coverage_days"),
                rs.getTimestamp("generated_at").toInstant(), rs.getInt("product_count"), rs.getInt("compared_count"),
                rs.getDouble("baseline_suggested_units"), rs.getDouble("candidate_suggested_units"),
                rs.getInt("baseline_positive_lines"), rs.getInt("candidate_positive_lines"),
                rs.getString("sku_shadow_model_version")), tenant.vendorId(), max);
        Map<String, SummaryAccumulator> summary = new LinkedHashMap<>();
        for (RunRow run : runs) {
            String key = run.outletId() + "|" + run.horizonDays();
            summary.computeIfAbsent(key, ignored -> new SummaryAccumulator()).add(run);
        }
        List<Summary> summaries = new ArrayList<>();
        for (Map.Entry<String, SummaryAccumulator> entry : summary.entrySet()) {
            String[] parts = entry.getKey().split("\\|");
            summaries.add(entry.getValue().finish(Long.parseLong(parts[0]), Integer.parseInt(parts[1]),
                    defaultCoverageDays));
        }
        summaries.sort(Comparator.comparingLong(Summary::outletId).thenComparingInt(Summary::horizonDays));
        return new Report(defaultCoverageDays, runs, summaries);
    }

    private Optional<RunOutcome> findBySkuShadowRun(UUID skuShadowRunId, int coverageDays) {
        List<RunOutcome> found = jdbc.query("""
                SELECT id, sku_shadow_run_id, outlet_id, origin_date, horizon_days, coverage_days, generated_at,
                       product_count, compared_count, baseline_suggested_units, candidate_suggested_units,
                       baseline_positive_lines, candidate_positive_lines
                FROM ai_forecast_replenishment_shadow_run
                WHERE sku_shadow_run_id = ? AND coverage_days = ?
                """, (rs, rowNum) -> new RunOutcome(rs.getObject("id", UUID.class),
                rs.getObject("sku_shadow_run_id", UUID.class), rs.getLong("outlet_id"),
                rs.getDate("origin_date").toLocalDate(), rs.getInt("horizon_days"), rs.getInt("coverage_days"),
                rs.getTimestamp("generated_at").toInstant(), rs.getInt("product_count"), rs.getInt("compared_count"),
                rs.getDouble("baseline_suggested_units"), rs.getDouble("candidate_suggested_units"),
                rs.getInt("baseline_positive_lines"), rs.getInt("candidate_positive_lines")),
                skuShadowRunId, coverageDays);
        return found.stream().findFirst();
    }

    private static String inventorySql() {
        return "WITH " + OpenOrderStockQuery.CTE + """
                SELECT i.product_id, i.baseline_p50_total, i.candidate_p50_total,
                       CASE WHEN pi.quantity < 0 THEN 0 ELSE pi.quantity END AS on_hand,
                       COALESCE(open_orders.on_order, 0) AS on_order,
                       COALESCE(NULLIF(p.case_quantity, 0), 1) AS case_quantity,
                       chosen.lead_time_days,
                """ + ReplenishmentSalesQuery.SELECTED_MINIMUM_ORDER + """
                FROM ai_forecast_sku_shadow_item i
                JOIN ai_forecast_sku_shadow_run r ON r.id = i.run_id
                JOIN product p ON p.id = i.product_id AND p.outlet_id = r.outlet_id
                LEFT JOIN product_inventory pi ON pi.product_id = p.id AND pi.outlet_id = p.outlet_id
                LEFT JOIN open_orders ON open_orders.product_id = p.id AND open_orders.outlet_id = p.outlet_id
                """ + ReplenishmentSalesQuery.SUPPLIER_JOINS + """
                WHERE i.run_id = ? AND r.outlet_id = ?
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                ORDER BY i.product_id
                """;
    }

    private ShadowLine mapLine(java.sql.ResultSet rs, int horizonDays) throws java.sql.SQLException {
        double baselineTotal = rs.getDouble("baseline_p50_total");
        double candidateTotal = rs.getDouble("candidate_p50_total");
        int horizon = Math.max(1, horizonDays);
        double baselineDaily = baselineTotal / horizon;
        double candidateDaily = candidateTotal / horizon;
        Double onHand = rs.getObject("on_hand") == null ? null : rs.getDouble("on_hand");
        double onOrder = rs.getDouble("on_order");
        double caseQuantity = rs.getDouble("case_quantity");
        Integer leadTime = rs.getObject("lead_time_days") == null ? null : rs.getInt("lead_time_days");
        double minimumOrder = rs.getDouble("minimum_order");
        int effectiveCoverage = ReplenishmentDecisionEngine.effectiveCoverage(defaultCoverageDays, leadTime);
        double available = onHand == null ? 0d : onHand + onOrder;
        double baselineSuggested = onHand != null && onHand >= 0 && baselineDaily > 0
                ? ReplenishmentDecisionEngine.coverageOrderQuantity(
                baselineDaily, effectiveCoverage, available, caseQuantity, minimumOrder)
                : 0d;
        double candidateSuggested = onHand != null && onHand >= 0 && candidateDaily > 0
                ? ReplenishmentDecisionEngine.coverageOrderQuantity(
                candidateDaily, effectiveCoverage, available, caseQuantity, minimumOrder)
                : 0d;
        return new ShadowLine(rs.getLong("product_id"), baselineDaily, candidateDaily, effectiveCoverage,
                onHand, onOrder, baselineSuggested, candidateSuggested);
    }

    private static int clampCoverage(int coverageDays) {
        if (coverageDays <= 0) return 21;
        return Math.min(coverageDays, MAX_COVERAGE);
    }

    private record SkuShadowRun(UUID id, long vendorId, long outletId, java.time.LocalDate originDate,
                              int horizonDays, String modelVersion) { }

    private record ShadowLine(long productId, double baselineDailyDemand, double candidateDailyDemand,
                              int effectiveCoverage, Double onHand, double onOrder, double baselineSuggested,
                              double candidateSuggested) { }

    public record RunOutcome(UUID runId, UUID skuShadowRunId, long outletId, java.time.LocalDate originDate,
                             int horizonDays, int coverageDays, Instant generatedAt, int productCount, int comparedCount,
                             double baselineSuggestedUnits, double candidateSuggestedUnits, int baselinePositiveLines,
                             int candidatePositiveLines) { }

    public record RunRow(UUID runId, long outletId, java.time.LocalDate originDate, int horizonDays, int coverageDays,
                         Instant generatedAt, int productCount, int comparedCount, double baselineSuggestedUnits,
                         double candidateSuggestedUnits, int baselinePositiveLines, int candidatePositiveLines,
                         String skuShadowModelVersion) { }

    public record Summary(long outletId, int horizonDays, int coverageDays, int runs, int comparedProducts,
                          double baselineSuggestedUnits, double candidateSuggestedUnits, int baselinePositiveLines,
                          int candidatePositiveLines, double suggestedDeltaUnits, double suggestedDeltaPercent) { }

    public record Report(int coverageDays, List<RunRow> runs, List<Summary> summaries) { }

    private static final class SummaryAccumulator {
        int runs;
        int compared;
        double baselineUnits;
        double candidateUnits;
        int baselinePositive;
        int candidatePositive;

        void add(RunRow row) {
            runs++;
            compared += row.comparedCount();
            baselineUnits += row.baselineSuggestedUnits();
            candidateUnits += row.candidateSuggestedUnits();
            baselinePositive += row.baselinePositiveLines();
            candidatePositive += row.candidatePositiveLines();
        }

        Summary finish(long outletId, int horizonDays, int coverageDays) {
            double delta = candidateUnits - baselineUnits;
            double deltaPercent = baselineUnits > 0d ? delta / baselineUnits * 100d : 0d;
            return new Summary(outletId, horizonDays, coverageDays, runs, compared, baselineUnits, candidateUnits,
                    baselinePositive, candidatePositive, delta, deltaPercent);
        }
    }
}
