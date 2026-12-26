package com.orithos.modules.report;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class CustomerOwingSummaryTest {
    @Test
    void summarisesPositiveAndNegativeAccountBalancesWithoutCallingThemReceivables() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doReturn(Map.of(
                "customer_count", 21L, "positive_owing_customers", 3L,
                "negative_balance_customers", 1L, "positive_owing_total", new BigDecimal("20056.01"),
                "negative_balance_total", new BigDecimal("-12.50")))
                .when(jdbc).queryForMap(anyString(), any(Object[].class));
        ReportQueryService service = new ReportQueryService(jdbc);

        ReportQueryService.CustomerOwingSummary result = service.customerOwingSummary(87L);

        assertEquals(21, result.customerCount());
        assertEquals(3, result.positiveOwingCustomers());
        assertEquals(1, result.negativeBalanceCustomers());
        assertEquals(new BigDecimal("20056.01"), result.positiveOwingTotal());
        assertEquals(new BigDecimal("-12.50"), result.negativeBalanceTotal());
        org.mockito.ArgumentCaptor<String> sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForMap(sql.capture(), any(Object[].class));
        assertTrue(sql.getValue().contains("current_owing"));
        assertTrue(sql.getValue().contains("deleted_at IS NULL"));
        assertTrue(sql.getValue().contains("outlet_id = ?"));
    }
}
