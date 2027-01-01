package com.orithos.modules.report;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class ProductDataQualityQueryTest {
    private static final long VENDOR = 55L;
    private static final long OUTLET = 87L;
    private static final LocalDate FROM = LocalDate.of(2026, 12, 18);
    private static final LocalDate TO = LocalDate.of(2026, 12, 24);

    private static JdbcTemplate jdbcFor(List<Map<String, Object>> products,
                                        List<Map<String, Object>> lines) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doReturn(1).when(jdbc).queryForObject(
                contains("FROM outlet"), eq(Integer.class), eq(OUTLET), eq(VENDOR));
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total_lines", 9);
        summary.put("missing_cost_lines", 2);
        summary.put("missing_tax_lines", 1);
        summary.put("affected_lines", 2);
        summary.put("affected_products", 1);
        summary.put("data_as_of", Timestamp.from(Instant.parse("2026-12-24T12:00:00Z")));
        doReturn(summary).when(jdbc).queryForMap(anyString(), any(Object[].class));
        doReturn(3L).when(jdbc).queryForObject(anyString(), eq(Long.class), any(Object[].class));
        doReturn(products).doReturn(lines).when(jdbc).queryForList(anyString(), any(Object[].class));
        return jdbc;
    }

    private static Map<String, Object> gapProduct() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("product_id", 5L);
        row.put("name", "Whisky");
        row.put("missing_cost_lines", 2L);
        row.put("missing_tax_lines", 1L);
        row.put("affected_lines", 2L);
        row.put("affected_units", new BigDecimal("3"));
        row.put("known_affected_net_sales_ex_gst", new BigDecimal("110.00"));
        row.put("known_affected_tax", new BigDecimal("10.00"));
        row.put("first_business_date", Date.valueOf("2026-12-19"));
        row.put("last_business_date", Date.valueOf("2026-12-22"));
        return row;
    }

    private static Map<String, Object> gapLine() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("sale_id", 900L);
        row.put("sale_item_id", 901L);
        row.put("product_id", 5L);
        row.put("product_name", "Whisky");
        row.put("business_date", Date.valueOf("2026-12-19"));
        row.put("sale_status", "COMPLETED");
        row.put("source_system", "SHOPFRONT");
        row.put("invoice_id", "INV-1");
        row.put("external_id", "SRC-1");
        row.put("quantity", new BigDecimal("2"));
        row.put("total_price", new BigDecimal("121.00"));
        row.put("tax", new BigDecimal("11.00"));
        row.put("cost", null);
        return row;
    }

    @Test
    void auditUsesTheRankingCandidateScopeAndBindsScopeBeforeProductAndPageBounds() {
        JdbcTemplate jdbc = jdbcFor(List.of(gapProduct()), List.of(gapLine()));
        ReportQueryService service = new ReportQueryService(jdbc);

        ReportQueryService.ProductDataQualityResult result =
                service.productDataQuality(VENDOR, OUTLET, FROM, TO, "missingCost", 5L, 1, 10);

        assertEquals("Australia/Melbourne", result.timezone());
        assertEquals(2, result.summary().get("affected_lines"));
        assertEquals(1, result.products().size());
        assertEquals(1, result.lines().size());
        assertEquals(3L, result.totalRows());
        assertEquals("2026-12-24T12:00:00Z", result.dataAsOf());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Object[]> summaryParams = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForMap(anyString(), summaryParams.capture());
        assertEquals(List.of("Australia/Melbourne", OUTLET, FROM.toString(), TO.toString()),
                Arrays.asList(summaryParams.getValue()));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Object[]> listSql = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, org.mockito.Mockito.times(2)).queryForList(anyString(), listSql.capture());
        List<Object[]> listParams = listSql.getAllValues();
        assertEquals(List.of("Australia/Melbourne", OUTLET, FROM.toString(), TO.toString()),
                Arrays.asList(listParams.get(0)));
        assertEquals(List.of("Australia/Melbourne", OUTLET, FROM.toString(), TO.toString(), 5L, 10, 10L),
                Arrays.asList(listParams.get(1)));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Object[]> countParams = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForObject(contains("SELECT COUNT(*)"), eq(Long.class), countParams.capture());
        assertEquals(List.of("Australia/Melbourne", OUTLET, FROM.toString(), TO.toString(), 5L),
                Arrays.asList(countParams.getValue()));

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc, org.mockito.Mockito.times(2)).queryForList(sqlCaptor.capture(), any(Object[].class));
        String productSql = sqlCaptor.getAllValues().get(0);
        assertTrue(productSql.contains("COALESCE(p.track_inventory, 0) = 1"));
        assertTrue(productSql.contains("s.status = 'REFUNDED'"));
        assertTrue(productSql.contains("AND (cost IS NULL OR cost <= 0)"));
        // The product picker drives the sale-line filter, so it must not silently
        // stop listing affected products while the summary still counts all of them.
        assertFalse(productSql.toUpperCase().contains("LIMIT 50"));

        ArgumentCaptor<String> summarySql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForMap(summarySql.capture(), any(Object[].class));
        assertTrue(summarySql.getValue().contains("COUNT(DISTINCT product_id) FILTER"));
        assertTrue(summarySql.getValue().contains("MAX(updated_at) AS data_as_of"));
    }

    @Test
    void auditRejectsUnsupportedIssueAndOutOfRangePagingBeforeReadingLedgerRows() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doReturn(1).when(jdbc).queryForObject(
                contains("FROM outlet"), eq(Integer.class), eq(OUTLET), eq(VENDOR));
        ReportQueryService service = new ReportQueryService(jdbc);

        assertThrows(IllegalArgumentException.class,
                () -> service.productDataQuality(VENDOR, OUTLET, FROM, TO, "missingBoth", null, 0, 25));
        assertThrows(IllegalArgumentException.class,
                () -> service.productDataQuality(VENDOR, OUTLET, FROM, TO, "all", null, -1, 25));
        assertThrows(IllegalArgumentException.class,
                () -> service.productDataQuality(VENDOR, OUTLET, FROM, TO, "all", null, 0, 51));
        assertThrows(IllegalArgumentException.class,
                () -> service.productDataQuality(VENDOR, OUTLET, FROM, TO, "all", 0L, 0, 25));

        verify(jdbc, never()).queryForMap(anyString(), any(Object[].class));
        verify(jdbc, never()).queryForList(anyString(), any(Object[].class));
    }

    @Test
    void issueSelectionDoesNotRewriteRecordedValues() {
        JdbcTemplate jdbc = jdbcFor(List.of(gapProduct()), List.of(gapLine()));
        ReportQueryService service = new ReportQueryService(jdbc);

        ReportQueryService.ProductDataQualityResult result =
                service.productDataQuality(VENDOR, OUTLET, FROM, TO, "missingTax", null, 0, 25);

        assertFalse(result.lines().isEmpty());
        assertEquals("SHOPFRONT", result.lines().get(0).get("source_system"));

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc, org.mockito.Mockito.times(2)).queryForList(sqlCaptor.capture(), any(Object[].class));
        assertTrue(sqlCaptor.getAllValues().get(0).contains("AND (tax IS NULL)"));
        assertFalse(sqlCaptor.getAllValues().get(0).contains("AND (cost IS NULL OR cost <= 0)"));
    }
}
