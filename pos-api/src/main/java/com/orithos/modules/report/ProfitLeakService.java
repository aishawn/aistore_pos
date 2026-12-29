package com.orithos.modules.report;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.report.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Profit-leakage review built on the verified cost basis.
 *
 * <p>Only products with a landed cost observed on purchase lines can be judged, because catalogue
 * cost is unreliable for part of the demo catalogue (case prices, gift cards, synthetic lines). The
 * loss-line scan ignores lines priced below half their shelf value: those are data artefacts, not
 * pricing decisions, and they are reported separately so the exclusion stays visible.
 */
@Service
public class ProfitLeakService {
    private static final double MAX_COST_TO_PRICE = 3.0;
    private static final double IMPLAUSIBLE_LINE_RATIO = 0.5;

    private final JdbcTemplate jdbc;
    private final BusinessTimezoneService timezones;

    public ProfitLeakService(JdbcTemplate jdbc, BusinessTimezoneService timezones) {
        this.jdbc = jdbc;
        this.timezones = timezones;
    }

    public Map<String, Object> review(TenantContext tenant, int days) {
        long outletId = tenant.requireOutletId();
        int window = Math.max(7, Math.min(days, 180));
        String zone = timezones.zoneForVendor(tenant.vendorId()).getId();

        List<Map<String, Object>> belowCost = new ArrayList<>();
        var rows = jdbc.query("""
                WITH price AS (
                    SELECT pp.product_id, MIN(pp.price) AS price
                    FROM product_price pp WHERE pp.outlet_id = ? AND pp.quantity = 1 GROUP BY pp.product_id
                ), sold AS (
                    SELECT si.product_id, SUM(si.quantity) AS units
                    FROM sale s JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                    WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.refund_reason IS NULL AND s.linked_sale_id IS NULL
                      AND COALESCE(s.business_date, s.local_sold_at::date, s.created_at::date)
                          >= (CURRENT_TIMESTAMP AT TIME ZONE ?)::date - ?
                    GROUP BY si.product_id
                )
                SELECT p.id, p.name, price.price, pc.landed_cost, COALESCE(sold.units, 0) AS units
                FROM product p
                JOIN product_cost pc ON pc.product_id = p.id AND pc.outlet_id = p.outlet_id AND pc.landed_cost > 0
                JOIN price ON price.product_id = p.id
                LEFT JOIN sold ON sold.product_id = p.id
                WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE'
                  AND COALESCE(p.track_inventory, 0) = 1
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                  AND p.name NOT ILIKE '%gift card%'
                  AND price.price > 0
                  AND price.price / 1.1 < pc.landed_cost
                  AND pc.landed_cost <= price.price * ?
                ORDER BY (price.price / 1.1 - pc.landed_cost) ASC
                LIMIT 25
                """, (rs, rowNum) -> new Object[]{rs.getLong("id"), rs.getString("name"),
                        rs.getDouble("price"), rs.getDouble("landed_cost"), rs.getDouble("units")},
                outletId, outletId, zone, window, outletId, MAX_COST_TO_PRICE);
        for (Object[] row : rows) {
            double price = (double) row[2];
            double cost = (double) row[3];
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("productId", row[0]);
            item.put("name", row[1]);
            item.put("shelfPrice", round2(price));
            item.put("netPrice", round2(price / 1.1));
            item.put("landedCost", round2(cost));
            item.put("gapPerUnit", round2(price / 1.1 - cost));
            item.put("unitsSold", round2((double) row[4]));
            // A unit cost above the shelf price is almost always a case price entered as a unit cost,
            // not a pricing decision; small gaps are the real GST-driven leaks.
            item.put("suspectedUnitMismatch", cost > price);
            belowCost.add(item);
        }

        Object[] loss = jdbc.queryForObject("""
                SELECT COUNT(*) FILTER (WHERE si.base_price > 0 AND si.total_price < si.base_price * si.quantity * ?) AS excluded_lines,
                       COUNT(*) FILTER (WHERE (si.base_price IS NULL OR si.base_price <= 0 OR si.total_price >= si.base_price * si.quantity * ?)
                                              AND si.cost IS NOT NULL
                                              AND si.total_price - COALESCE(si.tax, 0) < si.cost * si.quantity) AS losing_lines,
                       COALESCE(SUM(CASE WHEN (si.base_price IS NULL OR si.base_price <= 0 OR si.total_price >= si.base_price * si.quantity * ?)
                                          AND si.cost IS NOT NULL
                                          AND si.total_price - COALESCE(si.tax, 0) < si.cost * si.quantity
                                         THEN (si.total_price - COALESCE(si.tax, 0)) - si.cost * si.quantity ELSE 0 END), 0) AS loss_amount
                FROM sale s JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.refund_reason IS NULL AND s.linked_sale_id IS NULL
                  AND COALESCE(s.business_date, s.local_sold_at::date, s.created_at::date)
                      >= (CURRENT_TIMESTAMP AT TIME ZONE ?)::date - ?
                """, (rs, rowNum) -> new Object[]{rs.getLong("excluded_lines"), rs.getLong("losing_lines"),
                        rs.getDouble("loss_amount")},
                IMPLAUSIBLE_LINE_RATIO, IMPLAUSIBLE_LINE_RATIO, IMPLAUSIBLE_LINE_RATIO, outletId, zone, window);

        double[] refunds = refundWindow(outletId, zone, window);
        double[] priorRefunds = refundWindow(outletId, zone, window * 2);

        Map<String, Object> lossLines = new LinkedHashMap<>();
        lossLines.put("losingLines", loss == null ? 0L : loss[1]);
        lossLines.put("lossAmount", loss == null ? 0d : round2((double) loss[2]));
        lossLines.put("excludedLines", loss == null ? 0L : loss[0]);

        Map<String, Object> refundSummary = new LinkedHashMap<>();
        refundSummary.put("count", refunds[0]);
        refundSummary.put("amount", round2(refunds[3]));
        refundSummary.put("ratePct", round2(refunds[2] * 100));
        refundSummary.put("priorCount", priorRefunds[0] - refunds[0]);
        refundSummary.put("priorAmount", round2(priorRefunds[3] - refunds[3]));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("outletId", outletId);
        result.put("windowDays", window);
        result.put("timezone", zone);
        result.put("belowCost", belowCost);
        result.put("belowCostCount", belowCost.size());
        result.put("lossLines", lossLines);
        result.put("refunds", refundSummary);
        result.put("notes", List.of(
                "Only products with a landed cost from received purchase lines are judged.",
                "Sale lines priced below half their shelf value are excluded as data artefacts: "
                        + (loss == null ? 0L : loss[0]) + " lines in this window."));
        return result;
    }

