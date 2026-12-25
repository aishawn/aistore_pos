package com.orithos.modules.ai.customer;

import com.orithos.common.SqlLikeUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Bound-parameter SQL for customer directory reads. No user text is concatenated
 * into SQL; optional fields, customer states and sorting only choose fixed SQL
 * fragments from enums.
 */
@Repository
public class JdbcCustomerDirectoryReader implements CustomerDirectoryReader {

    private static final String EMAIL_EXISTS =
            "(NULLIF(BTRIM(c.email), '') IS NOT NULL OR EXISTS (SELECT 1 FROM customer_email ce "
                    + "WHERE ce.customer_id = c.id AND ce.customer_deleted_at IS NULL "
                    + "AND NULLIF(BTRIM(ce.email), '') IS NOT NULL))";
    private static final String PHONE_EXISTS =
            "(NULLIF(BTRIM(c.phone), '') IS NOT NULL OR NULLIF(BTRIM(c.mobile), '') IS NOT NULL)";
    private static final String ADDRESS_EXISTS =
            "(COALESCE(NULLIF(BTRIM(bc.address_street1), ''), NULLIF(BTRIM(bc.address_street2), ''), "
                    + "NULLIF(BTRIM(bc.address_suburb), ''), NULLIF(BTRIM(bc.address_postcode), ''), "
                    + "NULLIF(BTRIM(bc.address_region), ''), NULLIF(BTRIM(bc.address_country), '')) IS NOT NULL "
                    + "OR COALESCE(NULLIF(BTRIM(dc.address_street1), ''), NULLIF(BTRIM(dc.address_street2), ''), "
                    + "NULLIF(BTRIM(dc.address_suburb), ''), NULLIF(BTRIM(dc.address_postcode), ''), "
                    + "NULLIF(BTRIM(dc.address_region), ''), NULLIF(BTRIM(dc.address_country), '')) IS NOT NULL)";
    private static final String FAX_EXISTS = "NULLIF(BTRIM(c.fax), '') IS NOT NULL";
    private static final String WEBSITE_EXISTS = "NULLIF(BTRIM(bc.website), '') IS NOT NULL";
    private static final String TWITTER_EXISTS = "NULLIF(BTRIM(bc.twitter), '') IS NOT NULL";
    private static final String FACEBOOK_EXISTS = "NULLIF(BTRIM(bc.facebook), '') IS NOT NULL";
    private static final String CONTACT_ANY_EXISTS = "(" + EMAIL_EXISTS + " OR " + PHONE_EXISTS + " OR "
            + ADDRESS_EXISTS + " OR " + FAX_EXISTS + " OR " + WEBSITE_EXISTS + " OR " + TWITTER_EXISTS
            + " OR " + FACEBOOK_EXISTS + ")";

    private static final String PROFILE_COLUMNS = """
            c.id, c.name, c.first_name, c.last_name, c.code, c.company, c.business_number,
            c.birthday, c.gender, c.email, c.phone, c.mobile, c.fax, c.allow_marketing_emails,
            c.invoice_message, c.comments, c.override_customer_group, c.loyalty_enabled, c.loyalty_rate,
            c.loyalty_points, c.disable_promotions, c.require_order_reference, c.account_limit, c.current_owing,
            c.created_at, c.updated_at,
            g.name AS customer_group_name, pl.name AS price_list_name,
            bc.website, bc.twitter, bc.facebook,
            bc.address_street1 AS billing_street1, bc.address_street2 AS billing_street2,
            bc.address_suburb AS billing_suburb, bc.address_postcode AS billing_postcode,
            bc.address_region AS billing_region, bc.address_country AS billing_country,
            dc.address_street1 AS delivery_street1, dc.address_street2 AS delivery_street2,
            dc.address_suburb AS delivery_suburb, dc.address_postcode AS delivery_postcode,
            dc.address_region AS delivery_region, dc.address_country AS delivery_country,
            (SELECT STRING_AGG(DISTINCT BTRIM(ce.email), '; ')
               FROM customer_email ce
              WHERE ce.customer_id = c.id AND ce.customer_deleted_at IS NULL
                AND NULLIF(BTRIM(ce.email), '') IS NOT NULL) AS secondary_emails,
            COALESCE(purchase.order_count, 0) AS order_count,
            COALESCE(purchase.total_spent, 0) AS total_spent,
            purchase.last_purchase_date,
            COUNT(*) OVER() AS total_count
            """;

