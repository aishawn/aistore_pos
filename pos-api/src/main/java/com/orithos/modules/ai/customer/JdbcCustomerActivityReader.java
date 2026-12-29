package com.orithos.modules.ai.customer;

import com.orithos.common.SqlLikeUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Bound-parameter SQL for product/customer activity reads. */
@Repository
public class JdbcCustomerActivityReader implements CustomerActivityReader {

    private static final int PRODUCT_SCOPE_LIMIT = 5_000;

    private final JdbcTemplate jdbc;

    public JdbcCustomerActivityReader(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public ProductScope resolveProducts(String term, ProductSearch search, long vendorId, long outletId) {
        if (search == null || (search.nameTokens().isEmpty() && search.categoryNames().isEmpty())) {
            return new ProductScope(List.of(), List.of(), List.of(), 0, false);
        }
        List<String> patterns = search.nameTokens().stream()
                .filter(token -> token != null && !token.isBlank())
                .map(token -> "%" + SqlLikeUtils.escapeLike(token.trim()) + "%")
                .toList();
        StringBuilder sql = new StringBuilder("""
                SELECT p.id, p.name, COALESCE(c.name, '') AS category_name
                FROM product p
                JOIN outlet o ON o.id = p.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                LEFT JOIN category c ON c.id = p.category_id AND c.outlet_id = p.outlet_id AND c.deleted_at IS NULL
                WHERE p.outlet_id = ? AND p.deleted_at IS NULL
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                  AND (
                """);
        List<Object> args = new ArrayList<>();
        args.add(vendorId);
        args.add(outletId);
        boolean first = true;
        for (String pattern : patterns) {
            if (!first) sql.append(" OR ");
            first = false;
            sql.append("p.name ILIKE ? ESCAPE '!' OR COALESCE(c.name, '') ILIKE ? ESCAPE '!'");
            args.add(pattern);
            args.add(pattern);
        }
        for (String category : search.categoryNames()) {
            if (!first) sql.append(" OR ");
            first = false;
            sql.append("LOWER(COALESCE(c.name, '')) = LOWER(?)");
            args.add(category);
        }
        sql.append("""
                )
                ORDER BY CASE WHEN LOWER(p.name) = LOWER(?) THEN 0 ELSE 1 END, LOWER(p.name), p.id
                LIMIT 5001
                """);
        args.add(term == null ? "" : term.trim());

        List<ScopeRow> rows = jdbc.query(sql.toString(), (rs, rowNum) -> new ScopeRow(
                rs.getLong("id"), rs.getString("name"), rs.getString("category_name")), args.toArray());
        boolean tooBroad = rows.size() > PRODUCT_SCOPE_LIMIT;
        if (tooBroad) {
            return new ProductScope(List.of(), List.of(), List.of(), rows.size(), true);
        }
        List<Long> ids = new ArrayList<>(rows.size());
        Set<String> categories = new LinkedHashSet<>();
        List<String> samples = new ArrayList<>();
        for (ScopeRow row : rows) {
            ids.add(row.id());
            if (row.category() != null && !row.category().isBlank()) categories.add(row.category().trim());
            if (samples.size() < 3 && row.name() != null && !row.name().isBlank()) samples.add(row.name().trim());
        }
        return new ProductScope(ids, List.copyOf(categories), List.copyOf(samples), ids.size(), false);
    }

    @Override
    public ProductBuyerPage findProductBuyers(ProductScope scope, CustomerActivityQuestion.Metric metric,
                                              CustomerDirectoryReader.DateRange range, ZoneId zone,
                                              long vendorId, long outletId, int limit) {
        if (scope == null || scope.empty() || scope.tooBroad()) return new ProductBuyerPage(List.of(), 0);
        String placeholders = String.join(", ", Collections.nCopies(scope.productIds().size(), "?"));
        StringBuilder sql = new StringBuilder("""
                SELECT c.id, c.name,
                       SUM(si.quantity) AS units,
                       COALESCE(SUM(si.total_price), 0) AS sales_amount,
                       COUNT(DISTINCT s.id) AS order_count,
                       MAX(d.purchase_date) AS last_purchase,
                       COUNT(*) OVER() AS total_count
                FROM customer c
                JOIN outlet o ON o.id = c.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                JOIN sale s ON s.customer_id = c.id AND s.outlet_id = c.outlet_id AND s.status = 'COMPLETED'
                JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                CROSS JOIN LATERAL (
                    SELECT COALESCE(s.business_date, CAST(s.local_sold_at AS date),
                                    CAST(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ? AS date)) AS purchase_date
                ) d
                WHERE c.deleted_at IS NULL AND c.outlet_id = ?
                  AND COALESCE(s.total_price, 0) >= 0 AND s.refund_reason IS NULL AND s.linked_sale_id IS NULL
                  AND si.product_id IN (
                """).append(placeholders).append(")\n");
        List<Object> args = new ArrayList<>();
        args.add(vendorId);
        args.add(zone.getId());
        args.add(outletId);
        args.addAll(scope.productIds());
        if (range != null) {
            sql.append(" AND d.purchase_date BETWEEN CAST(? AS date) AND CAST(? AS date)");
            args.add(range.from());
            args.add(range.to());
        }
        sql.append("GROUP BY c.id, c.name\nHAVING SUM(si.quantity) > 0\nORDER BY ")
                .append(orderBy(metric)).append("\nLIMIT ?");
        args.add(limit);
        List<WindowedBuyer> mapped = jdbc.query(sql.toString(), (rs, rowNum) -> new WindowedBuyer(
                new ProductBuyer(rs.getLong("id"), rs.getString("name"), rs.getBigDecimal("units"),
                        rs.getBigDecimal("sales_amount"), rs.getLong("order_count"),
                        rs.getObject("last_purchase", LocalDate.class)), rs.getLong("total_count")), args.toArray());
        long total = mapped.isEmpty() ? 0 : mapped.getFirst().totalCount();
        return new ProductBuyerPage(mapped.stream().map(WindowedBuyer::buyer).toList(), total);
    }

    @Override
    public List<CustomerMatch> findCustomerMatches(String search, long vendorId, long outletId, int limit) {
        String pattern = "%" + SqlLikeUtils.escapeLike(search) + "%";
        List<Object> args = new ArrayList<>(List.of(vendorId, outletId,
                pattern, pattern, pattern, pattern, pattern, pattern, pattern, search, search, limit));
        return jdbc.query("""
                SELECT c.id, c.name, COALESCE(c.code, '') AS code
                FROM customer c
                JOIN outlet o ON o.id = c.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                WHERE c.deleted_at IS NULL AND c.outlet_id = ?
                  AND (c.name ILIKE ? ESCAPE '!' OR COALESCE(c.code, '') ILIKE ? ESCAPE '!'
                    OR COALESCE(c.company, '') ILIKE ? ESCAPE '!' OR COALESCE(c.email, '') ILIKE ? ESCAPE '!'
                    OR COALESCE(c.phone, '') ILIKE ? ESCAPE '!' OR COALESCE(c.mobile, '') ILIKE ? ESCAPE '!'
                    OR EXISTS (SELECT 1 FROM customer_email ce WHERE ce.customer_id = c.id
                               AND ce.customer_deleted_at IS NULL AND ce.email ILIKE ? ESCAPE '!'))
                ORDER BY CASE WHEN LOWER(c.name) = LOWER(?) THEN 0
                              WHEN LOWER(COALESCE(c.code, '')) = LOWER(?) THEN 1 ELSE 2 END,
                         LOWER(c.name), c.id
                LIMIT ?
                """, (rs, rowNum) -> new CustomerMatch(
                rs.getLong("id"), rs.getString("name"), rs.getString("code")), args.toArray());
    }

    @Override
    public PurchaseHistoryPage findPurchaseHistory(long customerId, CustomerDirectoryReader.DateRange range,
                                                   ZoneId zone, long vendorId, long outletId, int limit) {
        StringBuilder sql = new StringBuilder("""
                SELECT x.sale_id, x.purchase_date, x.product_name, x.quantity, x.line_total,
                       COUNT(*) OVER() AS total_count
                FROM (
                    SELECT s.id AS sale_id, si.id AS item_id,
                           COALESCE(s.business_date, CAST(s.local_sold_at AS date),
                                    CAST(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ? AS date)) AS purchase_date,
                           COALESCE(p.name, '未命名商品') AS product_name,
                           si.quantity, COALESCE(si.total_price, 0) AS line_total
                    FROM sale s
                    JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                    JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                    LEFT JOIN product p ON p.id = si.product_id
                    WHERE s.customer_id = ? AND s.outlet_id = ? AND s.status = 'COMPLETED'
                      AND COALESCE(s.total_price, 0) >= 0 AND s.refund_reason IS NULL AND s.linked_sale_id IS NULL
                ) x
                """);
        List<Object> args = new ArrayList<>();
        args.add(zone.getId());
        args.add(vendorId);
        args.add(customerId);
        args.add(outletId);
        if (range != null) {
            sql.append(" WHERE x.purchase_date BETWEEN CAST(? AS date) AND CAST(? AS date)");
            args.add(range.from());
            args.add(range.to());
        }
        sql.append(" ORDER BY x.purchase_date DESC, x.sale_id DESC, x.item_id DESC\nLIMIT ?");
        args.add(limit);
        List<WindowedLine> mapped = jdbc.query(sql.toString(), (rs, rowNum) -> new WindowedLine(
                new PurchaseLine(rs.getLong("sale_id"), rs.getObject("purchase_date", LocalDate.class),
                        rs.getString("product_name"), rs.getBigDecimal("quantity"),
                        rs.getBigDecimal("line_total")), rs.getLong("total_count")), args.toArray());
        long total = mapped.isEmpty() ? 0 : mapped.getFirst().totalCount();
        return new PurchaseHistoryPage(mapped.stream().map(WindowedLine::line).toList(), total);
    }

    @Override
    public CustomerValueSummary summarizeCustomerValue(CustomerDirectoryReader.DateRange range, ZoneId zone,
                                                        long vendorId, long outletId) {
        StringBuilder sql = new StringBuilder("""
                WITH linked AS (
                    SELECT s.customer_id, COUNT(*) AS orders, COALESCE(SUM(s.total_price), 0) AS spend
                    FROM sale s
                    JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                    WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.customer_id IS NOT NULL
                      AND COALESCE(s.total_price, 0) >= 0 AND s.refund_reason IS NULL AND s.linked_sale_id IS NULL
                """);
        List<Object> args = new ArrayList<>();
        args.add(vendorId);
        args.add(outletId);
        if (range != null) {
            sql.append("""
                      AND COALESCE(s.business_date, CAST(s.local_sold_at AS date),
                                   CAST(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ? AS date))
                          BETWEEN CAST(? AS date) AND CAST(? AS date)
                    """);
            args.add(zone.getId());
            args.add(range.from());
            args.add(range.to());
        }
        sql.append("""
                    GROUP BY s.customer_id
                )
                SELECT COUNT(*) AS purchasing_customers,
                       COALESCE(SUM(orders), 0) AS total_orders,
                       COALESCE(SUM(spend), 0) AS total_spend,
                       COUNT(*) FILTER (WHERE orders >= 2) AS repeat_customers
                FROM linked
                """);
        Map<String, Object> row = jdbc.queryForMap(sql.toString(), args.toArray());
        Long totalCustomers = jdbc.queryForObject("""
                SELECT COUNT(*) FROM customer c
                JOIN outlet o ON o.id = c.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                WHERE c.deleted_at IS NULL AND c.outlet_id = ?
                """, Long.class, vendorId, outletId);
        return new CustomerValueSummary(
                totalCustomers == null ? 0 : totalCustomers,
                asLong(row.get("purchasing_customers")),
                asLong(row.get("total_orders")),
                asLong(row.get("repeat_customers")),
                asDecimal(row.get("total_spend")));
    }

    @Override
    public FilteredCustomerPage findFilteredCustomers(CustomerFilterQuestion query,
                                                       CustomerDirectoryReader.DateRange createdRange,
                                                       LocalDate today, ZoneId zone,
                                                       long vendorId, long outletId) {
        StringBuilder sql = new StringBuilder("""
                SELECT c.id, c.name,
                       COALESCE(NULLIF(BTRIM(c.mobile), ''), NULLIF(BTRIM(c.phone), '')) AS phone,
                       COALESCE(NULLIF(BTRIM(c.email), ''),
                                (SELECT MIN(BTRIM(ce.email)) FROM customer_email ce
                                 WHERE ce.customer_id = c.id AND ce.customer_deleted_at IS NULL
                                   AND NULLIF(BTRIM(ce.email), '') IS NOT NULL)) AS email,
                       c.current_owing, c.loyalty_points, c.birthday, g.name AS customer_group_name,
                       c.created_at, c.allow_marketing_emails,
                       lp.last_purchase, COALESCE(lp.order_count, 0) AS order_count,
                       COUNT(*) OVER() AS total_count
                FROM customer c
                JOIN outlet o ON o.id = c.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                LEFT JOIN customer_group g ON g.id = c.customer_group_id AND g.deleted_at IS NULL
                LEFT JOIN (
                    SELECT x.customer_id, COUNT(*) AS order_count, MAX(x.purchase_date) AS last_purchase
                    FROM (
                        SELECT s.customer_id,
                               COALESCE(s.business_date, CAST(s.local_sold_at AS date),
                                        CAST(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ? AS date)) AS purchase_date
                        FROM sale s
                        WHERE s.outlet_id = ? AND s.customer_id IS NOT NULL AND s.status = 'COMPLETED'
                          AND COALESCE(s.total_price, 0) >= 0 AND s.refund_reason IS NULL AND s.linked_sale_id IS NULL
                    ) x
                    GROUP BY x.customer_id
                ) lp ON lp.customer_id = c.id
                WHERE c.deleted_at IS NULL AND c.outlet_id = ?
                """);
        List<Object> args = new ArrayList<>();
        args.add(vendorId);
        args.add(zone.getId());
        args.add(outletId);
        args.add(outletId);
        switch (query.kind()) {
            case BIRTHDAY_THIS_MONTH -> {
                sql.append(" AND EXTRACT(MONTH FROM c.birthday) = ?");
                args.add(today.getMonthValue());
            }
            case BIRTHDAY_NEXT_MONTH -> {
                sql.append(" AND EXTRACT(MONTH FROM c.birthday) = ?");
                args.add(today.plusMonths(1).getMonthValue());
            }
            case OWING_ABOVE, OWING_BELOW -> {
                boolean above = query.kind() == CustomerFilterQuestion.Kind.OWING_ABOVE;
                String comparator = above ? (query.inclusive() ? ">=" : ">") : (query.inclusive() ? "<=" : "<");
                sql.append(" AND COALESCE(c.current_owing, 0) ").append(comparator).append(" ?");
                args.add(query.threshold());
            }
            case POINTS_ABOVE, POINTS_BELOW -> {
                boolean above = query.kind() == CustomerFilterQuestion.Kind.POINTS_ABOVE;
                String comparator = above ? (query.inclusive() ? ">=" : ">") : (query.inclusive() ? "<=" : "<");
                sql.append(" AND COALESCE(c.loyalty_points, 0) ").append(comparator).append(" ?");
                args.add(query.threshold());
            }
            case INACTIVE_DAYS -> {
                sql.append(" AND (lp.last_purchase IS NULL OR lp.last_purchase < ?)");
                args.add(today.minusDays(Math.max(1, query.days()) - 1L));
            }
            case NEVER_PURCHASED -> sql.append(" AND lp.last_purchase IS NULL");
            case CREATED_IN_PERIOD -> {
                if (createdRange != null) {
                    sql.append(" AND (c.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)::date BETWEEN ? AND ?");
                    args.add(zone.getId());
                    args.add(createdRange.from());
                    args.add(createdRange.to());
                }
            }
            case GROUP_NAME -> {
                sql.append(" AND LOWER(COALESCE(g.name, '')) = LOWER(?)");
                args.add(query.value());
            }
            case MARKETING_OPTED_IN -> sql.append(" AND c.allow_marketing_emails <> 0");
        }
        sql.append(" ORDER BY ").append(filterOrder(query.kind())).append(" LIMIT ?");
        args.add(query.countOnly() ? 1 : query.limit());
        List<WindowedFiltered> mapped = jdbc.query(sql.toString(), (rs, rowNum) -> {
            Timestamp created = rs.getTimestamp("created_at");
            return new WindowedFiltered(new FilteredCustomer(
                    rs.getLong("id"), rs.getString("name"), rs.getString("phone"), rs.getString("email"),
                    rs.getBigDecimal("current_owing"), rs.getBigDecimal("loyalty_points"),
                    rs.getObject("birthday", LocalDate.class), rs.getString("customer_group_name"),
                    created == null ? null : created.toLocalDateTime(),
                    rs.getObject("last_purchase", LocalDate.class), rs.getLong("order_count"),
                    rs.getInt("allow_marketing_emails") != 0, rs.getLong("total_count")),
                    rs.getLong("total_count"));
        }, args.toArray());
        long total = mapped.isEmpty() ? 0 : mapped.getFirst().totalCount();
        return new FilteredCustomerPage(mapped.stream().map(WindowedFiltered::customer).toList(), total);
    }

    private static String filterOrder(CustomerFilterQuestion.Kind kind) {
        return switch (kind) {
            case BIRTHDAY_THIS_MONTH, BIRTHDAY_NEXT_MONTH ->
                    "EXTRACT(DAY FROM c.birthday) NULLS LAST, LOWER(c.name), c.id";
            case OWING_ABOVE -> "c.current_owing DESC NULLS LAST, LOWER(c.name), c.id";
            case OWING_BELOW -> "c.current_owing ASC NULLS LAST, LOWER(c.name), c.id";
            case POINTS_ABOVE -> "c.loyalty_points DESC NULLS LAST, LOWER(c.name), c.id";
            case POINTS_BELOW -> "c.loyalty_points ASC NULLS LAST, LOWER(c.name), c.id";
            case INACTIVE_DAYS, NEVER_PURCHASED -> "lp.last_purchase ASC NULLS FIRST, LOWER(c.name), c.id";
            case CREATED_IN_PERIOD -> "c.created_at DESC, c.id DESC";
            case GROUP_NAME, MARKETING_OPTED_IN -> "LOWER(c.name), c.id";
        };
    }

    @Override
    public List<PaymentLine> findCustomerPayments(long customerId, ZoneId zone, long outletId, int limit) {
        return jdbc.query("""
                WITH pay AS (
                    SELECT 'sale' AS source, sp.id AS payment_id, sp.sale_id AS sale_id, pm.name AS method,
                           sp.amount, sp.status,
                           COALESCE(sp.process_time, s.local_sold_at, s.created_at) AS occurred_at
                    FROM sale_payment sp
                    JOIN sale s ON s.id = sp.sale_id AND s.outlet_id = sp.outlet_id
                    LEFT JOIN payment_method pm ON pm.id = sp.payment_method_id AND pm.outlet_id = sp.outlet_id
                    WHERE s.customer_id = ? AND sp.outlet_id = ?
                    UNION ALL
                    SELECT 'account', cp.id, NULL::bigint, pm.name, cp.amount, cp.status, cp.timestamp
                    FROM customer_payment cp
                    LEFT JOIN payment_method pm ON pm.id = cp.payment_method_id AND pm.outlet_id = cp.outlet_id
                    WHERE cp.customer_id = ? AND cp.outlet_id = ?
                )
                SELECT source, payment_id, sale_id, method, amount, status,
                       CASE WHEN occurred_at IS NULL THEN NULL
                            ELSE (occurred_at AT TIME ZONE 'UTC' AT TIME ZONE ?) END AS occurred_at,
                       COUNT(*) OVER() AS total_count
                FROM pay
                ORDER BY occurred_at DESC NULLS LAST, payment_id DESC
                LIMIT ?
                """, (rs, rowNum) -> new PaymentLine(
                rs.getLong("payment_id"), rs.getString("source"),
                rs.getObject("sale_id") == null ? null : rs.getLong("sale_id"),
                rs.getString("method"), rs.getString("status"),
                rs.getBigDecimal("amount"), rs.getObject("occurred_at", LocalDateTime.class),
                rs.getLong("total_count")), customerId, outletId, customerId, outletId, zone.getId(), limit);
    }

    @Override
    public List<RevisionLine> findCustomerRevisions(long customerId, long outletId, int limit) {
        return jdbc.query("""
                SELECT r.id, r.action, r.field_name, r.old_value, r.new_value, r.summary,
                       u.name AS user_name, r.created_at, COUNT(*) OVER() AS total_count
                FROM customer_revision r
                LEFT JOIN app_user u ON u.id = r.user_id
                WHERE r.customer_id = ? AND r.outlet_id = ?
                ORDER BY r.created_at DESC, r.id DESC
                LIMIT ?
                """, (rs, rowNum) -> new RevisionLine(
                rs.getLong("id"), rs.getString("action"), rs.getString("field_name"),
                rs.getString("old_value"), rs.getString("new_value"), rs.getString("summary"),
                rs.getString("user_name"), rs.getObject("created_at", LocalDateTime.class),
                rs.getLong("total_count")), customerId, outletId, limit);
    }

    private static long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private static BigDecimal asDecimal(Object value) {
        if (value instanceof BigDecimal decimal) return decimal;
        return value instanceof Number number ? new BigDecimal(number.toString()) : BigDecimal.ZERO;
    }

    private static String orderBy(CustomerActivityQuestion.Metric metric) {
        return switch (metric) {
            case SPEND -> "sales_amount DESC, units DESC, order_count DESC, c.id ASC";
            case ORDERS -> "order_count DESC, sales_amount DESC, units DESC, c.id ASC";
            case UNITS -> "units DESC, sales_amount DESC, order_count DESC, c.id ASC";
        };
    }

    private record ScopeRow(long id, String name, String category) {}
    private record WindowedBuyer(ProductBuyer buyer, long totalCount) {}
    private record WindowedLine(PurchaseLine line, long totalCount) {}
    private record WindowedFiltered(FilteredCustomer customer, long totalCount) {}
}