    /** [refundCount, revenue, refundRate, refundAmount] for the trailing window. */
    private double[] refundWindow(long outletId, String zone, int days) {
        Object[] row = jdbc.queryForObject("""
                SELECT COUNT(*) FILTER (WHERE COALESCE(s.total_price, 0) < 0 OR s.refund_reason IS NOT NULL OR s.linked_sale_id IS NOT NULL) AS refund_count,
                       COALESCE(SUM(CASE WHEN COALESCE(s.total_price, 0) >= 0 THEN s.total_price ELSE 0 END), 0) AS revenue,
                       COALESCE(SUM(ABS(s.total_price)) FILTER (WHERE COALESCE(s.total_price, 0) < 0 OR s.refund_reason IS NOT NULL OR s.linked_sale_id IS NOT NULL), 0) AS refund_amount
                FROM sale s
                WHERE s.outlet_id = ?
                  AND COALESCE(s.business_date, s.local_sold_at::date, s.created_at::date)
                      >= (CURRENT_TIMESTAMP AT TIME ZONE ?)::date - ?
                """, (rs, rowNum) -> new Object[]{rs.getDouble("refund_count"), rs.getDouble("revenue"),
                        rs.getDouble("refund_amount")},
                outletId, zone, days);
        double count = row == null ? 0 : (double) row[0];
        double revenue = row == null ? 0 : (double) row[1];
        double amount = row == null ? 0 : (double) row[2];
        return new double[]{count, revenue, revenue > 0 ? amount / revenue : 0, amount};
    }

    private static double round2(double value) {
        return Math.round(value * 100d) / 100d;
    }
}
