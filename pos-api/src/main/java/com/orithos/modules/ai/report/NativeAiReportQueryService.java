package com.orithos.modules.ai.report;

import com.orithos.modules.report.ReportQueryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** Executes fixed AI report templates against the tenant's Orithos read-only views. */
@Service
public class NativeAiReportQueryService {

    private static final Logger log = LoggerFactory.getLogger(NativeAiReportQueryService.class);
    private static final int MAX_LIST_ROWS = 50;
    private static final int MAX_CATALOG_ROWS = 10_000;
    static final long TEMPLATE_CACHE_TTL_MILLIS = 5_000;
    static final long CATALOG_CACHE_TTL_MILLIS = 15_000;
    private static final int MAX_TEMPLATE_CACHE_ENTRIES = 512;
    private static final int MAX_CATALOG_CACHE_ENTRIES = 64;

    private final AiReportDataSourceRegistry dataSources;
    private final ReportTemplateRegistry templates;
    private final ReportQueryService reportQueryService;
    private final LongSupplier currentTimeMillis;
    private final ConcurrentHashMap<QueryCacheKey, CachedResult> templateCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<CatalogCacheKey, CachedCatalog> catalogCache = new ConcurrentHashMap<>();

    @Autowired
    public NativeAiReportQueryService(AiReportDataSourceRegistry dataSources,
                                      ReportTemplateRegistry templates,
                                      ReportQueryService reportQueryService) {
        this(dataSources, templates, reportQueryService, System::currentTimeMillis);
    }

    public ReportQueryService.PurchaseOrderCounts purchaseOrderCounts(long vendorId, long outletId) {
        return reportQueryService.purchaseOrderCounts(vendorId, outletId);
    }

    NativeAiReportQueryService(AiReportDataSourceRegistry dataSources,
                               ReportTemplateRegistry templates,
                               ReportQueryService reportQueryService,
                               LongSupplier currentTimeMillis) {
        this.dataSources = dataSources;
        this.templates = templates;
        this.reportQueryService = reportQueryService;
        this.currentTimeMillis = currentTimeMillis;
    }