    private static final String SEARCH_PREDICATE =
            "(c.name ILIKE ? ESCAPE '!' OR COALESCE(c.code, '') ILIKE ? ESCAPE '!' "
                    + "OR COALESCE(c.company, '') ILIKE ? ESCAPE '!' OR COALESCE(c.email, '') ILIKE ? ESCAPE '!' "
                    + "OR COALESCE(c.phone, '') ILIKE ? ESCAPE '!' OR COALESCE(c.mobile, '') ILIKE ? ESCAPE '!' "
                    + "OR EXISTS (SELECT 1 FROM customer_email ce WHERE ce.customer_id = c.id "
                    + "AND ce.customer_deleted_at IS NULL AND ce.email ILIKE ? ESCAPE '!'))";

    private final JdbcTemplate jdbc;

    public JdbcCustomerDirectoryReader(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public CustomerProfilePage findProfiles(CustomerDirectoryQuestion query, DateRange range, ZoneId zone,
                                            long vendorId, long outletId) {
        BaseQuery base = baseQuery(query, range, zone, vendorId, outletId);
        String sql = "SELECT " + PROFILE_COLUMNS + base.from() + base.where()
                + orderBy(query) + " LIMIT ?";
        List<Object> args = new ArrayList<>(base.args());
        args.add(query.limit());
        List<MappedCustomer> mapped = jdbc.query(sql,
                (rs, rowNum) -> new MappedCustomer(mapProfile(rs, rowNum), rs.getLong("total_count")),
                args.toArray());
        long total = mapped.isEmpty() ? 0L : mapped.getFirst().totalCount();
        return new CustomerProfilePage(mapped.stream().map(MappedCustomer::profile).toList(), total);
    }

    @Override
    public long countProfiles(CustomerDirectoryQuestion query, DateRange range, ZoneId zone,
                              long vendorId, long outletId) {
        BaseQuery base = baseQuery(query, range, zone, vendorId, outletId);
        Long count = jdbc.queryForObject("SELECT COUNT(*) " + base.from() + base.where(),
                Long.class, base.args().toArray());
        return count == null ? 0L : count;
    }

    @Override
    public SalesLinkage linkage(long vendorId, long outletId) {
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT COUNT(*) AS completed_sales,
                       COUNT(customer_id) AS linked_sales,
                       COUNT(DISTINCT customer_id) AS linked_customers
                FROM sale s
                WHERE s.outlet_id = ? AND s.status = 'COMPLETED'
                  AND EXISTS (SELECT 1 FROM outlet o WHERE o.id = s.outlet_id
                              AND o.vendor_id = ? AND o.deleted_at IS NULL)
                """, outletId, vendorId);
        return new SalesLinkage(asLong(row.get("completed_sales")),
                asLong(row.get("linked_sales")), asLong(row.get("linked_customers")));
    }

    private BaseQuery baseQuery(CustomerDirectoryQuestion query, DateRange range, ZoneId zone,
                                long vendorId, long outletId) {
        StringBuilder from = new StringBuilder();
        List<Object> args = new ArrayList<>();
        from.append("""
                FROM customer c
                JOIN outlet o ON o.id = c.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                LEFT JOIN customer_group g ON g.id = c.customer_group_id AND g.deleted_at IS NULL
                LEFT JOIN price_list pl ON pl.id = c.price_list_id
                LEFT JOIN contact bc ON bc.id = c.billing_contact_id
                LEFT JOIN contact dc ON dc.id = c.delivery_contact_id
                LEFT JOIN (
                    SELECT x.customer_id,
                           COUNT(*) FILTER (WHERE x.countable) AS order_count,
                           COALESCE(SUM(CASE WHEN x.countable THEN x.total_price ELSE 0 END), 0) AS total_spent,
                           MAX(CASE WHEN x.countable THEN x.purchase_date END) AS last_purchase_date
                    FROM (
                        SELECT s.customer_id, s.total_price,
                               (COALESCE(s.total_price, 0) >= 0 AND s.refund_reason IS NULL
                                  AND s.linked_sale_id IS NULL) AS countable,
                               COALESCE(s.business_date, CAST(s.local_sold_at AS date),
                                        CAST(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ? AS date)) AS purchase_date
                        FROM sale s
                        WHERE s.outlet_id = ? AND s.customer_id IS NOT NULL AND s.status = 'COMPLETED'
                    ) x
                """);
        args.add(vendorId);
        args.add(zone.getId());
        args.add(outletId);
        if (range != null) {
            from.append(" WHERE x.purchase_date BETWEEN CAST(? AS date) AND CAST(? AS date) ");
            args.add(range.from());
            args.add(range.to());
        }
        from.append(" GROUP BY x.customer_id ) purchase ON purchase.customer_id = c.id ");

        StringBuilder where = new StringBuilder(" WHERE c.deleted_at IS NULL AND c.outlet_id = ?");
        args.add(outletId);

        if (query.mode() == CustomerDirectoryQuestion.Mode.SPECIFIC && query.search() != null) {
            String pattern = "%" + SqlLikeUtils.escapeLike(query.search()) + "%";
            where.append(" AND ").append(SEARCH_PREDICATE);
            for (int i = 0; i < 7; i++) args.add(pattern);
        }
        if (query.mode() == CustomerDirectoryQuestion.Mode.TOP_BUYERS
                || query.mode() == CustomerDirectoryQuestion.Mode.RECENT_BUYERS) {
            where.append(" AND purchase.order_count > 0");
        }
        if (query.anyContactPresent()) where.append(" AND ").append(CONTACT_ANY_EXISTS);
        if (query.anyContactAbsent()) where.append(" AND NOT ").append(CONTACT_ANY_EXISTS);
        for (CustomerField field : query.presentFields()) {
            String expression = presenceExpression(field);
            if (expression != null) where.append(" AND ").append(expression);
        }
        for (CustomerField field : query.absentFields()) {
            String expression = presenceExpression(field);
            if (expression != null) where.append(" AND NOT ").append(expression);
        }
        return new BaseQuery(from.toString(), where.toString(), args);
    }

    private static String orderBy(CustomerDirectoryQuestion query) {
        return switch (query.mode()) {
            case TOP_BUYERS -> query.rankBySpend()
                    ? " ORDER BY purchase.total_spent DESC, purchase.order_count DESC, "
                    + "purchase.last_purchase_date DESC NULLS LAST, c.id ASC"
                    : " ORDER BY purchase.order_count DESC, purchase.total_spent DESC, "
                    + "purchase.last_purchase_date DESC NULLS LAST, c.id ASC";
            case RECENT_BUYERS -> " ORDER BY purchase.last_purchase_date DESC NULLS LAST, "
                    + "purchase.total_spent DESC, c.id ASC";
            case ALL, SPECIFIC -> " ORDER BY LOWER(c.name) NULLS LAST, c.id ASC";
        };
    }

    private static String presenceExpression(CustomerField field) {
        return switch (field) {
            case EMAIL -> EMAIL_EXISTS;
            case PHONE -> PHONE_EXISTS;
            case ADDRESS -> ADDRESS_EXISTS;
            case FAX -> FAX_EXISTS;
            case WEBSITE -> WEBSITE_EXISTS;
            case TWITTER -> TWITTER_EXISTS;
            case FACEBOOK -> FACEBOOK_EXISTS;
            default -> null;
        };
    }

    private CustomerProfile mapProfile(ResultSet rs, int rowNum) throws SQLException {
        Map<CustomerField, Object> values = new EnumMap<>(CustomerField.class);
        putText(values, CustomerField.NAME, rs.getString("name"));
        putText(values, CustomerField.FIRST_NAME, rs.getString("first_name"));
        putText(values, CustomerField.LAST_NAME, rs.getString("last_name"));
        putText(values, CustomerField.CODE, rs.getString("code"));
        putText(values, CustomerField.COMPANY, rs.getString("company"));
        putText(values, CustomerField.BUSINESS_NUMBER, rs.getString("business_number"));
        putText(values, CustomerField.GENDER, rs.getString("gender"));
        putText(values, CustomerField.CUSTOMER_GROUP, rs.getString("customer_group_name"));
        putText(values, CustomerField.PRICE_LIST, rs.getString("price_list_name"));
        putText(values, CustomerField.INVOICE_MESSAGE, rs.getString("invoice_message"));
        putText(values, CustomerField.COMMENTS, rs.getString("comments"));
        putText(values, CustomerField.WEBSITE, rs.getString("website"));
        putText(values, CustomerField.TWITTER, rs.getString("twitter"));
        putText(values, CustomerField.FACEBOOK, rs.getString("facebook"));

        LocalDate birthday = rs.getObject("birthday", LocalDate.class);
        if (birthday != null) values.put(CustomerField.BIRTHDAY, birthday);
        putBoolean(values, CustomerField.ALLOW_MARKETING_EMAILS, nullableBoolean(rs, "allow_marketing_emails"));
        putBoolean(values, CustomerField.LOYALTY_ENABLED, nullableBoolean(rs, "loyalty_enabled"));
        putBoolean(values, CustomerField.OVERRIDE_CUSTOMER_GROUP, nullableBoolean(rs, "override_customer_group"));
        putBoolean(values, CustomerField.DISABLE_PROMOTIONS, nullableBoolean(rs, "disable_promotions"));
        putBoolean(values, CustomerField.REQUIRE_ORDER_REFERENCE, nullableBoolean(rs, "require_order_reference"));
        putDecimal(values, CustomerField.LOYALTY_RATE, rs.getBigDecimal("loyalty_rate"));
        putDecimal(values, CustomerField.LOYALTY_POINTS, rs.getBigDecimal("loyalty_points"));
        putDecimal(values, CustomerField.ACCOUNT_LIMIT, rs.getBigDecimal("account_limit"));
        putDecimal(values, CustomerField.CURRENT_OWING, rs.getBigDecimal("current_owing"));
        putDecimal(values, CustomerField.TOTAL_SPENT, rs.getBigDecimal("total_spent"));
        values.put(CustomerField.ORDER_COUNT, rs.getLong("order_count"));

        Timestamp createdAt = rs.getTimestamp("created_at");
        if (createdAt != null) values.put(CustomerField.CREATED_AT, createdAt.toLocalDateTime());
        Timestamp updatedAt = rs.getTimestamp("updated_at");
        if (updatedAt != null) values.put(CustomerField.UPDATED_AT, updatedAt.toLocalDateTime());
        LocalDate lastPurchase = rs.getObject("last_purchase_date", LocalDate.class);
        if (lastPurchase != null) values.put(CustomerField.LAST_PURCHASE, lastPurchase);

        Map<String, String> emails = new LinkedHashMap<>();
        addEmail(emails, rs.getString("email"));
        String secondary = rs.getString("secondary_emails");
        if (secondary != null && !secondary.isBlank()) {
            for (String address : secondary.split(";")) addEmail(emails, address);
        }
        if (!emails.isEmpty()) values.put(CustomerField.EMAIL, List.copyOf(emails.values()));

        List<String> phones = new ArrayList<>();
        addPhone(phones, rs.getString("mobile"));
        addPhone(phones, rs.getString("phone"));
        if (!phones.isEmpty()) values.put(CustomerField.PHONE, List.copyOf(phones));
        putText(values, CustomerField.FAX, rs.getString("fax"));

        Address billing = new Address(
                trim(rs.getString("billing_street1")), trim(rs.getString("billing_street2")),
                trim(rs.getString("billing_suburb")), trim(rs.getString("billing_postcode")),
                trim(rs.getString("billing_region")), trim(rs.getString("billing_country")));
        Address delivery = new Address(
                trim(rs.getString("delivery_street1")), trim(rs.getString("delivery_street2")),
                trim(rs.getString("delivery_suburb")), trim(rs.getString("delivery_postcode")),
                trim(rs.getString("delivery_region")), trim(rs.getString("delivery_country")));
        Addresses addresses = new Addresses(billing, delivery);
        if (!addresses.blank()) values.put(CustomerField.ADDRESS, addresses);

        return new CustomerProfile(rs.getLong("id"), rs.getString("name"), Map.copyOf(values));
    }

    private static void putText(Map<CustomerField, Object> values, CustomerField field, String value) {
        if (value != null && !value.isBlank()) values.put(field, value.trim());
    }

    private static void putBoolean(Map<CustomerField, Object> values, CustomerField field, Boolean value) {
        if (value != null) values.put(field, value);
    }

    private static void putDecimal(Map<CustomerField, Object> values, CustomerField field, BigDecimal value) {
        if (value != null) values.put(field, value);
    }

    private static void addEmail(Map<String, String> emails, String value) {
        if (value == null || value.isBlank()) return;
        String cleaned = value.trim();
        emails.putIfAbsent(cleaned.toLowerCase(Locale.ROOT), cleaned);
    }

    private static void addPhone(List<String> phones, String value) {
        if (value == null || value.isBlank()) return;
        String cleaned = value.trim();
        if (!phones.contains(cleaned)) phones.add(cleaned);
    }

    private static Boolean nullableBoolean(ResultSet rs, String column) throws SQLException {
        Object value = rs.getObject(column);
        if (value == null) return null;
        if (value instanceof Boolean bool) return bool;
        if (value instanceof Number number) return number.intValue() != 0;
        return Boolean.parseBoolean(value.toString());
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    private static long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private record BaseQuery(String from, String where, List<Object> args) {}
    private record MappedCustomer(CustomerProfile profile, long totalCount) {}
}
