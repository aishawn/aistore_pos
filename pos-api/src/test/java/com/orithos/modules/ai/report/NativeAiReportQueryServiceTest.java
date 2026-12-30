package com.orithos.modules.ai.report;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import com.orithos.modules.report.ReportQueryService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NativeAiReportQueryServiceTest {

    private final AiReportDataSourceRegistry dataSources = mock(AiReportDataSourceRegistry.class);
    private final ReportTemplateRegistry templates = mock(ReportTemplateRegistry.class);
    private final ReportQueryService reportQuery = mock(ReportQueryService.class);
    private final NativeAiReportQueryService service = new NativeAiReportQueryService(dataSources, templates, reportQuery);
    private final ReportPeriodResolver.Window window = new ReportPeriodResolver.Window(
            LocalDateTime.parse("2026-11-10T00:00:00"), LocalDateTime.parse("2026-11-11T00:00:00"), 1);

    @Test
    void businessTimezoneComesFromTenantScopedReportSettings() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        when(reportQuery.zoneForVendor(tenant.vendorId())).thenReturn(ZoneId.of("Australia/Adelaide"));

        assertEquals(ZoneId.of("Australia/Adelaide"), service.businessTimezone(tenant));
        verify(reportQuery).zoneForVendor(tenant.vendorId());
    }

    @Test
    void executesBoundTemplateAgainstOutletScopedOrithosReadSource() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(templates.bind("report_sales", tenant, Map.of(), window))
                .thenReturn(ReportTemplateRegistry.BoundSql.ok("SELECT * FROM ai_rpt_sale_item WHERE outlet_id = ?", List.of(87L)));
        when(dataSources.jdbc(87L)).thenReturn(jdbc);
        when(jdbc.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("sales", 42.50)));

        NativeAiReportQueryService.Result result = service.query(tenant, "report_sales", Map.of(), window);

        assertEquals(null, result.error());
        assertEquals(42.50, result.rows().get(0).get("sales"));
        verify(dataSources).jdbc(87L);
    }

    @Test
    void averageTicketUsesTheSharedOverviewInsteadOfTheLegacyCustomerSaleView() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        when(reportQuery.nativeOverview(55L, 87L, window.from().toLocalDate(),
                window.toExclusive().minusNanos(1).toLocalDate()))
                .thenReturn(Map.of("averageSale", 27.99, "transactions", 185, "grossSales", 5178.94));

        NativeAiReportQueryService.Result result = service.query(tenant, "report_aov", Map.of(), window);

        assertEquals(null, result.error());
        assertEquals(27.99, result.rows().get(0).get("aov"));
        assertEquals(185, result.rows().get(0).get("tickets"));
        assertEquals(5178.94, result.rows().get(0).get("sales"));
        verify(reportQuery).nativeOverview(55L, 87L, window.from().toLocalDate(),
                window.toExclusive().minusNanos(1).toLocalDate());
        verify(templates, never()).bind(anyString(), any(), any(), any());
        verify(dataSources, never()).jdbc(anyLong());
    }

    @Test
    void stockSummaryUsesOutletScopedAuthoritativeOverview() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        when(reportQuery.nativeOverview(55L, 87L, window.from().toLocalDate(),
                window.toExclusive().minusNanos(1).toLocalDate())).thenReturn(Map.of(
                "inventoryAvailable", true, "inventoryUnits", 53409L,
                "inventoryPositiveSkuCount", 3063L, "negativeStockProducts", 5373L,
                "inventorySkuCount", 10859L, "dataSource", "orithos_ledger"));

        NativeAiReportQueryService.Result result = service.query(tenant, "report_stock_summary", Map.of(), window);

        assertEquals(null, result.error());
        assertEquals(53_409L, result.rows().get(0).get("positiveUnits"));
        assertEquals(3_063L, result.rows().get(0).get("positiveSkus"));
        assertEquals(5_373L, result.rows().get(0).get("negativeSkus"));
        assertEquals(10_859L, result.rows().get(0).get("totalSkus"));
        verify(reportQuery).nativeOverview(55L, 87L, window.from().toLocalDate(),
                window.toExclusive().minusNanos(1).toLocalDate());
        verify(dataSources, never()).jdbc(anyLong());
    }

    @Test
    void averageTicketDoesNotTurnAnEmptyPeriodIntoZeroAverage() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        when(reportQuery.nativeOverview(55L, 87L, window.from().toLocalDate(),
                window.toExclusive().minusNanos(1).toLocalDate()))
                .thenReturn(Map.of("transactions", 0L, "grossSales", 0));

        NativeAiReportQueryService.Result result = service.query(tenant, "report_aov", Map.of(), window);

        assertEquals(null, result.error());
        assertEquals(List.of(), result.rows());
        verify(dataSources, never()).jdbc(anyLong());
    }

    @Test
    void averageTicketFailsClosedWhenAuthoritativeMetricsAreIncomplete() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        when(reportQuery.nativeOverview(55L, 87L, window.from().toLocalDate(),
                window.toExclusive().minusNanos(1).toLocalDate()))
                .thenReturn(Map.of("transactions", 3L, "grossSales", 80.00));

        NativeAiReportQueryService.Result result = service.query(tenant, "report_aov", Map.of(), window);

        assertEquals("AUTHORITATIVE_REPORT_INCOMPLETE", result.error());
        assertEquals(List.of(), result.rows());
        verify(dataSources, never()).jdbc(anyLong());
    }

    @Test
    void deniesCostTemplateBeforeOpeningTheReadSourceWithoutCostPermission() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));

        NativeAiReportQueryService.Result result = service.query(tenant, "report_stock_value", Map.of(), window);

        assertEquals("NO_COST_PERMISSION", result.error());
        verify(dataSources, never()).jdbc(anyLong());
        verify(templates, never()).bind(anyString(), any(), any(), any());
    }

    @Test
    void countsSellableProductsThroughTheLightweightOutletScopedView() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        String sql = "SELECT COUNT(*) AS total, COUNT(*) FILTER (WHERE status = 'ACTIVE') AS active "
                + "FROM ai_rpt_product_count WHERE outlet_id = ?";
        when(dataSources.jdbc(87L)).thenReturn(jdbc);
        when(jdbc.queryForMap(eq(sql), eq(87L))).thenReturn(Map.of("total", 10_860, "active", 10_852));

        NativeAiReportQueryService.ProductCountResult result = service.countSellableProducts(tenant);

        assertEquals(null, result.error());
        assertEquals(10_852, result.count());
        assertEquals(10_860, result.catalogueTotal());
        verify(jdbc).queryForMap(eq(sql), eq(87L));
    }

    @Test
    void searchesProductCandidatesBeforeLoadingPriceAndInventoryDetails() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(dataSources.jdbc(87L)).thenReturn(jdbc);
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_count p"),
                eq(87L), eq("%VB Cans%"), eq(8)))
                .thenReturn(List.of(Map.of("id", 42L, "name", "VB Cans 375ML")));
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_barcode b"),
                eq(87L), eq("%VB Cans%"), eq(8))).thenReturn(List.of());
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product p"),
                eq(87L), eq(42L)))
                .thenReturn(List.of(Map.of("id", 42L, "name", "VB Cans 375ML", "barcode", "9312345678901",
                        "list_price", 8.50, "quantity", 12)));

        NativeAiReportQueryService.ProductSearchResult result = service.searchProducts(tenant, "VB Cans", 8);

        assertEquals(null, result.error());
        assertEquals("VB Cans 375ML", result.rows().get(0).get("name"));
        assertEquals(12, result.rows().get(0).get("quantity"));
        verify(jdbc).queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_count p"),
                eq(87L), eq("%VB Cans%"), eq(8));
        verify(jdbc).queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product p"),
                eq(87L), eq(42L));
    }

    @Test
    void normalizesRepeatedSpacesWhenResolvingALegacyProductNameShownInChat() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(dataSources.jdbc(87L)).thenReturn(jdbc);
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_count p"),
                eq(87L), eq("%C/DRY 330ML%"), eq(8)))
                .thenReturn(List.of(Map.of("id", 42L, "name", "C/DRY     330ML")));
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_barcode b"),
                eq(87L), eq("%C/DRY 330ML%"), eq(8))).thenReturn(List.of());
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product p"),
                eq(87L), eq(42L)))
                .thenReturn(List.of(Map.of("id", 42L, "name", "C/DRY     330ML", "barcode", "9300000000042",
                        "list_price", 5.99, "quantity", 0)));

        NativeAiReportQueryService.ProductSearchResult result = service.searchProducts(
                tenant, "C/DRY     330ML", 8);

        assertEquals(null, result.error());
        assertEquals("C/DRY     330ML", result.rows().getFirst().get("name"));
        verify(jdbc).queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_count p"),
                eq(87L), eq("%C/DRY 330ML%"), eq(8));
    }

    @Test
    void retriesProductSearchWithSingularFinalWordWhenPluralHasNoMatch() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(dataSources.jdbc(87L)).thenReturn(jdbc);
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_count p"),
                eq(87L), eq("%VB Cans%"), eq(8))).thenReturn(List.of());
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_count p"),
                eq(87L), eq("%VB Can%"), eq(8)))
                .thenReturn(List.of(Map.of("id", 42L, "name", "VB CAN 375ML")));
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_barcode b"),
                eq(87L), eq("%VB Cans%"), eq(8))).thenReturn(List.of());
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product p"),
                eq(87L), eq(42L)))
                .thenReturn(List.of(Map.of("id", 42L, "name", "VB CAN 375ML", "barcode", "9312345678901",
                        "list_price", 8.50, "quantity", 12)));

        NativeAiReportQueryService.ProductSearchResult result = service.searchProducts(tenant, "VB Cans", 8);

        assertEquals(null, result.error());
        assertEquals("VB CAN 375ML", result.rows().get(0).get("name"));
        verify(jdbc).queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_count p"),
                eq(87L), eq("%VB Can%"), eq(8));
    }

    @Test
    void searchesNumericBarcodeExactlyThroughTheOutletScopedBarcodeView() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(dataSources.jdbc(87L)).thenReturn(jdbc);
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_count p"),
                eq(87L), eq("%9312345678901%"), eq(8))).thenReturn(List.of());
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_barcode b"),
                eq(87L), eq("9312345678901"), eq(8)))
                .thenReturn(List.of(Map.of("id", 42L, "name", "VB Cans 375ML")));
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product p"),
                eq(87L), eq(42L)))
                .thenReturn(List.of(Map.of("id", 42L, "name", "VB Cans 375ML", "barcode", "9312345678901",
                        "list_price", 8.50, "quantity", 12)));

        NativeAiReportQueryService.ProductSearchResult result = service.searchProducts(tenant, "9312345678901", 8);

        assertEquals(null, result.error());
        assertEquals("VB Cans 375ML", result.rows().get(0).get("name"));
        verify(jdbc).queryForList(org.mockito.ArgumentMatchers.contains("ai_rpt_product_barcode"),
                eq(87L), eq("9312345678901"), eq(8));
    }

    @Test
    void returnsNoMatchesWithoutExpandingTheDetailedProductView() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(dataSources.jdbc(87L)).thenReturn(jdbc);
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_count p"),
                eq(87L), eq("%missing%"), eq(8))).thenReturn(List.of());
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product_barcode b"),
                eq(87L), eq("%missing%"), eq(8))).thenReturn(List.of());

        NativeAiReportQueryService.ProductSearchResult result = service.searchProducts(tenant, "missing", 8);

        assertEquals(null, result.error());
        assertEquals(List.of(), result.rows());
        verify(jdbc, never()).queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_product p"),
                any(Object[].class));
    }

    @Test
    void recommendationCatalogUsesSingleBoundedQueryAndCachesPerOutletUntilTtlExpires() {
        long[] now = {1_000L};
        NativeAiReportQueryService cachedService = new NativeAiReportQueryService(
                dataSources, templates, reportQuery, () -> now[0]);
        TenantContext firstOutlet = tenant(Set.of(TenantContext.PERM_QUERY));
        TenantContext secondOutlet = new TenantContext(55L, 12L, 88L, List.of(88L),
                Set.of(TenantContext.PERM_QUERY));
        JdbcTemplate firstJdbc = mock(JdbcTemplate.class);
        JdbcTemplate secondJdbc = mock(JdbcTemplate.class);
        List<Map<String, Object>> products = List.of(Map.of(
                "id", 1L, "name", "Harbour Lager", "list_price", 12.50,
                "sell_price", 12.50, "quantity", 8, "category", "Beer"));
        when(dataSources.jdbc(87L)).thenReturn(firstJdbc);
        when(dataSources.jdbc(88L)).thenReturn(secondJdbc);
        when(firstJdbc.queryForList(anyString(), any(Object[].class))).thenReturn(products);
        when(secondJdbc.queryForList(anyString(), any(Object[].class))).thenReturn(products);

        cachedService.listRecommendationProducts(firstOutlet);
        cachedService.listRecommendationProducts(firstOutlet);
        cachedService.listRecommendationProducts(secondOutlet);

        verify(firstJdbc, times(1)).queryForList(anyString(), any(Object[].class));
        verify(secondJdbc, times(1)).queryForList(anyString(), any(Object[].class));
        verify(firstJdbc).queryForList(org.mockito.ArgumentMatchers.contains("LIMIT ?"), eq(87L), eq(10_000));

        now[0] += 15_000L;
        cachedService.listRecommendationProducts(firstOutlet);

        verify(firstJdbc, times(2)).queryForList(anyString(), any(Object[].class));
    }

    @Test
    void customerLinkageStatsExposeWhyUnitsAndTicketsCannotBePresentedAsPeople() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(dataSources.jdbc(87L)).thenReturn(jdbc);
        when(jdbc.queryForMap(anyString(), eq(87L)))
                .thenReturn(Map.of("completed_sales", 163147L, "linked_sales", 267L));

        NativeAiReportQueryService.CustomerLinkageResult result = service.customerLinkageStats(tenant);

        assertEquals(null, result.error());
        assertEquals(163147L, result.completedSales());
        assertEquals(267L, result.linkedSales());
        verify(jdbc).queryForMap(org.mockito.ArgumentMatchers.contains("COUNT(customer_id)"), eq(87L));
    }

    @Test
    void customerLinkageStatsFailClosedWithoutReportPermissionOrOnAnInvalidRatio() {
        TenantContext noReport = tenant(Set.of());
        NativeAiReportQueryService.CustomerLinkageResult denied = service.customerLinkageStats(noReport);
        assertEquals("NO_PERMISSION", denied.error());
        verify(dataSources, never()).jdbc(anyLong());

        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(dataSources.jdbc(87L)).thenReturn(jdbc);
        when(jdbc.queryForMap(anyString(), eq(87L)))
                .thenReturn(Map.of("completed_sales", 10L, "linked_sales", 11L));

        NativeAiReportQueryService.CustomerLinkageResult invalid = service.customerLinkageStats(tenant);
        assertEquals("CUSTOMER_LINKAGE_INCOMPLETE", invalid.error());
    }

    @Test
    void recentPurchaseOrdersReadTheTenantScopedPurchaseViews() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        LocalDate from = LocalDate.of(2026, 12, 1);
        LocalDate to = LocalDate.of(2026, 12, 30);
        when(dataSources.jdbc(87L)).thenReturn(jdbc);
        when(jdbc.queryForMap(anyString(), eq(87L), eq(from), eq(to)))
                .thenReturn(Map.of("orders", 62L, "cancelled_orders", 1L, "products", 730L));
        when(jdbc.queryForList(anyString(), eq(87L), eq(from), eq(to), eq(5)))
                .thenReturn(List.of(Map.of("id", 6676L, "order_date", "2026-12-28", "status", "RECEIVED"),
                        Map.of("id", 6674L, "order_date", "2026-12-27", "status", "RECEIVED")));

        NativeAiReportQueryService.RecentPurchaseOrders result = service.recentPurchaseOrders(tenant, from, to);

        assertEquals(null, result.error());
        assertEquals(62L, result.orderCount());
        assertEquals(1L, result.cancelledOrderCount());
        assertEquals(730L, result.productCount());
        verify(jdbc).queryForMap(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_purchase_order po"),
                eq(87L), eq(from), eq(to));
        verify(jdbc).queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_purchase_order po"),
                eq(87L), eq(from), eq(to), eq(5));
        var sqlCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForMap(sqlCaptor.capture(), eq(87L), eq(from), eq(to));
        verify(jdbc).queryForList(sqlCaptor.capture(), eq(87L), eq(from), eq(to), eq(5));
        java.util.List<String> capturedSql = sqlCaptor.getAllValues();
        assertTrue(capturedSql.get(0).contains("cancelled_orders"));
        assertFalse(capturedSql.get(1).contains("CANCELLED"));
    }

    @Test
    void recentPurchasedProductsReadTheTenantScopedPurchaseViews() {
        TenantContext tenant = tenant(Set.of(TenantContext.PERM_QUERY));
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        LocalDate from = LocalDate.of(2026, 12, 1);
        LocalDate to = LocalDate.of(2026, 12, 30);
        when(dataSources.jdbc(87L)).thenReturn(jdbc);
        when(jdbc.queryForMap(anyString(), eq(87L), eq(from), eq(to)))
                .thenReturn(Map.of("orders", 62L, "products", 730L));
        when(jdbc.queryForList(anyString(), eq(87L), eq(from), eq(to), eq(8)))
                .thenReturn(List.of(Map.of("product_id", 2375L, "name", "Free Range Egg 700G", "status", "ACTIVE",
                        "quantity", 45, "last_order_date", "2026-12-28", "order_statuses", "RECEIVED",
                        "quantity_on_hand", 13)));

        NativeAiReportQueryService.RecentPurchasedProducts result = service.recentPurchasedProducts(tenant, from, to);

        assertEquals(null, result.error());
        assertEquals(62L, result.orderCount());
        assertEquals(730L, result.productCount());
        verify(jdbc).queryForList(org.mockito.ArgumentMatchers.contains("FROM ai_rpt_purchase_order_item op"),
                eq(87L), eq(from), eq(to), eq(8));
    }

    private static TenantContext tenant(Set<String> permissions) {
        return new TenantContext(55L, 12L, 87L, List.of(87L), permissions);
    }
}
