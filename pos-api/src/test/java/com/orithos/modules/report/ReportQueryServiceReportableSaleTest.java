package com.orithos.modules.report;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ReportQueryServiceReportableSaleTest {

    @Test
    void reportableSaleIncludesSignedLedgerRowsButExcludesParkedAndVoided() {
        assertTrue(ReportQueryService.isReportableSale("COMPLETED", null));
        assertTrue(ReportQueryService.isReportableSale("COMPLETED", "shopfront"));
        assertTrue(ReportQueryService.isReportableSale("INCOMPLETE", "shopfront"));
        assertTrue(ReportQueryService.isReportableSale("incomplete", null));
        // The refund service keeps the original and writes a negative linked
        // refund row. Both sides must be in the signed report so a full refund
        // nets to zero instead of leaving only the negative row.
        assertTrue(ReportQueryService.isReportableSale("REFUNDED", null));
        assertTrue(ReportQueryService.isReportableSale("REFUNDED", "shopfront"));

        assertFalse(ReportQueryService.isReportableSale("PARKED", "shopfront"));
        assertFalse(ReportQueryService.isReportableSale("PARKED", null));
        assertFalse(ReportQueryService.isReportableSale("VOIDED", "shopfront"));
        assertFalse(ReportQueryService.isReportableSale(null, "shopfront"));
    }

    @Test
    void dailySalesSqlUsesShopfrontParityPredicate() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doReturn(List.of(Map.of(
                "total_sales", 5038.48,
                "transaction_count", 162,
                "cost", 3620.12
        ))).when(jdbc).queryForList(anyString(), any(Object[].class));
        ReportQueryService service = new ReportQueryService(jdbc);

        service.dailySales(87L, LocalDate.of(2026, 11, 9));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture(), any(Object[].class));
        String query = sql.getValue();
        assertTrue(query.contains(ReportQueryService.REPORTABLE_SALE_STATUS_SQL));
        assertTrue(query.contains("s.status = 'INCOMPLETE'"));
        assertTrue(query.contains("s.status = 'REFUNDED'"));
        assertTrue(query.contains("COALESCE(p.cost_percentage, 0) = 0"));
        assertFalse(query.contains("s.status = 'PARKED'"));
    }

    @Test
    void dashboardReportSqlCastsBoundDateStrings() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doReturn(List.of()).when(jdbc).queryForList(anyString(), any(Object[].class));
        ReportQueryService service = new ReportQueryService(jdbc);
        LocalDate day = LocalDate.of(2026, 11, 9);

        service.dailySales(87L, day);
        service.weeklySales(87L, day);
        service.thisMonthSales(87L, day);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, times(3)).queryForList(sql.capture(), args.capture());
        for (int i = 0; i < sql.getAllValues().size(); i++) {
            String query = sql.getAllValues().get(i);
            assertTrue(query.contains("CAST(? AS DATE)"), query);
            assertEquals(query.chars().filter(c -> c == '?').count(),
                    args.getAllValues().get(i).length, "placeholder/argument mismatch: " + query);
        }
        assertTrue(sql.getAllValues().get(0).contains("= CAST(? AS DATE)"));
        assertTrue(sql.getAllValues().get(1).contains(">= CAST(? AS DATE)"));
        assertTrue(sql.getAllValues().get(1).contains("<= CAST(? AS DATE)"));
        assertTrue(sql.getAllValues().get(1).contains("GROUP BY d"));
        assertFalse(sql.getAllValues().get(1).contains("GROUP BY COALESCE"));
    }
}
