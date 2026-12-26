package com.orithos.modules.ai.report;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportTemplateRegistryTest {

    private final ReportTemplateRegistry registry = new ReportTemplateRegistry();

    @Test
    void dropsMetricWordCategory() {
        assertNull(ReportTemplateRegistry.sanitizeCategory("销量"));
        assertNull(ReportTemplateRegistry.sanitizeCategory("sales"));
        assertEquals("Beer Local", ReportTemplateRegistry.sanitizeCategory("Beer Local"));
    }

    @Test
    void todayQtyIgnoresMetricCategory() {
        TenantContext tenant = new TenantContext(
                1L, 1L, 1L, List.of(1L), Set.of(TenantContext.PERM_QUERY));
        LocalDate today = LocalDate.now();
        ReportPeriodResolver.Window window = new ReportPeriodResolver.Window(
                today.atStartOfDay(), today.plusDays(1).atStartOfDay(), 1);
        ReportTemplateRegistry.BoundSql bound = registry.bind(
                "report_qty", tenant, Map.of("category", "销量"), window);
        assertNull(bound.error());
        assertFalse(bound.sql().contains("category_name"));
        assertTrue(bound.sql().contains("SUM(qty)"));
        assertEquals(3, bound.params().size());
    }

    @Test
    void beerCategoryMatchesEnglishCatalogue() {
        TenantContext tenant = new TenantContext(
                1L, 1L, 1L, List.of(1L), Set.of(TenantContext.PERM_QUERY));
        LocalDate day = LocalDate.of(2026, 8, 14);
        ReportPeriodResolver.Window window = new ReportPeriodResolver.Window(
                day.atStartOfDay(), day.plusDays(1).atStartOfDay(), 1);
        ReportTemplateRegistry.BoundSql bound = registry.bind(
                "report_qty", tenant, Map.of("category", "啤酒类"), window);
        assertNull(bound.error());
        assertTrue(bound.sql().contains("category_name ILIKE ?"));
        assertTrue(bound.sql().contains("p.name ILIKE ?"));
        List<Object> likes = bound.params().subList(4, bound.params().size());
        assertTrue(likes.stream().anyMatch(p -> String.valueOf(p).equalsIgnoreCase("%beer%")));
        assertTrue(likes.stream().anyMatch(p -> String.valueOf(p).equals("%啤酒%")));
    }

    @Test
    void topCategoryReportUsesBoundedOutletAndBusinessDateScopedReadOnlyQuery() {
        TenantContext tenant = new TenantContext(
                55L, 12L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));
        LocalDate from = LocalDate.of(2026, 11, 23);
        LocalDate to = LocalDate.of(2026, 11, 27);
        ReportPeriodResolver.Window window = new ReportPeriodResolver.Window(
                from.atStartOfDay(), to.atStartOfDay(), 4);

        ReportTemplateRegistry.BoundSql bound = registry.bind(
                "report_top_category", tenant, Map.of(), window);

        assertNull(bound.error());
        assertTrue(bound.sql().contains("FROM ai_rpt_sale_item si"));
        assertTrue(bound.sql().contains("JOIN ai_rpt_product p"));
        assertTrue(bound.sql().contains("si.outlet_id = ?"));
        assertTrue(bound.sql().contains("p.outlet_id = ?"));
        assertTrue(bound.sql().contains("si.business_date >= ?"));
        assertTrue(bound.sql().contains("si.business_date < ?"));
        assertTrue(bound.sql().contains("SUM(si.qty) DESC"));
        assertTrue(bound.sql().contains("SUM(si.amount)"));
        assertTrue(bound.sql().contains("LIMIT 10"));
        assertEquals(List.of(87L, 87L, java.sql.Date.valueOf(from), java.sql.Date.valueOf(to)), bound.params());
    }

    @Test
    void topProductReportHonoursLimitAndCategoryFilters() {
        TenantContext tenant = new TenantContext(
                55L, 12L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));
        LocalDate day = LocalDate.of(2026, 11, 23);
        ReportPeriodResolver.Window window = new ReportPeriodResolver.Window(
                day.atStartOfDay(), day.plusDays(1).atStartOfDay(), 1);

        ReportTemplateRegistry.BoundSql bound = registry.bind(
                "report_top_product", tenant, Map.of("limit", "5", "category", "啤酒"), window);

        assertNull(bound.error());
        assertTrue(bound.sql().contains("GROUP BY p.id, p.name"));
        assertTrue(bound.sql().contains("ORDER BY SUM(si.qty) DESC"));
        assertTrue(bound.sql().contains("LIMIT ?"));
        assertTrue(bound.sql().contains("category_name ILIKE ?"));
        assertTrue(bound.sql().contains("p.name ILIKE ?"));
        assertEquals(5, bound.params().get(bound.params().size() - 1));
        assertTrue(bound.params().stream().anyMatch(value -> "%啤酒%".equals(value)));
        assertTrue(bound.params().stream().anyMatch(value -> "%beer%".equals(value)));
    }

    @Test
    void topProductRevenueUsesTheSalesAggregateNotUnitOrdering() {
        TenantContext tenant = new TenantContext(
                55L, 12L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));
        LocalDate day = LocalDate.of(2026, 12, 24);
        ReportPeriodResolver.Window window = new ReportPeriodResolver.Window(
                day.atStartOfDay(), day.plusDays(1).atStartOfDay(), 1);

        ReportTemplateRegistry.BoundSql bound = registry.bind(
                "report_top_product_revenue", tenant, Map.of("limit", "5", "category", "红酒"), window);

        assertNull(bound.error());
        assertTrue(bound.sql().contains("ORDER BY SUM(si.amount) DESC, SUM(si.qty) DESC, p.name"));
        assertTrue(bound.sql().contains("category_name ILIKE ?"));
        assertEquals(5, bound.params().get(bound.params().size() - 1));
        assertTrue(bound.params().stream().anyMatch(value -> "%red wine%".equals(value)));
    }

    @Test
    void averageTicketCannotUseTheLegacyCustomerSaleAggregation() {
        TenantContext tenant = new TenantContext(
                55L, 12L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));
        LocalDate day = LocalDate.of(2026, 11, 12);
        ReportPeriodResolver.Window window = new ReportPeriodResolver.Window(
                day.atStartOfDay(), day.plusDays(1).atStartOfDay(), 1);

        ReportTemplateRegistry.BoundSql bound = registry.bind("report_aov", tenant, Map.of(), window);

        assertEquals("AUTHORITATIVE_REPORT_REQUIRED", bound.error());
    }

    @Test
    void stockValueUsesTenantScopedOrithosCostView() {
        TenantContext tenant = new TenantContext(
                55L, 12L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY, TenantContext.PERM_COST));
        LocalDate day = LocalDate.of(2026, 11, 10);
        ReportPeriodResolver.Window window = new ReportPeriodResolver.Window(
                day.atStartOfDay(), day.plusDays(1).atStartOfDay(), 1);

        ReportTemplateRegistry.BoundSql bound = registry.bind(
                "report_stock_value", tenant, Map.of(), window);

        assertNull(bound.error());
        assertTrue(bound.sql().contains("ai_rpt_inventory_cost"));
        assertTrue(bound.sql().contains("ai_rpt_product_core"));
        assertFalse(bound.sql().contains("JOIN ai_rpt_product p"));
        assertTrue(bound.sql().contains("i.outlet_id = ?"));
        assertTrue(bound.sql().contains("store_summary AS"));
        assertTrue(bound.sql().contains("top_products AS"));
        assertTrue(bound.sql().contains("LEFT JOIN top_products"));
        assertTrue(bound.sql().contains("i.quantity * c.case_cost / c.case_quantity"));
        assertTrue(bound.sql().contains("ELSE i.quantity * c.cost"));
        assertTrue(bound.sql().contains("AND COALESCE(c.case_cost, c.cost, 0) > 0"));
        assertTrue(bound.sql().contains(
                "COUNT(*) FILTER (WHERE COALESCE(c.case_cost, c.cost, 0) <= 0)"));
        assertTrue(bound.sql().contains("COUNT(*) FILTER (WHERE p.status <> 'ACTIVE') AS inactive_product_count"));
        assertTrue(bound.sql().contains("AS inactive_inventory_value_total"));
        assertTrue(bound.sql().contains("MAX(i.updated_at)"));
        assertTrue(bound.sql().contains(
                "s.excluded_product_count > 0 OR s.inactive_product_count > 0 THEN 'incomplete'"));
        assertTrue(bound.sql().contains("LIMIT 8"));
        assertFalse(bound.sql().contains("OVER ()"));
        assertEquals(List.of(87L, 87L), bound.params());
    }

    @Test
    void stockLookupReportsAnAsOfOnlyWhenEveryMatchingInventoryRowHasOne() {
        TenantContext tenant = new TenantContext(
                55L, 12L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));
        LocalDate day = LocalDate.of(2026, 11, 19);
        ReportPeriodResolver.Window window = new ReportPeriodResolver.Window(
                day.atStartOfDay(), day.plusDays(1).atStartOfDay(), 1);

        ReportTemplateRegistry.BoundSql bound = registry.bind(
                "report_stock", tenant, Map.of("query", "Shiraz"), window);

        assertNull(bound.error());
        assertTrue(bound.sql().contains("regexp_replace(p.name, '[[:space:]]+', ' ', 'g') ILIKE ?"));
        assertTrue(bound.sql().contains("i.updated_at"));
        assertTrue(bound.sql().contains("COUNT(*) OVER () = COUNT(i.updated_at) OVER ()"));
        assertTrue(bound.sql().contains("MIN(i.updated_at) OVER ()"));
        assertTrue(bound.sql().contains("current_setting('TimeZone')"));
        assertTrue(bound.sql().contains("AS \"dataAsOf\""));
        assertEquals(List.of(87L, 87L, "%Shiraz%"), bound.params());

        ReportTemplateRegistry.BoundSql padded = registry.bind(
                "report_stock", tenant, Map.of("query", "C/DRY     330ML"), window);
        assertEquals(List.of(87L, 87L, "%C/DRY 330ML%"), padded.params(),
                "legacy product names with repeated spaces must match the collapsed name shown in chat");
    }

    @Test
    void quantityReportCanFilterByExactProductIdInsteadOfReturningEveryProduct() {
        TenantContext tenant = new TenantContext(
                55L, 12L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));
        LocalDate day = LocalDate.of(2026, 12, 24);
        ReportPeriodResolver.Window window = new ReportPeriodResolver.Window(
                day.atStartOfDay(), day.plusDays(1).atStartOfDay(), 1);

        ReportTemplateRegistry.BoundSql bound = registry.bind("report_qty", tenant, Map.of(
                "product_id", "1396", "product_name", "PERONI NASTRO AZZURRO BTL330ML"), window);

        assertNull(bound.error());
        assertTrue(bound.sql().contains("AND si.product_id = ?"));
        assertFalse(bound.sql().contains("category_name ILIKE"));
        assertEquals(List.of(87L, 87L, java.sql.Date.valueOf(day), java.sql.Date.valueOf(day.plusDays(1)), 1396L),
                bound.params());
    }

    @Test
    void namedProductQuantityFiltersByNameInsteadOfIgnoringTheQuery() {
        TenantContext tenant = new TenantContext(
                55L, 12L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));
        LocalDate day = LocalDate.of(2026, 12, 24);
        ReportPeriodResolver.Window window = new ReportPeriodResolver.Window(
                day.atStartOfDay(), day.plusDays(1).atStartOfDay(), 1);

        ReportTemplateRegistry.BoundSql bound = registry.bind(
                "report_qty", tenant, Map.of("product_name", "Peroni"), window);

        assertNull(bound.error());
        assertTrue(bound.sql().contains("AND p.name ILIKE ?"));
        assertEquals("%Peroni%", bound.params().get(bound.params().size() - 1));
    }

    @Test
    void singleProductRevenueUsesAnExactIdOrNameInsteadOfARankingOfOneCategory() {
        TenantContext tenant = new TenantContext(
                55L, 12L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));
        LocalDate day = LocalDate.of(2026, 12, 24);
        ReportPeriodResolver.Window window = new ReportPeriodResolver.Window(
                day.atStartOfDay(), day.plusDays(1).atStartOfDay(), 1);

        ReportTemplateRegistry.BoundSql byId = registry.bind(
                "report_top_product_revenue", tenant,
                Map.of("product_id", "1396", "product_name", "PERONI NASTRO AZZURRO BTL330ML", "limit", "1"),
                window);
        assertTrue(byId.sql().contains("AND p.id = ?"));
        assertFalse(byId.sql().contains("category_name ILIKE"));
        assertTrue(byId.params().contains(1396L));

        ReportTemplateRegistry.BoundSql byName = registry.bind(
                "report_top_product_revenue", tenant, Map.of("product_name", "Peroni", "limit", "1"), window);
        assertTrue(byName.sql().contains("AND p.name ILIKE ?"));
        assertTrue(byName.params().contains("%Peroni%"));
    }
}
