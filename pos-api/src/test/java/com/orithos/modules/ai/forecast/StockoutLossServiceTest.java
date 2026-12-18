package com.orithos.modules.ai.forecast;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StockoutLossServiceTest {
    @Test
    void estimatesLossFromNonStockoutDemandAndExcludesRecoveredDays() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BusinessTimezoneService zones = mock(BusinessTimezoneService.class);
        when(zones.today(1L)).thenReturn(LocalDate.of(2026, 12, 18));
        ResultSet row = mock(ResultSet.class);
        when(row.getLong("product_id")).thenReturn(501L);
        when(row.getString("name")).thenReturn("Test product");
        when(row.getInt("available_days")).thenReturn(28);
        when(row.getDouble("baseline_daily_units")).thenReturn(2d);
        when(row.getInt("stockout_days")).thenReturn(5);
        when(row.getDouble("units_sold_on_stockout_days")).thenReturn(1d);
        when(row.getDouble("net_unit_price")).thenReturn(4d);
        when(jdbc.query(any(PreparedStatementCreator.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    RowMapper<?> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(row, 0));
                });

        StockoutLossView result = new StockoutLossService(jdbc, zones)
                .estimate(new TenantContext(1L, 2L, 3L, List.of(3L), Set.of()), 28, 90);

        assertEquals("READ_ONLY", result.status());
        assertEquals(LocalDate.of(2026, 11, 20), result.fromDate());
        assertEquals(LocalDate.of(2026, 12, 17), result.toDate());
        assertEquals(9d, result.estimatedLostUnits(), 0.001d);
        assertEquals(36d, result.estimatedLostRevenueExGst(), 0.01d);
        assertEquals(1, result.productCount());
        assertEquals(1, result.items().size());
        assertEquals(9d, result.items().getFirst().estimatedLostUnits(), 0.001d);
        assertEquals(36d, result.items().getFirst().estimatedLostRevenueExGst(), 0.01d);
    }

    @Test
    void returnsEmptyEstimateWhenNoVerifiedStockoutsExist() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BusinessTimezoneService zones = mock(BusinessTimezoneService.class);
        when(zones.today(1L)).thenReturn(LocalDate.of(2026, 12, 18));
        when(jdbc.query(any(PreparedStatementCreator.class), any(RowMapper.class)))
                .thenReturn(List.of());

        StockoutLossView result = new StockoutLossService(jdbc, zones)
                .estimate(new TenantContext(1L, 2L, 3L, List.of(3L), Set.of()), 28, 90);

        assertEquals(0d, result.estimatedLostUnits(), 0.001d);
        assertEquals(0d, result.estimatedLostRevenueExGst(), 0.01d);
        assertEquals(0, result.productCount());
        assertEquals(List.of(), result.items());
    }
}
