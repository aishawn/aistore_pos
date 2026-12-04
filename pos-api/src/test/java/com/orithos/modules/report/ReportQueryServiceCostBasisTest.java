package com.orithos.modules.report;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Locks the cost basis of the daily overview: sale_item.cost is a unit cost on every row, so the
 * daily cost must multiply by quantity. Summing the bare cost (the old Shopfront special case)
 * understates COGS on multi-unit lines and inflates the margin the owner sees.
 */
class ReportQueryServiceCostBasisTest {

    @Test
    void dailyCostMultipliesUnitCostByQuantity() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        ReportQueryService service = new ReportQueryService(jdbc);

        Method method = ReportQueryService.class.getDeclaredMethod(
                "nativeSalesByDay", long.class, long.class, LocalDate.class, LocalDate.class);
        method.setAccessible(true);
        LocalDate today = LocalDate.now();
        method.invoke(service, 55L, 87L, today.minusDays(1), today);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture(), any(Object[].class));
        assertTrue(sql.getValue().contains("SUM(si.cost * si.quantity)"),
                "daily cost must be unit cost x quantity");
        assertFalse(sql.getValue().contains("THEN si.cost"),
                "no source-specific cost special case may remain");
    }
}
