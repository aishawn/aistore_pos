package com.orithos.modules.ai.report;

import org.springframework.stereotype.Component;

import java.sql.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
public class ReportTemplateRegistry {

    public static final Set<String> TEMPLATE_INTENTS = Set.of(
            "report_sales", "report_qty", "report_aov", "report_stock", "report_stock_summary",
            "report_dead_stock", "report_stock_value", "report_top_category", "report_top_product",
            "report_top_product_revenue", "report_top_product_profit", "report_top_product_margin"
            , "report_sales_adjustments", "report_payment_mix", "report_register_closures",
            "report_inventory_health", "report_purchase_summary", "report_customer_owing_summary",
            "report_cost_coverage", "report_sales_by_day", "report_top_category_revenue"
    );

    /** Both product-profit variants share one ledger implementation in ReportQueryService. */
    public static final Set<String> PRODUCT_PROFIT_INTENTS = Set.of(
            "report_top_product_profit", "report_top_product_margin"
    );

    /** Classifier often stuffs the metric word into category ("销量"), which matches no product. */
    private static final Set<String> METRIC_CATEGORY = Set.of(
            "销量", "销售额", "流水", "营收", "客单", "客单价", "库存", "滞销",
            "sales", "revenue", "takings", "quantity", "qty", "stock", "units", "aov"
    );

    public record BoundSql(String sql, List<Object> params, String error) {
        public static BoundSql ok(String sql, List<Object> params) {
            return new BoundSql(sql, params, null);
        }

        public static BoundSql fail(String error) {
            return new BoundSql(null, List.of(), error);
        }
    }

