package com.orithos.modules.ai.replenishment;

import com.orithos.common.BusinessException;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.forecast.ForecastDtos;
import com.orithos.modules.ai.forecast.ForecastService;
import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReplenishmentForecastIntegrationTest {
    private static final TenantContext TENANT = new TenantContext(1L, 2L, 3L, List.of(3L), Set.of());
    private static final ZoneId ZONE = ZoneId.of("Australia/Melbourne");

    @Test
    void usesValidatedAiForecastAndCensoredDemandQuality() throws Exception {
        ForecastService forecast = mock(ForecastService.class);
        List<ForecastDtos.Point> points = new ArrayList<>();
        for (int index = 0; index < 28; index++) {
            points.add(new ForecastDtos.Point(LocalDate.now(ZONE).plusDays(index + 1L), 3d, 4d, 5d));
        }
        when(forecast.forecast(any(TenantContext.class), anyInt())).thenReturn(
                new ForecastDtos.Response("per_product_selected", "7", "orithos-ledger-test", 28,
                        List.of(new ForecastDtos.Item(501L, points, "CENSORED_DEMAND", "LOW",
                                "seasonal_naive_ew_v1", "ROLLING_BACKTEST", "rolling_wape"))));

        var service = new ReplenishmentWorkspaceService(jdbc(), "true", zones(), forecast);
        var plan = service.plan(TENANT, 7, false, false, false);
        var product = plan.products().getFirst();

        assertEquals("seasonal_naive_ew_v1", product.method());
        assertEquals(3d, product.unitsPerDay(), 0.0001d);
        assertEquals(36d, product.suggestedQuantity(), 0.0001d);
        assertEquals("CENSORED_DEMAND", product.forecastQuality());
        assertEquals("LOW", product.forecastConfidence());
        assertEquals("LOW", product.confidence());
        assertEquals("ROLLING_BACKTEST", product.selectionStatus());
        assertEquals("rolling_wape", product.selectionMetric());
        assertTrue(product.reason().contains("AI forecast"));
        assertTrue(product.reason().contains("P80 buffer"));
        assertTrue(product.shortReason().contains("order 36 units"));
        assertTrue(product.reasonParts().stream().anyMatch(part -> part.contains("P80 buffer: +9.00")));
        assertTrue(product.warnings().isEmpty());
        assertTrue(product.reason().contains("censored demand"));
        assertTrue(plan.forecast().enabled());
        assertEquals("AVAILABLE", plan.forecast().status());
        assertEquals("per_product_selected", plan.forecast().modelSelection());
        assertEquals("7", plan.forecast().modelVersion());
        assertEquals(1, plan.catalogueCoverage().forecastedProducts());
        verify(forecast, times(1)).forecast(any(TenantContext.class), eq(28));

        // A short-lived cache avoids another model call when the page is refreshed.
        service.plan(TENANT, 7, false, false, false);
        verify(forecast, times(1)).forecast(any(TenantContext.class), anyInt());
    }

    @Test
    void fallsBackToRulesWhenTheForecastServiceFails() throws Exception {
        ForecastService forecast = mock(ForecastService.class);
        when(forecast.forecast(any(TenantContext.class), anyInt()))
                .thenThrow(new BusinessException(50331, "forecast unavailable"));

        var plan = new ReplenishmentWorkspaceService(jdbc(), "true", zones(), forecast)
                .plan(TENANT, 7, false, false, false);
        var product = plan.products().getFirst();

        assertEquals("rules_v1_weighted_velocity", product.method());
        assertEquals(0.5d, product.unitsPerDay(), 0.0001d);
        assertEquals(6d, product.suggestedQuantity(), 0.0001d);
        assertNull(product.forecastQuality());
        assertFalse(plan.forecast().enabled());
        assertEquals("UNAVAILABLE", plan.forecast().status());
        assertEquals("rules_v1_weighted_velocity", plan.forecast().modelSelection());
        assertEquals(0, plan.catalogueCoverage().forecastedProducts());
    }

    @Test
    void doesNotUseAValidResponseThatHasNoUsableProductForecast() throws Exception {
        ForecastService forecast = mock(ForecastService.class);
        when(forecast.forecast(any(TenantContext.class), anyInt())).thenReturn(
                new ForecastDtos.Response("per_product_selected", "7", "orithos-ledger-test", 28,
                        List.of(new ForecastDtos.Item(501L,
                                List.of(new ForecastDtos.Point(LocalDate.now(ZONE), 2d, 2d, 2d)),
                                "INSUFFICIENT_HISTORY", "LOW", null, "INSUFFICIENT_HISTORY", null))));

        var plan = new ReplenishmentWorkspaceService(jdbc(), "true", zones(), forecast)
                .plan(TENANT, 7, false, false, false);
        var product = plan.products().getFirst();

        assertEquals("rules_v1_weighted_velocity", product.method());
        assertEquals("INSUFFICIENT_HISTORY", product.forecastQuality());
        assertFalse(plan.forecast().enabled());
        assertEquals("UNAVAILABLE", plan.forecast().status());
        assertEquals(0, plan.catalogueCoverage().forecastedProducts());
    }

    @Test
    void addsSameRunForecastDetailOnlyWhenRequested() throws Exception {
        ForecastService forecast = mock(ForecastService.class);
        List<ForecastDtos.Point> points = new ArrayList<>();
        for (int index = 0; index < 28; index++) {
            points.add(new ForecastDtos.Point(LocalDate.now(ZONE).plusDays(index + 1L), 3d, 4d, 5d));
        }
        when(forecast.forecast(any(TenantContext.class), anyInt())).thenReturn(
                new ForecastDtos.Response("per_product_selected", "8", "orithos-ledger-test", 28,
                        List.of(new ForecastDtos.Item(501L, points, "CENSORED_DEMAND", "LOW",
                                "seasonal_naive_ew_v1", "ROLLBACK", "rolling_wape"))));
        LocalDate end = LocalDate.now(ZONE);
        List<ForecastDtos.HistoryPoint> historyPoints = new ArrayList<>();
        for (int index = 0; index < 56; index++) {
            historyPoints.add(new ForecastDtos.HistoryPoint(end.minusDays(55L - index), 3d,
                    index < 55, index == 40 || index == 50, index == 0));
        }
        when(forecast.history(any(TenantContext.class), eq(501L), eq(56))).thenReturn(
                new ForecastDtos.History(end.minusDays(55), end, end.minusDays(1), ZONE.getId(),
                        "SHOPFRONT_INVENTORY_AT_DATE", historyPoints));
        when(forecast.tradingClosureDates(any(TenantContext.class), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(Set.of());
        ReplenishmentWorkspaceService service = new ReplenishmentWorkspaceService(jdbc(), "true", zones(), forecast);

        assertNull(service.plan(TENANT, 7, false, false, false).forecastDetail());
        var plan = service.plan(TENANT, 7, false, false, false, 501L);
        var detail = plan.forecastDetail();
        assertNotNull(detail);
        assertTrue(detail.forecast().applied());
        assertEquals(28, detail.forecast().horizonDays());
        assertEquals(28, detail.forecast().points().size());
        assertEquals(9, detail.forecast().effectiveCoverageDays());
        assertEquals(9, detail.calculation().coverageDays());
        assertEquals(3d, detail.calculation().dailyDemand(), 0.0001d);
        assertEquals(27d, detail.calculation().forecastDemandUnits(), 0.0001d);
        assertEquals(9d, detail.calculation().safetyBufferUnits(), 0.0001d);
        assertEquals(36d, detail.calculation().targetUnits(), 0.0001d);
        assertEquals(36d, detail.calculation().suggestedQuantity(), 0.0001d);
        assertEquals(7, detail.calculation().reviewDays());
        assertEquals(2, detail.calculation().leadTimeDays());
        assertFalse(detail.calculation().leadTimeAssumed());
        assertEquals("CASE", detail.calculation().roundedBy());
        var product = plan.products().getFirst();
        assertEquals(36d, product.demandShortfallQuantity(), 0.0001d);
        assertEquals(36d, product.candidateOrderQuantity(), 0.0001d);
        assertFalse(product.coverageOnlyTarget());
        assertEquals(36d, plan.snapshot().demandShortfallUnits(), 0.0001d);
        assertEquals(36d, plan.snapshot().candidateOrderUnits(), 0.0001d);
        assertEquals(56, detail.history().points().size());
        assertFalse(detail.history().points().getLast().isComplete());
        assertEquals(2, detail.basis().stockoutDaysLast28());
        assertTrue(detail.warnings().contains("STOCKOUT_ADJUSTED"));
        assertTrue(detail.warnings().contains("LOW_CONFIDENCE"));
        verify(forecast, times(1)).forecast(any(TenantContext.class), anyInt());
        verify(forecast, times(1)).history(any(TenantContext.class), eq(501L), eq(56));
    }

    private static JdbcTemplate jdbc() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ResultSet row = mock(ResultSet.class);
        when(row.getLong("id")).thenReturn(501L);
        when(row.getString("name")).thenReturn("Test product");
        when(row.getString("sku")).thenReturn("TEST-501");
        when(row.getDouble("case_quantity")).thenReturn(6d);
        when(row.getObject("on_hand")).thenReturn(0d);
        when(row.getDouble("on_order")).thenReturn(0d);
        when(row.getTimestamp("inventory_updated_at")).thenReturn(Timestamp.from(Instant.now()));
        when(row.getDouble("sold_7d")).thenReturn(3.5d);
        when(row.getDouble("recent_units")).thenReturn(14d);
        when(row.getDouble("previous_units")).thenReturn(14d);
        when(row.getObject("unit_cost")).thenReturn(2d);
        when(row.getObject("unit_price")).thenReturn(4d);
        when(row.getObject("supplier_id", Long.class)).thenReturn(7L);
        when(row.getString("supplier_name")).thenReturn("Test supplier");
        when(row.getLong("supplier_link_count")).thenReturn(1L);
        when(row.getDouble("minimum_order")).thenReturn(1d);
        when(row.getObject("lead_time_days", Integer.class)).thenReturn(2);
        when(row.getString("lead_time_source")).thenReturn("MANUAL");
        when(jdbc.query(any(PreparedStatementCreator.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    RowMapper<?> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(row, 0));
                });
        when(jdbc.queryForObject(anyString(), eq(String.class), any(Object[].class)))
                .thenReturn("Test store");
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);
        return jdbc;
    }

    private static BusinessTimezoneService zones() {
        BusinessTimezoneService zones = mock(BusinessTimezoneService.class);
        when(zones.zoneForVendor(1L)).thenReturn(ZONE);
        return zones;
    }
}