    public Result query(TenantContext tenant, String intent, Map<String, String> slots,
                        ReportPeriodResolver.Window window) {
        if (tenant == null || tenant.requireOutletId() == null) return Result.fail("NO_OUTLET");
        if (!tenant.canQueryReport()) return Result.fail("NO_PERMISSION");
        if ("report_stock_value".equals(intent) && !tenant.canQueryCost()) {
            return Result.fail("NO_COST_PERMISSION");
        }
        if (ReportTemplateRegistry.PRODUCT_PROFIT_INTENTS.contains(intent) && !tenant.canQueryCost()) {
            return Result.fail("NO_COST_PERMISSION");
        }
        if ("report_cost_coverage".equals(intent) && !tenant.canQueryCost()) {
            return Result.fail("NO_COST_PERMISSION");
        }
        if ("report_customer_owing_summary".equals(intent) && !tenant.canViewCustomers()) {
            return Result.fail("NO_CUSTOMER_PERMISSION");
        }
        if (!ReportTemplateRegistry.TEMPLATE_INTENTS.contains(intent)) {
            return Result.fail("UNKNOWN_TEMPLATE");
        }

        try {
            if (ReportTemplateRegistry.PRODUCT_PROFIT_INTENTS.contains(intent)) {
                int limit = 5;
                try {
                    if (slots != null && slots.get("limit") != null && !slots.get("limit").isBlank()) {
                        limit = Math.max(1, Math.min(20, Integer.parseInt(slots.get("limit").trim())));
                    }
                } catch (NumberFormatException ignored) {
                    limit = 5;
                }
                ReportQueryService.ProductProfitResult profit = reportQueryService.productGrossProfit(
                        tenant.vendorId(), tenant.requireOutletId(), window.from().toLocalDate(),
                        window.toExclusive().minusNanos(1).toLocalDate(),
                        slots == null ? null : slots.get("category"), limit,
                        "report_top_product_margin".equals(intent));
                return Result.ok(profit.rows(), profit.dataAsOf(), AiReportDataSourceRegistry.DATA_SOURCE_NAME);
            }
            if ("report_payment_mix".equals(intent)) {
                ReportQueryService.PaymentMixResult mix = reportQueryService.paymentMix(
                        tenant.vendorId(), tenant.requireOutletId(), window.from().toLocalDate(),
                        window.toExclusive().minusNanos(1).toLocalDate());
                if (mix.rows().isEmpty()) {
                    return Result.ok(mix.rows(), mix.dataAsOf(), AiReportDataSourceRegistry.DATA_SOURCE_NAME);
                }
                Map<String, Object> overview = reportQueryService.nativeOverview(tenant.vendorId(),
                        tenant.requireOutletId(), window.from().toLocalDate(),
                        window.toExclusive().minusNanos(1).toLocalDate());
                BigDecimal ledgerSales = ReportQueryService.toDecimal(overview.get("revenue"));
                BigDecimal unreconciled = ledgerSales.subtract(mix.total()).setScale(2, java.math.RoundingMode.HALF_UP);
                boolean reconciled = unreconciled.abs().compareTo(new BigDecimal("0.01")) <= 0;
                List<Map<String, Object>> rows = new java.util.ArrayList<>();
                for (Map<String, Object> row : mix.rows()) {
                    Map<String, Object> copy = new LinkedHashMap<>(row);
                    copy.put("ledgerSalesInclGst", ledgerSales.setScale(2, java.math.RoundingMode.HALF_UP));
                    copy.put("unreconciledAmount", unreconciled);
                    copy.put("reportDataStatus", reconciled ? "available" : "incomplete");
                    rows.add(copy);
                }
                return Result.ok(rows, mix.dataAsOf(), AiReportDataSourceRegistry.DATA_SOURCE_NAME);
            }
            if ("report_register_closures".equals(intent)) {
                ReportQueryService.RegisterClosureResult closures = reportQueryService.registerClosures(
                        tenant.vendorId(), tenant.requireOutletId(), window.from().toLocalDate(),
                        window.toExclusive().minusNanos(1).toLocalDate());
                return Result.ok(closures.rows(), closures.dataAsOf(), AiReportDataSourceRegistry.DATA_SOURCE_NAME);
            }
            if ("report_inventory_health".equals(intent)) {
                ReportQueryService.InventoryHealthResult health = reportQueryService.inventoryHealth(
                        tenant.vendorId(), tenant.requireOutletId());
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("trackedSkus", health.trackedSkus());
                row.put("positiveSkus", health.positiveSkus());
                row.put("negativeSkus", health.negativeSkus());
                row.put("zeroRecordedSkus", health.zeroRecordedSkus());
                row.put("missingInventoryRows", health.missingInventoryRows());
                row.put("positiveUnits", health.positiveUnits());
                row.put("negativeUnits", health.negativeUnits());
                row.put("reportDataStatus", health.missingInventoryRows() > 0 ? "incomplete" : "available");
                return Result.ok(List.of(row), health.dataAsOf(), AiReportDataSourceRegistry.DATA_SOURCE_NAME);
            }
            if ("report_cost_coverage".equals(intent)) {
                ReportQueryService.CostCoverage coverage = reportQueryService.costCoverage(
                        tenant.requireOutletId());
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("activeTracked", coverage.activeTracked());
                row.put("withCost", coverage.withCost());
                row.put("missingCost", coverage.missingCost());
                row.put("coveragePercent", coverage.coveragePercent());
                row.put("missingProducts", coverage.missingProducts());
                row.put("reportDataStatus", "available");
                return Result.ok(List.of(row), coverage.dataAsOf(), AiReportDataSourceRegistry.DATA_SOURCE_NAME);
            }
            if ("report_sales_by_day".equals(intent)) {
                if (slots != null && ((slots.get("category") != null && !slots.get("category").isBlank())
                        || (slots.get("product_id") != null && !slots.get("product_id").isBlank())
                        || (slots.get("product_name") != null && !slots.get("product_name").isBlank()))) {
                    return Result.fail("NATIVE_REPORT_UNSUPPORTED");
                }
                Map<String, Object> overview = reportQueryService.nativeOverview(tenant.vendorId(),
                        tenant.requireOutletId(), window.from().toLocalDate(),
                        window.toExclusive().minusNanos(1).toLocalDate());
                if (!(overview.get("dailyTrend") instanceof List<?> source)) {
                    return Result.fail("NATIVE_REPORT_UNAVAILABLE");
                }
                List<Map<String, Object>> rows = new ArrayList<>();
                for (Object value : source) {
                    if (value instanceof Map<?, ?> map) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        // Revenue-only report: do not carry costAvailable/profit
                        // fields from the overview, or an unrelated historical
                        // cost gap would mark otherwise complete sales days as
                        // incomplete.
                        row.put("date", map.get("date"));
                        row.put("revenue", map.get("revenue"));
                        row.put("salesAmount", map.get("salesAmount"));
                        row.put("refundAmount", map.get("refundAmount"));
                        row.put("refundTransactions", map.get("refundTransactions"));
                        row.put("transaction_count", map.get("transaction_count"));
                        row.put("discount", map.get("discount"));
                        rows.add(row);
                    }
                }
                return Result.ok(rows, null, AiReportDataSourceRegistry.DATA_SOURCE_NAME);
            }
            if ("report_purchase_summary".equals(intent)) {
                Map<String, Object> report = reportQueryService.nativePurchaseReport(
                        tenant.vendorId(), tenant.requireOutletId(), window.from().toLocalDate(),
                        window.toExclusive().minusNanos(1).toLocalDate(), "supplier");
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> sourceRows = report.get("rows") instanceof List<?> list
                        ? (List<Map<String, Object>>) list : List.of();
                @SuppressWarnings("unchecked")
                Map<String, Object> totals = report.get("totals") instanceof Map<?, ?> map
                        ? (Map<String, Object>) map : Map.of();
                List<Map<String, Object>> rows = new ArrayList<>();
                for (Map<String, Object> source : sourceRows) {
                    Map<String, Object> row = new LinkedHashMap<>(source);
                    row.put("purchaseTotalCost", totals.get("totalCost"));
                    row.put("purchaseTotalOrders", totals.get("orderCount"));
                    row.put("feesAvailable", report.get("feesAvailable"));
                    row.put("freightAvailable", report.get("freightAvailable"));
                    row.put("supplierCount", sourceRows.size());
                    rows.add(row);
                }
                java.time.Instant asOf = reportQueryService.purchaseDataAsOf(tenant.requireOutletId());
                return Result.ok(rows, asOf == null ? null : asOf.toString(),
                        AiReportDataSourceRegistry.DATA_SOURCE_NAME);
            }
            if ("report_customer_owing_summary".equals(intent)) {
                ReportQueryService.CustomerOwingSummary summary = reportQueryService.customerOwingSummary(
                        tenant.requireOutletId());
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("customerCount", summary.customerCount());
                row.put("positiveOwingCustomers", summary.positiveOwingCustomers());
                row.put("negativeBalanceCustomers", summary.negativeBalanceCustomers());
                row.put("positiveOwingTotal", summary.positiveOwingTotal());
                row.put("negativeBalanceTotal", summary.negativeBalanceTotal());
                row.put("reportDataStatus", "available");
                return Result.ok(List.of(row), null, AiReportDataSourceRegistry.DATA_SOURCE_NAME);
            }
            if ("report_sales_adjustments".equals(intent)) {
                Map<String, Object> overview = reportQueryService.nativeOverview(tenant.vendorId(),
                        tenant.requireOutletId(), window.from().toLocalDate(),
                        window.toExclusive().minusNanos(1).toLocalDate());
                String status = stringValue(overview.get("reportDataStatus"));
                if (status == null) status = "incomplete";
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("netSalesInclGst", overview.get("revenue"));
                row.put("grossSales", overview.get("grossSales"));
                row.put("refunds", overview.get("refunds"));
                row.put("refundTransactions", overview.get("refundTransactions"));
                row.put("discount", overview.get("discount"));
                row.put("transactions", overview.get("transactions"));
                row.put("reportDataStatus", "unavailable".equals(status) ? "unavailable" : "available");
                return Result.ok(List.of(row), stringValue(overview.get("dataAsOf")),
                        stringValue(overview.get("dataSource")));
            }
            if ("report_aov".equals(intent)) {
                Map<String, Object> overview = reportQueryService.nativeOverview(tenant.vendorId(),
                        tenant.requireOutletId(), window.from().toLocalDate(),
                        window.toExclusive().minusNanos(1).toLocalDate());
                Object transactionValue = overview.get("transactions");
                Object averageSale = overview.get("averageSale");
                Object grossSales = overview.get("grossSales");
                if (!(transactionValue instanceof Number) || grossSales == null) {
                    return Result.fail("AUTHORITATIVE_REPORT_INCOMPLETE");
                }
                var transactions = ReportQueryService.toDecimal(transactionValue);
                if (transactions.signum() < 0) {
                    return Result.fail("AUTHORITATIVE_REPORT_INCOMPLETE");
                }
                if (transactions.signum() == 0) {
                    return Result.ok(List.of(), null, stringValue(overview.get("dataSource")));
                }
                if (averageSale == null) {
                    return Result.fail("AUTHORITATIVE_REPORT_INCOMPLETE");
                }
                return Result.ok(List.of(Map.of(
                        "aov", averageSale,
                        "tickets", transactionValue,
                        "sales", grossSales)), stringValue(overview.get("dataAsOf")),
                        stringValue(overview.get("dataSource")));
            }
            if ("report_stock_summary".equals(intent)) {
                Map<String, Object> overview = reportQueryService.nativeOverview(tenant.vendorId(),
                        tenant.requireOutletId(), window.from().toLocalDate(),
                        window.toExclusive().minusNanos(1).toLocalDate());
                if (!Boolean.TRUE.equals(overview.get("inventoryAvailable"))
                        || !(overview.get("inventoryUnits") instanceof Number)
                        || !(overview.get("inventorySkuCount") instanceof Number)
                        || !(overview.get("inventoryPositiveSkuCount") instanceof Number)
                        || !(overview.get("negativeStockProducts") instanceof Number)) {
                    return Result.fail("AUTHORITATIVE_REPORT_INCOMPLETE");
                }
                return Result.ok(List.of(Map.of(
                        "positiveUnits", overview.get("inventoryUnits"),
                        "positiveSkus", overview.get("inventoryPositiveSkuCount"),
                        "negativeSkus", overview.get("negativeStockProducts"),
                        "totalSkus", overview.get("inventorySkuCount"),
                        "dataSource", stringValue(overview.get("dataSource")))),
                        null, stringValue(overview.get("dataSource")));
            }
            ReportTemplateRegistry.BoundSql bound = templates.bind(intent, tenant, slots, window);
            if (bound.error() != null) return Result.fail(bound.error());
            QueryCacheKey key = QueryCacheKey.of(tenant, intent, slots, window);
            long now = currentTimeMillis.getAsLong();
            CachedResult cached = templateCache.get(key);
            if (cached != null && cached.expiresAtMillis() > now) return cached.result();
            if (cached != null) templateCache.remove(key, cached);
            List<Map<String, Object>> rows = dataSources.jdbc(tenant.requireOutletId())
                    .queryForList(bound.sql(), bound.params().toArray());
            Result result = Result.ok(rows, null, AiReportDataSourceRegistry.DATA_SOURCE_NAME);
            if (templateCache.size() >= MAX_TEMPLATE_CACHE_ENTRIES) templateCache.clear();
            templateCache.put(key, CachedResult.of(result,
                    currentTimeMillis.getAsLong() + TEMPLATE_CACHE_TTL_MILLIS));
            return result;
        } catch (DataAccessException | IllegalStateException e) {
            log.warn("AI report query failed intent={} outlet={} type={} message={}",
                    intent, tenant.requireOutletId(), e.getClass().getSimpleName(), e.getMessage());
            return Result.fail("NATIVE_REPORT_UNAVAILABLE");
        }
    }

    public ProductCountResult countSellableProducts(TenantContext tenant) {
        String error = validateCatalogTenant(tenant);
        if (error != null) return ProductCountResult.fail(error);
        try {
            // Same outlet-scoped catalogue population as GET /api/products (all
            // non-deleted catalogue-confirmed products). The Products page header
            // reports the full total; "sellable" is the ACTIVE subset of that same
            // total, so the assistant can state both without a second definition.
            Map<String, Object> counts = dataSources.jdbc(tenant.requireOutletId()).queryForMap(
                    "SELECT COUNT(*) AS total, COUNT(*) FILTER (WHERE status = 'ACTIVE') AS active "
                            + "FROM ai_rpt_product_count WHERE outlet_id = ?",
                    tenant.requireOutletId());
            int total = counts.get("total") instanceof Number n ? n.intValue() : 0;
            int active = counts.get("active") instanceof Number n ? n.intValue() : 0;
            return ProductCountResult.ok(active, total);
        } catch (DataAccessException | IllegalStateException e) {
            log.warn("AI report query failed query=product_count outlet={} type={} message={}",
                    tenant.requireOutletId(), e.getClass().getSimpleName(), e.getMessage());
            return ProductCountResult.fail("NATIVE_REPORT_UNAVAILABLE");
        }
    }

    public ProductSearchResult searchProducts(TenantContext tenant, String query, int limit) {
        String error = validateCatalogTenant(tenant);
        if (error != null) return ProductSearchResult.fail(error);
        if (query == null || query.isBlank()) return ProductSearchResult.fail("NEED_PRODUCT");
        try {
            long outletId = tenant.requireOutletId();
            int rowLimit = Math.max(1, Math.min(limit <= 0 ? 8 : limit, MAX_LIST_ROWS));
            // Renderers collapse runs of spaces in legacy Shopfront names. Use
            // the same name shape for product resolution so a name copied from
            // an answer still resolves to the catalogue row.
            String term = query.trim().replaceAll("\\s+", " ");
            String match = "%" + term + "%";
            var jdbc = dataSources.jdbc(outletId);
            List<Map<String, Object>> candidates = jdbc.queryForList("""
                    SELECT p.id, p.name
                    FROM ai_rpt_product_count p
                    WHERE p.outlet_id = ? AND p.status = 'ACTIVE'
                      AND regexp_replace(p.name, '[[:space:]]+', ' ', 'g') ILIKE ?
                    ORDER BY p.name, p.id
                    LIMIT ?
                    """, outletId, match, rowLimit);
            if (candidates.isEmpty()) {
                String singularTerm = singularizeFinalPlural(term);
                if (singularTerm != null) {
                    candidates = jdbc.queryForList("""
                            SELECT p.id, p.name
                            FROM ai_rpt_product_count p
                            WHERE p.outlet_id = ? AND p.status = 'ACTIVE'
                              AND regexp_replace(p.name, '[[:space:]]+', ' ', 'g') ILIKE ?
                            ORDER BY p.name, p.id
                            LIMIT ?
                            """, outletId, "%" + singularTerm + "%", rowLimit);
                }
            }

            String barcodePredicate = term.matches("\\d{6,14}") ? "b.code = ?" : "b.code ILIKE ?";
            List<Map<String, Object>> barcodeCandidates = jdbc.queryForList("""
                    SELECT p.id, p.name
                    FROM ai_rpt_product_barcode b
                    JOIN ai_rpt_product_count p ON p.id = b.product_id AND p.outlet_id = b.outlet_id
                    WHERE b.outlet_id = ? AND %s AND p.status = 'ACTIVE'
                    ORDER BY p.name, p.id
                    LIMIT ?
                    """.formatted(barcodePredicate), outletId,
                    term.matches("\\d{6,14}") ? term : match, rowLimit);

            Map<Long, String> matchedProducts = new LinkedHashMap<>();
            addProductCandidates(matchedProducts, candidates);
            addProductCandidates(matchedProducts, barcodeCandidates);
            List<Map.Entry<Long, String>> selected = matchedProducts.entrySet().stream()
                    .sorted(Map.Entry.<Long, String>comparingByValue(String.CASE_INSENSITIVE_ORDER)
                            .thenComparingLong(Map.Entry::getKey))
                    .limit(rowLimit)
                    .toList();
            if (selected.isEmpty()) return ProductSearchResult.ok(List.of());

            List<Object> detailParams = new ArrayList<>();
            detailParams.add(outletId);
            selected.forEach(entry -> detailParams.add(entry.getKey()));
            String idPlaceholders = String.join(",", java.util.Collections.nCopies(selected.size(), "?"));
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT p.id, p.name, p.barcode, p.list_price,
                           COALESCE(i.quantity, 0) AS quantity
                    FROM ai_rpt_product p
                    LEFT JOIN ai_rpt_inventory i ON i.product_id = p.id AND i.outlet_id = p.outlet_id
                    WHERE p.outlet_id = ? AND p.status = 'ACTIVE' AND p.id IN (%s)
                    ORDER BY p.name, p.id
                    """.formatted(idPlaceholders), detailParams.toArray());
            return ProductSearchResult.ok(rows);
        } catch (DataAccessException | IllegalStateException e) {
            log.warn("AI report query failed query=product_lookup outlet={} type={} message={}",
                    tenant.requireOutletId(), e.getClass().getSimpleName(), e.getMessage());
            return ProductSearchResult.fail("NATIVE_REPORT_UNAVAILABLE");
        }
    }

    /**
     * Resolve a product's identity - id/SKU code, barcode, or name - to the store's
     * catalogue row, including inactive products, so "what is X" and "compare X and Y"
     * can be answered from verified data instead of a fabricated meaning. Read-only.
     */
    public ProductSearchResult lookupProduct(TenantContext tenant, String query) {
        String error = validateCatalogTenant(tenant);
        if (error != null) return ProductSearchResult.fail(error);
        if (query == null || query.isBlank()) return ProductSearchResult.fail("NEED_PRODUCT");
        try {
            long outletId = tenant.requireOutletId();
            int rowLimit = 8;
            String term = query.trim().replaceAll("\\s+", " ");
            var jdbc = dataSources.jdbc(outletId);
            List<Map<String, Object>> rows = List.of();
            if (term.matches("\\d{1,18}")) {
                rows = jdbc.queryForList("""
                        SELECT p.id, p.name, p.status, p.category_name, p.list_price, p.barcode,
                               COALESCE(i.quantity, 0) AS quantity
                        FROM ai_rpt_product p
                        LEFT JOIN ai_rpt_inventory i ON i.product_id = p.id AND i.outlet_id = p.outlet_id
                        WHERE p.outlet_id = ? AND p.id = ?
                        LIMIT 1
                        """, outletId, Long.parseLong(term));
            }
            if (rows.isEmpty()) {
                rows = jdbc.queryForList("""
                        SELECT DISTINCT ON (p.id) p.id, p.name, p.status, p.category_name, p.list_price, p.barcode,
                               COALESCE(i.quantity, 0) AS quantity
                        FROM ai_rpt_product_barcode b
                        JOIN ai_rpt_product p ON p.id = b.product_id AND p.outlet_id = b.outlet_id
                        LEFT JOIN ai_rpt_inventory i ON i.product_id = p.id AND i.outlet_id = p.outlet_id
                        WHERE b.outlet_id = ? AND b.code = ?
                        ORDER BY p.id, p.name
                        LIMIT ?
                        """, outletId, term, rowLimit);
            }
            if (rows.isEmpty()) {
                rows = jdbc.queryForList("""
                        SELECT p.id, p.name, p.status, p.category_name, p.list_price, p.barcode,
                               COALESCE(i.quantity, 0) AS quantity
                        FROM ai_rpt_product p
                        LEFT JOIN ai_rpt_inventory i ON i.product_id = p.id AND i.outlet_id = p.outlet_id
                        WHERE p.outlet_id = ?
                          AND regexp_replace(p.name, '[[:space:]]+', ' ', 'g') ILIKE ?
                        ORDER BY CASE WHEN p.status = 'ACTIVE' THEN 0 ELSE 1 END, p.name, p.id
                        LIMIT ?
                        """, outletId, "%" + term + "%", rowLimit);
            }
            return ProductSearchResult.ok(rows);
        } catch (DataAccessException | IllegalStateException e) {
            log.warn("AI report query failed query=product_search outlet={} type={} message={}",
                    tenant.requireOutletId(), e.getClass().getSimpleName(), e.getMessage());
            return ProductSearchResult.fail("NATIVE_REPORT_UNAVAILABLE");
        }
    }

    private static void addProductCandidates(Map<Long, String> target, List<Map<String, Object>> rows) {
        for (Map<String, Object> row : rows) {
            if (row.get("id") instanceof Number id && id.longValue() > 0) {
                String name = row.get("name") == null ? "" : row.get("name").toString();
                target.putIfAbsent(id.longValue(), name);
            }
        }
    }

    private static String singularizeFinalPlural(String term) {
        String normalized = term.trim();
        String lower = normalized.toLowerCase(java.util.Locale.ROOT);
        if (normalized.length() < 4 || !lower.endsWith("s") || lower.endsWith("ss")) return null;
        int lastSpace = normalized.lastIndexOf(' ');
        int finalWordLength = normalized.length() - lastSpace - 1;
        return finalWordLength >= 4 ? normalized.substring(0, normalized.length() - 1) : null;
    }

    public ProductCatalogResult listRecommendationProducts(TenantContext tenant) {
        String error = validateRecommendationTenant(tenant);
        if (error != null) return ProductCatalogResult.fail(error);
        long now = currentTimeMillis.getAsLong();
        catalogCache.entrySet().removeIf(entry -> entry.getValue().expiresAtMillis() <= now);
        CatalogCacheKey key = new CatalogCacheKey(tenant.vendorId(), tenant.requireOutletId());
        CachedCatalog cached = catalogCache.get(key);
        if (cached != null && cached.expiresAtMillis() > now) return cached.result();
        if (cached != null) catalogCache.remove(key, cached);
        if (catalogCache.size() >= MAX_CATALOG_CACHE_ENTRIES) catalogCache.clear();

        CachedCatalog loaded = catalogCache.computeIfAbsent(key, ignored -> {
            try {
                // Stock is selected, not required: recommendations prefer what the
                // store can sell today and mark anything it cannot. In-stock rows
                // sort first so the row limit never hides a sellable product.
                List<Map<String, Object>> rows = dataSources.jdbc(tenant.requireOutletId()).queryForList("""
                        SELECT p.id, p.name, p.list_price, p.list_price AS sell_price,
                               p.sale_quantity, COALESCE(i.quantity, 0) AS quantity,
                               COALESCE(p.category_name, '') AS category
                        FROM ai_rpt_product p
                        LEFT JOIN ai_rpt_inventory i ON i.product_id = p.id AND i.outlet_id = p.outlet_id
                        WHERE p.outlet_id = ? AND p.status = 'ACTIVE'
                          AND p.list_price > 0 AND p.sale_quantity > 0
                        ORDER BY (COALESCE(i.quantity, 0) >= p.sale_quantity) DESC, p.name, p.id
                        LIMIT ?
                        """, tenant.requireOutletId(), MAX_CATALOG_ROWS);
                ProductCatalogResult result = ProductCatalogResult.ok(List.copyOf(rows));
                return new CachedCatalog(result, currentTimeMillis.getAsLong() + CATALOG_CACHE_TTL_MILLIS);
            } catch (DataAccessException | IllegalStateException e) {
                return null;
            }
        });
        return loaded == null ? ProductCatalogResult.fail("NATIVE_REPORT_UNAVAILABLE") : loaded.result();
    }

    /**
     * Coverage of the link between completed sales and customer accounts.
     * Buyer headcounts and customer purchase rankings are only meaningful when
     * this link is present; anonymous sale rows cannot be attributed to a
     * person.  Read-only and scoped to the authenticated outlet.
     */
    public CustomerLinkageResult customerLinkageStats(TenantContext tenant) {
        if (tenant == null || tenant.requireOutletId() == null) return CustomerLinkageResult.fail("NO_OUTLET");
        if (!tenant.canQueryReport()) return CustomerLinkageResult.fail("NO_PERMISSION");
        try {
            Map<String, Object> row = dataSources.jdbc(tenant.requireOutletId()).queryForMap(
                    "SELECT COUNT(*)::bigint AS completed_sales, "
                            + "COUNT(customer_id)::bigint AS linked_sales "
                            + "FROM ai_rpt_customer_sale WHERE outlet_id = ?",
                    tenant.requireOutletId());
            long completed = numberValue(row, "completed_sales", "completedSales");
            long linked = numberValue(row, "linked_sales", "linkedSales");
            if (completed < 0 || linked < 0 || linked > completed) {
                return CustomerLinkageResult.fail("CUSTOMER_LINKAGE_INCOMPLETE");
            }
            return CustomerLinkageResult.ok(completed, linked);
        } catch (DataAccessException | IllegalStateException e) {
            log.warn("AI report query failed query=customer_linkage outlet={} type={} message={}",
                    tenant.requireOutletId(), e.getClass().getSimpleName(), e.getMessage());
            return CustomerLinkageResult.fail("NATIVE_REPORT_UNAVAILABLE");
        }
    }

    private static long numberValue(Map<String, Object> row, String first, String second) {
        Object value = row.get(first) != null ? row.get(first) : row.get(second);
        return value instanceof Number number ? number.longValue() : 0L;
    }

    public ProductCatalogResult searchPriceProducts(TenantContext tenant, BigDecimal threshold,
                                                     boolean lowerBound, String categoryToken) {
        String error = validateCatalogTenant(tenant);
        if (error != null) return ProductCatalogResult.fail(error);
        if (threshold == null) return ProductCatalogResult.fail("INVALID_THRESHOLD");
        try {
            String comparator = lowerBound ? "<=" : ">=";
            String sql = """
                    SELECT p.id, p.name, p.list_price, COALESCE(i.quantity, 0) AS quantity,
                           COALESCE(p.category_name, '') AS category
                    FROM ai_rpt_product p
                    LEFT JOIN ai_rpt_inventory i ON i.product_id = p.id AND i.outlet_id = p.outlet_id
                    WHERE p.outlet_id = ? AND p.status = 'ACTIVE' AND p.list_price > 0
                      AND p.list_price %s ?
                    """.formatted(comparator);
            List<Object> params = new ArrayList<>(List.of(tenant.requireOutletId(), threshold));
            if (categoryToken != null && !categoryToken.isBlank()) {
                sql += " AND COALESCE(p.category_name, '') ILIKE ?";
                params.add("%" + categoryToken.trim() + "%");
            }
            sql += " ORDER BY p.list_price, p.name, p.id LIMIT 50";
            return ProductCatalogResult.ok(dataSources.jdbc(tenant.requireOutletId())
                    .queryForList(sql, params.toArray()));
        } catch (DataAccessException | IllegalStateException e) {
            log.warn("AI report query failed query=product_catalog outlet={} type={} message={}",
                    tenant.requireOutletId(), e.getClass().getSimpleName(), e.getMessage());
            return ProductCatalogResult.fail("NATIVE_REPORT_UNAVAILABLE");
        }
    }

    public ZoneId businessTimezone(TenantContext tenant) {
        return reportQueryService.zoneForVendor(tenant == null ? null : tenant.vendorId());
    }

    private static String validateCatalogTenant(TenantContext tenant) {
        if (tenant == null) return "NO_STORE";
        if (tenant.requireOutletId() == null) return "NO_OUTLET";
        return tenant.canQueryReport() ? null : "NO_PERMISSION";
    }

    /** Recommendations need the selling entitlement, not only report access. */
    private static String validateRecommendationTenant(TenantContext tenant) {
        if (tenant == null) return "NO_STORE";
        if (tenant.requireOutletId() == null) return "NO_OUTLET";
        return tenant.canQueryReport() || tenant.canRecommendProducts() ? null : "NO_PERMISSION";
    }

    private static String stringValue(Object value) {
        return value instanceof String text && !text.isBlank() ? text : null;
    }

    public record Result(List<Map<String, Object>> rows, String error, String dataAsOf, String dataSource) {
        public Result(List<Map<String, Object>> rows, String error) {
            this(rows, error, null, null);
        }

        public Result(List<Map<String, Object>> rows, String error, String dataAsOf) {
            this(rows, error, dataAsOf, null);
        }

        static Result ok(List<Map<String, Object>> rows) {
            return new Result(rows, null, null, AiReportDataSourceRegistry.DATA_SOURCE_NAME);
        }

        static Result ok(List<Map<String, Object>> rows, String dataAsOf) {
            return new Result(rows, null, dataAsOf, AiReportDataSourceRegistry.DATA_SOURCE_NAME);
        }

        static Result ok(List<Map<String, Object>> rows, String dataAsOf, String dataSource) {
            return new Result(rows, null, dataAsOf, dataSource);
        }

        static Result fail(String error) {
            return new Result(List.of(), error, null);
        }
    }

    private record QueryCacheKey(long vendorId, long outletId, String intent, Map<String, String> slots,
                                 java.time.LocalDateTime from, java.time.LocalDateTime toExclusive,
                                 boolean canQueryCost) {
        static QueryCacheKey of(TenantContext tenant, String intent, Map<String, String> slots,
                                ReportPeriodResolver.Window window) {
            Map<String, String> normalizedSlots = slots == null ? Map.of()
                    : Collections.unmodifiableMap(new TreeMap<>(slots));
            return new QueryCacheKey(tenant.vendorId(), tenant.requireOutletId(), intent, normalizedSlots,
                    window.from(), window.toExclusive(), tenant.canQueryCost());
        }
    }

    private record CachedResult(Result result, long expiresAtMillis) {
        static CachedResult of(Result result, long expiresAtMillis) {
            List<Map<String, Object>> rows = result.rows().stream()
                    .map(row -> Collections.unmodifiableMap(new LinkedHashMap<>(row)))
                    .toList();
            return new CachedResult(new Result(rows, result.error(), result.dataAsOf(), result.dataSource()),
                    expiresAtMillis);
        }
    }

    private record CatalogCacheKey(long vendorId, long outletId) {}
    private record CachedCatalog(ProductCatalogResult result, long expiresAtMillis) {}

    public record ProductCountResult(Integer count, Integer catalogueTotal, String error) {
        /** Backwards-compatible view for callers that only carry one count. */
        public ProductCountResult(Integer count, String error) {
            this(count, count, error);
        }
        static ProductCountResult ok(int count, int catalogueTotal) {
            return new ProductCountResult(count, catalogueTotal, null);
        }
        static ProductCountResult fail(String error) { return new ProductCountResult(null, null, error); }
    }

    public record ProductSearchResult(List<Map<String, Object>> rows, String error) {
        static ProductSearchResult ok(List<Map<String, Object>> rows) { return new ProductSearchResult(rows, null); }
        static ProductSearchResult fail(String error) { return new ProductSearchResult(List.of(), error); }
    }

    public record ProductCatalogResult(List<Map<String, Object>> rows, String error) {
        static ProductCatalogResult ok(List<Map<String, Object>> rows) { return new ProductCatalogResult(rows, null); }
        static ProductCatalogResult fail(String error) { return new ProductCatalogResult(List.of(), error); }
    }

    /**
     * Recent purchase orders for the authenticated store, newest first, using the Orders
     * page visibility (the tenant purchase views hide pre-mapping Shopfront duplicates).
     * {@code orderCount} is the page-visible total in the window (all statuses) and matches
     * the Orders page total for the same date filter; {@code cancelledOrderCount} is the
     * cancelled subset. Rows carry id, order_date, status, supplier_name, line_count and
     * total_cost for the newest orders in the window.
     */
    public RecentPurchaseOrders recentPurchaseOrders(TenantContext tenant, LocalDate from, LocalDate to) {
        String error = validateCatalogTenant(tenant);
        if (error != null) return RecentPurchaseOrders.fail(error);
        long outletId = tenant.requireOutletId();
        LocalDate end = to != null ? to : LocalDate.now(businessTimezone(tenant));
        LocalDate start = from != null ? from : end.minusDays(29);
        try {
            var jdbc = dataSources.jdbc(outletId);
            Map<String, Object> totals = jdbc.queryForMap("""
                    SELECT COUNT(DISTINCT po.id) AS orders,
                           COUNT(DISTINCT po.id) FILTER (WHERE po.status = 'CANCELLED') AS cancelled_orders,
                           COUNT(DISTINCT op.product_id) FILTER (WHERE po.status <> 'CANCELLED') AS products
                    FROM ai_rpt_purchase_order po
                    LEFT JOIN ai_rpt_purchase_order_item op ON op.order_id = po.id AND op.outlet_id = po.outlet_id
                    WHERE po.outlet_id = ? AND po.type = 'ORDER'
                      AND po.order_date IS NOT NULL
                      AND po.order_date >= CAST(? AS DATE) AND po.order_date <= CAST(? AS DATE)
                    """, outletId, start, end);
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT po.id, po.order_date, po.status, po.supplier_name,
                           po.line_count, po.total_cost
                    FROM ai_rpt_purchase_order po
                    WHERE po.outlet_id = ? AND po.type = 'ORDER'
                      AND po.order_date IS NOT NULL
                      AND po.order_date >= CAST(? AS DATE) AND po.order_date <= CAST(? AS DATE)
                    ORDER BY po.order_date DESC, po.id DESC
                    LIMIT ?
                    """, outletId, start, end, 5);
            long orders = totals.get("orders") instanceof Number n ? n.longValue() : 0L;
            long cancelled = totals.get("cancelled_orders") instanceof Number n ? n.longValue() : 0L;
            long products = totals.get("products") instanceof Number n ? n.longValue() : 0L;
            return new RecentPurchaseOrders(rows, orders, products, start, end, null, cancelled);
        } catch (DataAccessException | IllegalStateException e) {
            log.warn("AI purchase order query failed query=recent_purchase_orders outlet={} from={} to={} type={} message={}",
                    outletId, start, end, e.getClass().getSimpleName(), e.getMessage());
            return RecentPurchaseOrders.fail("NATIVE_REPORT_UNAVAILABLE");
        }
    }

    /**
     * Products bought in non-cancelled purchase orders in the window, with the latest
     * catalogue status and the current on-hand quantity. Quantity is the received
     * quantity when present, otherwise the ordered quantity.
     */
    public RecentPurchasedProducts recentPurchasedProducts(TenantContext tenant, LocalDate from, LocalDate to) {
        String error = validateCatalogTenant(tenant);
        if (error != null) return RecentPurchasedProducts.fail(error);
        long outletId = tenant.requireOutletId();
        LocalDate end = to != null ? to : LocalDate.now(businessTimezone(tenant));
        LocalDate start = from != null ? from : end.minusDays(29);
        try {
            var jdbc = dataSources.jdbc(outletId);
            Map<String, Object> totals = jdbc.queryForMap("""
                    SELECT COUNT(DISTINCT po.id) AS orders, COUNT(DISTINCT op.product_id) AS products
                    FROM ai_rpt_purchase_order po
                    JOIN ai_rpt_purchase_order_item op ON op.order_id = po.id AND op.outlet_id = po.outlet_id
                    WHERE po.outlet_id = ? AND po.type = 'ORDER'
                      AND po.status <> 'CANCELLED'
                      AND po.order_date IS NOT NULL
                      AND po.order_date >= CAST(? AS DATE) AND po.order_date <= CAST(? AS DATE)
                    """, outletId, start, end);
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT op.product_id,
                           COALESCE(MAX(p.name), MAX(op.supplier_code), 'Product #' || op.product_id) AS name,
                           COALESCE(MAX(p.status), 'NOT_IN_CATALOGUE') AS status,
                           COALESCE(MAX(p.category_name), '') AS category_name,
                           SUM(CASE WHEN op.received_quantity > 0 THEN op.received_quantity ELSE op.ordered_quantity END) AS quantity,
                           MAX(po.order_date) AS last_order_date,
                           COUNT(DISTINCT po.id) AS order_count,
                           string_agg(DISTINCT po.status, ',' ORDER BY po.status) AS order_statuses,
                           COALESCE(MAX(i.quantity), 0) AS quantity_on_hand
                    FROM ai_rpt_purchase_order_item op
                    JOIN ai_rpt_purchase_order po ON po.id = op.order_id AND po.outlet_id = op.outlet_id
                    LEFT JOIN ai_rpt_product p ON p.id = op.product_id AND p.outlet_id = op.outlet_id
                    LEFT JOIN ai_rpt_inventory i ON i.product_id = op.product_id AND i.outlet_id = op.outlet_id
                    WHERE op.outlet_id = ? AND po.type = 'ORDER'
                      AND po.status <> 'CANCELLED'
                      AND po.order_date IS NOT NULL
                      AND po.order_date >= CAST(? AS DATE) AND po.order_date <= CAST(? AS DATE)
                    GROUP BY op.product_id
                    ORDER BY MAX(po.order_date) DESC,
                             SUM(CASE WHEN op.received_quantity > 0 THEN op.received_quantity ELSE op.ordered_quantity END) DESC,
                             op.product_id
                    LIMIT ?
                    """, outletId, start, end, 8);
            long orders = totals.get("orders") instanceof Number n ? n.longValue() : 0L;
            long products = totals.get("products") instanceof Number n ? n.longValue() : 0L;
            return new RecentPurchasedProducts(rows, orders, products, start, end, null);
        } catch (DataAccessException | IllegalStateException e) {
            log.warn("AI purchase order query failed query=recent_purchased_products outlet={} from={} to={} type={} message={}",
                    outletId, start, end, e.getClass().getSimpleName(), e.getMessage());
            return RecentPurchasedProducts.fail("NATIVE_REPORT_UNAVAILABLE");
        }
    }

    public record RecentPurchaseOrders(List<Map<String, Object>> rows, long orderCount, long productCount,
                                       LocalDate from, LocalDate to, String error,
                                       long cancelledOrderCount) {
        /** Backward-compatible constructor for callers/tests that do not carry the cancelled subset. */
        public RecentPurchaseOrders(List<Map<String, Object>> rows, long orderCount, long productCount,
                                    LocalDate from, LocalDate to, String error) {
            this(rows, orderCount, productCount, from, to, error, 0L);
        }

        static RecentPurchaseOrders ok(List<Map<String, Object>> rows, long orderCount, long productCount,
                                       LocalDate from, LocalDate to) {
            return new RecentPurchaseOrders(rows, orderCount, productCount, from, to, null, 0L);
        }
        static RecentPurchaseOrders fail(String error) {
            return new RecentPurchaseOrders(List.of(), 0L, 0L, null, null, error, 0L);
        }
    }

    public record RecentPurchasedProducts(List<Map<String, Object>> rows, long orderCount, long productCount,
                                          LocalDate from, LocalDate to, String error) {
        static RecentPurchasedProducts ok(List<Map<String, Object>> rows, long orderCount, long productCount,
                                          LocalDate from, LocalDate to) {
            return new RecentPurchasedProducts(rows, orderCount, productCount, from, to, null);
        }
        static RecentPurchasedProducts fail(String error) {
            return new RecentPurchasedProducts(List.of(), 0L, 0L, null, null, error);
        }
    }

    public record CustomerLinkageResult(long completedSales, long linkedSales, String error) {
        static CustomerLinkageResult ok(long completedSales, long linkedSales) {
            return new CustomerLinkageResult(completedSales, linkedSales, null);
        }
        static CustomerLinkageResult fail(String error) {
            return new CustomerLinkageResult(0L, 0L, error);
        }
    }
}
