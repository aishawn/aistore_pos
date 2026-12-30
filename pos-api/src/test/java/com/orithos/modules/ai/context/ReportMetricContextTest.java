package com.orithos.modules.ai.context;

import com.orithos.modules.ai.dto.ReportTable;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportMetricContextTest {

    private static ReportTable table(String column, String... values) {
        List<Map<String, Object>> rows = new java.util.ArrayList<>();
        for (String value : values) {
            rows.add(Map.of(column, new BigDecimal(value)));
        }
        return new ReportTable(List.of(column), rows);
    }

    @Test
    void comparisonRowAnswersDifferenceFollowUpFromTheShownPeriods() {
        ReportTable table = new ReportTable(
                List.of("comparison", "firstDate", "secondDate", "first", "second"),
                List.of(Map.of(
                        "comparison", true,
                        "firstDate", "2026-12-30",
                        "secondDate", "2026-12-28",
                        "first", Map.of("sales", new BigDecimal("4492.49")),
                        "second", Map.of("sales", new BigDecimal("4802.00")))));
        Map<String, String> slots = ReportAnswerContext.captureIntoSlots("report_sales", table);

        String zh = ReportAnswerContext.tryAnswer("差多少？", "report_sales", slots, true).orElseThrow();
        assertTrue(zh.contains("2026-12-30"));
        assertTrue(zh.contains("2026-12-28"));
        assertTrue(zh.contains("AUD 4492.49"));
        assertTrue(zh.contains("AUD 4802.00"));
        assertTrue(zh.contains("少 AUD 309.51"));
        assertTrue(zh.contains("-6.4%"));

        String en = ReportAnswerContext.tryAnswer("What's the difference?", "report_sales", slots, false).orElseThrow();
        assertTrue(en.contains("revenue was AUD 4492.49"));
        assertTrue(en.contains("down AUD 309.51"));
        assertTrue(en.contains("from 2026-12-28 (AUD 4802.00)"));
    }

    @Test
    void dailySalesAndQuantityRowsAreSummedIntoAScalarMetric() {
        ReportTable sales = new ReportTable(
                List.of("date", "sales"),
                List.of(
                        Map.of("date", "2026-12-21", "sales", new BigDecimal("100.50")),
                        Map.of("date", "2026-12-22", "sales", new BigDecimal("200.25"))));
        Map<String, String> salesSlots = ReportAnswerContext.captureIntoSlots("report_sales", sales);
        assertEquals("300.75", salesSlots.get(ReportMetricContext.METRIC_VALUE));
        assertEquals("report_sales", salesSlots.get(ReportMetricContext.METRIC_INTENT));

        ReportTable qty = new ReportTable(
                List.of("date", "qty"),
                List.of(
                        Map.of("date", "2026-12-21", "qty", new BigDecimal("12")),
                        Map.of("date", "2026-12-22", "qty", new BigDecimal("36"))));
        Map<String, String> qtySlots = ReportAnswerContext.captureIntoSlots("report_qty", qty);
        assertEquals("48", qtySlots.get(ReportMetricContext.METRIC_VALUE));
        assertEquals("report_qty", qtySlots.get(ReportMetricContext.METRIC_INTENT));
    }

    @Test
    void averageTicketScalarIsCapturedFromItsNativeRow() {
        ReportTable table = new ReportTable(
                List.of("aov", "tickets", "sales"),
                List.of(Map.of(
                        "aov", new BigDecimal("41.99"),
                        "tickets", 5L,
                        "sales", new BigDecimal("209.95"))));
        Map<String, String> slots = ReportAnswerContext.captureIntoSlots("report_aov", table);
        assertEquals("41.99", slots.get(ReportMetricContext.METRIC_VALUE));
        assertEquals("report_aov", slots.get(ReportMetricContext.METRIC_INTENT));
        assertTrue(ReportAnswerContext.tryAnswer("今天营业额", "report_aov", slots, true).isEmpty());
    }

    @Test
    void carriedMetricAcrossAPeriodSwitchAnswersIncreaseChronologically() {
        Map<String, String> previous = new LinkedHashMap<>();
        previous.put("ctx_period_from", "2026-12-30");
        previous.put("ctx_period_to", "2026-12-30");
        previous.putAll(ReportAnswerContext.captureIntoSlots("report_aov", new ReportTable(
                List.of("aov", "tickets", "sales"),
                List.of(Map.of(
                        "aov", new BigDecimal("41.99"),
                        "tickets", 5L,
                        "sales", new BigDecimal("209.95"))))));

        Map<String, String> slots = new LinkedHashMap<>();
        ReportMetricContext.carryPreviousMetric(slots, previous);
        assertFalse(slots.containsKey(ReportMetricContext.METRIC_VALUE));
        assertEquals("41.99", slots.get(ReportMetricContext.PREV_VALUE));
        assertEquals("report_aov", slots.get(ReportMetricContext.PREV_INTENT));
        assertEquals("2026-12-30", slots.get(ReportMetricContext.PREV_PERIOD_FROM));

        slots.put("ctx_period_from", "2026-12-23");
        slots.put("ctx_period_to", "2026-12-23");
        slots.putAll(ReportAnswerContext.captureIntoSlots("report_aov", new ReportTable(
                List.of("aov", "tickets", "sales"),
                List.of(Map.of(
                        "aov", new BigDecimal("40.53"),
                        "tickets", 4L,
                        "sales", new BigDecimal("162.12"))))));

        String zh = ReportAnswerContext.tryAnswer("涨了多少？", "report_aov", slots, true).orElseThrow();
        assertTrue(zh.contains("2026-12-30 平均客单价 AUD 41.99"));
        assertTrue(zh.contains("2026-12-23 的 AUD 40.53"));
        assertTrue(zh.contains("高 AUD 1.46"));
        assertTrue(zh.contains("+3.6%"));
    }

    @Test
    void deltaFollowUpWithoutTwoValuesIsNotAnswered() {
        Map<String, String> onlyCurrent = Map.of(
                ReportMetricContext.METRIC_VALUE, "48",
                ReportMetricContext.METRIC_INTENT, "report_qty");
        assertTrue(ReportMetricContext.tryAnswer("差多少", onlyCurrent, true).isEmpty());
        assertTrue(ReportMetricContext.tryAnswer("那昨天呢", onlyCurrent, true).isEmpty());
        assertTrue(ReportMetricContext.tryAnswer("差多少", Map.of(), true).isEmpty());
    }
}
