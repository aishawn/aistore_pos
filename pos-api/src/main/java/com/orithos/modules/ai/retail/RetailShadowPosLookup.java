package com.orithos.modules.ai.retail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only join of AI suggestion lines onto the POS ledger.
 *
 * <p>The retail platform identifies products by the Shopfront source id, so the
 * mapping table is the only safe join key. Any failure (missing table, missing
 * column, tenant mismatch) is handled by the caller and simply leaves the POS
 * columns empty.
 */
@Component
public class RetailShadowPosLookup {

    private static final Logger log = LoggerFactory.getLogger(RetailShadowPosLookup.class);

    private static final String SQL = """
            WITH open_orders AS (
                SELECT op.outlet_id, op.product_id,
                       SUM(GREATEST(op.ordered_quantity - COALESCE(op.received_quantity, 0), 0)) AS on_order
                FROM order_product op
                JOIN purchase_order po ON po.id = op.order_id AND po.outlet_id = op.outlet_id
                WHERE po.status IN ('OPEN', 'SENT', 'PARTIALLY_RECEIVED')
                GROUP BY op.outlet_id, op.product_id
            )
            SELECT m.source_product_id,
                   p.id AS pos_product_id,
                   CASE WHEN pi.quantity < 0 THEN 0 ELSE pi.quantity END AS on_hand,
                   COALESCE(open_orders.on_order, 0) AS on_order,
                   chosen.lead_time_days,
                   chosen.name AS supplier_name
            FROM shopfront_product_mapping m
            JOIN product p ON p.id = m.pos_product_id
                AND p.outlet_id = ? AND p.deleted_at IS NULL
            LEFT JOIN product_inventory pi ON pi.product_id = p.id AND pi.outlet_id = p.outlet_id
            LEFT JOIN open_orders ON open_orders.product_id = p.id AND open_orders.outlet_id = p.outlet_id
            LEFT JOIN supplier core ON core.id = p.core_supplier_id
                AND core.outlet_id = p.outlet_id AND core.deleted_at IS NULL
            LEFT JOIN LATERAL (
                SELECT COUNT(DISTINCT ps.supplier_id) AS link_count, MIN(ps.supplier_id) AS only_id
                FROM product_supplier ps
                JOIN supplier linked ON linked.id = ps.supplier_id
                    AND linked.outlet_id = ps.outlet_id AND linked.deleted_at IS NULL
                WHERE ps.product_id = p.id AND ps.outlet_id = p.outlet_id
            ) links ON TRUE
            LEFT JOIN supplier chosen ON chosen.id = COALESCE(
                    core.id, CASE WHEN links.link_count = 1 THEN links.only_id END)
                AND chosen.outlet_id = p.outlet_id AND chosen.deleted_at IS NULL
            WHERE m.store_key = ? AND m.status = 'MAPPED'
              AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                  SELECT 1 FROM product catalogue_scope
                  WHERE catalogue_scope.outlet_id = p.outlet_id
                    AND catalogue_scope.deleted_at IS NULL
                    AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
              AND m.source_product_id IN (%s)
            """;

    /**
     * Supplier names come from the Shopfront source id captured by the supplier
     * import. The platform only carries the supplier code, so without this join
     * the dashboard would show numbers such as {@code 511967}.
     */
    private static final String SUPPLIER_SQL = """
            SELECT m.source_id, s.name
            FROM shopfront_supplier_business_mapping m
            JOIN supplier s ON s.id = m.supplier_id
                AND s.outlet_id = m.outlet_id AND s.deleted_at IS NULL
            WHERE m.store_key = ? AND m.outlet_id = ? AND m.source_id IN (%s)
            """;

    /** Resolve the platform's supplier source ids to native POS supplier ids. */
    private static final String SUPPLIER_ID_SQL = """
            SELECT m.source_id, m.supplier_id
            FROM shopfront_supplier_business_mapping m
            JOIN supplier s ON s.id = m.supplier_id
                AND s.outlet_id = m.outlet_id AND s.deleted_at IS NULL
            WHERE m.store_key = ? AND m.outlet_id = ? AND m.source_id IN (%s)
            """;

    private final JdbcTemplate jdbc;

    public RetailShadowPosLookup(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, RetailShadowDtos.PosProduct> lookup(long outletId, String storeKey, List<String> sourceIds) {
        if (sourceIds == null || sourceIds.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(",", Collections.nCopies(sourceIds.size(), "?"));
        String sql = SQL.formatted(placeholders);
        try {
            return jdbc.query(sql, statement -> {
                int index = 1;
                statement.setLong(index++, outletId);
                statement.setString(index++, storeKey);
                for (String sourceId : sourceIds) {
                    statement.setString(index++, sourceId);
                }
            }, (java.sql.ResultSet rs) -> {
                Map<String, RetailShadowDtos.PosProduct> rows = new LinkedHashMap<>();
                while (rs.next()) {
                    rows.put(rs.getString("source_product_id"), new RetailShadowDtos.PosProduct(
                            rs.getObject("pos_product_id", Long.class),
                            decimal(rs.getBigDecimal("on_hand")),
                            decimal(rs.getBigDecimal("on_order")),
                            rs.getObject("lead_time_days", Integer.class),
                            rs.getString("supplier_name")));
                }
                return rows;
            });
        } catch (RuntimeException error) {
            log.warn("retail shadow POS enrichment skipped causeType={}", error.getClass().getSimpleName());
            return Map.of();
        }
    }

    private static Double decimal(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }

    /** Human supplier names for the platform's supplier source ids. */
    public Map<String, String> supplierNames(long outletId, String storeKey, List<String> supplierIds) {
        if (supplierIds == null || supplierIds.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(",", Collections.nCopies(supplierIds.size(), "?"));
        try {
            return jdbc.query(SUPPLIER_SQL.formatted(placeholders), statement -> {
                statement.setString(1, storeKey);
                statement.setLong(2, outletId);
                int index = 3;
                for (String supplierId : supplierIds) {
                    statement.setString(index++, supplierId);
                }
            }, (java.sql.ResultSet rs) -> {
                Map<String, String> names = new LinkedHashMap<>();
                while (rs.next()) {
                    String name = rs.getString("name");
                    if (name != null && !name.isBlank()) {
                        names.put(rs.getString("source_id"), name);
                    }
                }
                return names;
            });
        } catch (RuntimeException error) {
            log.warn("retail shadow supplier-name lookup skipped causeType={}", error.getClass().getSimpleName());
            return Map.of();
        }
    }

    public Map<String, Long> supplierIds(long outletId, String storeKey, List<String> supplierIds) {
        if (supplierIds == null || supplierIds.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(",", Collections.nCopies(supplierIds.size(), "?"));
        try {
            return jdbc.query(SUPPLIER_ID_SQL.formatted(placeholders), statement -> {
                statement.setString(1, storeKey);
                statement.setLong(2, outletId);
                int index = 3;
                for (String supplierId : supplierIds) {
                    statement.setString(index++, supplierId);
                }
            }, (java.sql.ResultSet rs) -> {
                Map<String, Long> ids = new LinkedHashMap<>();
                while (rs.next()) {
                    ids.put(rs.getString("source_id"), rs.getLong("supplier_id"));
                }
                return ids;
            });
        } catch (RuntimeException error) {
            log.warn("retail shadow supplier-id lookup skipped causeType={}", error.getClass().getSimpleName());
            return Map.of();
        }
    }
}
