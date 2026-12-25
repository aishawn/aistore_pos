package com.orithos.modules.ai.dto;

import com.orithos.modules.ai.PosAssistantGraphService.AssistantResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QueryAgentEvidenceTest {
    @Test
    void answeredReportCarriesPeriodDataSetAndCoverageEvidence() {
        AssistantResult result = result("report_sales", "report_sales", "available", "report_sales");

        QueryAgentEvidence evidence = QueryAgentEvidence.from(result);

        assertEquals("tool-result.v1", evidence.schemaVersion());
        assertEquals("answered", evidence.outcome());
        assertEquals("report_sales", evidence.capability());
        assertEquals("report_sales", evidence.fastPathId());
        assertEquals(77L, evidence.reportId());
        assertEquals("2026-12-24", evidence.periodFrom());
        assertEquals("Australia/Melbourne", evidence.timeZone());
        assertEquals("native_report", evidence.dataSource());
        assertEquals(1, evidence.rowCount());
        assertTrue(evidence.coverage().complete());
        assertEquals("available", evidence.coverage().dataStatus());
        assertTrue(evidence.coverage().warnings().isEmpty());
    }

    @Test
    void incompleteReportCoverageProvidesStableWarningCode() {
        QueryAgentEvidence evidence = QueryAgentEvidence.from(
                result("report_sales", "query_agent", "incomplete", "report_sales"));

        assertEquals("answered", evidence.outcome());
        assertFalse(evidence.coverage().complete());
        assertEquals(List.of("REPORT_DATA_INCOMPLETE"), evidence.coverage().warnings());
    }

    @Test
    void clarificationKeepsTentativeCapabilityButHasNoReportCoverage() {
        AssistantResult result = result("qa", "query_agent_clarify", null, "report_top_product_revenue");

        QueryAgentEvidence evidence = QueryAgentEvidence.from(result);

        assertEquals("needs_clarification", evidence.outcome());
        assertEquals("report_top_product_revenue", evidence.capability());
        assertNull(evidence.coverage());
        assertNull(evidence.rowCount());
    }

    @Test
    void unsupportedAndUnavailableHaveExplicitOutcomes() {
        assertEquals("unsupported", QueryAgentEvidence.from(
                result("qa", "query_agent_unsupported", null, "qa")).outcome());
        assertEquals("unavailable", QueryAgentEvidence.from(
                result("report_sales", "query_agent_unavailable", "unavailable", "report_sales")).outcome());
        assertEquals("unavailable", QueryAgentEvidence.unavailablePart().outcome());
        assertEquals("compound_part_unavailable", QueryAgentEvidence.unavailablePart().fastPathId());
    }

    @Test
    void deterministicGuardFastPathsCarryTheirRealOutcome() {
        assertEquals("unsupported", QueryAgentEvidence.from(
                result("scope_unavailable", "unsupported_brand_ranking", null, "scope_unavailable")).outcome());
        assertEquals("needs_clarification", QueryAgentEvidence.from(
                result("qa", "comparison_clarification", null, "qa")).outcome());
        assertEquals("needs_clarification", QueryAgentEvidence.from(
                result("qa", "pack_quantity_clarification", null, "qa")).outcome());
        assertEquals("needs_clarification", QueryAgentEvidence.from(
                result("qa", "customer_directory_clarify", null, "customer_directory_clarify")).outcome());
        assertEquals("unavailable", QueryAgentEvidence.from(
                result("stock_history_unavailable", "historical_stock_unavailable", null,
                        "stock_history_unavailable")).outcome());
    }

    @Test
    void compoundResponseAggregatesCompletePerPartCoverageWithoutHidingMixedOutcomes() {
        QueryAgentEvidence first = reportSalesEvidence(1);
        QueryAgentEvidence second = reportSalesEvidence(2);
        AssistantResult complete = compound(List.of(part(1, first), part(2, second)));

        QueryAgentEvidence aggregate = QueryAgentEvidence.from(complete);

        assertEquals("answered", aggregate.outcome());
        assertEquals("compound_questions", aggregate.fastPathId());
        assertNull(aggregate.capability());
        assertNull(aggregate.reportId());
        assertEquals(3, aggregate.rowCount());
        assertTrue(aggregate.coverage().complete());
        assertTrue(aggregate.coverage().warnings().isEmpty());
        assertEquals("answered", part(1, first).evidence().outcome());

        QueryAgentEvidence unsupported = new QueryAgentEvidence("tool-result.v1", "unsupported",
                null, "query_agent_unsupported", null, null, null, null, null, null,
                null, null, null);
        AssistantResult mixed = compound(List.of(part(1, first), part(2, unsupported)));
        QueryAgentEvidence partial = QueryAgentEvidence.from(mixed);
        assertEquals("answered", partial.outcome());
        assertFalse(partial.coverage().complete());
        assertEquals("incomplete", partial.coverage().dataStatus());
        assertEquals(List.of("PART_2_UNSUPPORTED"), partial.coverage().warnings());
        assertEquals(1, partial.rowCount());
    }

    @Test
    void compoundWithNoAnsweredClauseIsNotReportedAsAnsweredOrCovered() {
        QueryAgentEvidence unsupported = new QueryAgentEvidence("tool-result.v1", "unsupported",
                null, "query_agent_unsupported", null, null, null, null, null, null,
                null, null, null);
        QueryAgentEvidence clarify = new QueryAgentEvidence("tool-result.v1", "needs_clarification",
                "report_stock", "query_agent_clarify", null, null, null, null, null, null,
                null, null, null);
        AssistantResult mixed = compound(List.of(part(1, unsupported), part(2, clarify)));

        QueryAgentEvidence aggregate = QueryAgentEvidence.from(mixed);

        assertEquals("needs_clarification", aggregate.outcome());
        assertNull(aggregate.coverage());
        assertNull(aggregate.rowCount());
    }

    private static AssistantResult result(String intent, String fastPath, String dataStatus, String continuation) {
        ReportTable table = "qa".equals(intent) ? null
                : new ReportTable(List.of("col"), List.of(Map.of("col", 1)));
        return new AssistantResult("thread", intent, "summary", "answer", Map.of(), null, table, 77L,
                List.of(), List.of(), fastPath, "deterministic", false, "2026-12-25T00:00:00Z",
                "native_report", "current_authenticated_store", "2026-12-24", "2026-12-24",
                "Australia/Melbourne", dataStatus, List.of(), continuation);
    }

    private static QueryAgentEvidence reportSalesEvidence(int rows) {
        return new QueryAgentEvidence("tool-result.v1", "answered", "report_sales", "query_agent",
                77L, "2026-12-24", "2026-12-24", "Australia/Melbourne", "2026-12-25T00:00:00Z",
                "native_report", "current_authenticated_store", rows,
                new QueryAgentEvidence.Coverage(true, "available", List.of()));
    }

    private static AssistantAnswerPart part(int index, QueryAgentEvidence evidence) {
        return new AssistantAnswerPart(index, "clause " + index, evidence.capability(), "summary",
                "answer", Map.of(), List.of(), evidence.reportId(), null, evidence.fastPathId(),
                "deterministic", false, false, evidence.dataAsOf(), evidence.dataSource(),
                evidence.storeScope(), evidence.periodFrom(), evidence.periodTo(), evidence.timeZone(),
                "available", evidence);
    }

    private static AssistantResult compound(List<AssistantAnswerPart> parts) {
        return new AssistantResult("thread", "compound", "summary", "answer", Map.of(), null, null,
                null, List.of(), List.of(), "compound_questions", "compound", false, null, null,
                null, null, null, null, "incomplete", parts, null);
    }
}