    public BoundSql bind(String intent, TenantContext tenant, Map<String, String> slots,
                         ReportPeriodResolver.Window window) {
        Long outletId = tenant == null ? null : tenant.requireOutletId();
        if (outletId == null) {
            return BoundSql.fail("NO_OUTLET");
        }
        if (tenant != null && !tenant.canQueryReport()) {
            return BoundSql.fail("NO_PERMISSION");
        }
        String category = sanitizeCategory(slots == null ? null : slots.get("category"));
        String query = blankToNull(slots == null ? null : slots.get("query"));
        Long productId = parseLong(slots == null ? null : slots.get("product_id"));
        String productName = concreteProductName(slots);
        Date fromDay = Date.valueOf(window.from().toLocalDate());
        Date toDay = Date.valueOf(window.toExclusive().toLocalDate());

        return switch (intent) {
            case "report_sales" -> sales(outletId, fromDay, toDay, category, null, null, "amount");
            case "report_qty" -> sales(outletId, fromDay, toDay, category, productId, productName, "qty");
            case "report_top_category" -> BoundSql.ok("""
                    SELECT COALESCE(NULLIF(BTRIM(p.category_name), ''), 'Uncategorised') AS category,
                           SUM(si.qty) AS units_sold,
                           SUM(si.amount) AS sales_amount,
                           COUNT(DISTINCT si.product_id) AS products_sold,
                           to_char(MAX(si.sold_at) AT TIME ZONE current_setting('TimeZone') AT TIME ZONE 'UTC',
                                   'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS "dataAsOf"
                    FROM ai_rpt_sale_item si
                    JOIN ai_rpt_product p ON p.id = si.product_id AND p.outlet_id = si.outlet_id
                    WHERE si.outlet_id = ?
                      AND p.outlet_id = ?
                      AND si.business_date >= ?
                      AND si.business_date < ?
                    GROUP BY p.category_id, COALESCE(NULLIF(BTRIM(p.category_name), ''), 'Uncategorised')
                    ORDER BY SUM(si.qty) DESC, SUM(si.amount) DESC, category
                    LIMIT 10
                    """, List.of(outletId, outletId, fromDay, toDay));
            case "report_top_category_revenue" -> BoundSql.ok("""
                    SELECT COALESCE(NULLIF(BTRIM(p.category_name), ''), 'Uncategorised') AS category,
                           SUM(si.qty) AS units_sold,
                           SUM(si.amount) AS sales_amount,
                           COUNT(DISTINCT si.product_id) AS products_sold,
                           to_char(MAX(si.sold_at) AT TIME ZONE current_setting('TimeZone') AT TIME ZONE 'UTC',
                                   'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS "dataAsOf"
                    FROM ai_rpt_sale_item si
                    JOIN ai_rpt_product p ON p.id = si.product_id AND p.outlet_id = si.outlet_id
                    WHERE si.outlet_id = ?
                      AND p.outlet_id = ?
                      AND si.business_date >= ?
                      AND si.business_date < ?
                    GROUP BY p.category_id, COALESCE(NULLIF(BTRIM(p.category_name), ''), 'Uncategorised')
                    ORDER BY SUM(si.amount) DESC, SUM(si.qty) DESC, category
                    LIMIT 10
                    """, List.of(outletId, outletId, fromDay, toDay));
            case "report_top_product" ->
                    topProducts(outletId, fromDay, toDay, category, productId, productName, parseLimit(slots));
            case "report_top_product_revenue" ->
                    topProductsByRevenue(outletId, fromDay, toDay, category, productId, productName,
                            parseLimit(slots));
            case "report_top_product_profit", "report_top_product_margin" ->
                    BoundSql.fail("AUTHORITATIVE_REPORT_REQUIRED");
            case "report_sales_adjustments", "report_payment_mix", "report_register_closures",
                 "report_inventory_health", "report_purchase_summary", "report_customer_owing_summary",
                 "report_cost_coverage", "report_sales_by_day" ->
                    BoundSql.fail("AUTHORITATIVE_REPORT_REQUIRED");
            case "report_aov" -> BoundSql.fail("AUTHORITATIVE_REPORT_REQUIRED");
            case "report_stock" -> {
                if (query == null) {
                    yield BoundSql.fail("NEED_PRODUCT");
                }
                // Shopfront product names often contain runs of spaces
                // ("C/DRY     330ML"), while the chat presents them collapsed.
                // Normalise both sides for substring lookup so an operator can
                // paste the name the assistant just showed.
                String normalizedQuery = query.trim().replaceAll("\\s+", " ");
                yield BoundSql.ok("""
                        SELECT p.id, p.name, i.quantity,
                               CASE
                                 WHEN COUNT(*) OVER () = COUNT(i.updated_at) OVER ()
                                 THEN to_char(
                                   MIN(i.updated_at) OVER () AT TIME ZONE current_setting('TimeZone') AT TIME ZONE 'UTC',
                                   'YYYY-MM-DD"T"HH24:MI:SS"Z"'
                                 )
                               END AS "dataAsOf"
                        FROM ai_rpt_inventory i
                        JOIN ai_rpt_product p ON p.id = i.product_id
                        WHERE i.outlet_id = ?
                          AND p.outlet_id = ?
                          AND regexp_replace(p.name, '[[:space:]]+', ' ', 'g') ILIKE ?
                        ORDER BY p.name
                        LIMIT 50
                        """, List.of(outletId, outletId, "%" + normalizedQuery + "%"));
            }
            case "report_dead_stock" -> deadStock(outletId, fromDay, toDay, category);
            case "report_stock_value" -> BoundSql.ok("""
                    WITH store_summary AS (
                      SELECT COALESCE(SUM(CASE WHEN c.case_cost IS NOT NULL AND c.case_quantity > 0
                                                THEN i.quantity * c.case_cost / c.case_quantity
                                                ELSE i.quantity * c.cost END)
                                      FILTER (WHERE COALESCE(c.case_cost, c.cost, 0) > 0), 0)
                               AS store_inventory_value_total,
                             COUNT(*) FILTER (WHERE COALESCE(c.case_cost, c.cost, 0) > 0) AS valued_product_count,
                             COUNT(*) FILTER (WHERE COALESCE(c.case_cost, c.cost, 0) <= 0) AS excluded_product_count,
                             COUNT(*) FILTER (WHERE p.status <> 'ACTIVE') AS inactive_product_count,
                             COALESCE(SUM(CASE WHEN c.case_cost IS NOT NULL AND c.case_quantity > 0
                                               THEN i.quantity * c.case_cost / c.case_quantity
                                               ELSE i.quantity * c.cost END)
                                      FILTER (WHERE p.status <> 'ACTIVE'
                                                AND COALESCE(c.case_cost, c.cost, 0) > 0), 0)
                               AS inactive_inventory_value_total,
                             MAX(i.updated_at) AS latest_inventory_observation
                      FROM ai_rpt_inventory i
                      JOIN ai_rpt_product_core p ON p.id = i.product_id AND p.outlet_id = i.outlet_id
                      LEFT JOIN ai_rpt_inventory_cost c ON c.product_id = i.product_id AND c.outlet_id = i.outlet_id
                      WHERE i.outlet_id = ? AND i.quantity > 0
                    ), top_products AS (
                      SELECT p.id, p.name, i.quantity AS on_hand,
                             CASE WHEN c.case_cost IS NOT NULL AND c.case_quantity > 0
                                  THEN i.quantity * c.case_cost / c.case_quantity
                                  ELSE i.quantity * c.cost END AS inventory_value
                      FROM ai_rpt_inventory i
                      JOIN ai_rpt_product_core p ON p.id = i.product_id AND p.outlet_id = i.outlet_id
                      JOIN ai_rpt_inventory_cost c ON c.product_id = i.product_id AND c.outlet_id = i.outlet_id
                      WHERE i.outlet_id = ? AND i.quantity > 0 AND COALESCE(c.case_cost, c.cost, 0) > 0
                      ORDER BY inventory_value DESC, p.name
                      LIMIT 8
                    )
                    SELECT t.id, t.name, t.on_hand, t.inventory_value,
                           s.store_inventory_value_total, s.valued_product_count, s.excluded_product_count,
                           s.inactive_product_count, s.inactive_inventory_value_total,
                           to_char(s.latest_inventory_observation, 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"') AS "dataAsOf",
                           CASE WHEN s.excluded_product_count > 0 OR s.inactive_product_count > 0 THEN 'incomplete'
                                WHEN s.valued_product_count = 0 THEN 'no_data'
                                ELSE 'available' END AS "reportDataStatus"
                    FROM store_summary s
                    LEFT JOIN top_products t ON TRUE
                    ORDER BY t.inventory_value DESC NULLS LAST, t.name
                    """, List.of(outletId, outletId));
            default -> BoundSql.fail("UNKNOWN_TEMPLATE");
        };
    }

