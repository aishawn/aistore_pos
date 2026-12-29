package com.orithos.modules.product;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Trusted cost ledger.
 *
 * <p>Purchase orders are recorded in order units (a case), while inventory is counted in base
 * units, so {@code order_product.ordered_cost} is a case price. Every receipt and every imported
 * received order line becomes an immutable observation; the landed unit cost is the weighted
 * average of those observations. Nothing here guesses a cost when the source line is unusable.
 */
@Service
public class ProductCostLedger {
    private static final Logger log = LoggerFactory.getLogger(ProductCostLedger.class);
    /** Observations older than this are ignored when deriving the current landed cost. */
    public static final int WINDOW_DAYS = 365;
    private static final BigDecimal MAX_UNIT_COST = new BigDecimal("100000");
    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final JdbcTemplate jdbc;

    public ProductCostLedger(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /**
     * Per inventory-unit cost after fees, freight and rebates.
     *
     * @param orderUnitCost price for one order unit (case), as stored on the order line
     * @param caseQuantity  inventory units per order unit
     * @param fees          line-level fees (total for the line, not per unit)
     * @param freight       line-level freight (total for the line, not per unit)
     * @param rebate        line-level rebate (total for the line, not per unit)
     * @return landed unit cost, or {@code null} when the inputs cannot produce a trustworthy value
     */
    public static BigDecimal landedUnitCost(BigDecimal orderUnitCost, BigDecimal caseQuantity,
                                            BigDecimal fees, BigDecimal freight, BigDecimal rebate) {
        if (orderUnitCost == null || caseQuantity == null) return null;
        if (orderUnitCost.signum() <= 0 || caseQuantity.signum() <= 0) return null;
        BigDecimal total = orderUnitCost.add(nz(fees)).add(nz(freight)).subtract(nz(rebate));
        if (total.signum() <= 0) return null;
        BigDecimal unit = total.divide(caseQuantity, 4, RoundingMode.HALF_UP);
        if (unit.signum() <= 0 || unit.compareTo(MAX_UNIT_COST) > 0) return null;
        return unit;
    }

    /**
     * Records one received line and refreshes the derived landed cost for that product.
     *
     * @return the landed unit cost that was recorded, or {@code null} when the line was unusable
     */
    public BigDecimal recordReceiptLine(long vendorId, long outletId, long productId, long orderId,
                                        long receiptLineId, BigDecimal orderUnitCost, BigDecimal caseQuantity,
                                        BigDecimal fees, BigDecimal freight, BigDecimal rebate,
                                        BigDecimal receivedInventoryUnits, Instant observedAt) {
        BigDecimal landed = landedUnitCost(orderUnitCost, caseQuantity, fees, freight, rebate);
        if (landed == null || receivedInventoryUnits == null || receivedInventoryUnits.signum() <= 0) {
            log.info("Landed cost skipped product={} outlet={} cause=unusable_source_line", productId, outletId);
            return null;
        }
        Timestamp observed = Timestamp.from(observedAt == null ? Instant.now() : observedAt);
        int inserted = jdbc.update("""
                INSERT INTO product_cost_observation
                    (vendor_id, outlet_id, product_id, source_type, source_id, source_line_id, observed_at,
                     case_cost, case_quantity, fees, freight, rebate, units, unit_cost, landed_unit_cost, cost_basis)
                VALUES (?, ?, ?, 'PURCHASE_RECEIPT', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'AS_RECORDED')
                ON CONFLICT (source_type, source_line_id) DO NOTHING
                """, vendorId, outletId, productId, orderId, receiptLineId, observed,
                orderUnitCost, caseQuantity, nz(fees), nz(freight), nz(rebate),
                receivedInventoryUnits, orderUnitCost, landed);
        if (inserted == 0) return landed;
        refreshDerived(vendorId, outletId, productId);
        return landed;
    }

    /**
     * Rebuilds the purchase-history observations for one Shopfront-imported order.
     *
     * <p>Shopfront reports {@code receivedQuantity} in inventory units while
     * {@code orderedCost} is the price of one order unit (case). Treating the received
     * quantity as a case count would multiply the sampled units by the pack size and, when
     * one product is bought in different pack sizes, distort the weighted landed cost.
     * This method is idempotent: it replaces only this order's observations and recomputes
     * the affected products from the remaining observation window. Observations older than
     * that window are retained as audit history.
     */
    public void syncShopfrontOrderCosts(long vendorId, long outletId, long orderId) {
        java.util.Set<Long> affected = new java.util.LinkedHashSet<>(jdbc.queryForList("""
                SELECT DISTINCT product_id FROM product_cost_observation
                WHERE vendor_id = ? AND outlet_id = ? AND source_type = 'PURCHASE_HISTORY' AND source_id = ?
                """, Long.class, vendorId, outletId, orderId));
        affected.addAll(jdbc.queryForList("""
                SELECT DISTINCT product_id FROM order_product
                WHERE order_id = ? AND outlet_id = ? AND product_id IS NOT NULL
                """, Long.class, orderId, outletId));
        Timestamp cutoff = Timestamp.from(Instant.now().minus(WINDOW_DAYS, ChronoUnit.DAYS));
        jdbc.update("""
                DELETE FROM product_cost_observation
                WHERE vendor_id = ? AND outlet_id = ? AND source_type = 'PURCHASE_HISTORY' AND source_id = ?
                  AND observed_at > ?
                """, vendorId, outletId, orderId, cutoff);
        // A native receipt owns the cost once one exists; an imported order history must not
        // compete with it in the weighted average.
        jdbc.update("""
                INSERT INTO product_cost_observation
                    (vendor_id, outlet_id, product_id, source_type, source_id, source_line_id, observed_at,
                     case_cost, case_quantity, fees, freight, rebate, units, unit_cost, landed_unit_cost, cost_basis)
                SELECT ou.vendor_id,
                       o.outlet_id,
                       op.product_id,
                       'PURCHASE_HISTORY',
                       o.id,
                       op.id,
                       COALESCE(o.received_at, o.order_date::timestamp),
                       op.ordered_cost,
                       op.case_quantity,
                       COALESCE(op.fees, 0),
                       COALESCE(op.freight, 0),
                       COALESCE(op.rebate, 0),
                       op.received_quantity,
                       op.ordered_cost / op.case_quantity,
                       (op.ordered_cost + COALESCE(op.fees, 0) + COALESCE(op.freight, 0) - COALESCE(op.rebate, 0)) / op.case_quantity,
                       'AS_RECORDED'
                FROM purchase_order o
                JOIN outlet ou ON ou.id = o.outlet_id AND ou.deleted_at IS NULL
                JOIN order_product op ON op.order_id = o.id AND op.outlet_id = o.outlet_id
                WHERE o.id = ? AND o.outlet_id = ? AND ou.vendor_id = ?
                  AND o.type = 'ORDER'
                  AND o.entered_as = 'SHOPFRONT'
                  AND o.status IN ('RECEIVED', 'PARTIALLY_RECEIVED')
                  AND op.product_id IS NOT NULL
                  AND op.case_quantity > 0
                  AND op.ordered_cost > 0
                  AND op.received_quantity > 0
                  AND COALESCE(o.received_at, o.order_date::timestamp) > ?
                  AND NOT EXISTS (SELECT 1 FROM purchase_receipt r WHERE r.order_id = o.id)
                ON CONFLICT (source_type, source_line_id) DO NOTHING
                """, orderId, outletId, vendorId, cutoff);
        for (Long productId : affected) {
            if (productId != null && productId > 0) {
                refreshDerived(vendorId, outletId, productId, true);
            }
        }
    }

    /**
     * Cost provenance for one product, so an owner can see where the number came from.
     *
     * @return null when the product is outside the vendor's scope
     */
    public java.util.Map<String, Object> provenance(long vendorId, long productId) {
        var rows = jdbc.query("""
                SELECT p.outlet_id, p.cost AS catalogue_cost, p.case_cost,
                       pc.landed_cost, pc.cost_source, pc.cost_basis, pc.observed_at, pc.sample_units
                FROM product p
                JOIN outlet o ON o.id = p.outlet_id AND o.vendor_id = ?
                LEFT JOIN product_cost pc ON pc.product_id = p.id AND pc.outlet_id = p.outlet_id
                WHERE p.id = ? AND p.deleted_at IS NULL
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                """, (rs, rowNum) -> new Object[]{
                        rs.getLong("outlet_id"), rs.getBigDecimal("catalogue_cost"), rs.getBigDecimal("case_cost"),
                        rs.getBigDecimal("landed_cost"), rs.getString("cost_source"), rs.getString("cost_basis"),
                        rs.getTimestamp("observed_at"), rs.getBigDecimal("sample_units")}, vendorId, productId);
        if (rows.isEmpty()) return null;
        Object[] row = rows.get(0);
        long outletId = ((Number) row[0]).longValue();
        java.math.BigDecimal landed = (java.math.BigDecimal) row[3];
        Long observations = jdbc.queryForObject("""
                SELECT COUNT(*) FROM product_cost_observation
                WHERE vendor_id = ? AND outlet_id = ? AND product_id = ? AND observed_at > ?
                """, Long.class, vendorId, outletId, productId,
                Timestamp.from(Instant.now().minus(WINDOW_DAYS, ChronoUnit.DAYS)));
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("productId", productId);
        result.put("outletId", outletId);
        result.put("catalogueCost", row[1]);
        result.put("caseCost", row[2]);
        result.put("landedCost", landed);
        result.put("effectiveCost", landed != null ? landed : row[1]);
        result.put("source", row[4]);
        result.put("basis", row[5]);
        result.put("observedAt", row[6] == null ? null : ((Timestamp) row[6]).toInstant().toString());
        result.put("sampleUnits", row[7]);
        result.put("observationCount", observations == null ? 0L : observations);
        return result;
    }
    /** Recomputes {@code product_cost.landed_cost} from the observation window. */
    public void refreshDerived(long vendorId, long outletId, long productId) {
        refreshDerived(vendorId, outletId, productId, false);
    }

    private void refreshDerived(long vendorId, long outletId, long productId, boolean clearWhenEmpty) {
        var rows = jdbc.query("""
                SELECT SUM(landed_unit_cost * units) / NULLIF(SUM(units), 0) AS landed,
                       SUM(units) AS units,
                       MAX(observed_at) AS observed_at,
                       MAX(source_type) AS source_type
                FROM product_cost_observation
                WHERE vendor_id = ? AND outlet_id = ? AND product_id = ?
                  AND observed_at > ?
                """, (rs, rowNum) -> new Object[]{
                        rs.getBigDecimal("landed"), rs.getBigDecimal("units"),
                        rs.getTimestamp("observed_at"), rs.getString("source_type")},
                vendorId, outletId, productId, Timestamp.from(Instant.now().minus(WINDOW_DAYS, ChronoUnit.DAYS)));
        if (rows.isEmpty()) {
            if (clearWhenEmpty) clearDerived(outletId, productId);
            return;
        }
        Object[] row = rows.get(0);
        BigDecimal landed = (BigDecimal) row[0];
        BigDecimal units = (BigDecimal) row[1];
        Timestamp observed = (Timestamp) row[2];
        String source = (String) row[3];
        if (landed == null || units == null || units.signum() <= 0) {
            if (clearWhenEmpty) clearDerived(outletId, productId);
            return;
        }
        jdbc.update("""
                INSERT INTO product_cost
                    (product_id, outlet_id, landed_cost, cost_source, cost_basis, observed_at, verified_at, sample_units)
                VALUES (?, ?, ?, ?, 'AS_RECORDED', ?, ?, ?)
                ON CONFLICT (product_id, outlet_id) DO UPDATE SET
                    landed_cost = EXCLUDED.landed_cost,
                    cost_source = EXCLUDED.cost_source,
                    cost_basis = EXCLUDED.cost_basis,
                    observed_at = EXCLUDED.observed_at,
                    verified_at = EXCLUDED.verified_at,
                    sample_units = EXCLUDED.sample_units
                """, productId, outletId, landed, source, observed, observed, units);
    }

    private void clearDerived(long outletId, long productId) {
        jdbc.update("""
                UPDATE product_cost
                SET landed_cost = NULL, cost_source = NULL, cost_basis = NULL,
                    observed_at = NULL, verified_at = NULL, sample_units = NULL
                WHERE product_id = ? AND outlet_id = ?
                """, productId, outletId);
    }

    private static BigDecimal nz(BigDecimal value) { return value == null ? ZERO : value; }
}
