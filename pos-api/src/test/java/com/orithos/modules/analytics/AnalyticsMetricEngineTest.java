package com.orithos.modules.analytics;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.orithos.modules.analytics.AnalyticsMetricCatalog.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AnalyticsMetricEngineTest {

    @Test
    void summaryUsesOneSetOfDefinitions() {
        Map<String, BigDecimal> values = AnalyticsMetricEngine.summary(completePayload());

        assertEquals(new BigDecimal("1100.00"), values.get(REVENUE));
        assertEquals(new BigDecimal("1000.00"), values.get(NET_SALES));
        assertEquals(new BigDecimal("1200.00"), values.get(GROSS_SALES));
        assertEquals(new BigDecimal("100.00"), values.get(REFUNDS));
        assertEquals(new BigDecimal("600.00"), values.get(GROSS_PROFIT));
        assertEquals(new BigDecimal("60.00"), values.get(GROSS_MARGIN));
        assertEquals(new BigDecimal("120.00"), values.get(AVERAGE_SALE));
        assertEquals(new BigDecimal("10"), values.get(TRANSACTIONS));
    }

    @Test
    void incompleteCostNeverBecomesZeroProfit() {
        Map<String, Object> payload = completePayload();
        payload.put("costAvailable", false);

        Map<String, BigDecimal> values = AnalyticsMetricEngine.summary(payload);

        assertEquals(new BigDecimal("1000.00"), values.get(NET_SALES));
        assertNull(values.get(COST));
        assertNull(values.get(GROSS_PROFIT));
        assertNull(values.get(GROSS_MARGIN));
    }

    @Test
    void incompleteTaxHidesTaxDependentMetricsButKeepsRecordedCost() {
        Map<String, Object> payload = completePayload();
        payload.put("taxAvailable", false);

        Map<String, BigDecimal> values = AnalyticsMetricEngine.summary(payload);

        assertNull(values.get(NET_SALES));
        assertNull(values.get(TAX));
        assertNull(values.get(GROSS_PROFIT));
        assertNull(values.get(GROSS_MARGIN));
        assertEquals(new BigDecimal("400.00"), values.get(COST));
    }

    @Test
    void dailyRowsAndEmptySalesFollowTheSameRules() {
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

        Map<String, BigDecimal> values = AnalyticsMetricEngine.day(day);

        assertEquals(new BigDecimal("200.00"), values.get(NET_SALES));
        assertEquals(new BigDecimal("120.00"), values.get(GROSS_PROFIT));
        assertEquals(new BigDecimal("60.00"), values.get(GROSS_MARGIN));
        assertEquals(new BigDecimal("110.00"), values.get(AVERAGE_SALE));
        assertEquals(new BigDecimal("2"), values.get(TRANSACTIONS));
    }

    @Test
    void changePercentageHandlesMissingAndZeroBaselines() {
        assertEquals(new BigDecimal("25.00"),
                AnalyticsMetricEngine.changePct(new BigDecimal("100"), new BigDecimal("80")));
        assertEquals(new BigDecimal("-25.00"),
                AnalyticsMetricEngine.changePct(new BigDecimal("60"), new BigDecimal("80")));
        assertNull(AnalyticsMetricEngine.changePct(new BigDecimal("100"), BigDecimal.ZERO));
        assertNull(AnalyticsMetricEngine.changePct(null, new BigDecimal("80")));
    }

    private static Map<String, Object> completePayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("revenue", 1100);
        payload.put("grossSales", 1200);
        payload.put("refunds", 100);
        payload.put("refundTransactions", 1);
        payload.put("tax", 100);
        payload.put("cost", 400);
        payload.put("discount", 50);
        payload.put("transactions", 10);
        payload.put("costAvailable", true);
        payload.put("taxAvailable", true);
        return payload;
    }
}