    private BoundSql topProducts(long outletId, Date from, Date to, String category,
                                 Long productId, String productName, int limit) {
        return rankedProducts(outletId, from, to, category, productId, productName, limit,
                "SUM(si.qty) DESC, SUM(si.amount) DESC, p.name");
    }

    private BoundSql topProductsByRevenue(long outletId, Date from, Date to, String category,
                                          Long productId, String productName, int limit) {
        return rankedProducts(outletId, from, to, category, productId, productName, limit,
                "SUM(si.amount) DESC, SUM(si.qty) DESC, p.name");
    }

    private BoundSql rankedProducts(long outletId, Date from, Date to, String category,
                                    Long productId, String productName, int limit, String orderBy) {
        List<String> terms = CategoryLexicon.searchTerms(category);
        List<Object> params = new ArrayList<>();
        params.add(outletId);
        params.add(outletId);
        params.add(from);
        params.add(to);
        String categoryFilter = "";
        if (productId != null) {
            categoryFilter = " AND p.id = ? ";
            params.add(productId);
        } else if (productName != null) {
            categoryFilter = " AND p.name ILIKE ? ";
            params.add("%" + productName + "%");
        } else if (!terms.isEmpty()) {
            categoryFilter = " AND " + categoryPredicate("p", terms, params) + " ";
        }
        params.add(limit);
        return BoundSql.ok("""
                SELECT p.id, p.name,
                       SUM(si.qty) AS units_sold,
                       SUM(si.amount) AS sales_amount,
                       to_char(MAX(si.sold_at) AT TIME ZONE current_setting('TimeZone') AT TIME ZONE 'UTC',
                               'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS "dataAsOf"
                FROM ai_rpt_sale_item si
                JOIN ai_rpt_product p ON p.id = si.product_id AND p.outlet_id = si.outlet_id
                WHERE si.outlet_id = ?
                  AND p.outlet_id = ?
                  AND si.business_date >= ?
                  AND si.business_date < ?
                %s
                GROUP BY p.id, p.name
                ORDER BY %s
                LIMIT ?
                """.formatted(categoryFilter, orderBy), params);
    }

    private BoundSql deadStock(long outletId, Date from, Date to, String category) {
        List<String> terms = CategoryLexicon.searchTerms(category);
        List<Object> params = new ArrayList<>();
        params.add(outletId);
        params.add(from);
        params.add(to);
        params.add(outletId);
        params.add(outletId);
        String categoryFilter = "";
        if (!terms.isEmpty()) {
            categoryFilter = " AND " + categoryPredicate("p", terms, params) + " ";
        }
        return BoundSql.ok("""
                SELECT p.id, p.name, i.quantity AS on_hand, COALESCE(s.qty, 0) AS sold_qty
                FROM ai_rpt_inventory i
                JOIN ai_rpt_product p ON p.id = i.product_id
                LEFT JOIN (
                  SELECT product_id, SUM(qty) AS qty
                  FROM ai_rpt_sale_item
                  WHERE outlet_id = ? AND business_date >= ? AND business_date < ?
                  GROUP BY product_id
                ) s ON s.product_id = i.product_id
                WHERE i.outlet_id = ?
                  AND p.outlet_id = ?
                  AND i.quantity > 0
                  AND COALESCE(s.qty, 0) < 1
                %s
                ORDER BY i.quantity DESC
                LIMIT 50
                """.formatted(categoryFilter), params);
    }

