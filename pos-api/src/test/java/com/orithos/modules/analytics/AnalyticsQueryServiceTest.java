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

    private static AnalyticsDtos.MetricValue metric(AnalyticsDtos.OverviewResponse response, String key) {
        return response.metrics().stream().filter(metric -> metric.key().equals(key)).findFirst()
                .orElseThrow();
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
