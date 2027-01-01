package com.orithos.modules.report;

import com.orithos.common.AustraliaTime;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.config.CompanySettingsKeys;
import com.orithos.modules.config.CompanySettingsService;
import com.orithos.security.CurrentUser;
import com.orithos.modules.ai.report.CategoryLexicon;
import com.orithos.modules.ai.report.TenantContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Collections;
import java.util.UUID;

/**
 * Shared aggregates for POST /api/reports and AI template SQL (same views /口径).
 */
@Service
public class ReportQueryService {

    private static final Duration NATIVE_OVERVIEW_TTL = Duration.ofSeconds(10);
    private static final int MAX_NATIVE_OVERVIEW_CACHE_ENTRIES = 512;

    public enum Grain { DAY, WEEK, MONTH }

    public record Period(LocalDateTime from, LocalDateTime toExclusive) {}

    /**
     * Rows that belong in the signed net-sales ledger: COMPLETED, INCOMPLETE
     * and fully refunded originals.
     *
     * <p>A full refund keeps the original sale and inserts a separate negative
     * refund sale linked through {@code linked_sale_id}. Excluding the original
     * as soon as its status became REFUNDED left only the negative row in
     * reports. Including both makes the signed pair net to zero; PARKED/VOIDED
     * carts stay excluded.</p>
     */
    public static final String REPORTABLE_SALE_STATUS_SQL =
            "(s.status = 'COMPLETED' OR s.status = 'INCOMPLETE' OR s.status = 'REFUNDED')";

    /**
     * Shared row scope for product profit and its line-level data-quality
     * audit. Bind timezone first, then outlet; callers bind the civil date
     * bounds after this CTE. Keeping the joins and status predicates here
     * stops the workbench from reporting a different candidate set.
     */
    private static final String PRODUCT_SALES_AUDIT_CTE = """
            WITH scoped AS (
                SELECT s.id AS sale_id, si.id AS sale_item_id,
                       p.id AS product_id, p.name AS product_name,
                       s.status AS sale_status, s.source_system, s.invoice_id, s.external_id,
                       s.updated_at,
                       COALESCE(s.business_date, DATE(s.local_sold_at),
                                DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) AS business_date,
                       si.quantity, si.total_price, si.tax, si.cost
                FROM sale s
                JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                JOIN product p ON p.id = si.product_id AND p.outlet_id = si.outlet_id
                WHERE s.outlet_id = ?
                  AND """ + REPORTABLE_SALE_STATUS_SQL + """
                  AND COALESCE(p.track_inventory, 0) = 1
            )
            """;

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Duration nativeOverviewTtl;
    private final BusinessTimezoneService businessTimezone;
    private final CompanySettingsService companySettings;
    private final ConcurrentHashMap<OverviewCacheKey, CachedOverview> nativeOverviewCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<OverviewCacheKey, CachedOverview> nativeSalesOverviewCache = new ConcurrentHashMap<>();

    @Autowired
    public ReportQueryService(JdbcTemplate jdbc, BusinessTimezoneService businessTimezone,
                              CompanySettingsService companySettings) {
        this(jdbc, Clock.systemUTC(), NATIVE_OVERVIEW_TTL, businessTimezone, companySettings);
    }

    public ReportQueryService(JdbcTemplate jdbc) {
        this(jdbc, Clock.systemUTC(), NATIVE_OVERVIEW_TTL, null, null);
    }

    ReportQueryService(JdbcTemplate jdbc, Clock clock) {
        this(jdbc, clock, NATIVE_OVERVIEW_TTL, null, null);
    }

    ReportQueryService(JdbcTemplate jdbc, Clock clock, Duration nativeOverviewTtl) {
        this(jdbc, clock, nativeOverviewTtl, null, null);
    }

    ReportQueryService(JdbcTemplate jdbc, Clock clock, Duration nativeOverviewTtl,
                       BusinessTimezoneService businessTimezone) {
        this(jdbc, clock, nativeOverviewTtl, businessTimezone, null);
    }

