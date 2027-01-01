package com.orithos.modules.analytics;

import com.orithos.modules.report.ReportQueryService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Tenant-scoped analytics queries. Scope is always supplied by the controller
 * from the authenticated principal; the caller cannot choose a vendor or outlet.
 */
@Service
public class AnalyticsQueryService {

    private static final int MAX_RANGE_DAYS = 366;

    private final ReportQueryService reportQuery;

    public AnalyticsQueryService(ReportQueryService reportQuery) {
        this.reportQuery = reportQuery;
    }

    public AnalyticsDtos.OverviewResponse overview(
            long vendorId, long outletId, LocalDate from, LocalDate to, boolean comparePrevious) {
        validateRange(from, to);
        Map<String, Object> current = reportQuery.nativeOverview(vendorId, outletId, from, to);

        LocalDate previousFrom = null;
        LocalDate previousTo = null;
        Map<String, Object> previous = null;
        if (comparePrevious) {
            long days = ChronoUnit.DAYS.between(from, to) + 1;
            previousTo = from.minusDays(1);
            previousFrom = previousTo.minusDays(days - 1);
            previous = reportQuery.nativeOverview(vendorId, outletId, previousFrom, previousTo);
        }

        String timezone = string(current.get("timezone"));
        if (timezone == null || timezone.isBlank()) timezone = reportQuery.zoneForVendor(vendorId).getId();
        String status = status(current);
        boolean costAvailable = Boolean.TRUE.equals(current.get("costAvailable"));
        boolean taxAvailable = Boolean.TRUE.equals(current.get("taxAvailable"));

        Map<String, BigDecimal> currentValues = AnalyticsMetricEngine.summary(current);
        Map<String, BigDecimal> previousValues = previous == null
                ? Map.of() : AnalyticsMetricEngine.summary(previous);
        List<AnalyticsDtos.MetricValue> metrics = new ArrayList<>();
        for (AnalyticsMetricCatalog.MetricDefinition definition : AnalyticsMetricCatalog.DEFINITIONS) {
            BigDecimal value = currentValues.get(definition.key());
            BigDecimal previousValue = previousValues.get(definition.key());
            boolean available = value != null;
            BigDecimal change = available
                    && !AnalyticsMetricCatalog.UNIT_PERCENT.equals(definition.unit())
                    ? AnalyticsMetricEngine.changePct(value, previousValue) : null;
            metrics.add(new AnalyticsDtos.MetricValue(
                    definition.key(),
                    definition.definitionId(),
                    AnalyticsMetricCatalog.DEFINITION_VERSION,
                    definition.label(),
                    definition.description(),
                    definition.unit(),
                    value,
                    previousValue,
                    change,
                    available,
                    available ? null : unavailableReason(definition.key())));
        }

        List<AnalyticsDtos.DailySeriesPoint> series = new ArrayList<>();
        Object daily = current.get("dailyTrend");
        if (daily instanceof List<?> rows) {
            for (Object item : rows) {
                if (!(item instanceof Map<?, ?> rawRow)) continue;
                Map<String, Object> row = new LinkedHashMap<>();
                rawRow.forEach((key, value) -> row.put(String.valueOf(key), value));
                series.add(new AnalyticsDtos.DailySeriesPoint(
                        string(row.get("date")), AnalyticsMetricEngine.day(row)));
            }
        }

        List<AnalyticsDtos.ProductRanking> products = new ArrayList<>();
        Object topProducts = current.get("topProducts");
        if (topProducts instanceof List<?> rows) {
            for (Object item : rows) {
                if (!(item instanceof Map<?, ?> rawRow)) continue;
                Map<String, Object> row = new LinkedHashMap<>();
                rawRow.forEach((key, value) -> row.put(String.valueOf(key), value));
                products.add(new AnalyticsDtos.ProductRanking(
                        number(row.get("id")).longValue(),
                        string(row.getOrDefault("name", "Unknown product")),
                        money(row.get("revenue")),
                        number(row.get("quantity"))));
            }
        }

        List<String> issues = new ArrayList<>();
        if ("no_data".equals(status)) issues.add("no_sales");
        if (!costAvailable) issues.add("cost_incomplete");
        if (!taxAvailable) issues.add("tax_incomplete");
        if ("incomplete".equals(status) && costAvailable && taxAvailable) {
            issues.add("sales_breakdown_incomplete");
        }

        return new AnalyticsDtos.OverviewResponse(
                AnalyticsDtos.SCHEMA_VERSION,
                UUID.randomUUID().toString(),
                new AnalyticsDtos.Scope(outletId),
                new AnalyticsDtos.Period(from.toString(), to.toString(), timezone, "AUD"),
                previousFrom == null ? null : new AnalyticsDtos.Comparison(
                        previousFrom.toString(), previousTo.toString()),
                List.copyOf(metrics),
                List.copyOf(series),
                List.copyOf(products),
                inventory(current),
                new AnalyticsDtos.DataQuality(status, costAvailable, taxAvailable, List.copyOf(issues)),
                instantString(current.get("dataAsOf")),
                Instant.now().toString());
    }

