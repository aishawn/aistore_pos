package com.orithos.modules.ai.report;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.orithos.modules.ai.agent.CapabilityRegistry;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReportPlanGateNodeTest {
    private final ReportPlanGateNode gate = new ReportPlanGateNode(new CapabilityRegistry());

    @Test
    void registeredCapabilityWithRequiredInputsPassesUnchanged() {
        OverAllState state = state("report_stock", Map.of("query", "Peroni"));

        assertTrue(gate.apply(state).isEmpty());
    }

    @Test
    void unknownCapabilityIsRejectedBeforeAnyReportHandlerRuns() {
        Map<String, Object> result = gate.apply(state("customer_ranking", Map.of()));

        assertEquals("qa", result.get("intent"));
        assertEquals("report_plan_rejected", result.get("fast_path_id"));
        assertEquals("deterministic", result.get("route_source"));
        assertTrue(result.get("intent_summary").toString().contains("不会改用其他报表"));
        assertEquals(Map.of(), result.get("slots"));
    }

    @Test
    void missingRequiredProductForAStockReportIsRejectedInsteadOfQueryingStorewideStock() {
        Map<String, Object> result = gate.apply(state("report_stock", Map.of()));

        assertEquals("qa", result.get("intent"));
        assertTrue(result.get("intent_summary").toString().contains("缺少必需的查询信息"));
        assertFalse(result.containsKey("report_rows"));
    }

    @Test
    void unknownFilterSlotIsRejectedInsteadOfBeingSilentlyDropped() {
        Map<String, Object> result = gate.apply(state("report_sales",
                Map.of("from", "2026-12-24", "to", "2026-12-24", "category", "啤酒", "customerId", "42")));

        assertEquals("qa", result.get("intent"));
        assertEquals("report_plan_rejected", result.get("fast_path_id"));
        assertEquals("UNSUPPORTED_SLOT:customerId", result.get("report_plan_error"));
    }

    @Test
    void deterministicProductAliasStillPassesTheSameExecutionContract() {
        assertTrue(gate.apply(state("report_sales", Map.of(
                "from", "2026-12-24", "to", "2026-12-24",
                "product_name", "Peroni", "product_id", "12", "sales_tax_basis", "inclusive"))).isEmpty());
        assertTrue(gate.apply(state("report_top_product", Map.of(
                "from", "2026-12-24", "to", "2026-12-24",
                "limit", "5", "focus_product_name", "Peroni"))).isEmpty());
    }

    @Test
    void carriedMetricContextFromAPeriodFollowUpPassesTheExecutionContract() {
        // "昨天啤酒营业额" -> "那前天呢": the relative follow-up carries the previous
        // metric so a later "差多少？" can still be answered from the two turns.
        assertTrue(gate.apply(state("report_sales", Map.of(
                "from", "2026-12-29", "to", "2026-12-29", "category", "啤酒",
                "ctx_prev_metric_value", "859.76", "ctx_prev_metric_intent", "report_sales",
                "ctx_prev_period_from", "2026-12-30", "ctx_prev_period_to", "2026-12-30"))).isEmpty());
        assertTrue(gate.apply(state("report_aov", Map.of(
                "from", "2026-12-23", "to", "2026-12-23",
                "ctx_prev_metric_value", "12.34", "ctx_prev_metric_intent", "report_aov",
                "ctx_prev_period_from", "2026-12-30", "ctx_prev_period_to", "2026-12-30"))).isEmpty());
    }

    @Test
    void unsupportedAdhocStillReachesItsExistingRefusalPath() {
        assertTrue(gate.apply(state("report_adhoc", Map.of())).isEmpty());
    }

    private static OverAllState state(String intent, Map<String, String> slots) {
        OverAllState state = mock(OverAllState.class);
        when(state.value("intent", String.class)).thenReturn(Optional.of(intent));
        when(state.value("question", String.class)).thenReturn(Optional.of("查一下"));
        when(state.value("slots")).thenReturn(Optional.of(slots));
        return state;
    }
}
