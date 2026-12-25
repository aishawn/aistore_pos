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
    }

    private static AssistantResult result(String intent, String fastPath, String dataStatus, String continuation) {
        ReportTable table = "qa".equals(intent) ? null
                : new ReportTable(List.of("col"), List.of(Map.of("col", 1)));
        return new AssistantResult("thread", intent, "summary", "answer", Map.of(), null, table, 77L,
                List.of(), List.of(), fastPath, "deterministic", false, "2026-12-25T00:00:00Z",
                "native_report", "current_authenticated_store", "2026-12-24", "2026-12-24",
                "Australia/Melbourne", dataStatus, List.of(), continuation);
    }
}