    /**
     * Same query and authenticated scope as {@link #overview}, projected into
     * the versioned metric result and insight-envelope contract for renderers.
     */
    public AnalyticsContracts.InsightEnvelopeV1 insightOverview(
            long vendorId, long outletId, LocalDate from, LocalDate to, boolean comparePrevious) {
        return AnalyticsInsightPresenter.from(overview(vendorId, outletId, from, to, comparePrevious));
    }

    /**
     * Product profitability over the same authenticated scope and governed
     * period as the overview. The ranking uses the single cost-permissioned
     * product gross-profit query, so unknown cost or GST rows never become a
     * ranked winner. Store totals stay separate from the ranked candidate set.
     */
    public AnalyticsContracts.ProductResultV1 products(
            long vendorId, long outletId, LocalDate from, LocalDate to, int requestedLimit) {
        validateRange(from, to);
        int limit = Math.max(1, Math.min(requestedLimit, 20));
        AnalyticsDtos.OverviewResponse overview = overview(vendorId, outletId, from, to, false);
        ReportQueryService.ProductProfitResult profit = reportQuery.productGrossProfit(
                vendorId, outletId, from, to, null, limit, false);
        ReportQueryService.ProductProfitResult margin = reportQuery.productGrossProfit(
                vendorId, outletId, from, to, null, limit, true);

        boolean completeCoverage = profit.complete() && margin.complete();
        long missingCostLines = Math.max(profit.missingCostLines(), margin.missingCostLines());
        long missingTaxLines = Math.max(profit.missingTaxLines(), margin.missingTaxLines());
        long totalLines = Math.max(profit.totalLines(), margin.totalLines());
        // An eligible subset is still not a defensible ranking when the period
        // has any line without recorded cost or GST. Withhold all winners and
        // charts until coverage is complete; the governed store totals remain.
        List<AnalyticsContracts.ProductPerformance> topByProfit = completeCoverage
                ? productPerformance(profit.rows()) : List.of();
        List<AnalyticsContracts.ProductPerformance> topByMargin = completeCoverage
                ? productPerformance(margin.rows()) : List.of();
        List<AnalyticsDtos.MetricValue> metrics = overview.metrics().stream()
                .filter(metric -> Set.of(
                        AnalyticsMetricCatalog.NET_SALES,
                        AnalyticsMetricCatalog.COST,
                        AnalyticsMetricCatalog.GROSS_PROFIT,
                        AnalyticsMetricCatalog.GROSS_MARGIN).contains(metric.key()))
                .toList();

        return new AnalyticsContracts.ProductResultV1(
                AnalyticsContracts.PRODUCT_RESULT_SCHEMA,
                AnalyticsContracts.SCHEMA_VERSION,
                UUID.randomUUID().toString(),
                overview.scope(),
                overview.period(),
                metrics,
                topByProfit,
                topByMargin,
                productCharts(topByProfit, topByMargin),
                new AnalyticsContracts.ProductRankingQuality(
                        completeCoverage, missingCostLines, missingTaxLines, totalLines),
                productLimitations(missingCostLines, missingTaxLines, totalLines, completeCoverage, topByMargin),
                overview.dataAsOf(),
                profit.dataAsOf(),
                Instant.now().toString());
    }

