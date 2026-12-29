package com.orithos.modules.integration.connector;

import com.orithos.common.BusinessException;
import com.orithos.modules.report.OwnerFirstLookService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Truthful, per-capability readiness for an external POS connection.
 *
 * <p>"Connected" only means a source exists. This service reports whether
 * enough real data has reached the canonical AI facts: mapped products,
 * imported stock and imported sales covering the existing replenishment
 * window. It never fills gaps with sample values.</p>
 */
@Service
public class ConnectorReadinessService {
    public static final int REPLENISHMENT_WINDOW_DAYS = 56;

    private final JdbcTemplate jdbc;

    public ConnectorReadinessService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> readiness(long sourceId, long vendorId, long outletId) {
        List<Long> source = jdbc.queryForList(
                "SELECT id FROM connector_source WHERE id = ? AND vendor_id = ? AND outlet_id = ?",
                Long.class, sourceId, vendorId, outletId);
        if (source.isEmpty()) throw new BusinessException(40400, "Connector source not found for this store.");
        String mode = jdbc.queryForObject(
                "SELECT workspace_mode FROM outlet WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL",
                String.class, outletId, vendorId);
        boolean catalogueConfirmed = count("""
                SELECT COUNT(*) FROM product
                 WHERE outlet_id = ? AND deleted_at IS NULL
                   AND shopfront_catalog_confirmed IS TRUE
                """, outletId) > 0;

        int stagedProducts = count("SELECT COUNT(*) FROM connector_product WHERE source_id = ?", sourceId);
        int mappedProducts = count("""
                SELECT COUNT(*) FROM connector_product_link l
                  JOIN product p ON p.id = l.product_id AND p.outlet_id = ? AND p.deleted_at IS NULL
                    AND (CAST(? AS boolean) = FALSE OR p.shopfront_catalog_confirmed IS TRUE)
                 WHERE l.source_id = ?
                """, outletId, catalogueConfirmed, sourceId);
        int pricedProducts = count("""
                SELECT COUNT(*) FROM connector_product_link l
                  JOIN product p ON p.id = l.product_id AND p.outlet_id = ? AND p.deleted_at IS NULL
                    AND (CAST(? AS boolean) = FALSE OR p.shopfront_catalog_confirmed IS TRUE)
                 WHERE l.source_id = ?
                   AND EXISTS (SELECT 1 FROM product_price pp
                                WHERE pp.product_id = p.id AND pp.outlet_id = p.outlet_id)
                """, outletId, catalogueConfirmed, sourceId);
        int costedProducts = count("""
                SELECT COUNT(*) FROM connector_product_link l
                  JOIN product p ON p.id = l.product_id AND p.outlet_id = ? AND p.deleted_at IS NULL
                    AND (CAST(? AS boolean) = FALSE OR p.shopfront_catalog_confirmed IS TRUE)
                 WHERE l.source_id = ? AND p.cost IS NOT NULL AND p.cost > 0
                """, outletId, catalogueConfirmed, sourceId);
        int taxedProducts = count("""
                SELECT COUNT(*) FROM connector_product_link l
                  JOIN product p ON p.id = l.product_id AND p.outlet_id = ? AND p.deleted_at IS NULL
                    AND (CAST(? AS boolean) = FALSE OR p.shopfront_catalog_confirmed IS TRUE)
                  JOIN tax_rate tr ON tr.id = p.tax_rate_id AND tr.outlet_id = p.outlet_id AND tr.deleted_at IS NULL
                 WHERE l.source_id = ?
                """, outletId, catalogueConfirmed, sourceId);
        int activeProducts = count("""
                SELECT COUNT(*) FROM connector_product_link l
                  JOIN product p ON p.id = l.product_id AND p.outlet_id = ? AND p.deleted_at IS NULL
                    AND (CAST(? AS boolean) = FALSE OR p.shopfront_catalog_confirmed IS TRUE)
                 WHERE l.source_id = ? AND p.status = 'ACTIVE'
                """, outletId, catalogueConfirmed, sourceId);
        int stockRows = count("""
                SELECT COUNT(*) FROM connector_product_link l
                  JOIN product_inventory pi ON pi.product_id = l.product_id AND pi.outlet_id = ?
                 WHERE l.source_id = ?
                """, outletId, sourceId);
        int stagedSales = count("SELECT COUNT(*) FROM connector_sale WHERE source_id = ?", sourceId);
        int stagedLines = count("SELECT COUNT(*) FROM connector_sale_line WHERE source_id = ?", sourceId);
        int stagedMappedLines = count("""
                SELECT COUNT(*) FROM connector_sale_line l
                  JOIN connector_product_link pl
                    ON pl.source_id = l.source_id AND pl.external_product_id = l.external_product_id
                  JOIN product p ON p.id = pl.product_id AND p.outlet_id = ? AND p.deleted_at IS NULL
                 WHERE l.source_id = ? AND l.external_product_id IS NOT NULL
                """, outletId, sourceId);

        String sourceSystem = "connector:" + sourceId;
        int importedSales = count("""
                SELECT COUNT(*) FROM sale
                 WHERE outlet_id = ? AND source_system = ? AND status = 'COMPLETED'
                """, outletId, sourceSystem);
        int importedLines = count("""
                SELECT COUNT(*) FROM sale_item si
                  JOIN sale s ON s.id = si.sale_id AND s.outlet_id = si.outlet_id
                 WHERE s.outlet_id = ? AND s.source_system = ? AND s.status = 'COMPLETED'
                """, outletId, sourceSystem);
        List<LocalDate> bounds = jdbc.query("""
                SELECT MIN(business_date) AS first_day, MAX(business_date) AS last_day
                  FROM sale
                 WHERE outlet_id = ? AND source_system = ? AND status = 'COMPLETED'
                   AND business_date IS NOT NULL
                """, rs -> {
            if (!rs.next()) return List.of();
            Date first = rs.getDate("first_day");
            Date last = rs.getDate("last_day");
            if (first == null || last == null) return List.of();
            return List.of(first.toLocalDate(), last.toLocalDate());
        }, outletId, sourceSystem);
        LocalDate firstDay = bounds.isEmpty() ? null : bounds.getFirst();
        LocalDate lastDay = bounds.size() < 2 ? null : bounds.get(1);
        long coverageDays = firstDay == null || lastDay == null
                ? 0 : ChronoUnit.DAYS.between(firstDay, lastDay) + 1;

        boolean completeInventorySnapshot = count("""
                SELECT COUNT(*) FROM connector_run
                 WHERE source_id = ? AND status IN ('SUCCEEDED', 'PARTIAL')
                   AND summary IS NOT NULL
                   AND summary -> 'inventory' ->> 'complete' = 'true'
                """, sourceId) > 0;
        boolean completeSalesSync = count("""
                SELECT COUNT(*) FROM connector_run
                 WHERE source_id = ? AND status IN ('SUCCEEDED', 'PARTIAL')
                   AND summary IS NOT NULL
                   AND summary -> 'sales' ->> 'complete' = 'true'
                """, sourceId) > 0;
        boolean inventoryImported = count("""
                SELECT COUNT(*) FROM connector_import_run
                 WHERE source_id = ? AND dataset = 'inventory' AND status = 'COMPLETED' AND applied > 0
                """, sourceId) > 0;
        Instant lastImportAt = jdbc.query("""
                SELECT MAX(finished_at) AS last_at FROM connector_import_run
                 WHERE source_id = ? AND dataset = 'sales' AND status = 'COMPLETED'
                """, rs -> {
            if (!rs.next()) return null;
            var timestamp = rs.getTimestamp("last_at");
            return timestamp == null ? null : timestamp.toInstant();
        }, sourceId);

        AdviceReadiness advice = inventoryAdvice(
                mappedProducts, stockRows, importedSales, coverageDays, completeSalesSync, inventoryImported);
        AdviceReadiness pricing = pricingAdvice(
                mappedProducts, pricedProducts, costedProducts, taxedProducts, activeProducts, importedSales);

        Map<String, Object> products = new LinkedHashMap<>();
        products.put("staged", stagedProducts);
        products.put("mapped", mappedProducts);
        products.put("unmapped", Math.max(0, stagedProducts - mappedProducts));
        products.put("priced", pricedProducts);
        products.put("costed", costedProducts);
        products.put("taxed", taxedProducts);
        products.put("active", activeProducts);

        Map<String, Object> inventory = new LinkedHashMap<>();
        inventory.put("imported", inventoryImported);
        inventory.put("stockRows", stockRows);
        inventory.put("completeSnapshotAvailable", completeInventorySnapshot);

        Map<String, Object> sales = new LinkedHashMap<>();
        sales.put("stagedSales", stagedSales);
        sales.put("stagedLines", stagedLines);
        sales.put("mappedStagedLines", stagedMappedLines);
        sales.put("importedSales", importedSales);
        sales.put("importedLines", importedLines);
        sales.put("coverageDays", coverageDays);
        sales.put("firstBusinessDate", firstDay);
        sales.put("lastBusinessDate", lastDay);
        sales.put("completeSalesSyncAvailable", completeSalesSync);
        sales.put("lastImportAt", lastImportAt);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sourceId", sourceId);
        result.put("workspaceMode", mode);
        result.put("products", products);
        result.put("inventory", inventory);
        result.put("sales", sales);
        result.put("inventoryAdvice", advice);
        result.put("pricingAdvice", pricing);
        Map<String, Object> pricingCoverage = new LinkedHashMap<>();
        pricingCoverage.put("mapped", mappedProducts);
        pricingCoverage.put("priced", pricedProducts);
        pricingCoverage.put("taxed", taxedProducts);
        pricingCoverage.put("costed", costedProducts);
        pricingCoverage.put("active", activeProducts);
        pricingCoverage.put("pricedPercent", percent(pricedProducts, mappedProducts));
        pricingCoverage.put("taxedPercent", percent(taxedProducts, mappedProducts));
        pricingCoverage.put("costedPercent", percent(costedProducts, mappedProducts));
        result.put("pricingCoverage", pricingCoverage);
        result.put("sync", shopfrontSync(sourceId, coverageDays, advice.ready()));
        result.put("generatedAt", Instant.now());
        return result;
    }

