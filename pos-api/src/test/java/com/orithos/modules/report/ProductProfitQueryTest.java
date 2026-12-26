package com.orithos.modules.report;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductProfitQueryTest {
    private static final long VENDOR = 55L;
    private static final long OUTLET = 87L;
    private static final LocalDate FROM = LocalDate.of(2026, 12, 18);
    private static final LocalDate TO = LocalDate.of(2026, 12, 24);

    private static JdbcTemplate jdbcWith(List<Map<String, Object>> rows) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doReturn(1).when(jdbc).queryForObject(contains("FROM outlet"), eq(Integer.class), eq(OUTLET), eq(VENDOR));
        doReturn(rows).when(jdbc).queryForList(anyString(), any(Object[].class));
        return jdbc;
    }

    private static Map<String, Object> product(long id, String name, double units, double net,
                                                double cogs, int missingCost, int missingTax) {
        return Map.of(
                "product_id", id, "name", name, "units_sold", units,
                "net_revenue_ex_gst", net, "recorded_cogs", cogs,
                "total_lines", 2, "missing_cost_lines", missingCost,
                "missing_tax_lines", missingTax,
                "data_as_of", Timestamp.from(Instant.parse("2026-12-24T12:00:00Z")));
    }

    @Test
    void amountRankingUsesGrossProfitAndReturnsBothMarginMetrics() {
        JdbcTemplate jdbc = jdbcWith(List.of(
                product(1, "Alpha", 10, 100, 60, 0, 0),
                product(2, "Beta", 8, 80, 30, 0, 0),
                product(3, "Tiny", 2, 20, 5, 0, 0)));
        ReportQueryService service = new ReportQueryService(jdbc);

        ReportQueryService.ProductProfitResult result =
                service.productGrossProfit(VENDOR, OUTLET, FROM, TO, null, 5, false);

        assertTrue(result.complete());
        assertEquals(3, result.rows().size());
        assertEquals("Beta", result.rows().get(0).get("name"));
        assertEquals(new BigDecimal("50.00"), result.rows().get(0).get("gross_profit"));
        assertEquals("Alpha", result.rows().get(1).get("name"));
        assertEquals(new BigDecimal("40.00"), result.rows().get(1).get("gross_profit"));
        assertEquals(new BigDecimal("40.00"), result.rows().get(1).get("gross_margin_pct"));
        assertEquals("2026-12-24T12:00:00Z", result.dataAsOf());

        org.mockito.ArgumentCaptor<String> sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture(), any(Object[].class));
        assertTrue(sql.getValue().contains("s.status = 'REFUNDED'"));
        assertTrue(sql.getValue().contains("si.cost * si.quantity"));
        assertTrue(sql.getValue().contains("si.total_price - si.tax"));
        assertFalse(sql.getValue().contains("si.total_price - si.tax - si.total_price"));
    }

    @Test
    void marginRankingExcludesTinySamplesAndSortsByMargin() {
        JdbcTemplate jdbc = jdbcWith(List.of(
                product(1, "Alpha", 10, 100, 60, 0, 0),
                product(2, "Beta", 8, 80, 30, 0, 0),
                product(3, "Tiny", 2, 20, 5, 0, 0)));
        ReportQueryService service = new ReportQueryService(jdbc);

        ReportQueryService.ProductProfitResult result =
                service.productGrossProfit(VENDOR, OUTLET, FROM, TO, null, 5, true);

        assertEquals(2, result.rows().size());
        assertEquals("Beta", result.rows().get(0).get("name"));
        assertEquals(new BigDecimal("62.50"), result.rows().get(0).get("gross_margin_pct"));
        assertEquals("Alpha", result.rows().get(1).get("name"));
        assertNull(result.rows().stream().filter(row -> "Tiny".equals(row.get("name"))).findFirst().orElse(null));
    }

    @Test
    void missingCostOrTaxExcludesOnlyIncompleteProductsAndMarksTheAnswerIncomplete() {
        JdbcTemplate jdbc = jdbcWith(List.of(
                product(1, "Alpha", 10, 100, 60, 0, 0),
                product(2, "Beta", 8, 80, 30, 1, 2)));
        ReportQueryService service = new ReportQueryService(jdbc);

        ReportQueryService.ProductProfitResult result =
                service.productGrossProfit(VENDOR, OUTLET, FROM, TO, null, 5, false);

        assertFalse(result.complete());
        assertEquals(1, result.missingCostLines());
        assertEquals(2, result.missingTaxLines());
        assertEquals(4, result.totalLines());
        assertEquals(1, result.rows().size());
        assertEquals("Alpha", result.rows().get(0).get("name"));
        assertEquals("incomplete", result.rows().get(0).get("reportDataStatus"));
        assertEquals("cost", result.rows().get(0).get("profitUnavailableReason"));
        assertEquals(new BigDecimal("40.00"), result.rows().get(0).get("gross_profit"));
        assertEquals(1L, result.rows().get(0).get("missingCostLines"));
        assertFalse(result.rows().stream().anyMatch(row -> "Beta".equals(row.get("name"))));
    }

    @Test
    void limitIsClampedToTheDeclaredMaximum() {
        JdbcTemplate jdbc = jdbcWith(List.of(
                product(1, "A", 10, 100, 60, 0, 0),
                product(2, "B", 8, 80, 30, 0, 0),
                product(3, "C", 7, 70, 20, 0, 0),
                product(4, "D", 6, 60, 10, 0, 0)));
        ReportQueryService service = new ReportQueryService(jdbc);

        ReportQueryService.ProductProfitResult result =
                service.productGrossProfit(VENDOR, OUTLET, FROM, TO, null, 99, false);

        assertEquals(4, result.rows().size());
    }
}