    ReportQueryService(JdbcTemplate jdbc, Clock clock, Duration nativeOverviewTtl,
                       BusinessTimezoneService businessTimezone, CompanySettingsService companySettings) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.nativeOverviewTtl = nativeOverviewTtl;
        this.businessTimezone = businessTimezone;
        this.companySettings = companySettings;
    }

    private record OverviewCacheKey(long vendorId, long outletId, LocalDate from, LocalDate to) {}
    private record CachedOverview(Instant expiresAt, Map<String, Object> payload) {}

    /** Same rule as {@link #REPORTABLE_SALE_STATUS_SQL} for unit tests. */
    static boolean isReportableSale(String status, String sourceSystem) {
        if (status == null || status.isBlank()) {
            return false;
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        return "COMPLETED".equals(normalized)
                || "INCOMPLETE".equals(normalized)
                || "REFUNDED".equals(normalized);
    }

    public Period defaultPeriod(Grain grain) {
        LocalDate today = today(CurrentUser.vendorId());
        return switch (grain) {
            case DAY -> new Period(today.minusDays(13).atStartOfDay(), today.plusDays(1).atStartOfDay());
            case WEEK -> new Period(weekStart(today, CurrentUser.vendorId()).minusWeeks(5).atStartOfDay(),
                    today.plusDays(1).atStartOfDay());
            case MONTH -> new Period(today.minusMonths(5).withDayOfMonth(1).atStartOfDay(),
                    today.plusDays(1).atStartOfDay());
        };
    }

    public DailySalesReport dailySales(long outletId, LocalDate date) {
        Long vendorId = CurrentUser.vendorId();
        LocalDate day = date == null ? today(vendorId) : date;
        String timezone = vendorId == null ? AustraliaTime.ZONE.getId() : timezoneFor(vendorId);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT COALESCE(SUM(s.total_price), 0) AS total_sales,
                       COUNT(s.id) AS transaction_count,
                       COALESCE(SUM(CASE WHEN s.source_system = 'shopfront' THEN
                           COALESCE(CASE WHEN line.line_count > 0 AND line.missing_shopfront_cost_count = 0
                                         THEN line.shopfront_cost END, s.total_cost, 0)
                           ELSE COALESCE(s.total_cost, line.cost, 0) END), 0) AS cost
                FROM sale s
                LEFT JOIN (
                  SELECT si.sale_id,
                         SUM(si.cost * COALESCE(si.quantity, 0)) AS shopfront_cost,
                         COUNT(*) AS line_count,
                         COUNT(*) FILTER (WHERE si.cost IS NULL) AS missing_shopfront_cost_count,
                         SUM(COALESCE(si.cost, pc.landed_cost, pc.average_cost, pc.cost,
                             CASE WHEN COALESCE(p.cost_percentage, 0) = 0
                                       AND (p.shopfront_source_updated_at IS NULL OR p.case_cost IS NOT NULL)
                                  THEN p.cost END, 0) * COALESCE(si.quantity, 0)) AS cost
                  FROM sale_item si
                  LEFT JOIN product p ON p.id = si.product_id
                  LEFT JOIN product_cost pc ON pc.product_id = si.product_id AND pc.outlet_id = si.outlet_id
                  GROUP BY si.sale_id
                ) line ON line.sale_id = s.id
                WHERE """ + REPORTABLE_SALE_STATUS_SQL + """
                  AND s.outlet_id = ?
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) = CAST(? AS DATE)
                """, outletId, timezone, sqlDate(day));
        Map<String, Object> row = rows.isEmpty() ? Map.of() : rows.get(0);
        return DailySalesReport.of(
                day,
                toDecimal(row.get("total_sales")),
                toDecimal(row.get("cost")),
                toDecimal(row.get("transaction_count")).longValue());
    }

    /**
     * Daily Sales History groups from the native ledger only. Refund sales
     * (negative totals / linked refunds) are counted separately when present.
     */
    public Map<String, Object> nativeSalesHistory(long vendorId, long outletId, LocalDate from, LocalDate to) {
        requireReportOutlet(vendorId, outletId);
        String timezone = timezoneFor(vendorId);
        // Keep the configured business-day expression aligned with nativeOverview so
        // Shopfront imports and register sales land on the same civil day.
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT COALESCE(s.business_date, DATE(s.local_sold_at),
                                DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) AS date,
                       COUNT(*) FILTER (WHERE COALESCE(s.total_price, 0) >= 0 AND s.refund_reason IS NULL AND s.linked_sale_id IS NULL) AS sales_transactions,
                       COUNT(*) FILTER (WHERE COALESCE(s.total_price, 0) < 0 OR s.refund_reason IS NOT NULL OR s.linked_sale_id IS NOT NULL) AS refund_transactions,
                       COALESCE(SUM(CASE WHEN COALESCE(s.total_price, 0) >= 0 AND s.refund_reason IS NULL AND s.linked_sale_id IS NULL THEN s.total_price ELSE 0 END), 0) AS sales_amount,
                       COALESCE(SUM(CASE WHEN COALESCE(s.total_price, 0) < 0 OR s.refund_reason IS NOT NULL OR s.linked_sale_id IS NOT NULL THEN ABS(s.total_price) ELSE 0 END), 0) AS refund_amount,
                       COALESCE(SUM(s.total_price), 0) AS net_sales,
                       COALESCE(SUM(COALESCE(CASE WHEN s.source_system = 'shopfront'
                                                       AND line.item_count > 0 AND line.tax_missing_count = 0
                                                  THEN line.tax END, s.total_tax)), 0) AS tax,
                       COUNT(*) FILTER (WHERE s.total_tax IS NULL
                         AND (COALESCE(line.item_count, 0) = 0
                           OR COALESCE(line.tax_missing_count, 1) > 0)) AS tax_missing_count
                FROM sale s
                LEFT JOIN LATERAL (
                  SELECT SUM(si.tax) AS tax,
                         COUNT(*) AS item_count,
                         COUNT(*) FILTER (WHERE si.tax IS NULL) AS tax_missing_count
                  FROM sale_item si
                  WHERE si.sale_id = s.id
                ) line ON TRUE
                WHERE s.outlet_id = ?
                  AND """ + REPORTABLE_SALE_STATUS_SQL + """
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) >= CAST(? AS DATE)
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) <= CAST(? AS DATE)
                GROUP BY 1
                ORDER BY date DESC
                """, timezone, outletId, timezone, sqlDate(from), timezone, sqlDate(to));
        List<Map<String, Object>> days = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            LocalDate dayDate = toLocalDate(row.get("date"));
            if (dayDate == null) {
                continue;
            }
            Map<String, Object> day = new LinkedHashMap<>();
            day.put("date", dayDate.toString());
            day.put("salesTransactions", toDecimal(row.get("sales_transactions")).longValue());
            day.put("refundTransactions", toDecimal(row.get("refund_transactions")).longValue());
            day.put("salesAmount", toDecimal(row.get("sales_amount")).setScale(2, RoundingMode.HALF_UP));
            day.put("refundAmount", toDecimal(row.get("refund_amount")).setScale(2, RoundingMode.HALF_UP));
            day.put("netSales", toDecimal(row.get("net_sales")).setScale(2, RoundingMode.HALF_UP));
            boolean taxAvailable = toDecimal(row.get("tax_missing_count")).signum() == 0;
            day.put("taxAvailable", taxAvailable);
            day.put("tax", taxAvailable
                    ? toDecimal(row.get("tax")).setScale(2, RoundingMode.HALF_UP)
                    : null);
            days.add(day);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("source", "orithos_ledger");
        result.put("from", from.toString());
        result.put("to", to.toString());
        result.put("timezone", timezone);
        result.put("days", days);
        return result;
    }

    /**
     * Purchase spend from the native purchase_order ledger (received / partially received
     * ORDER rows by order_date). Fees/freight/tax stay unavailable until imported reliably —
     * never invent Shopfront report columns.
     */
    public Map<String, Object> nativePurchaseReport(long vendorId, long outletId, LocalDate from, LocalDate to,
                                                    String groupBy) {
        requireReportOutlet(vendorId, outletId);
        String normalizedGroup = normalizePurchaseGroupBy(groupBy);
        String selectGroup;
        String groupClause;
        if ("supplier".equals(normalizedGroup)) {
            selectGroup = """
                    po.from_id AS group_id,
                    COALESCE(sup.name, 'Unknown supplier') AS name,
                    """;
            groupClause = "GROUP BY po.from_id, COALESCE(sup.name, 'Unknown supplier')";
        } else if ("none".equals(normalizedGroup)) {
            selectGroup = """
                    CAST(NULL AS BIGINT) AS group_id,
                    'All received purchase orders' AS name,
                    """;
            groupClause = "";
        } else {
            selectGroup = """
                    po.outlet_id AS group_id,
                    COALESCE(o.name, CONCAT('Outlet ', po.outlet_id)) AS name,
                    """;
            groupClause = "GROUP BY po.outlet_id, o.name";
        }
        String sql = """
                SELECT %s
                       COUNT(*) AS order_count,
                       COALESCE(SUM(po.total_cost), 0) AS total_cost,
                       COALESCE(SUM(line.fees_sum), 0) AS fees_sum,
                       COALESCE(SUM(line.fees_present), 0) AS fees_present,
                       COALESCE(SUM(line.freight_sum), 0) AS freight_sum,
                       COALESCE(SUM(line.freight_present), 0) AS freight_present
                FROM purchase_order po
                LEFT JOIN supplier sup ON sup.id = po.from_id
                LEFT JOIN outlet o ON o.id = po.outlet_id
                LEFT JOIN LATERAL (
                  SELECT COALESCE(SUM(op.fees), 0) AS fees_sum,
                         COUNT(op.fees) AS fees_present,
                         COALESCE(SUM(op.freight), 0) AS freight_sum,
                         COUNT(op.freight) AS freight_present
                  FROM order_product op
                  WHERE op.order_id = po.id
                ) line ON TRUE
                WHERE po.outlet_id = ?
                  AND po.type = 'ORDER'
                  AND po.status IN ('RECEIVED', 'PARTIALLY_RECEIVED')
                  AND po.order_date IS NOT NULL
                  AND po.order_date >= CAST(? AS DATE)
                  AND po.order_date <= CAST(? AS DATE)
                %s
                ORDER BY total_cost DESC NULLS LAST, name ASC
                """.formatted(selectGroup, groupClause);
        List<Map<String, Object>> rawRows = jdbc.queryForList(sql, outletId, sqlDate(from), sqlDate(to));
        boolean feesAvailable = false;
        boolean freightAvailable = false;
        BigDecimal totalCost = BigDecimal.ZERO;
        long orderCount = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> raw : rawRows) {
            boolean rowFees = toDecimal(raw.get("fees_present")).signum() > 0;
            boolean rowFreight = toDecimal(raw.get("freight_present")).signum() > 0;
            feesAvailable = feesAvailable || rowFees;
            freightAvailable = freightAvailable || rowFreight;
            BigDecimal rowCost = toDecimal(raw.get("total_cost")).setScale(2, RoundingMode.HALF_UP);
            long rowOrders = toDecimal(raw.get("order_count")).longValue();
            totalCost = totalCost.add(rowCost);
            orderCount += rowOrders;
            Map<String, Object> row = new LinkedHashMap<>();
            Object groupId = raw.get("group_id");
            row.put("id", groupId == null ? null : toDecimal(groupId).longValue());
            row.put("name", raw.get("name") == null ? "—" : String.valueOf(raw.get("name")));
            row.put("orderCount", rowOrders);
            row.put("totalCost", rowCost);
            row.put("fees", rowFees ? toDecimal(raw.get("fees_sum")).setScale(2, RoundingMode.HALF_UP) : null);
            row.put("freight", rowFreight ? toDecimal(raw.get("freight_sum")).setScale(2, RoundingMode.HALF_UP) : null);
            row.put("paymentFees", null);
            row.put("taxAmount", null);
            row.put("feesAvailable", rowFees);
            row.put("freightAvailable", rowFreight);
            row.put("paymentFeesAvailable", false);
            row.put("taxAvailable", false);
            rows.add(row);
        }
        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("orderCount", orderCount);
        totals.put("totalCost", totalCost.setScale(2, RoundingMode.HALF_UP));
        totals.put("fees", feesAvailable
                ? rows.stream()
                    .map(r -> toDecimal(r.get("fees")))
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(2, RoundingMode.HALF_UP)
                : null);
        totals.put("freight", freightAvailable
                ? rows.stream()
                    .map(r -> toDecimal(r.get("freight")))
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(2, RoundingMode.HALF_UP)
                : null);
        totals.put("paymentFees", null);
        totals.put("taxAmount", null);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("source", "orithos_ledger");
        result.put("from", from.toString());
        result.put("to", to.toString());
        result.put("groupBy", normalizedGroup);
        result.put("timezone", timezoneFor(vendorId));
        result.put("inclusion", "ORDER status RECEIVED or PARTIALLY_RECEIVED by order_date");
        result.put("rows", rows);
        result.put("totals", totals);
        result.put("feesAvailable", feesAvailable);
        result.put("freightAvailable", freightAvailable);
        result.put("paymentFeesAvailable", false);
        result.put("taxAvailable", false);
        result.put("diagnostics", purchaseSyncDiagnostics(outletId, from, to));
        result.put("parityNotes", List.of(
                "Native ledger only — does not proxy Shopfront /reports/purchase.",
                "Includes received and partially received purchase orders (type ORDER) by order date.",
                "Fees, freight, payment fees, and tax stay unavailable unless line fees/freight were stored.",
                "Mirror purchase orders that are not promoted (mapping gaps) are excluded from totals."
        ));
        return result;
    }

    static String normalizePurchaseGroupBy(String groupBy) {
        if (groupBy == null || groupBy.isBlank()) {
            return "outlet";
        }
        String normalized = groupBy.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "supplier", "none", "outlet" -> normalized;
            default -> "outlet";
        };
    }

    public record PurchaseOrderCounts(long total, long outstanding) {}

    /**
     * Counts native purchase orders (type ORDER) using the same visibility rules as the
     * Orders page list ({@code OrderMapper.xml} {@code filters}): only rows visible on the
     * page are counted. {@code total} matches the page default list total; {@code outstanding}
     * matches the page {@code status=OUTSTANDING} filter (OPEN, SENT, PARTIALLY_RECEIVED).
     */
    public PurchaseOrderCounts purchaseOrderCounts(long vendorId, long outletId) {
        requireReportOutlet(vendorId, outletId);
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT COUNT(*) AS total,
                       COUNT(*) FILTER (
                           WHERE po.status IN ('OPEN', 'SENT', 'PARTIALLY_RECEIVED')
                       ) AS outstanding
                FROM purchase_order po
                WHERE po.outlet_id = ? AND po.type = 'ORDER'
                  AND EXISTS (
                      SELECT 1 FROM outlet tenant_outlet
                      WHERE tenant_outlet.id = po.outlet_id
                        AND tenant_outlet.vendor_id = ?
                        AND tenant_outlet.deleted_at IS NULL
                  )
                  AND NOT EXISTS (
                      SELECT 1
                      FROM shopfront_purchase_order_business_mapping mapped
                      JOIN purchase_order canonical ON canonical.id = mapped.purchase_order_id
                          AND canonical.outlet_id = mapped.outlet_id
                          AND canonical.type = 'ORDER' AND canonical.entered_as = 'SHOPFRONT'
                      WHERE po.type = 'ORDER' AND po.entered_as = 'SHOPFRONT' AND po.status = 'RECEIVED'
                        AND mapped.outlet_id = po.outlet_id AND mapped.source_id = po.reference
                        AND canonical.id <> po.id
                        AND NOT EXISTS (
                            SELECT 1 FROM shopfront_purchase_order_business_mapping own
                            WHERE own.outlet_id = po.outlet_id AND own.purchase_order_id = po.id
                        )
                        AND NOT EXISTS (
                            SELECT 1 FROM purchase_receipt receipt
                            WHERE receipt.vendor_id = ? AND receipt.outlet_id = po.outlet_id
                              AND receipt.order_id = po.id
                        )
                        AND NOT EXISTS (
                            SELECT 1 FROM purchase_order merged
                            WHERE merged.outlet_id = po.outlet_id AND merged.merged_into_id = po.id
                        )
                  )
                """, outletId, vendorId, vendorId);
        long total = row.get("total") instanceof Number n ? n.longValue() : 0L;
        long outstanding = row.get("outstanding") instanceof Number n ? n.longValue() : 0L;
        return new PurchaseOrderCounts(total, outstanding);
    }

    private Map<String, Object> purchaseSyncDiagnostics(long outletId, LocalDate from, LocalDate to) {
        Map<String, Object> diagnostics = new LinkedHashMap<>();
        Long nativeAll = jdbc.queryForObject("""
                SELECT COUNT(*) FROM purchase_order
                WHERE outlet_id = ? AND type = 'ORDER'
                """, Long.class, outletId);
        Long nativeInRange = jdbc.queryForObject("""
                SELECT COUNT(*) FROM purchase_order
                WHERE outlet_id = ?
                  AND type = 'ORDER'
                  AND status IN ('RECEIVED', 'PARTIALLY_RECEIVED')
                  AND order_date IS NOT NULL
                  AND order_date >= CAST(? AS DATE)
                  AND order_date <= CAST(? AS DATE)
                """, Long.class, outletId, sqlDate(from), sqlDate(to));
        diagnostics.put("available", true);
        diagnostics.put("source", "orithos_native_ledger");
        diagnostics.put("nativePurchaseOrders", nativeAll == null ? 0 : nativeAll);
        diagnostics.put("nativeReportOrders", nativeInRange == null ? 0 : nativeInRange);
        return diagnostics;
    }

    /** Native ledger only, including source sales imported into that ledger. No external fallback. */
    public Map<String, Object> nativeOverview(long vendorId, long outletId, LocalDate from, LocalDate to) {
        requireReportOutlet(vendorId, outletId);
        String timezone = timezoneFor(vendorId);
        OverviewCacheKey cacheKey = new OverviewCacheKey(vendorId, outletId, from, to);
        Instant now = clock.instant();
        CachedOverview cached = nativeOverviewCache.get(cacheKey);
        if (cached != null && now.isBefore(cached.expiresAt())) return copyOverviewPayload(cached.payload());
        if (cached != null) nativeOverviewCache.remove(cacheKey, cached);
        List<Map<String, Object>> daily = nativeSalesByDay(vendorId, outletId, from, to);
        List<Map<String, Object>> products = jdbc.queryForList("""
                SELECT COALESCE(p.id, 0) AS id,
                       COALESCE(p.name, si.note, 'Unknown product') AS name,
                       COALESCE(SUM(si.total_price), 0) AS revenue,
                       COALESCE(SUM(si.quantity), 0) AS quantity
                FROM sale s JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                LEFT JOIN product p ON p.id = si.product_id AND p.outlet_id = s.outlet_id
                WHERE s.outlet_id = ? AND """ + REPORTABLE_SALE_STATUS_SQL + """
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) >= CAST(? AS DATE)
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) <= CAST(? AS DATE)
                GROUP BY COALESCE(p.id, 0), COALESCE(p.name, si.note, 'Unknown product')
                ORDER BY revenue DESC LIMIT 10
                """, outletId, timezone, sqlDate(from), timezone, sqlDate(to));
        // Same ACTIVE / qty>0 / case·item split as Inventory On Hand (/api/products/on-hand-summary).
        Map<String, Object> inventory = jdbc.queryForMap("""
                SELECT COUNT(*) AS sku_count,
                       COUNT(*) FILTER (WHERE COALESCE(inv.total_qty, 0) > 0) AS positive_skus,
                       COUNT(*) FILTER (WHERE COALESCE(inv.total_qty, 0) < 0) AS negative_skus,
                       COALESCE(SUM(CASE WHEN COALESCE(inv.total_qty, 0) > 0 THEN inv.total_qty ELSE 0 END), 0) AS positive_units,
                       COALESCE(SUM(
                           CASE
                               WHEN COALESCE(inv.total_qty, 0) > 0
                                    AND p.case_quantity IS NOT NULL AND p.case_quantity > 0
                                   THEN TRUNC(inv.total_qty / p.case_quantity)
                               ELSE 0
                           END
                       ), 0) AS case_level_total,
                       COALESCE(SUM(
                           CASE
                               WHEN COALESCE(inv.total_qty, 0) > 0
                                    AND p.case_quantity IS NOT NULL AND p.case_quantity > 0
                                   THEN inv.total_qty
                                        - TRUNC(inv.total_qty / p.case_quantity) * p.case_quantity
                               WHEN COALESCE(inv.total_qty, 0) > 0
                                   THEN inv.total_qty
                               ELSE 0
                           END
                       ), 0) AS item_level_total
                FROM product p
                LEFT JOIN (
                    SELECT product_id, SUM(quantity) AS total_qty
                    FROM product_inventory
                    WHERE outlet_id = ?
                    GROUP BY product_id
                ) inv ON inv.product_id = p.id
                WHERE p.outlet_id = ?
                  AND p.deleted_at IS NULL
                  AND p.status = 'ACTIVE'
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                """, outletId, outletId);
        Map<String, Object> payload = nativeOverviewPayload(from, to, daily, products, inventory);
        payload.put("timezone", timezone);
        payload.put("dataAsOf", nativeOverviewDataAsOf(daily));
        cache(nativeOverviewCache, cacheKey, now, payload);
        return copyOverviewPayload(payload);
    }

    /** Sales-only projection of the native overview, without product-ranking or inventory scans. */
    public Map<String, Object> nativeSalesOverview(long vendorId, long outletId, LocalDate from, LocalDate to) {
        requireReportOutlet(vendorId, outletId);
        String timezone = timezoneFor(vendorId);
        OverviewCacheKey cacheKey = new OverviewCacheKey(vendorId, outletId, from, to);
        Instant now = clock.instant();
        CachedOverview overview = nativeOverviewCache.get(cacheKey);
        if (overview != null && now.isBefore(overview.expiresAt())) return copyOverviewPayload(overview.payload());
        CachedOverview cached = nativeSalesOverviewCache.get(cacheKey);
        if (cached != null && now.isBefore(cached.expiresAt())) return copyOverviewPayload(cached.payload());
        if (cached != null) nativeSalesOverviewCache.remove(cacheKey, cached);

        List<Map<String, Object>> daily = nativeSalesByDay(vendorId, outletId, from, to);
        Map<String, Object> payload = nativeOverviewPayload(from, to, daily, List.of());
        payload.put("timezone", timezone);
        payload.put("dataAsOf", nativeOverviewDataAsOf(daily));
        cache(nativeSalesOverviewCache, cacheKey, now, payload);
        return copyOverviewPayload(payload);
    }

    /** Result of the bounded, cost-permissioned product gross-profit query. */
    public record ProductProfitResult(
            List<Map<String, Object>> rows,
            String dataAsOf,
            boolean complete,
            long missingCostLines,
            long missingTaxLines,
            long totalLines) {
    }

    /**
     * Product gross-profit report over signed, reportable sale lines.
     *
     * <p>This is the one read implementation for both the amount and margin
     * rankings. Net revenue is line total after discounts excluding line GST;
     * cost is the recorded unit cost snapshot multiplied by the signed
     * quantity. Refunds are already negative rows; a fully refunded original
     * stays reportable so its linked negative refund row nets it to zero.
     * Nothing is inferred when a line lacks a positive cost or a tax amount.
     * In that case the caller gets a single summary row marked incomplete and
     * must not announce a top product.</p>
     *
     * <p>This is merchandise gross profit, not net profit: rent, wages,
     * payment fees, shrinkage and other operating costs are not included.</p>
     */
    public ProductProfitResult productGrossProfit(long vendorId, long outletId, LocalDate from, LocalDate to,
                                                   String category, int requestedLimit, boolean byMargin) {
        requireReportOutlet(vendorId, outletId);
        int limit = Math.max(1, Math.min(requestedLimit, 20));
        String timezone = timezoneFor(vendorId);
        List<Object> params = new ArrayList<>();
        List<String> categoryPredicate = new ArrayList<>();
        StringBuilder categorySql = new StringBuilder();
        List<String> terms = CategoryLexicon.searchTerms(category);
        if (!terms.isEmpty()) {
            categorySql.append(" AND (");
            for (int i = 0; i < terms.size(); i++) {
                if (i > 0) categorySql.append(" OR ");
                categorySql.append("COALESCE(c.name, '') ILIKE ? OR p.name ILIKE ?");
                String like = "%" + terms.get(i) + "%";
                categoryPredicate.add(like);
                categoryPredicate.add(like);
            }
            categorySql.append(") ");
        }
        params.add(outletId);
        params.add(timezone);
        params.add(sqlDate(from));
        params.add(timezone);
        params.add(sqlDate(to));
        params.addAll(categoryPredicate);
        List<Map<String, Object>> raw = jdbc.queryForList("""
                SELECT p.id AS product_id, p.name,
                       COALESCE(SUM(si.quantity), 0) AS units_sold,
                       COALESCE(SUM(CASE WHEN si.tax IS NOT NULL THEN si.total_price - si.tax ELSE 0 END), 0) AS net_revenue_ex_gst,
                       COALESCE(SUM(CASE WHEN si.cost IS NOT NULL AND si.cost > 0 THEN si.cost * si.quantity ELSE 0 END), 0) AS recorded_cogs,
                       COUNT(*) AS total_lines,
                       COUNT(*) FILTER (WHERE si.cost IS NULL OR si.cost <= 0) AS missing_cost_lines,
                       COUNT(*) FILTER (WHERE si.tax IS NULL) AS missing_tax_lines,
                       MAX(s.updated_at) AS data_as_of
                FROM sale s
                JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                JOIN product p ON p.id = si.product_id AND p.outlet_id = si.outlet_id
                LEFT JOIN category c ON c.id = p.category_id AND c.outlet_id = p.outlet_id
                WHERE s.outlet_id = ?
                  AND """ + REPORTABLE_SALE_STATUS_SQL + """
                  AND COALESCE(p.track_inventory, 0) = 1
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) >= CAST(? AS DATE)
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) <= CAST(? AS DATE)
                """ + categorySql + """
                GROUP BY p.id, p.name
                ORDER BY p.name, p.id
                """, params.toArray());

        long totalLines = 0;
        long missingCost = 0;
        long missingTax = 0;
        BigDecimal knownNetRevenue = BigDecimal.ZERO;
        Instant latest = null;
        List<Map<String, Object>> computed = new ArrayList<>();
        for (Map<String, Object> row : raw) {
            long rowLines = toDecimal(row.get("total_lines")).longValue();
            long rowMissingCost = toDecimal(row.get("missing_cost_lines")).longValue();
            long rowMissingTax = toDecimal(row.get("missing_tax_lines")).longValue();
            totalLines += rowLines;
            missingCost += rowMissingCost;
            missingTax += rowMissingTax;
            BigDecimal net = toDecimal(row.get("net_revenue_ex_gst"));
            BigDecimal cogs = toDecimal(row.get("recorded_cogs"));
            BigDecimal units = toDecimal(row.get("units_sold"));
            knownNetRevenue = knownNetRevenue.add(net);
            Instant rowAsOf = instantValue(row.get("data_as_of"));
            if (rowAsOf != null && (latest == null || rowAsOf.isAfter(latest))) latest = rowAsOf;
            BigDecimal profit = net.subtract(cogs);
            BigDecimal margin = net.signum() > 0
                    ? profit.multiply(new BigDecimal("100")).divide(net, 2, RoundingMode.HALF_UP)
                    : null;
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", row.get("product_id"));
            out.put("name", row.get("name"));
            out.put("units_sold", units);
            out.put("net_revenue_ex_gst", net.setScale(2, RoundingMode.HALF_UP));
            out.put("recorded_cogs", cogs.setScale(2, RoundingMode.HALF_UP));
            out.put("gross_profit", profit.setScale(2, RoundingMode.HALF_UP));
            out.put("gross_margin_pct", margin);
            out.put("_rowIncomplete", rowMissingCost > 0 || rowMissingTax > 0);
            computed.add(out);
        }
        String dataAsOf = latest == null ? null : latest.toString();
        boolean incomplete = totalLines > 0 && (missingCost > 0 || missingTax > 0);
        if (incomplete) {
            // Do not let a product with an unknown-cost or unknown-tax line
            // enter the candidate ranking: its known subtotal is not a full
            // profit figure. The remaining rows are the explicitly-covered
            // candidate set, never presented as the definitive store winner.
            computed.removeIf(row -> Boolean.TRUE.equals(row.get("_rowIncomplete")));
        }
        if (byMargin) {
            // A tiny denominator can turn one stray sale into a 100% margin.
            // Keep the threshold explicit and echo it in the rendered answer.
            computed.removeIf(row -> toDecimal(row.get("units_sold")).compareTo(new BigDecimal("5")) < 0
                    || toDecimal(row.get("net_revenue_ex_gst")).signum() <= 0
                    || row.get("gross_margin_pct") == null);
            computed.sort((left, right) -> {
                int cmp = toDecimal(right.get("gross_margin_pct")).compareTo(toDecimal(left.get("gross_margin_pct")));
                if (cmp != 0) return cmp;
                cmp = toDecimal(right.get("gross_profit")).compareTo(toDecimal(left.get("gross_profit")));
                if (cmp != 0) return cmp;
                return String.valueOf(left.get("name")).compareToIgnoreCase(String.valueOf(right.get("name")));
            });
        } else {
            computed.sort((left, right) -> {
                int cmp = toDecimal(right.get("gross_profit")).compareTo(toDecimal(left.get("gross_profit")));
                if (cmp != 0) return cmp;
                cmp = toDecimal(right.get("net_revenue_ex_gst")).compareTo(toDecimal(left.get("net_revenue_ex_gst")));
                if (cmp != 0) return cmp;
                return String.valueOf(left.get("name")).compareToIgnoreCase(String.valueOf(right.get("name")));
            });
        }
        List<Map<String, Object>> limited = computed.size() <= limit ? computed : new ArrayList<>(computed.subList(0, limit));
        for (Map<String, Object> row : limited) row.remove("_rowIncomplete");
        if (incomplete) {
            if (limited.isEmpty()) {
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("reportDataStatus", "incomplete");
                summary.put("profitUnavailableReason", missingCost > 0 ? "cost" : "tax");
                summary.put("missingCostLines", missingCost);
                summary.put("missingTaxLines", missingTax);
                summary.put("totalLines", totalLines);
                summary.put("knownNetRevenueExGst", knownNetRevenue.setScale(2, RoundingMode.HALF_UP));
                return new ProductProfitResult(List.of(summary), dataAsOf, false, missingCost, missingTax, totalLines);
            }
            for (Map<String, Object> item : limited) {
                item.put("reportDataStatus", "incomplete");
                item.put("profitUnavailableReason", missingCost > 0 ? "cost" : "tax");
                item.put("missingCostLines", missingCost);
                item.put("missingTaxLines", missingTax);
                item.put("totalLines", totalLines);
                item.put("costAvailable", false);
            }
            return new ProductProfitResult(limited, dataAsOf, false, missingCost, missingTax, totalLines);
        }
        return new ProductProfitResult(limited, dataAsOf, true, 0, 0, totalLines);
    }

    /**
     * Line-level audit of the product ranking candidate set. This method never
     * repairs or infers ledger values: it reports the recorded cost and GST
     * gaps, the affected products and the underlying sale lines so an operator
     * can investigate with the same scope that withheld the ranking.
     */
    public ProductDataQualityResult productDataQuality(
            long vendorId, long outletId, LocalDate from, LocalDate to,
            String requestedIssue, Long productId, int requestedPage, int requestedPageSize) {
        requireReportOutlet(vendorId, outletId);
        String issue = requestedIssue == null || requestedIssue.isBlank() ? "all" : requestedIssue;
        String issuePredicate;
        switch (issue) {
            case "all" -> issuePredicate = " (cost IS NULL OR cost <= 0 OR tax IS NULL)";
            case "missingCost" -> issuePredicate = " (cost IS NULL OR cost <= 0)";
            case "missingTax" -> issuePredicate = " (tax IS NULL)";
            default -> throw new IllegalArgumentException("issue must be all, missingCost or missingTax.");
        }
        if (productId != null && productId <= 0) {
            throw new IllegalArgumentException("productId must be a positive integer.");
        }
        if (requestedPage < 0 || requestedPage > 10000) {
            throw new IllegalArgumentException("page must be between 0 and 10000.");
        }
        if (requestedPageSize < 1 || requestedPageSize > 50) {
            throw new IllegalArgumentException("pageSize must be between 1 and 50.");
        }

        String timezone = timezoneFor(vendorId);
        List<Object> scopeParams = new ArrayList<>();
        scopeParams.add(timezone);
        scopeParams.add(outletId);
        scopeParams.add(sqlDate(from));
        scopeParams.add(sqlDate(to));

        Map<String, Object> summary = jdbc.queryForMap(PRODUCT_SALES_AUDIT_CTE + """
                SELECT COUNT(*) AS total_lines,
                       COUNT(*) FILTER (WHERE cost IS NULL OR cost <= 0) AS missing_cost_lines,
                       COUNT(*) FILTER (WHERE tax IS NULL) AS missing_tax_lines,
                       COUNT(*) FILTER (WHERE cost IS NULL OR cost <= 0 OR tax IS NULL) AS affected_lines,
                       COUNT(DISTINCT product_id) FILTER (
                           WHERE cost IS NULL OR cost <= 0 OR tax IS NULL
                       ) AS affected_products,
                       MAX(updated_at) AS data_as_of
                FROM scoped
                WHERE business_date >= CAST(? AS DATE)
                  AND business_date <= CAST(? AS DATE)
                """, scopeParams.toArray());

        List<Map<String, Object>> products = jdbc.queryForList(PRODUCT_SALES_AUDIT_CTE + """
                SELECT product_id, product_name AS name,
                       COUNT(*) FILTER (WHERE cost IS NULL OR cost <= 0) AS missing_cost_lines,
                       COUNT(*) FILTER (WHERE tax IS NULL) AS missing_tax_lines,
                       COUNT(*) AS affected_lines,
                       COALESCE(SUM(quantity), 0) AS affected_units,
                       COALESCE(SUM(CASE WHEN tax IS NOT NULL THEN total_price - tax ELSE 0 END), 0) AS known_affected_net_sales_ex_gst,
                       COALESCE(SUM(CASE WHEN tax IS NOT NULL THEN tax ELSE 0 END), 0) AS known_affected_tax,
                       MIN(business_date) AS first_business_date,
                       MAX(business_date) AS last_business_date
                FROM scoped
                WHERE business_date >= CAST(? AS DATE)
                  AND business_date <= CAST(? AS DATE)
                  AND """ + issuePredicate + """
                GROUP BY product_id, product_name
                ORDER BY affected_lines DESC, product_name ASC, product_id ASC
                """, scopeParams.toArray());

        List<Object> lineParams = new ArrayList<>(scopeParams);
        String productFilter = "";
        if (productId != null) {
            productFilter = " AND product_id = ? ";
            lineParams.add(productId);
        }
        String lineFilter = """
                FROM scoped
                WHERE business_date >= CAST(? AS DATE)
                  AND business_date <= CAST(? AS DATE)
                  AND """ + issuePredicate + productFilter;
        long totalRows = toDecimal(jdbc.queryForObject(
                PRODUCT_SALES_AUDIT_CTE + "SELECT COUNT(*) " + lineFilter, Long.class, lineParams.toArray()))
                .longValue();
        long offset = (long) requestedPage * requestedPageSize;
        List<Object> pageParams = new ArrayList<>(lineParams);
        pageParams.add(requestedPageSize);
        pageParams.add(offset);
        List<Map<String, Object>> lines = jdbc.queryForList(PRODUCT_SALES_AUDIT_CTE + """
                SELECT sale_id, sale_item_id, product_id, product_name, business_date,
                       sale_status, source_system, invoice_id, external_id,
                       quantity, total_price, tax, cost
                """ + lineFilter + """
                ORDER BY business_date DESC, sale_id DESC, sale_item_id DESC
                LIMIT ? OFFSET ?
                """, pageParams.toArray());
        Instant latest = instantValue(summary.get("data_as_of"));
        return new ProductDataQualityResult(
                timezone, summary, products, lines, totalRows, latest == null ? null : latest.toString());
    }

    public record ProductDataQualityResult(
            String timezone,
            Map<String, Object> summary,
            List<Map<String, Object>> products,
            List<Map<String, Object>> lines,
            long totalRows,
            String dataAsOf) {
    }

    private static Instant instantValue(Object value) {
        if (value == null) return null;
        if (value instanceof Timestamp timestamp) return timestamp.toInstant();
        if (value instanceof java.time.OffsetDateTime offset) return offset.toInstant();
        if (value instanceof LocalDateTime local) return local.toInstant(java.time.ZoneOffset.UTC);
        return null;
    }

    public record PaymentMixResult(List<Map<String, Object>> rows, BigDecimal total, String dataAsOf, long paymentRows) {}

    /**
     * Signed completed tender amounts by payment method for reportable sales.
     * A split-paid sale can contribute to several methods; refunds are negative
     * payment rows. Amounts are the applied sale tender amount and exclude
     * cash-out and change. Shopfront-imported rows may have no payment-method
     * id, so the recorded subtype is the explicit fallback.
     */
    public PaymentMixResult paymentMix(long vendorId, long outletId, LocalDate from, LocalDate to) {
        requireReportOutlet(vendorId, outletId);
        String timezone = timezoneFor(vendorId);
        List<Map<String, Object>> raw = jdbc.queryForList("""
                SELECT COALESCE(NULLIF(BTRIM(pm.name), ''), NULLIF(BTRIM(sp.subtype), ''), 'Unknown') AS payment_method,
                       COALESCE(SUM(sp.amount), 0) AS amount,
                       COUNT(*) AS payment_rows,
                       COUNT(DISTINCT sp.sale_id) AS sale_count,
                       MAX(s.updated_at) AS data_as_of
                FROM sale_payment sp
                JOIN sale s ON s.id = sp.sale_id AND s.outlet_id = sp.outlet_id
                LEFT JOIN payment_method pm ON pm.id = sp.payment_method_id AND pm.outlet_id = sp.outlet_id
                WHERE s.outlet_id = ?
                  AND """ + REPORTABLE_SALE_STATUS_SQL + """
                  AND UPPER(COALESCE(sp.status, 'COMPLETED')) = 'COMPLETED'
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) >= CAST(? AS DATE)
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) <= CAST(? AS DATE)
                GROUP BY 1
                ORDER BY amount DESC, payment_method
                """, outletId, timezone, sqlDate(from), timezone, sqlDate(to));
        BigDecimal total = BigDecimal.ZERO;
        long paymentRows = 0;
        Instant latest = null;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> rawRow : raw) {
            BigDecimal amount = toDecimal(rawRow.get("amount")).setScale(2, RoundingMode.HALF_UP);
            total = total.add(amount);
            paymentRows += toDecimal(rawRow.get("payment_rows")).longValue();
            Instant rowAsOf = instantValue(rawRow.get("data_as_of"));
            if (rowAsOf != null && (latest == null || rowAsOf.isAfter(latest))) latest = rowAsOf;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("payment_method", rawRow.get("payment_method"));
            row.put("amount", amount);
            row.put("payment_rows", toDecimal(rawRow.get("payment_rows")).longValue());
            row.put("sale_count", toDecimal(rawRow.get("sale_count")).longValue());
            rows.add(row);
        }
        return new PaymentMixResult(rows, total.setScale(2, RoundingMode.HALF_UP),
                latest == null ? null : latest.toString(), paymentRows);
    }

    public record RegisterClosureResult(
            List<Map<String, Object>> rows,
            BigDecimal expected,
            BigDecimal received,
            BigDecimal variance,
            int closureCount,
            int missingAmountCount,
            String dataAsOf) {}

    /**
     * Closed-register cash reconciliation for the store's recorded closures.
     * RegisterClosureService stores movement as counted/received minus expected
     * (despite the historical column comment); expected and received include
     * the opening float. The session total_transactions field is deliberately
     * not used because it includes PENDING/REFUNDED rows.
     */
    public RegisterClosureResult registerClosures(long vendorId, long outletId, LocalDate from, LocalDate to) {
        requireReportOutlet(vendorId, outletId);
        ZoneId zone = zoneForVendor(vendorId);
        List<Map<String, Object>> raw = jdbc.queryForList("""
                SELECT rc.id, rc.register_id, r.name AS register_name,
                       rc.total_expected, rc.total_received, rc.movement, rc.closed_at
                FROM register_closure rc
                LEFT JOIN register r ON r.id = rc.register_id AND r.outlet_id = rc.outlet_id
                WHERE rc.outlet_id = ?
                  AND rc.closed_at >= ?
                  AND rc.closed_at < ?
                ORDER BY rc.closed_at DESC, rc.id DESC
                """, outletId, Timestamp.valueOf(from.atStartOfDay()),
                Timestamp.valueOf(to.plusDays(1).atStartOfDay()));
        BigDecimal expected = BigDecimal.ZERO;
        BigDecimal received = BigDecimal.ZERO;
        BigDecimal variance = BigDecimal.ZERO;
        int missing = 0;
        Instant latest = null;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> item : raw) {
            Object expectedRaw = item.get("total_expected");
            Object receivedRaw = item.get("total_received");
            Object varianceRaw = item.get("movement");
            boolean complete = expectedRaw != null && receivedRaw != null && varianceRaw != null;
            if (!complete) missing++;
            BigDecimal e = expectedRaw == null ? BigDecimal.ZERO : toDecimal(expectedRaw);
            BigDecimal r = receivedRaw == null ? BigDecimal.ZERO : toDecimal(receivedRaw);
            BigDecimal v = varianceRaw == null ? BigDecimal.ZERO : toDecimal(varianceRaw);
            expected = expected.add(e);
            received = received.add(r);
            variance = variance.add(v);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("closure_id", item.get("id"));
            row.put("register_id", item.get("register_id"));
            row.put("register_name", item.get("register_name"));
            row.put("expected", e.setScale(2, RoundingMode.HALF_UP));
            row.put("received", r.setScale(2, RoundingMode.HALF_UP));
            row.put("variance", v.setScale(2, RoundingMode.HALF_UP));
            Object closedRaw = item.get("closed_at");
            row.put("closed_at", closedRaw == null ? null : closedRaw.toString());
            row.put("data_complete", complete);
            rows.add(row);
            LocalDateTime closedLocal = closedRaw instanceof Timestamp timestamp ? timestamp.toLocalDateTime()
                    : closedRaw instanceof LocalDateTime local ? local : null;
            if (closedLocal != null) {
                // Closed_at is stored as store-local wall time by
                // RegisterSessionService, unlike UTC transport timestamps.
                Instant instant = closedLocal.atZone(zone).toInstant();
                if (latest == null || instant.isAfter(latest)) latest = instant;
            }
            if (!complete) row.put("reportDataStatus", "incomplete");
        }
        return new RegisterClosureResult(rows, expected.setScale(2, RoundingMode.HALF_UP),
                received.setScale(2, RoundingMode.HALF_UP), variance.setScale(2, RoundingMode.HALF_UP),
                raw.size(), missing, latest == null ? null : latest.toString());
    }

    public record InventoryHealthResult(
            long trackedSkus,
            long positiveSkus,
            long negativeSkus,
            long zeroRecordedSkus,
            long missingInventoryRows,
            BigDecimal positiveUnits,
            BigDecimal negativeUnits,
            String dataAsOf) {}

    /**
     * Current stock-state counts for active products that track inventory.
     * A missing product_inventory row is reported separately and is never
     * treated as zero stock. Reorder level/on_order are not used.
     */
    public InventoryHealthResult inventoryHealth(long vendorId, long outletId) {
        requireReportOutlet(vendorId, outletId);
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT COUNT(*) AS tracked_skus,
                       COUNT(*) FILTER (WHERE pi.product_id IS NOT NULL AND pi.quantity > 0) AS positive_skus,
                       COUNT(*) FILTER (WHERE pi.product_id IS NOT NULL AND pi.quantity < 0) AS negative_skus,
                       COUNT(*) FILTER (WHERE pi.product_id IS NOT NULL AND pi.quantity = 0) AS zero_recorded_skus,
                       COUNT(*) FILTER (WHERE pi.product_id IS NULL) AS missing_inventory_rows,
                       COALESCE(SUM(CASE WHEN pi.quantity > 0 THEN pi.quantity ELSE 0 END), 0) AS positive_units,
                       COALESCE(SUM(CASE WHEN pi.quantity < 0 THEN pi.quantity ELSE 0 END), 0) AS negative_units,
                       MAX(pi.updated_at) AS data_as_of
                FROM product p
                LEFT JOIN product_inventory pi ON pi.product_id = p.id AND pi.outlet_id = p.outlet_id
                WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE'
                  AND COALESCE(p.track_inventory, 0) = 1
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                """, outletId);
        if (row == null) return new InventoryHealthResult(0, 0, 0, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, null);
        Instant latest = instantValue(row.get("data_as_of"));
        return new InventoryHealthResult(
                toDecimal(row.get("tracked_skus")).longValue(),
                toDecimal(row.get("positive_skus")).longValue(),
                toDecimal(row.get("negative_skus")).longValue(),
                toDecimal(row.get("zero_recorded_skus")).longValue(),
                toDecimal(row.get("missing_inventory_rows")).longValue(),
                toDecimal(row.get("positive_units")),
                toDecimal(row.get("negative_units")),
                latest == null ? null : latest.toString());
    }

    public record CustomerOwingSummary(
            long customerCount,
            long positiveOwingCustomers,
            long negativeBalanceCustomers,
            BigDecimal positiveOwingTotal,
            BigDecimal negativeBalanceTotal) {}

    /**
     * Current customer-ledger balance summary. current_owing is an account
     * field, not an aged trade-receivables subledger; internal/store-use
     * customer accounts are not classified or excluded.
     */
    public CustomerOwingSummary customerOwingSummary(long outletId) {
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT COUNT(*) AS customer_count,
                       COUNT(*) FILTER (WHERE COALESCE(current_owing, 0) > 0) AS positive_owing_customers,
                       COUNT(*) FILTER (WHERE COALESCE(current_owing, 0) < 0) AS negative_balance_customers,
                       COALESCE(SUM(CASE WHEN COALESCE(current_owing, 0) > 0 THEN current_owing ELSE 0 END), 0) AS positive_owing_total,
                       COALESCE(SUM(CASE WHEN COALESCE(current_owing, 0) < 0 THEN current_owing ELSE 0 END), 0) AS negative_balance_total
                FROM customer
                WHERE outlet_id = ? AND deleted_at IS NULL
                """, outletId);
        if (row == null) return new CustomerOwingSummary(0, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO);
        return new CustomerOwingSummary(
                toDecimal(row.get("customer_count")).longValue(),
                toDecimal(row.get("positive_owing_customers")).longValue(),
                toDecimal(row.get("negative_balance_customers")).longValue(),
                toDecimal(row.get("positive_owing_total")),
                toDecimal(row.get("negative_balance_total")));
    }

    public record CostCoverage(
            long activeTracked,
            long withCost,
            long missingCost,
            BigDecimal coveragePercent,
            List<String> missingProducts,
            String dataAsOf) {}

    /**
     * Current catalogue-cost coverage, not a historical sale-line snapshot
     * audit. Uses the same unit-cost fallback order as inventory valuation.
     */
    public CostCoverage costCoverage(long outletId) {
        Map<String, Object> totals = jdbc.queryForMap("""
                WITH active AS (
                    SELECT p.id, COALESCE(pc.landed_cost, pc.average_cost, pc.cost, p.cost) AS unit_cost,
                           p.updated_at
                    FROM product p
                    LEFT JOIN product_cost pc ON pc.product_id = p.id AND pc.outlet_id = p.outlet_id
                    WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE'
                      AND COALESCE(p.track_inventory, 0) = 1
                      AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                          SELECT 1 FROM product catalogue_scope
                          WHERE catalogue_scope.outlet_id = p.outlet_id
                            AND catalogue_scope.deleted_at IS NULL
                            AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                )
                SELECT COUNT(*) AS active_tracked,
                       COUNT(*) FILTER (WHERE unit_cost > 0) AS with_cost,
                       COUNT(*) FILTER (WHERE unit_cost IS NULL OR unit_cost <= 0) AS missing_cost,
                       MAX(updated_at) AS latest_updated
                FROM active
                """, outletId);
        List<String> missingProducts = jdbc.query("""
                WITH active AS (
                    SELECT p.id, p.name, COALESCE(pc.landed_cost, pc.average_cost, pc.cost, p.cost) AS unit_cost
                    FROM product p
                    LEFT JOIN product_cost pc ON pc.product_id = p.id AND pc.outlet_id = p.outlet_id
                    WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE'
                      AND COALESCE(p.track_inventory, 0) = 1
                      AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                          SELECT 1 FROM product catalogue_scope
                          WHERE catalogue_scope.outlet_id = p.outlet_id
                            AND catalogue_scope.deleted_at IS NULL
                            AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                )
                SELECT name FROM active WHERE unit_cost IS NULL OR unit_cost <= 0
                ORDER BY name, id LIMIT 10
                """, (rs, n) -> rs.getString("name"), outletId);
        long active = toDecimal(totals.get("active_tracked")).longValue();
        long withCost = toDecimal(totals.get("with_cost")).longValue();
        long missing = toDecimal(totals.get("missing_cost")).longValue();
        BigDecimal coverage = active == 0 ? null : BigDecimal.valueOf(withCost * 100L)
                .divide(BigDecimal.valueOf(active), 1, RoundingMode.HALF_UP);
        Object latest = totals.get("latest_updated");
        return new CostCoverage(active, withCost, missing, coverage, missingProducts,
                latest == null ? null : latest.toString());
    }

    private List<Map<String, Object>> nativeSalesByDay(long vendorId, long outletId, LocalDate from, LocalDate to) {
        String timezone = timezoneFor(vendorId);
        return jdbc.queryForList("""
                SELECT COALESCE(s.business_date, DATE(s.local_sold_at),
                                DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) AS date,
                       COALESCE(SUM(s.total_price), 0) AS revenue,
                       COALESCE(SUM(CASE WHEN COALESCE(s.total_price, 0) >= 0 AND s.refund_reason IS NULL AND s.linked_sale_id IS NULL
                                         THEN s.total_price ELSE 0 END), 0) AS sales_amount,
                       COALESCE(SUM(CASE WHEN COALESCE(s.total_price, 0) < 0 OR s.refund_reason IS NOT NULL OR s.linked_sale_id IS NOT NULL
                                         THEN ABS(s.total_price) ELSE 0 END), 0) AS refund_amount,
                       COALESCE(SUM(COALESCE(CASE WHEN s.source_system = 'shopfront'
                                                       AND line.line_count > 0 AND line.missing_tax_count = 0
                                                  THEN line.tax END, s.total_tax)), 0) AS tax,
                       COALESCE(SUM(COALESCE(s.total_discount, 0)), 0) AS discount,
                       COUNT(*) FILTER (WHERE COALESCE(s.total_price, 0) >= 0 AND s.refund_reason IS NULL AND s.linked_sale_id IS NULL)
                           AS transaction_count,
                       COUNT(*) FILTER (WHERE COALESCE(s.total_price, 0) < 0 OR s.refund_reason IS NOT NULL OR s.linked_sale_id IS NOT NULL)
                           AS refund_transaction_count,
                       COUNT(*) FILTER (WHERE s.total_tax IS NULL AND
                         (line.line_count = 0 OR line.missing_tax_count > 0)) AS tax_missing_count,
                       COUNT(*) FILTER (WHERE s.total_cost IS NULL AND
                         (line.line_count = 0 OR line.missing_cost_count > 0)) AS cost_missing_count,
                       COALESCE(SUM(CASE WHEN s.source_system = 'shopfront' THEN
                           COALESCE(CASE WHEN line.line_count > 0 AND line.missing_cost_count = 0
                                         THEN line.cost END, s.total_cost, 0)
                           ELSE COALESCE(s.total_cost, line.cost, 0) END), 0) AS cost,
                       MAX(s.updated_at AT TIME ZONE 'UTC') AS data_as_of
                FROM sale s
                LEFT JOIN LATERAL (
                  SELECT COUNT(*) AS line_count,
                         SUM(si.cost * si.quantity) AS cost,
                         COUNT(*) FILTER (WHERE si.cost IS NULL) AS missing_cost_count,
                         SUM(si.tax) AS tax,
                         COUNT(*) FILTER (WHERE si.tax IS NULL) AS missing_tax_count
                  FROM sale_item si
                  WHERE si.sale_id = s.id AND si.outlet_id = s.outlet_id
                ) line ON TRUE
                WHERE s.outlet_id = ? AND """ + REPORTABLE_SALE_STATUS_SQL + """
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) >= CAST(? AS DATE)
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) <= CAST(? AS DATE)
                GROUP BY 1
                ORDER BY date
                """, timezone, outletId, timezone, sqlDate(from), timezone, sqlDate(to));
    }

    private String timezoneFor(long vendorId) {
        return businessTimezone == null ? AustraliaTime.ZONE.getId()
                : businessTimezone.zoneForVendor(vendorId).getId();
    }

    /**
     * Last change to the outlet's sales ledger. Used only as the data timestamp when a report
     * period has no matching rows, so a no-data answer can still state when its data is from.
     */
    public Instant ledgerDataAsOf(long outletId) {
        Timestamp value = jdbc.queryForObject(
                "SELECT MAX(updated_at) FROM sale WHERE outlet_id = ?", Timestamp.class, outletId);
        return value == null ? null : value.toInstant();
    }

    /** Last change to the outlet's on-hand quantities, for stock answers without rows. */
    public Instant inventoryDataAsOf(long outletId) {
        Timestamp value = jdbc.queryForObject(
                "SELECT MAX(updated_at) FROM product_inventory WHERE outlet_id = ?", Timestamp.class, outletId);
        return value == null ? null : value.toInstant();
    }

    /** Last receipt/order activity used when a purchase period has no matching rows. */
    public Instant purchaseDataAsOf(long outletId) {
        Timestamp value = jdbc.queryForObject(
                "SELECT MAX(COALESCE(received_at, sent_at, created_at)) FROM purchase_order "
                        + "WHERE outlet_id = ? AND type = 'ORDER'", Timestamp.class, outletId);
        return value == null ? null : value.toInstant();
    }

    public ZoneId zoneForVendor(Long vendorId) {
        if (vendorId == null || businessTimezone == null) return AustraliaTime.ZONE;
        ZoneId timezone = businessTimezone.zoneForVendor(vendorId);
        return timezone == null ? AustraliaTime.ZONE : timezone;
    }

    private void cache(ConcurrentHashMap<OverviewCacheKey, CachedOverview> target,
                       OverviewCacheKey key, Instant now, Map<String, Object> payload) {
        if (target.size() >= MAX_NATIVE_OVERVIEW_CACHE_ENTRIES) target.clear();
        target.put(key, new CachedOverview(now.plus(nativeOverviewTtl),
                java.util.Collections.unmodifiableMap(new LinkedHashMap<>(payload))));
    }

    private static Map<String, Object> copyOverviewPayload(Map<String, Object> payload) {
        Map<String, Object> copy = new LinkedHashMap<>(payload);
        for (String field : List.of("dailyTrend", "topProducts")) {
            Object value = payload.get(field);
            if (value instanceof List<?> rows) {
                copy.put(field, rows.stream().map(row -> row instanceof Map<?, ?> map
                        ? new LinkedHashMap<>(map) : row).toList());
            }
        }
        return copy;
    }

    static String nativeOverviewDataAsOf(List<Map<String, Object>> daily) {
        Object dataAsOf = daily.stream().map(row -> row.get("data_as_of"))
                .filter(java.util.Objects::nonNull).max((left, right) ->
                        toInstant(left).compareTo(toInstant(right))).orElse(null);
        return dataAsOf == null ? null
                : toInstant(dataAsOf).atZone(AustraliaTime.ZONE).toOffsetDateTime().toString();
    }

    private static Instant toInstant(Object value) {
        if (value instanceof Timestamp timestamp) return timestamp.toInstant();
        if (value instanceof java.time.OffsetDateTime offset) return offset.toInstant();
        if (value instanceof LocalDateTime local) return local.atZone(AustraliaTime.ZONE).toInstant();
        return Instant.parse(value.toString());
    }

    private void requireReportOutlet(long vendorId, long outletId) {
        Integer owned = jdbc.queryForObject("SELECT COUNT(*) FROM outlet WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL",
                Integer.class, outletId, vendorId);
        if (owned == null || owned != 1) {
            throw new com.orithos.common.BusinessException(40300, "The report outlet is not available to this vendor.");
        }
    }

    static Map<String, Object> nativeOverviewPayload(LocalDate from, LocalDate to,
                                                     List<Map<String, Object>> daily,
                                                     List<Map<String, Object>> products) {
        return nativeOverviewPayload(from, to, daily, products, Map.of());
    }

    static Map<String, Object> nativeOverviewPayload(LocalDate from, LocalDate to,
                                                     List<Map<String, Object>> daily,
                                                     List<Map<String, Object>> products,
                                                     Map<String, Object> inventory) {
        BigDecimal revenue = BigDecimal.ZERO;
        BigDecimal salesAmount = BigDecimal.ZERO;
        BigDecimal refundAmount = BigDecimal.ZERO;
        BigDecimal cost = BigDecimal.ZERO;
        BigDecimal tax = BigDecimal.ZERO;
        BigDecimal discount = BigDecimal.ZERO;
        long transactions = 0;
        long refundTransactions = 0;
        long costMissingCount = 0;
        long taxMissingCount = 0;
        boolean salesBreakdownComplete = true;
        List<Map<String, Object>> dailyTrend = new ArrayList<>();
        for (Map<String, Object> row : daily) {
            revenue = revenue.add(toDecimal(row.get("revenue")));
            salesAmount = salesAmount.add(row.containsKey("sales_amount")
                    ? toDecimal(row.get("sales_amount")) : toDecimal(row.get("revenue")));
            refundAmount = refundAmount.add(toDecimal(row.get("refund_amount")));
            cost = cost.add(toDecimal(row.get("cost")));
            tax = tax.add(toDecimal(row.get("tax")));
            discount = discount.add(toDecimal(row.get("discount")));
            transactions += toDecimal(row.get("transaction_count")).longValue();
            refundTransactions += toDecimal(row.get("refund_transaction_count")).longValue();
            costMissingCount += toDecimal(row.get("cost_missing_count")).longValue();
            taxMissingCount += toDecimal(row.get("tax_missing_count")).longValue();
            salesBreakdownComplete &= row.containsKey("sales_amount")
                    && row.containsKey("refund_amount")
                    && row.containsKey("refund_transaction_count");
            Map<String, Object> day = new LinkedHashMap<>(row);
            boolean dayCostAvailable = toDecimal(row.get("cost_missing_count")).signum() == 0;
            boolean dayTaxAvailable = toDecimal(row.get("tax_missing_count")).signum() == 0;
            day.put("costAvailable", dayCostAvailable);
            day.put("taxAvailable", dayTaxAvailable);
            day.put("cost", dayCostAvailable ? money(row.get("cost")) : null);
            day.put("tax", dayTaxAvailable ? money(row.get("tax")) : null);
            day.put("discount", money(row.get("discount")));
            // Shelf revenue includes GST; gross profit uses ex-GST revenue.
            day.put("grossProfit", dayCostAvailable && dayTaxAvailable
                    ? money(toDecimal(row.get("revenue")).subtract(toDecimal(row.get("tax")))
                        .subtract(toDecimal(row.get("cost"))))
                    : null);
            day.put("salesAmount", money(row.containsKey("sales_amount")
                    ? row.get("sales_amount") : row.get("revenue")));
            day.put("refundAmount", money(row.get("refund_amount")));
            day.put("refundTransactions", toDecimal(row.get("refund_transaction_count")).longValue());
            dailyTrend.add(day);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("source", "orithos_ledger");
        result.put("dataSource", "orithos_ledger");
        result.put("from", from.toString());
        result.put("to", to.toString());
        result.put("timeZone", AustraliaTime.ZONE.getId());
        result.put("reportPeriodFrom", from.toString());
        result.put("reportPeriodTo", to.toString());
        result.put("reportTimeZone", AustraliaTime.ZONE.getId());
        result.put("revenue", money(revenue));
        result.put("grossSales", money(salesAmount));
        result.put("refunds", money(refundAmount));
        result.put("netRevenue", taxMissingCount == 0 ? money(revenue.subtract(tax)) : null);
        result.put("cost", costMissingCount == 0 ? money(cost) : null);
        result.put("tax", taxMissingCount == 0 ? money(tax) : null);
        result.put("discount", money(discount));
        result.put("taxAvailable", taxMissingCount == 0);
        result.put("costAvailable", costMissingCount == 0);
        result.put("reportDataStatus", daily.isEmpty() ? "no_data"
                : costMissingCount > 0 || taxMissingCount > 0 || !salesBreakdownComplete ? "incomplete" : "available");
        BigDecimal netRevenue = revenue.subtract(tax);
        result.put("grossProfit", costMissingCount == 0 && taxMissingCount == 0
                ? money(netRevenue.subtract(cost)) : null);
        result.put("profitMargin", costMissingCount == 0 && taxMissingCount == 0 && netRevenue.signum() > 0
                ? netRevenue.subtract(cost).multiply(new BigDecimal("100"))
                    .divide(netRevenue, 2, RoundingMode.HALF_UP)
                : null);
        result.put("averageSale", transactions > 0
                ? money(salesAmount.divide(BigDecimal.valueOf(transactions), 2, RoundingMode.HALF_UP))
                : null);
        result.put("transactions", transactions);
        result.put("refundTransactions", refundTransactions);
        result.put("dailyTrend", dailyTrend);
        result.put("topProducts", products);
        boolean inventoryPresent = inventory != null && !inventory.isEmpty();
        long negativeSkus = inventoryPresent ? toDecimal(inventory.get("negative_skus")).longValue() : 0L;
        result.put("inventoryAvailable", inventoryPresent);
        result.put("inventoryUnits", inventoryPresent
                ? toDecimal(inventory.get("positive_units")).setScale(0, RoundingMode.HALF_UP).longValue()
                : null);
        result.put("inventoryCaseLevel", inventoryPresent
                ? toDecimal(inventory.get("case_level_total")).setScale(0, RoundingMode.HALF_UP).longValue()
                : null);
        result.put("inventoryItemLevel", inventoryPresent
                ? toDecimal(inventory.get("item_level_total")).setScale(0, RoundingMode.HALF_UP).longValue()
                : null);
        result.put("inventorySkuCount", inventoryPresent ? toDecimal(inventory.get("sku_count")).longValue() : null);
        result.put("inventoryPositiveSkuCount", inventoryPresent
                ? toDecimal(inventory.get("positive_skus")).longValue() : null);
        result.put("negativeStockProducts", inventoryPresent ? negativeSkus : null);
        result.put("inventoryStatus", !inventoryPresent ? "unavailable"
                : negativeSkus > 0 ? "negative_stock" : "complete");
        return result;
    }

    private static BigDecimal money(Object value) {
        return toDecimal(value).setScale(2, RoundingMode.HALF_UP);
    }

    public List<DailySalesReport> weeklySales(long outletId, LocalDate date) {
        LocalDate today = date == null ? today(CurrentUser.vendorId()) : date;
        LocalDate weekStart = weekStart(today, CurrentUser.vendorId());
        return salesByDayRange(outletId, weekStart, today, currentTimezone());
    }

    /** Previous ISO week (Mon–Sun) as one aggregated row; no per-day breakdown. */
    public DailySalesReport lastWeekSales(long outletId, LocalDate date) {
        LocalDate today = date == null ? today(CurrentUser.vendorId()) : date;
        LocalDate weekStart = weekStart(today.minusDays(7), CurrentUser.vendorId());
        return salesAggregate(outletId, weekStart, weekStart.plusDays(6), currentTimezone());
    }

    /** Previous calendar month (1st through last day) as one aggregated row. */
    public DailySalesReport lastMonthSales(long outletId, LocalDate date) {
        LocalDate today = date == null ? today(CurrentUser.vendorId()) : date;
        YearMonth lastMonth = YearMonth.from(today).minusMonths(1);
        return salesAggregate(outletId, lastMonth.atDay(1), lastMonth.atEndOfMonth(), currentTimezone());
    }

    /** Current calendar month: the 1st through today. */
    public List<DailySalesReport> thisMonthSales(long outletId, LocalDate date) {
        LocalDate today = date == null ? today(CurrentUser.vendorId()) : date;
        return salesByDayRange(outletId, today.withDayOfMonth(1), today, currentTimezone());
    }

    private DailySalesReport salesAggregate(long outletId, LocalDate fromInclusive, LocalDate toInclusive,
                                            String timezone) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT COALESCE(SUM(s.total_price), 0) AS total_sales,
                       COUNT(s.id) AS transaction_count,
                       COALESCE(SUM(CASE WHEN s.source_system = 'shopfront' THEN
                           COALESCE(CASE WHEN line.line_count > 0 AND line.missing_shopfront_cost_count = 0
                                         THEN line.shopfront_cost END, s.total_cost, 0)
                           ELSE COALESCE(s.total_cost, line.cost, 0) END), 0) AS cost
                FROM sale s
                LEFT JOIN (
                  SELECT si.sale_id,
                         SUM(si.cost * COALESCE(si.quantity, 0)) AS shopfront_cost,
                         COUNT(*) AS line_count,
                         COUNT(*) FILTER (WHERE si.cost IS NULL) AS missing_shopfront_cost_count,
                         SUM(COALESCE(si.cost, pc.landed_cost, pc.average_cost, pc.cost,
                             CASE WHEN COALESCE(p.cost_percentage, 0) = 0
                                       AND (p.shopfront_source_updated_at IS NULL OR p.case_cost IS NOT NULL)
                                  THEN p.cost END, 0) * COALESCE(si.quantity, 0)) AS cost
                  FROM sale_item si
                  LEFT JOIN product p ON p.id = si.product_id
                  LEFT JOIN product_cost pc ON pc.product_id = si.product_id AND pc.outlet_id = si.outlet_id
                  GROUP BY si.sale_id
                ) line ON line.sale_id = s.id
                WHERE """ + REPORTABLE_SALE_STATUS_SQL + """
                  AND s.outlet_id = ?
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) >= CAST(? AS DATE)
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) <= CAST(? AS DATE)
                """, outletId, timezone, sqlDate(fromInclusive), timezone, sqlDate(toInclusive));
        Map<String, Object> row = rows.isEmpty() ? Map.of() : rows.get(0);
        return DailySalesReport.of(
                null,
                toDecimal(row.get("total_sales")),
                toDecimal(row.get("cost")),
                toDecimal(row.get("transaction_count")).longValue());
    }

    private List<DailySalesReport> salesByDayRange(long outletId, LocalDate fromInclusive, LocalDate toInclusive,
                                                   String timezone) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT COALESCE(s.business_date, DATE(s.local_sold_at),
                                DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) AS d,
                       COALESCE(SUM(s.total_price), 0) AS total_sales,
                       COUNT(s.id) AS transaction_count,
                       COALESCE(SUM(CASE WHEN s.source_system = 'shopfront' THEN
                           COALESCE(CASE WHEN line.line_count > 0 AND line.missing_shopfront_cost_count = 0
                                         THEN line.shopfront_cost END, s.total_cost, 0)
                           ELSE COALESCE(s.total_cost, line.cost, 0) END), 0) AS cost
                FROM sale s
                LEFT JOIN (
                  SELECT si.sale_id,
                         SUM(si.cost * COALESCE(si.quantity, 0)) AS shopfront_cost,
                         COUNT(*) AS line_count,
                         COUNT(*) FILTER (WHERE si.cost IS NULL) AS missing_shopfront_cost_count,
                         SUM(COALESCE(si.cost, pc.landed_cost, pc.average_cost, pc.cost,
                             CASE WHEN COALESCE(p.cost_percentage, 0) = 0
                                       AND (p.shopfront_source_updated_at IS NULL OR p.case_cost IS NOT NULL)
                                  THEN p.cost END, 0) * COALESCE(si.quantity, 0)) AS cost
                  FROM sale_item si
                  LEFT JOIN product p ON p.id = si.product_id
                  LEFT JOIN product_cost pc ON pc.product_id = si.product_id AND pc.outlet_id = si.outlet_id
                  GROUP BY si.sale_id
                ) line ON line.sale_id = s.id
                WHERE """ + REPORTABLE_SALE_STATUS_SQL + """
                  AND s.outlet_id = ?
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) >= CAST(? AS DATE)
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) <= CAST(? AS DATE)
                GROUP BY d
                """, timezone, outletId, timezone, sqlDate(fromInclusive), timezone,
                sqlDate(toInclusive));
        Map<LocalDate, Map<String, Object>> byDate = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            LocalDate d = toLocalDate(row.get("d"));
            if (d != null) {
                byDate.put(d, row);
            }
        }
        return fillDays(fromInclusive, toInclusive, byDate);
    }

    static List<DailySalesReport> weekThroughToday(LocalDate today) {
        LocalDate weekStart = today.with(DayOfWeek.MONDAY);
        return weekThrough(today, weekStart);
    }

    static List<DailySalesReport> weekThrough(LocalDate today, LocalDate weekStart) {
        return fillDays(weekStart, today, Map.of());
    }

    static DailySalesReport lastWeekEmpty() {
        return DailySalesReport.of(null, null, null, 0);
    }

    static DailySalesReport lastMonthEmpty() {
        return DailySalesReport.of(null, null, null, 0);
    }

    static List<DailySalesReport> thisMonthThroughToday(LocalDate today) {
        return fillDays(today.withDayOfMonth(1), today, Map.of());
    }

    private static List<DailySalesReport> fillDays(LocalDate fromInclusive, LocalDate toInclusive,
                                                   Map<LocalDate, Map<String, Object>> byDate) {
        List<DailySalesReport> out = new ArrayList<>();
        for (LocalDate d = fromInclusive; !d.isAfter(toInclusive); d = d.plusDays(1)) {
            Map<String, Object> row = byDate.getOrDefault(d, Map.of());
            out.add(DailySalesReport.of(
                    d,
                    toDecimal(row.get("total_sales")),
                    toDecimal(row.get("cost")),
                    toDecimal(row.get("transaction_count")).longValue()));
        }
        return out;
    }

    public List<Map<String, Object>> salesByDay(long outletId, LocalDateTime from, LocalDateTime toExclusive,
                                                String category) {
        if (category != null && !category.isBlank()) {
            String like = "%" + category.trim() + "%";
            return jdbc.queryForList("""
                    SELECT si.business_date AS d, SUM(si.amount) AS sales, SUM(si.qty) AS qty
                    FROM ai_rpt_sale_item si
                    JOIN ai_rpt_product p ON p.id = si.product_id
                    WHERE si.outlet_id = ? AND si.business_date >= CAST(? AS DATE)
                      AND si.business_date < CAST(? AS DATE)
                      AND (p.category_name LIKE ? OR p.name LIKE ?)
                    GROUP BY si.business_date
                    ORDER BY d
                    LIMIT 366
                    """, outletId, sqlDate(from.toLocalDate()), sqlDate(toExclusive.toLocalDate()), like, like);
        }
        return jdbc.queryForList("""
                SELECT business_date AS d, SUM(amount) AS sales, SUM(qty) AS qty
                FROM ai_rpt_sale_item
                WHERE outlet_id = ? AND business_date >= CAST(? AS DATE)
                  AND business_date < CAST(? AS DATE)
                GROUP BY business_date
                ORDER BY d
                LIMIT 366
                """, outletId, sqlDate(from.toLocalDate()), sqlDate(toExclusive.toLocalDate()));
    }

    public Map<String, Object> averageOrderValue(long outletId, LocalDateTime from, LocalDateTime toExclusive) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT COUNT(*) AS tickets, COALESCE(SUM(amount), 0) AS sales
                FROM ai_rpt_customer_sale
                WHERE outlet_id = ? AND business_date >= CAST(? AS DATE)
                  AND business_date < CAST(? AS DATE)
                LIMIT 1
                """, outletId, sqlDate(from.toLocalDate()), sqlDate(toExclusive.toLocalDate()));
        Map<String, Object> row = rows.isEmpty() ? Map.of() : rows.get(0);
        BigDecimal tickets = toDecimal(row.get("tickets"));
        BigDecimal sales = toDecimal(row.get("sales"));
        BigDecimal aov = tickets.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO
                : sales.divide(tickets, 2, RoundingMode.HALF_UP);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tickets", tickets);
        out.put("sales", sales);
        out.put("aov", aov);
        return out;
    }

    public List<Map<String, Object>> stock(long outletId, String query) {
        String like = (query == null || query.isBlank()) ? "%" : "%" + query.trim() + "%";
        return jdbc.queryForList("""
                SELECT p.id, p.name, i.quantity
                FROM ai_rpt_inventory i
                JOIN ai_rpt_product p ON p.id = i.product_id
                WHERE i.outlet_id = ? AND p.name LIKE ?
                ORDER BY p.name
                LIMIT 50
                """, outletId, like);
    }

    public List<Map<String, Object>> deadStock(long outletId, int days) {
        int window = days <= 0 ? 30 : days;
        LocalDate today = today(CurrentUser.vendorId());
        return jdbc.queryForList("""
                SELECT p.id, p.name, i.quantity AS on_hand, COALESCE(s.qty, 0) AS sold_qty
                FROM ai_rpt_inventory i
                JOIN ai_rpt_product p ON p.id = i.product_id
                LEFT JOIN (
                  SELECT product_id, SUM(qty) AS qty
                  FROM ai_rpt_sale_item
                  WHERE outlet_id = ? AND business_date >= CAST(? AS DATE)
                    AND business_date < CAST(? AS DATE)
                  GROUP BY product_id
                ) s ON s.product_id = i.product_id
                WHERE i.outlet_id = ?
                  AND i.quantity > 0
                  AND COALESCE(s.qty, 0) < 1
                ORDER BY i.quantity DESC
                LIMIT 50
                """, outletId, sqlDate(today.minusDays(window)), sqlDate(today.plusDays(1)), outletId);
    }

    /**
     * Builds the existing POST /api/reports payload shape from real aggregates.
     */
    public Map<String, Object> runDsl(String query, TenantContext tenant) {
        Long outletId = tenant == null ? null : tenant.requireOutletId();
        Long vendorId = tenant == null ? null : tenant.vendorId();
        if (outletId == null) {
            LocalDate today = today(vendorId);
            return emptyPayload(today.minusMonths(6), today);
        }
        String q = query == null ? "" : query.toLowerCase(Locale.ROOT);
        Grain grain = Grain.WEEK;
        if (q.contains("range day")) {
            grain = Grain.DAY;
        } else if (q.contains("range month")) {
            grain = Grain.MONTH;
        }
        Period period = parseStart(q, grain, vendorId);
        if (q.contains("inventory") || q.contains("stock") || q.contains("from inventory")) {
            return stockPayload(outletId, period);
        }
        if (q.contains("transaction_count") || q.contains("aov") || q.contains("average")) {
            return aovPayload(outletId, period);
        }
        boolean qty = q.contains("quantity") || q.contains("qty") || q.contains("units");
        return salesPayload(outletId, period, grain, qty);
    }

    private Period parseStart(String q, Grain grain, Long vendorId) {
        LocalDate today = today(vendorId);
        LocalDateTime to = today.plusDays(1).atStartOfDay();
        LocalDateTime from;
        if (q.contains("6 months ago") || q.contains("6 month")) {
            from = today.minusMonths(6).atStartOfDay();
        } else if (q.contains("3 months ago") || q.contains("3 month")) {
            from = today.minusMonths(3).atStartOfDay();
        } else if (q.contains("1 month ago") || q.contains("last month")) {
            from = today.minusMonths(1).withDayOfMonth(1).atStartOfDay();
        } else if (q.contains("7 days") || q.contains("last week")) {
            from = weekStart(today.minusDays(7), vendorId).atStartOfDay();
        } else {
            from = defaultPeriod(grain, vendorId).from();
        }
        return new Period(from, to);
    }

    private Period defaultPeriod(Grain grain, Long vendorId) {
        LocalDate today = today(vendorId);
        return switch (grain) {
            case DAY -> new Period(today.minusDays(13).atStartOfDay(), today.plusDays(1).atStartOfDay());
            case WEEK -> new Period(weekStart(today, vendorId).minusWeeks(5).atStartOfDay(),
                    today.plusDays(1).atStartOfDay());
            case MONTH -> new Period(today.minusMonths(5).withDayOfMonth(1).atStartOfDay(),
                    today.plusDays(1).atStartOfDay());
        };
    }

    public LocalDate today(Long vendorId) {
        return businessTimezone == null ? AustraliaTime.today() : businessTimezone.today(vendorId);
    }

    public LocalDate weekStart(LocalDate date, Long vendorId) {
        String configured = companySettings == null ? "MONDAY"
                : companySettings.getString(CompanySettingsKeys.START_OF_WEEK, vendorId, "MONDAY");
        DayOfWeek firstDay = "SUNDAY".equalsIgnoreCase(configured) ? DayOfWeek.SUNDAY : DayOfWeek.MONDAY;
        int daysSinceStart = Math.floorMod(date.getDayOfWeek().getValue() - firstDay.getValue(), 7);
        return date.minusDays(daysSinceStart);
    }

    private String currentTimezone() {
        Long vendorId = CurrentUser.vendorId();
        return vendorId == null ? AustraliaTime.ZONE.getId() : timezoneFor(vendorId);
    }

    private Map<String, Object> salesPayload(long outletId, Period period, Grain grain, boolean qtyMetric) {
        List<Map<String, Object>> daily = salesByDay(outletId, period.from(), period.toExclusive(), null);
        Map<String, BigDecimal> buckets = new LinkedHashMap<>();
        for (Map<String, Object> row : daily) {
            LocalDate d = toLocalDate(row.get("d"));
            if (d == null) {
                continue;
            }
            String col = columnLabel(d, grain);
            BigDecimal add = toDecimal(qtyMetric ? row.get("qty") : row.get("sales"));
            buckets.merge(col, add, BigDecimal::add);
        }
        fillEmptyBuckets(buckets, period, grain);
        return tablePayload("Total", buckets, period);
    }

    private Map<String, Object> aovPayload(long outletId, Period period) {
        Map<String, Object> aov = averageOrderValue(outletId, period.from(), period.toExclusive());
        Map<String, BigDecimal> buckets = new LinkedHashMap<>();
        buckets.put("AOV", toDecimal(aov.get("aov")));
        buckets.put("Tickets", toDecimal(aov.get("tickets")));
        buckets.put("Sales", toDecimal(aov.get("sales")));
        return tablePayload("Store", buckets, period);
    }

    private Map<String, Object> stockPayload(long outletId, Period period) {
        List<Map<String, Object>> rows = stock(outletId, null);
        List<String> columns = List.of("Name", "Qty");
        List<Map<String, Object>> data = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        int i = 0;
        for (Map<String, Object> row : rows) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("Name", String.valueOf(row.getOrDefault("name", "")));
            BigDecimal qty = toDecimal(row.get("quantity"));
            out.put("Qty", qty.toPlainString());
            out.put("_unsorted_index", "row-" + i++);
            data.add(out);
            total = total.add(qty);
        }
        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("Qty", total);
        return wrap(columns, data, totals, period);
    }

    private Map<String, Object> tablePayload(String rowName, Map<String, BigDecimal> buckets, Period period) {
        List<String> columns = new ArrayList<>();
        columns.add("Name");
        columns.addAll(buckets.keySet());
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("Name", rowName);
        buckets.forEach((k, v) -> row.put(k, v.setScale(2, RoundingMode.HALF_UP).toPlainString()));
        row.put("_unsorted_index", "row-0");
        Map<String, Object> totals = new LinkedHashMap<>();
        buckets.forEach((k, v) -> totals.put(k, v.setScale(2, RoundingMode.HALF_UP)));
        return wrap(columns, List.of(row), totals, period);
    }

    private Map<String, Object> wrap(List<String> columns, List<Map<String, Object>> data,
                                     Map<String, Object> totals, Period period) {
        Map<String, Object> range = new LinkedHashMap<>();
        range.put("start", period.from() + " 00:00:00");
        range.put("end", period.toExclusive().minusSeconds(1) + "");
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("totals", totals);
        inner.put("data", data);
        inner.put("groups", List.of());
        inner.put("columns", columns);
        inner.put("range", range);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("data", inner);
        payload.put("key", UUID.randomUUID().toString());
        payload.put("completed", true);
        return payload;
    }

    private Map<String, Object> emptyPayload(LocalDate start, LocalDate end) {
        return wrap(List.of("Name"), List.of(), Map.of(),
                new Period(start.atStartOfDay(), end.plusDays(1).atStartOfDay()));
    }

    private static void fillEmptyBuckets(Map<String, BigDecimal> buckets, Period period, Grain grain) {
        LocalDate d = period.from().toLocalDate();
        LocalDate end = period.toExclusive().toLocalDate();
        while (!d.isAfter(end.minusDays(1))) {
            buckets.putIfAbsent(columnLabel(d, grain), BigDecimal.ZERO);
            d = switch (grain) {
                case DAY -> d.plusDays(1);
                case WEEK -> d.plusWeeks(1);
                case MONTH -> d.plusMonths(1);
            };
        }
        Map<String, BigDecimal> ordered = new LinkedHashMap<>();
        buckets.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> ordered.put(e.getKey(), e.getValue()));
        buckets.clear();
        buckets.putAll(ordered);
    }

    private static String columnLabel(LocalDate d, Grain grain) {
        return switch (grain) {
            case DAY -> d.toString();
            case WEEK -> {
                WeekFields wf = WeekFields.ISO;
                yield d.get(wf.weekBasedYear()) + " " + String.format("%02d", d.get(wf.weekOfWeekBasedYear()));
            }
            case MONTH -> YearMonth.from(d).format(DateTimeFormatter.ofPattern("yyyy-MM"));
        };
    }

    /**
     * Bind a civil date as {@code yyyy-MM-dd}. {@code java.sql.Date} plus
     * {@code serverTimezone=UTC} shifts the value to the previous day on this host.
     */
    private static String sqlDate(LocalDate day) {
        return day.toString();
    }

    private static LocalDate toLocalDate(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof java.sql.Date d) {
            return d.toLocalDate();
        }
        if (raw instanceof Timestamp ts) {
            return ts.toLocalDateTime().toLocalDate();
        }
        if (raw instanceof LocalDate d) {
            return d;
        }
        return LocalDate.parse(raw.toString().substring(0, 10));
    }

    public static BigDecimal toDecimal(Object raw) {
        if (raw == null) {
            return BigDecimal.ZERO;
        }
        if (raw instanceof BigDecimal bd) {
            return bd;
        }
        if (raw instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        try {
            return new BigDecimal(raw.toString());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }
}
