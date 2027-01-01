package com.orithos.modules.analytics;

import com.orithos.modules.report.ReportQueryService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class AnalyticsQueryServiceTest {
    private static final long VENDOR = 7L;
    private static final long OUTLET = 70L;
    private static final LocalDate FROM = LocalDate.of(2027, 1, 1);
    private static final LocalDate TO = LocalDate.of(2027, 1, 7);

    private final ReportQueryService reportQuery = mock(ReportQueryService.class);
    private final AnalyticsQueryService analytics = new AnalyticsQueryService(reportQuery);

    @Test
    void overviewBuildsComparableMetricsFromAuthenticatedScopeAndPreviousPeriod() {
        when(reportQuery.nativeOverview(VENDOR, OUTLET, FROM, TO)).thenReturn(payload(1100, 100, 400, 10));
        when(reportQuery.nativeOverview(VENDOR, OUTLET,
                LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 31)))
                .thenReturn(payload(1000, 100, 400, 8));

        AnalyticsDtos.OverviewResponse response = analytics.overview(VENDOR, OUTLET, FROM, TO, true);

        assertEquals(70L, response.scope().outletId());
        assertEquals("Australia/Melbourne", response.period().timezone());
        assertEquals("2026-12-25", response.comparison().from());
        assertEquals("2026-12-31", response.comparison().to());
        assertEquals("available", response.dataQuality().status());
        assertEquals("2027-01-01T00:00:00Z", response.dataAsOf());
        assertEquals(1, response.series().size());
        assertEquals(new BigDecimal("200.00"), response.series().get(0).values().get("netSales"));
        assertEquals(1, response.topProducts().size());
        assertTrue(response.inventory().available());

        AnalyticsDtos.MetricValue revenue = metric(response, "revenue");
        assertEquals("1.0", revenue.definitionVersion());
        assertEquals(new BigDecimal("1100.00"), revenue.value());
        assertEquals(new BigDecimal("1000.00"), revenue.previousValue());
        assertEquals(new BigDecimal("10.00"), revenue.changePct());
        assertTrue(revenue.available());
        AnalyticsDtos.MetricValue margin = metric(response, "grossMargin");
        assertEquals(new BigDecimal("60.00"), margin.value());
        assertNull(margin.changePct());
        verify(reportQuery).nativeOverview(VENDOR, OUTLET, FROM, TO);
        verify(reportQuery).nativeOverview(VENDOR, OUTLET,
                LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 31));
        verifyNoMoreInteractions(reportQuery);
    }

    @Test
    void incompleteCoverageIsReportedInsteadOfReturningFabricatedProfit() {
        Map<String, Object> payload = payload(1100, 100, 400, 10);
        payload.put("costAvailable", false);
        payload.put("reportDataStatus", "incomplete");
        when(reportQuery.nativeOverview(VENDOR, OUTLET, FROM, TO)).thenReturn(payload);

        AnalyticsDtos.OverviewResponse response = analytics.overview(VENDOR, OUTLET, FROM, TO, false);

        assertFalse(metric(response, "cost").available());
        assertEquals("Cost coverage is incomplete for this period.",
                metric(response, "cost").unavailableReason());
        assertNull(metric(response, "grossProfit").value());
        assertNull(response.comparison());
        assertTrue(response.dataQuality().issues().contains("cost_incomplete"));
    }

    @Test
    void rangeAndComparisonInputAreBounded() {
        assertThrows(IllegalArgumentException.class,
                () -> analytics.overview(VENDOR, OUTLET, TO, FROM, false));
        assertThrows(IllegalArgumentException.class,
                () -> analytics.overview(VENDOR, OUTLET, FROM, FROM.plusDays(366), false));
        assertThrows(IllegalArgumentException.class,
                () -> analytics.overview(VENDOR, OUTLET, null, TO, false));
    }

    @Test
    void productIntelligencePublishesGovernedProfitRankingsAndStoreTotalsSeparately() {
        when(reportQuery.nativeOverview(VENDOR, OUTLET, FROM, TO)).thenReturn(payload(1100, 100, 400, 10));
        when(reportQuery.productGrossProfit(VENDOR, OUTLET, FROM, TO, null, 10, false))
                .thenReturn(new ReportQueryService.ProductProfitResult(
                        List.of(productRow(5, "Whisky", 10, 200, 120, 80, 40), productRow(6, "Wine", 4, 80, 68, 12, 15)),
                        "2027-01-02T00:00:00Z", true, 0, 0, 14));
        when(reportQuery.productGrossProfit(VENDOR, OUTLET, FROM, TO, null, 10, true))
                .thenReturn(new ReportQueryService.ProductProfitResult(
                        List.of(productRow(6, "Wine", 4, 80, 68, 12, 15), productRow(5, "Whisky", 10, 200, 120, 80, 40)),
                        "2027-01-02T00:00:00Z", true, 0, 0, 14));

        AnalyticsContracts.ProductResultV1 result = analytics.products(VENDOR, OUTLET, FROM, TO, 10);

        assertEquals("product_result_v1", result.schema());
        assertEquals(1, result.schemaVersion());
        assertEquals(70L, result.scope().outletId());
        assertEquals(List.of("netSales", "cost", "grossProfit", "grossMargin"),
                result.metrics().stream().map(AnalyticsDtos.MetricValue::key).toList());
        assertEquals(new BigDecimal("80.00"), result.topByProfit().get(0).grossProfit());
        assertEquals(new BigDecimal("40.00"), result.topByProfit().get(0).grossMarginPct());
        assertEquals("Wine", result.topByMargin().get(0).name());
        assertEquals(2, result.charts().size());
        assertEquals("product-gross-profit", result.charts().get(0).id());
        assertEquals("grossProfit", result.charts().get(0).series().get(0).key());
        assertEquals("product-gross-margin", result.charts().get(1).id());
        assertEquals("grossMargin", result.charts().get(1).series().get(0).key());
        assertTrue(result.rankingQuality().complete());
        assertEquals(14, result.rankingQuality().totalLines());
        assertTrue(result.limitations().stream().anyMatch(text -> text.contains("Store totals include all reportable sales")));
        assertTrue(result.limitations().stream().anyMatch(text -> text.contains("operating costs are excluded")));
        assertEquals("2027-01-02T00:00:00Z", result.rankingDataAsOf());
        verify(reportQuery).productGrossProfit(VENDOR, OUTLET, FROM, TO, null, 10, false);
        verify(reportQuery).productGrossProfit(VENDOR, OUTLET, FROM, TO, null, 10, true);
    }

    @Test
    void incompleteProductCostCoverageWithholdsEvenCostCompleteCandidatesAndExplainsWhy() {
        when(reportQuery.nativeOverview(VENDOR, OUTLET, FROM, TO)).thenReturn(payload(1100, 100, 400, 10));
        List<Map<String, Object>> mixedCoverage = List.of(
                productRow(5, "Whisky", 10, 200, 120, 80, 40), Map.of(
                "reportDataStatus", "incomplete", "missingCostLines", 2, "missingTaxLines", 1));
        when(reportQuery.productGrossProfit(VENDOR, OUTLET, FROM, TO, null, 10, false))
                .thenReturn(new ReportQueryService.ProductProfitResult(
                        mixedCoverage, "2027-01-02T00:00:00Z", false, 2, 1, 4));
        when(reportQuery.productGrossProfit(VENDOR, OUTLET, FROM, TO, null, 10, true))
                .thenReturn(new ReportQueryService.ProductProfitResult(
                        mixedCoverage, "2027-01-02T00:00:00Z", false, 2, 1, 4));

        AnalyticsContracts.ProductResultV1 result = analytics.products(VENDOR, OUTLET, FROM, TO, 10);

        assertTrue(result.topByProfit().isEmpty());
        assertTrue(result.topByMargin().isEmpty());
        assertTrue(result.charts().isEmpty());
        assertFalse(result.rankingQuality().complete());
        assertEquals(2, result.rankingQuality().missingCostLines());
        assertEquals(1, result.rankingQuality().missingTaxLines());
        assertTrue(result.limitations().stream().anyMatch(text -> text.contains("missing or non-positive")));
        assertTrue(result.limitations().stream().anyMatch(text -> text.contains("rankings and charts are withheld")));
    }

    @Test
    void inconsistentCoverageBetweenRankingQueriesStillWithholdsAllCandidates() {
        when(reportQuery.nativeOverview(VENDOR, OUTLET, FROM, TO)).thenReturn(payload(1100, 100, 400, 10));
        List<Map<String, Object>> candidates = List.of(
                productRow(5, "Whisky", 10, 200, 120, 80, 40));
        when(reportQuery.productGrossProfit(VENDOR, OUTLET, FROM, TO, null, 10, false))
                .thenReturn(new ReportQueryService.ProductProfitResult(
                        candidates, "2027-01-02T00:00:00Z", true, 0, 0, 14));
        when(reportQuery.productGrossProfit(VENDOR, OUTLET, FROM, TO, null, 10, true))
                .thenReturn(new ReportQueryService.ProductProfitResult(
                        candidates, "2027-01-02T00:00:01Z", false, 0, 1, 3));

        AnalyticsContracts.ProductResultV1 result = analytics.products(VENDOR, OUTLET, FROM, TO, 10);

        assertTrue(result.topByProfit().isEmpty());
        assertTrue(result.topByMargin().isEmpty());
        assertTrue(result.charts().isEmpty());
        assertFalse(result.rankingQuality().complete());
        assertEquals(0, result.rankingQuality().missingCostLines());
        assertEquals(1, result.rankingQuality().missingTaxLines());
        assertEquals(14, result.rankingQuality().totalLines());
        assertTrue(result.limitations().stream().anyMatch(text -> text.contains("GST was missing on 1")));
        assertTrue(result.limitations().stream().anyMatch(text -> text.contains("rankings and charts are withheld")));
    }

    @Test
    void dataQualityMapsAffectedProductsAndLinesForTheSelectedIssue() {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total_lines", 14);
        summary.put("affected_lines", 3);
        summary.put("missing_cost_lines", 2);
        summary.put("missing_tax_lines", 1);
        summary.put("affected_products", 2);
        Map<String, Object> product = new LinkedHashMap<>();
        product.put("product_id", 5);
        product.put("name", "Whisky");
        product.put("missing_cost_lines", 2);
        product.put("missing_tax_lines", 0);
        product.put("affected_lines", 2);
        product.put("affected_units", 3);
        product.put("known_affected_net_sales_ex_gst", 110);
        product.put("known_affected_tax", 10);
        product.put("first_business_date", LocalDate.of(2027, 1, 2));
        product.put("last_business_date", "2027-01-05");
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("sale_id", 900);
        line.put("sale_item_id", 901);
        line.put("product_id", 5);
        line.put("product_name", "Whisky");
        line.put("business_date", LocalDate.of(2027, 1, 2));
        line.put("quantity", 2);
        line.put("total_price", 121);
        line.put("tax", 11);
        line.put("cost", null);
        line.put("source_system", "SHOPFRONT");
        line.put("sale_status", "COMPLETED");
        line.put("invoice_id", "INV-1");
        line.put("external_id", "SRC-1");
        when(reportQuery.productDataQuality(
                VENDOR, OUTLET, FROM, TO, "missingCost", 5L, 0, 1))
                .thenReturn(new ReportQueryService.ProductDataQualityResult(
                        "Australia/Melbourne", summary, List.of(product), List.of(line), 91,
                        "2027-01-02T00:00:00Z"));

        AnalyticsContracts.DataQualityResultV1 result =
                analytics.dataQuality(VENDOR, OUTLET, FROM, TO, "missingCost", 5L, 0, 1);

        assertEquals("data_quality_result_v1", result.schema());
        assertFalse(result.summary().complete());
        assertEquals(14, result.summary().totalLines());
        assertEquals(3, result.summary().affectedLines());
        assertEquals(2, result.summary().missingCostLines());
        assertEquals(1, result.summary().missingTaxLines());
        assertEquals(2, result.summary().affectedProducts());
        assertEquals(new AnalyticsContracts.DataQualityFilter("missingCost", 5L), result.filter());
        assertEquals("2027-01-02", result.products().get(0).firstBusinessDate());
        assertEquals(new BigDecimal("110.00"), result.products().get(0).knownAffectedNetSalesExGst());
        assertEquals(1, result.lines().size());
        AnalyticsContracts.DataQualityLine gap = result.lines().get(0);
        assertEquals(900, gap.saleId());
        assertEquals("2027-01-02", gap.businessDate());
        assertEquals("SHOPFRONT", gap.sourceSystem());
        assertEquals("INV-1", gap.invoiceId());
        assertNull(gap.recordedUnitCost());
        assertEquals(List.of("missingCost"), gap.issues());
        assertEquals(new AnalyticsContracts.DataQualityPage(0, 1, 91, true), result.page());
        assertEquals("2027-01-02T00:00:00Z", result.dataAsOf());
    }

    @Test
    void dataQualityDefaultsBlankIssueAndStaysCompleteWhenEveryCandidateLineIsCovered() {
        when(reportQuery.productDataQuality(
                VENDOR, OUTLET, FROM, TO, "all", null, 0, 25))
                .thenReturn(new ReportQueryService.ProductDataQualityResult(
                        "Australia/Melbourne",
                        Map.of("total_lines", 0, "affected_lines", 0, "missing_cost_lines", 0,
                                "missing_tax_lines", 0, "affected_products", 0),
                        List.of(), List.of(), 0, null));

        AnalyticsContracts.DataQualityResultV1 result =
                analytics.dataQuality(VENDOR, OUTLET, FROM, TO, " ", null, 0, 25);

        assertTrue(result.summary().complete());
        assertEquals(new AnalyticsContracts.DataQualityFilter("all", null), result.filter());
        assertTrue(result.products().isEmpty());
        assertTrue(result.lines().isEmpty());
        assertFalse(result.page().hasMore());
        assertNull(result.dataAsOf());
        assertTrue(result.limitations().stream().anyMatch(text -> text.contains("coverage is complete")));
    }

    @Test
    void dataQualityRejectsUnknownIssueBeforeQueryingTheLedger() {
        assertThrows(IllegalArgumentException.class,
                () -> analytics.dataQuality(VENDOR, OUTLET, FROM, TO, "missingBoth", null, 0, 25));
    }

    private static AnalyticsDtos.MetricValue metric(AnalyticsDtos.OverviewResponse response, String key) {
        return response.metrics().stream().filter(metric -> metric.key().equals(key)).findFirst()
                .orElseThrow();
    }

    private static Map<String, Object> productRow(
            int id, String name, int units, int netRevenue, int cogs, int grossProfit, int marginPct) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("name", name);
        row.put("units_sold", units);
        row.put("net_revenue_ex_gst", netRevenue);
        row.put("recorded_cogs", cogs);
        row.put("gross_profit", grossProfit);
        row.put("gross_margin_pct", marginPct);
        return row;
    }

    private static Map<String, Object> payload(int revenue, int tax, int cost, int transactions) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("revenue", revenue);
        payload.put("grossSales", revenue);
        payload.put("refunds", 0);
        payload.put("refundTransactions", 0);
        payload.put("transactions", transactions);
        payload.put("tax", tax);
        payload.put("cost", cost);
        payload.put("discount", 0);
        payload.put("costAvailable", true);
        payload.put("taxAvailable", true);
        payload.put("reportDataStatus", "available");
        payload.put("timezone", "Australia/Melbourne");
        payload.put("dataAsOf", "2027-01-01T11:00:00+11:00");
        payload.put("inventoryAvailable", true);
        payload.put("inventoryUnits", 12);
        payload.put("inventoryCaseLevel", 1);
        payload.put("inventoryItemLevel", 2);
        payload.put("inventorySkuCount", 3);
        payload.put("inventoryPositiveSkuCount", 3);
        payload.put("negativeStockProducts", 0);
        payload.put("inventoryStatus", "complete");
        Map<String, Object> day = new LinkedHashMap<>();
        day.put("date", "2027-01-01");
        day.put("revenue", 220);
        day.put("salesAmount", 220);
        day.put("refundAmount", 0);
        day.put("tax", 20);
        day.put("cost", 80);
        day.put("discount", 0);
        day.put("transaction_count", 2);
        day.put("refund_transaction_count", 0);
        day.put("costAvailable", true);
        day.put("taxAvailable", true);
        payload.put("dailyTrend", List.of(day));
        payload.put("topProducts", List.of(Map.of(
                "id", 5, "name", "Product", "revenue", 220, "quantity", 2)));
        return payload;
    }
}