    /**
     * Ordered background-sync progress for the Shopfront bridge. The explicit
     * timestamps let the owner-facing first-look estimate its wait from the
     * actual start of the running backfill; this method itself does not invent
     * a countdown for an unknown or stalled stage.
     */
    /**
     * The same stage model for the connection page, so it never derives a
     * percentage or a second ETA from a different set of numbers.
     */
    public Map<String, Object> shopfrontSyncStatus(long sourceId) {
        return shopfrontSync(sourceId, 0, false);
    }

    private Map<String, Object> shopfrontSync(long sourceId, long coverageDays, boolean deepReady) {
        Map<String, Object> result;
        try {
            result = jdbc.query("""
                    SELECT c.pending_kind, c.pending_job_id, c.initial_sales_done, c.last_completed_at,
                           c.last_full_snapshot_at, c.last_error_code, cs.next_run_at,
                           c.initial_sales_completed_at, c.history_started_at, c.history_completed_at,
                           c.history_earliest_date,
                           cr.started_at AS backfill_started_at
                      FROM shopfront_ai_connection c
                      JOIN connector_source cs ON cs.id = c.source_id
                      LEFT JOIN connector_run cr ON cr.id = c.pending_run_id
                     WHERE c.source_id = ?
                    """, rs -> {
                if (!rs.next()) return null;
                String pendingKind = rs.getString("pending_kind");
                boolean initialSalesDone = rs.getBoolean("initial_sales_done");
                Timestamp lastFullSnapshotAt = rs.getTimestamp("last_full_snapshot_at");
                boolean snapshotDone = lastFullSnapshotAt != null;
                String errorCode = rs.getString("last_error_code");
                boolean pending = rs.getObject("pending_job_id") != null;
                Timestamp completedAt = rs.getTimestamp("last_completed_at");
                Timestamp nextRunAt = rs.getTimestamp("next_run_at");
                Timestamp backfillStarted = rs.getTimestamp("backfill_started_at");
                Timestamp initialSalesCompleted = rs.getTimestamp("initial_sales_completed_at");
                Timestamp historyStarted = rs.getTimestamp("history_started_at");
                Timestamp historyCompleted = rs.getTimestamp("history_completed_at");
                Date historyEarliest = rs.getDate("history_earliest_date");
                Map<String, Object> sync = new LinkedHashMap<>();
                String stage;
                int step;
                if (errorCode != null && !errorCode.isBlank() && !pending) {
                    stage = "retrying";
                    step = snapshotDone ? 2 : 1;
                } else if (!initialSalesDone) {
                    if (!snapshotDone) {
                        stage = pending ? "snapshot" : "starting";
                        step = 1;
                    } else {
                        stage = "backfilling";
                        step = 2;
                    }
                } else {
                    stage = deepReady ? "ready" : "limited";
                    step = 2;
                }
                sync.put("stage", stage);
                sync.put("step", step);
                sync.put("totalSteps", 3);
                sync.put("pendingKind", pendingKind);
                sync.put("initialSnapshotDone", snapshotDone);
                sync.put("initialSalesDone", initialSalesDone);
                sync.put("salesCoverageDays", coverageDays);
                sync.put("targetCoverageDays", 90);
                sync.put("lastCompletedAt", completedAt == null ? null : completedAt.toInstant());
                sync.put("nextRunAt", nextRunAt == null ? null : nextRunAt.toInstant());
                // During the first backfill the managed run starts immediately
                // after the snapshot. If its start timestamp is unavailable,
                // the snapshot completion is the closest truthful fallback.
                Instant backfillAt = backfillStarted != null
                        ? backfillStarted.toInstant()
                        : "backfilling".equals(stage) && lastFullSnapshotAt != null
                            ? lastFullSnapshotAt.toInstant() : null;
                sync.put("backfillStartedAt", backfillAt);
                sync.put("lastErrorCode", errorCode);

                boolean retrying = errorCode != null && !errorCode.isBlank() && !pending;
                boolean historyRunning = historyStarted != null && historyCompleted == null;
                boolean historyDone = historyCompleted != null;
                String snapshotState = snapshotDone ? "ready"
                        : retrying ? "retrying" : pending ? "running" : "queued";
                String salesState = initialSalesDone ? "ready"
                        : !snapshotDone ? "waiting"
                        : retrying ? "retrying"
                        : pending && "INITIAL_SALES".equals(pendingKind) ? "running" : "queued";
                String historyState = historyDone ? "ready"
                        : historyRunning ? (retrying ? "retrying" : "running")
                        : initialSalesDone ? (retrying ? "retrying" : "queued") : "waiting";
                Instant stageNow = Instant.now();
                Instant snapshotStartedAt = pending && !snapshotDone && backfillStarted != null
                        ? backfillStarted.toInstant() : null;

                Map<String, Object> snapshotStage = new LinkedHashMap<>();
                snapshotStage.put("key", "snapshot");
                snapshotStage.put("state", snapshotState);
                snapshotStage.put("startedAt", snapshotStartedAt);
                snapshotStage.put("completedAt", lastFullSnapshotAt == null ? null : lastFullSnapshotAt.toInstant());
                snapshotStage.put("eta", "running".equals(snapshotState) && snapshotStartedAt != null
                        ? waitEta(OwnerFirstLookService.estimateSnapshot(stageNow, snapshotStartedAt)) : null);

                Map<String, Object> salesStage = new LinkedHashMap<>();
                salesStage.put("key", "sales90d");
                salesStage.put("state", salesState);
                salesStage.put("startedAt", pending && snapshotDone && !initialSalesDone && backfillStarted != null
                        ? backfillStarted.toInstant() : null);
                salesStage.put("completedAt", initialSalesDone && initialSalesCompleted != null
                        ? initialSalesCompleted.toInstant() : null);
                salesStage.put("eta", snapshotDone && !initialSalesDone && !"retrying".equals(salesState)
                        ? waitEta(OwnerFirstLookService.estimateWait(stageNow, sync)) : null);

                Map<String, Object> historyStage = new LinkedHashMap<>();
                historyStage.put("key", "fullHistory");
                historyStage.put("state", historyState);
                historyStage.put("startedAt", historyStarted == null ? null : historyStarted.toInstant());
                historyStage.put("completedAt", historyCompleted == null ? null : historyCompleted.toInstant());
                historyStage.put("eta", null);
                if (!historyDone) {
                    Map<String, Object> progress = new LinkedHashMap<>();
                    progress.put("earliestDate", historyEarliest == null ? null : historyEarliest.toLocalDate().toString());
                    progress.put("targetStart", "2010-01-01");
                    historyStage.put("progress", progress);
                }

                Map<String, Object> capabilities = new LinkedHashMap<>();
                capabilities.put("basicSnapshot", snapshotDone ? "READY" : "PENDING");
                capabilities.put("sales90d", initialSalesDone ? "READY" : "PENDING");
                capabilities.put("fullHistory", historyDone ? "READY" : historyRunning ? "RUNNING" : "PENDING");
                sync.put("capabilities", capabilities);
                sync.put("stages", List.of(snapshotStage, salesStage, historyStage));
                return sync;
            }, sourceId);
        } catch (RuntimeException ignored) {
            // Other connectors (or a pre-Shopfront database) simply have no
            // Shopfront-specific background progress to report.
            result = null;
        }
        Map<String, Object> map = new LinkedHashMap<>();
        if (result != null) map.putAll(result);
        map.putIfAbsent("stage", deepReady ? "ready" : coverageDays > 0 ? "limited" : "starting");
        map.putIfAbsent("step", coverageDays > 0 ? 2 : 1);
        map.putIfAbsent("totalSteps", 2);
        map.putIfAbsent("initialSnapshotDone", coverageDays > 0);
        map.putIfAbsent("initialSalesDone", deepReady);
        map.putIfAbsent("salesCoverageDays", coverageDays);
        map.putIfAbsent("targetCoverageDays", 90);
        map.putIfAbsent("lastCompletedAt", null);
        map.putIfAbsent("nextRunAt", null);
        map.putIfAbsent("backfillStartedAt", null);
        map.putIfAbsent("lastErrorCode", null);
        return map;
    }