    /**
     * Read-only drill-down from the Product Intelligence coverage warning to
     * the sale lines that withhold rankings. Summary counts always cover the
     * selected period and store; issue/product filters only narrow the lists.
     */
    public AnalyticsContracts.DataQualityResultV1 dataQuality(
            long vendorId, long outletId, LocalDate from, LocalDate to,
            String requestedIssue, Long productId, int requestedPage, int requestedPageSize) {
        validateRange(from, to);
        String issue = requestedIssue == null || requestedIssue.isBlank() ? "all" : requestedIssue.trim();
        if (!Set.of("all", "missingCost", "missingTax").contains(issue)) {
            throw new IllegalArgumentException("issue must be all, missingCost or missingTax.");
        }
        ReportQueryService.ProductDataQualityResult result = reportQuery.productDataQuality(
                vendorId, outletId, from, to, issue, productId, requestedPage, requestedPageSize);
        Map<String, Object> rawSummary = result.summary() == null ? Map.of() : result.summary();
        long missingCostLines = longCount(rawSummary.get("missing_cost_lines"));
        long missingTaxLines = longCount(rawSummary.get("missing_tax_lines"));
        long affectedLines = longCount(rawSummary.get("affected_lines"));
        boolean complete = missingCostLines == 0 && missingTaxLines == 0;

        List<AnalyticsContracts.ProductDataGap> products = new ArrayList<>();
        if (result.products() != null) {
            for (Map<String, Object> row : result.products()) {
                if (row == null || !(row.get("product_id") instanceof Number product)) continue;
                String name = string(row.get("name"));
                if (name == null || name.isBlank()) name = "Unknown product";
                products.add(new AnalyticsContracts.ProductDataGap(
                        product.longValue(),
                        name,
                        longCount(row.get("missing_cost_lines")),
                        longCount(row.get("missing_tax_lines")),
                        longCount(row.get("affected_lines")),
                        number(row.get("affected_units")),
                        money(row.get("known_affected_net_sales_ex_gst")),
                        money(row.get("known_affected_tax")),
                        dateString(row.get("first_business_date")),
                        dateString(row.get("last_business_date"))));
            }
        }

        List<AnalyticsContracts.DataQualityLine> lines = new ArrayList<>();
        if (result.lines() != null) {
            for (Map<String, Object> row : result.lines()) {
                if (row == null || !(row.get("sale_id") instanceof Number sale)
                        || !(row.get("sale_item_id") instanceof Number saleItem)
                        || !(row.get("product_id") instanceof Number product)) continue;
                Object rawCost = row.get("cost");
                Object rawTax = row.get("tax");
                List<String> issues = new ArrayList<>();
                if (rawCost == null || number(rawCost).compareTo(BigDecimal.ZERO) <= 0) {
                    issues.add("missingCost");
                }
                if (rawTax == null) issues.add("missingTax");
                String name = string(row.get("product_name"));
                if (name == null || name.isBlank()) name = "Unknown product";
                lines.add(new AnalyticsContracts.DataQualityLine(
                        sale.longValue(),
                        saleItem.longValue(),
                        product.longValue(),
                        name,
                        dateString(row.get("business_date")),
                        number(row.get("quantity")),
                        money(row.get("total_price")),
                        nullableMoney(rawTax),
                        nullableMoney(rawCost),
                        List.copyOf(issues),
                        string(row.get("source_system")),
                        string(row.get("sale_status")),
                        string(row.get("invoice_id")),
                        string(row.get("external_id"))));
            }
        }

        long totalLines = longCount(rawSummary.get("total_lines"));
        long affectedProducts = longCount(rawSummary.get("affected_products"));
        long totalRows = result.totalRows();
        int page = resultPage(requestedPage);
        int pageSize = resultPageSize(requestedPageSize);
        boolean hasMore = (long) page * pageSize + lines.size() < totalRows;
        List<String> limitations = List.of(
                "This audit matches the product ranking candidate set: reportable sales for inventory-tracked products with a resolved product identity.",
                "Summary counts cover the whole period and store. Issue and product filters only narrow the product and line lists.",
                "Amounts and quantities for an affected product include only lines matching the selected issue. Missing or non-positive cost is treated as a cost gap; missing GST is never inferred.",
                complete
                        ? "Recorded cost and GST coverage is complete for every candidate sale line in this period."
                        : "Rankings stay withheld while any candidate sale line has missing or non-positive recorded cost, or missing GST.");
        return new AnalyticsContracts.DataQualityResultV1(
                AnalyticsContracts.DATA_QUALITY_RESULT_SCHEMA,
                AnalyticsContracts.SCHEMA_VERSION,
                UUID.randomUUID().toString(),
                new AnalyticsDtos.Scope(outletId),
                new AnalyticsDtos.Period(from.toString(), to.toString(), result.timezone(), "AUD"),
                new AnalyticsContracts.DataQualitySummary(
                        complete,
                        totalLines,
                        affectedLines,
                        missingCostLines,
                        missingTaxLines,
                        affectedProducts),
                new AnalyticsContracts.DataQualityFilter(issue, productId),
                List.copyOf(products),
                List.copyOf(lines),
                new AnalyticsContracts.DataQualityPage(page, pageSize, totalRows, hasMore),
                limitations,
                result.dataAsOf(),
                Instant.now().toString());
    }

