package com.orithos.modules.integration.connector;

import com.orithos.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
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

        int stagedProducts = count("SELECT COUNT(*) FROM connector_product WHERE source_id = ?", sourceId);
        int mappedProducts = count("""
                SELECT COUNT(*) FROM connector_product_link l
                  JOIN product p ON p.id = l.product_id AND p.outlet_id = ? AND p.deleted_at IS NULL
                 WHERE l.source_id = ?
                """, outletId, sourceId);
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

        InventoryReadiness advice = inventoryAdvice(
                mappedProducts, stockRows, importedSales, coverageDays, completeSalesSync, inventoryImported);
        List<String> pricingReasons = List.of(
                "Cost, shelf price and tax from external connectors are not yet applied to the native product, so margin advice is unavailable.");

        Map<String, Object> products = new LinkedHashMap<>();
        products.put("staged", stagedProducts);
        products.put("mapped", mappedProducts);
        products.put("unmapped", Math.max(0, stagedProducts - mappedProducts));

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
        result.put("pricingAdvice", Map.of(
                "level", "BLOCKED",
                "ready", false,
                "reasons", pricingReasons));
        result.put("generatedAt", Instant.now());
        return result;
    }

    InventoryReadiness inventoryAdvice(int mappedProducts, int stockRows, int importedSales,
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
        return new InventoryReadiness(level, ready, reasons);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    public record InventoryReadiness(String level, boolean ready, List<String> reasons) {}
}