    private static Map<String, Object> waitEta(OwnerFirstLookService.WaitInfo wait) {
        if (!wait.active() || wait.minutesMin() == null || wait.minutesMax() == null) return null;
        Map<String, Object> eta = new LinkedHashMap<>();
        eta.put("minutesMin", wait.minutesMin());
        eta.put("minutesMax", wait.minutesMax());
        eta.put("earliestReadyAt", wait.earliestReadyAt());
        eta.put("latestReadyAt", wait.latestReadyAt());
        return eta;
    }

    private static int percent(int part, int total) {
        if (total <= 0) return 0;
        return (int) Math.round(part * 100.0 / total);
    }

    AdviceReadiness inventoryAdvice(int mappedProducts, int stockRows, int importedSales,
                                    long coverageDays, boolean completeSalesSync, boolean inventoryImported) {
        List<String> reasons = new ArrayList<>();
        if (mappedProducts == 0) reasons.add("No staged products are mapped to this store's catalogue yet.");
        if (stockRows == 0) reasons.add("No imported stock is available for mapped products yet.");
        if (!inventoryImported) reasons.add("A complete external inventory snapshot has not been imported yet.");
        if (importedSales == 0) {
            reasons.add(completeSalesSync
                    ? "External sales are staged but have not been imported into AI facts yet."
                    : "No complete external sales history has been synchronised yet.");
        } else if (coverageDays < REPLENISHMENT_WINDOW_DAYS) {
            reasons.add("Sales history covers " + coverageDays + " days; inventory advice needs at least "
                    + REPLENISHMENT_WINDOW_DAYS + " days for its comparison window.");
        }
        boolean ready = reasons.isEmpty();
        String level = ready ? "READY" : (mappedProducts > 0 || importedSales > 0 ? "PARTIAL" : "BLOCKED");
        return new AdviceReadiness(level, ready, reasons);
    }

