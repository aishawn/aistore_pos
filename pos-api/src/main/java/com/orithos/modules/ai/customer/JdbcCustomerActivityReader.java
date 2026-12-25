package com.orithos.modules.ai.customer;

import com.orithos.common.SqlLikeUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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
                WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND (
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
}