    private static int resultPage(int page) {
        if (page < 0 || page > 10000) {
            throw new IllegalArgumentException("page must be between 0 and 10000.");
        }
        return page;
    }

    private static int resultPageSize(int pageSize) {
        if (pageSize < 1 || pageSize > 50) {
            throw new IllegalArgumentException("pageSize must be between 1 and 50.");
        }
        return pageSize;
    }

    private static List<AnalyticsContracts.ChartSpec> productCharts(
            List<AnalyticsContracts.ProductPerformance> topByProfit,
            List<AnalyticsContracts.ProductPerformance> topByMargin) {
        List<AnalyticsContracts.ChartSpec> charts = new ArrayList<>();
        if (!topByProfit.isEmpty()) {
            List<AnalyticsContracts.ChartRow> rows = new ArrayList<>();
            for (AnalyticsContracts.ProductPerformance product : topByProfit) {
                Map<String, BigDecimal> values = new LinkedHashMap<>();
                values.put(AnalyticsMetricCatalog.GROSS_PROFIT, product.grossProfit());
                rows.add(new AnalyticsContracts.ChartRow(
                        String.valueOf(product.id()), product.name(), Collections.unmodifiableMap(values)));
            }
            charts.add(new AnalyticsContracts.ChartSpec(
                    "product-gross-profit", AnalyticsContracts.CHART_RANKING,
                    "Top products by gross profit", "product", AnalyticsMetricCatalog.UNIT_CURRENCY,
                    List.of(new AnalyticsContracts.ChartSeries(
                            AnalyticsMetricCatalog.GROSS_PROFIT, "Gross profit (ex GST)")),
                    List.copyOf(rows)));
        }
        if (!topByMargin.isEmpty()) {
            List<AnalyticsContracts.ChartRow> rows = new ArrayList<>();
            for (AnalyticsContracts.ProductPerformance product : topByMargin) {
                if (product.grossMarginPct() == null) continue;
                Map<String, BigDecimal> values = new LinkedHashMap<>();
                values.put(AnalyticsMetricCatalog.GROSS_MARGIN, product.grossMarginPct());
                rows.add(new AnalyticsContracts.ChartRow(
                        String.valueOf(product.id()), product.name(), Collections.unmodifiableMap(values)));
            }
            if (!rows.isEmpty()) {
                charts.add(new AnalyticsContracts.ChartSpec(
                        "product-gross-margin", AnalyticsContracts.CHART_RANKING,
                        "Margin leaders (min. 5 units)", "product", AnalyticsMetricCatalog.UNIT_PERCENT,
                        List.of(new AnalyticsContracts.ChartSeries(
                                AnalyticsMetricCatalog.GROSS_MARGIN, "Gross margin (ex GST)")),
                        List.copyOf(rows)));
            }
        }
        return List.copyOf(charts);
    }

    private static List<AnalyticsContracts.ProductPerformance> productPerformance(
            List<Map<String, Object>> rows) {
        List<AnalyticsContracts.ProductPerformance> products = new ArrayList<>();
        if (rows == null) return List.of();
        for (Map<String, Object> row : rows) {
            if (row == null || !(row.get("id") instanceof Number id)) continue;
            String name = string(row.get("name"));
            if (name == null || name.isBlank()) name = "Unknown product";
            BigDecimal margin = row.get("gross_margin_pct") == null
                    ? null : number(row.get("gross_margin_pct")).setScale(2, RoundingMode.HALF_UP);
            products.add(new AnalyticsContracts.ProductPerformance(
                    id.longValue(),
                    name,
                    number(row.get("units_sold")),
                    money(row.get("net_revenue_ex_gst")),
                    money(row.get("recorded_cogs")),
                    money(row.get("gross_profit")),
                    margin));
        }
        return List.copyOf(products);
    }