    AdviceReadiness pricingAdvice(int mappedProducts, int pricedProducts, int costedProducts,
                                  int taxedProducts, int activeProducts, int importedSales) {
        List<String> reasons = new ArrayList<>();
        if (mappedProducts == 0) reasons.add("No staged products are mapped to this store's catalogue yet.");
        if (mappedProducts > 0 && pricedProducts < mappedProducts) {
            reasons.add((mappedProducts - pricedProducts) + " mapped product(s) have no shelf price yet.");
        }
        if (mappedProducts > 0 && taxedProducts < mappedProducts) {
            reasons.add((mappedProducts - taxedProducts) + " mapped product(s) have no tax rate yet.");
        }
        if (mappedProducts > 0 && costedProducts < mappedProducts) {
            reasons.add((mappedProducts - costedProducts) + " mapped product(s) have no cost yet; margin advice is limited for them.");
        }
        if (mappedProducts > 0 && activeProducts < mappedProducts) {
            reasons.add((mappedProducts - activeProducts) + " mapped product(s) are not ACTIVE yet.");
        }
        if (importedSales == 0) reasons.add("No external sales have been imported into AI facts yet.");
        boolean ready = reasons.isEmpty();
        String level = ready ? "READY"
                : (pricedProducts > 0 || costedProducts > 0 || taxedProducts > 0 ? "PARTIAL" : "BLOCKED");
        return new AdviceReadiness(level, ready, reasons);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    public record AdviceReadiness(String level, boolean ready, List<String> reasons) {}
}