    private static String categoryPredicate(String alias, List<String> terms, List<Object> params) {
        List<String> parts = new ArrayList<>();
        for (String term : terms) {
            // PostgreSQL LIKE is case-sensitive; catalogue categories are upper-case
            // ("RED WINE", "SOFT DRINK") while cashier/model hints are lower-case.
            parts.add(alias + ".category_name ILIKE ? OR " + alias + ".name ILIKE ?");
            String like = "%" + term + "%";
            params.add(like);
            params.add(like);
        }
        return "(" + String.join(" OR ", parts) + ")";
    }

    private static int parseLimit(Map<String, String> slots) {
        if (slots == null || slots.get("limit") == null) {
            return 10;
        }
        try {
            int parsed = Integer.parseInt(slots.get("limit").trim());
            return Math.max(1, Math.min(50, parsed));
        } catch (NumberFormatException e) {
            return 10;
        }
    }

    private static Long parseLong(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            long id = Long.parseLong(raw.trim());
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * FillReportSlotsNode has already separated a concrete item from a generic
     * category.  This fallback also supports direct template callers.
     */
    private static String concreteProductName(Map<String, String> slots) {
        if (slots == null) return null;
        String name = blankToNull(slots.get("product_name"));
        if (name == null && blankToNull(slots.get("category")) == null) {
            String query = blankToNull(slots.get("query"));
            if (query != null && !CategoryLexicon.isCategoryConcept(query)) name = query;
        }
        if (name == null || CategoryLexicon.isCategoryConcept(name)) return null;
        if (blankToNull(slots.get("category")) != null) return null;
        return name;
    }

    private BoundSql sales(long outletId, Date from, Date to, String category,
                           Long productId, String productName, String metric) {
        String agg = "qty".equals(metric) ? "SUM(si.qty) AS qty" : "SUM(si.amount) AS sales";
        List<String> terms = CategoryLexicon.searchTerms(category);
        if (productId != null || productName != null) {
            List<Object> params = new ArrayList<>();
            params.add(outletId);
            params.add(outletId);
            params.add(from);
            params.add(to);
            String productFilter;
            if (productId != null) {
                productFilter = "si.product_id = ?";
                params.add(productId);
            } else {
                productFilter = "p.name ILIKE ?";
                params.add("%" + productName + "%");
            }
            return BoundSql.ok("""
                    SELECT si.business_date AS date, %s
                    FROM ai_rpt_sale_item si
                    JOIN ai_rpt_product p ON p.id = si.product_id
                    WHERE si.outlet_id = ?
                      AND p.outlet_id = ?
                      AND si.business_date >= ?
                      AND si.business_date < ?
                      AND %s
                    GROUP BY si.business_date
                    ORDER BY date
                    LIMIT 366
                    """.formatted(agg, productFilter), params);
        }
        if (!terms.isEmpty()) {
            List<Object> params = new ArrayList<>();
            params.add(outletId);
            params.add(outletId);
            params.add(from);
            params.add(to);
            StringBuilder pred = new StringBuilder("(");
            for (int i = 0; i < terms.size(); i++) {
                if (i > 0) {
                    pred.append(" OR ");
                }
                pred.append("p.category_name ILIKE ? OR p.name ILIKE ?");
                String like = "%" + terms.get(i) + "%";
                params.add(like);
                params.add(like);
            }
            pred.append(")");
            return BoundSql.ok("""
                    SELECT si.business_date AS date, %s
                    FROM ai_rpt_sale_item si
                    JOIN ai_rpt_product p ON p.id = si.product_id
                    WHERE si.outlet_id = ?
                      AND p.outlet_id = ?
                      AND si.business_date >= ?
                      AND si.business_date < ?
                      AND %s
                    GROUP BY si.business_date
                    ORDER BY date
                    LIMIT 366
                    """.formatted(agg, pred), params);
        }
        String col = "qty".equals(metric) ? "SUM(qty) AS qty" : "SUM(amount) AS sales";
        return BoundSql.ok("""
                SELECT business_date AS date, %s
                FROM ai_rpt_sale_item
                WHERE outlet_id = ?
                  AND business_date >= ?
                  AND business_date < ?
                GROUP BY business_date
                ORDER BY date
                LIMIT 366
                """.formatted(col), List.of(outletId, from, to));
    }

    static String sanitizeCategory(String raw) {
        String v = blankToNull(raw);
        if (v == null) {
            return null;
        }
        String key = v.toLowerCase(Locale.ROOT);
        if (METRIC_CATEGORY.contains(v) || METRIC_CATEGORY.contains(key)) {
            return null;
        }
        return v;
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}