    private static List<String> productLimitations(
            long missingCostLines,
            long missingTaxLines,
            long totalLines,
            boolean completeCoverage,
            List<AnalyticsContracts.ProductPerformance> topByMargin) {
        Set<String> limitations = new LinkedHashSet<>();
        limitations.add("Store totals include all reportable sales; product rankings include inventory-tracked products only and may not sum to store totals.");
        limitations.add("Gross profit is merchandise gross profit: net sales excluding GST minus recorded item cost. Rent, wages, payment fees, shrinkage and other operating costs are excluded.");
        if (!completeCoverage) {
            if (missingCostLines > 0) {
                limitations.add("Recorded cost was missing or non-positive on "
                        + missingCostLines + " reportable product sale line(s).");
            }
            if (missingTaxLines > 0) {
                limitations.add("GST was missing on " + missingTaxLines
                        + " reportable product sale line(s).");
            }
            limitations.add("Product rankings and charts are withheld for this period until every reportable sale line has complete recorded cost and GST data.");
        }
        if (totalLines == 0) {
            limitations.add("No reportable sales for inventory-tracked products were recorded for this period.");
        } else if (topByMargin.isEmpty()) {
            limitations.add("Margin leaders require at least 5 units sold and positive net sales.");
        }
        return List.copyOf(limitations);
    }

    private static void validateRange(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("from and to are required.");
        }
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) + 1 > MAX_RANGE_DAYS) {
            throw new IllegalArgumentException("Choose a valid range of up to 366 days.");
        }
    }

    private static AnalyticsDtos.InventorySnapshot inventory(Map<String, Object> payload) {
        boolean available = Boolean.TRUE.equals(payload.get("inventoryAvailable"));
        if (!available) {
            return new AnalyticsDtos.InventorySnapshot(false, null, null, null, null, null, null, "unavailable");
        }
        return new AnalyticsDtos.InventorySnapshot(
                true,
                nullableLong(payload.get("inventoryUnits")),
                nullableLong(payload.get("inventoryCaseLevel")),
                nullableLong(payload.get("inventoryItemLevel")),
                nullableLong(payload.get("inventorySkuCount")),
                nullableLong(payload.get("inventoryPositiveSkuCount")),
                nullableLong(payload.get("negativeStockProducts")),
                string(payload.getOrDefault("inventoryStatus", "complete")));
    }

    private static String status(Map<String, Object> payload) {
        String status = string(payload.get("reportDataStatus"));
        if ("available".equals(status) || "incomplete".equals(status) || "no_data".equals(status)) {
            return status;
        }
        boolean cost = Boolean.TRUE.equals(payload.get("costAvailable"));
        boolean tax = Boolean.TRUE.equals(payload.get("taxAvailable"));
        Object daily = payload.get("dailyTrend");
        if (!(daily instanceof List<?> rows) || rows.isEmpty()) return "no_data";
        return cost && tax ? "available" : "incomplete";
    }

    private static String unavailableReason(String key) {
        return switch (key) {
            case AnalyticsMetricCatalog.COST -> "Cost coverage is incomplete for this period.";
            case AnalyticsMetricCatalog.TAX, AnalyticsMetricCatalog.NET_SALES ->
                    "GST coverage is incomplete for this period.";
            case AnalyticsMetricCatalog.GROSS_PROFIT, AnalyticsMetricCatalog.GROSS_MARGIN ->
                    "Cost or GST coverage is incomplete for this period.";
            case AnalyticsMetricCatalog.AVERAGE_SALE -> "No transactions in this period.";
            default -> "Not available for this period.";
        };
    }

    private static BigDecimal money(Object value) {
        return number(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal nullableMoney(Object value) {
        return value == null ? null : money(value);
    }

    private static long longCount(Object value) {
        if (value == null) return 0;
        return number(value).longValue();
    }

    private static String dateString(Object value) {
        if (value == null) return null;
        if (value instanceof java.sql.Date date) return date.toLocalDate().toString();
        if (value instanceof LocalDate date) return date.toString();
        String raw = value.toString();
        return raw.length() > 10 ? raw.substring(0, 10) : raw;
    }

    private static BigDecimal number(Object value) {
        if (value == null) return BigDecimal.ZERO;
        if (value instanceof BigDecimal decimal) return decimal;
        if (value instanceof Number number) return new BigDecimal(number.toString());
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException ignored) {
            return BigDecimal.ZERO;
        }
    }

    private static Long nullableLong(Object value) {
        if (value == null) return null;
        return number(value).setScale(0, RoundingMode.HALF_UP).longValue();
    }

    private static String instantString(Object value) {
        if (value == null) return null;
        String raw = value.toString();
        try {
            return OffsetDateTime.parse(raw).toInstant().toString();
        } catch (DateTimeParseException ignored) {
            try {
                return Instant.parse(raw).toString();
            } catch (DateTimeParseException ignoredAgain) {
                return raw;
            }
        }
    }

    private static String string(Object value) {
        return value == null ? null : value.toString();
    }
}
