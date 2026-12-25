package com.orithos.modules.ai.dto;

import com.orithos.modules.ai.PosAssistantGraphService;
import com.orithos.modules.ai.report.ReportTemplateRegistry;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Additive, machine-readable evidence envelope for a single assistant result.
 * It describes what produced the answer and how complete the underlying data
 * is; it does not contain a new copy of the numeric table or any private data.
 */
public record QueryAgentEvidence(
        @Schema(description = "Version of this evidence envelope.", example = "tool-result.v1")
        String schemaVersion,
        @Schema(description = "Outcome: answered, needs_clarification, unsupported, unavailable, denied or not_applicable.")
        String outcome,
        @Schema(description = "Registered report capability that produced or was tentatively selected for the result.")
        String capability,
        @Schema(description = "Fast-path/planner route identifier, e.g. query_agent or report_sales.")
        String fastPathId,
        @Schema(description = "Report snapshot id when available.")
        Long reportId,
        @Schema(description = "Resolved report period start date.")
        String periodFrom,
        @Schema(description = "Resolved report period end date.")
        String periodTo,
        @Schema(description = "Timezone used to resolve the period.")
        String timeZone,
        @Schema(description = "Data freshness label when the source provides one.")
        String dataAsOf,
        @Schema(description = "Data source label.")
        String dataSource,
        @Schema(description = "Store scope label.")
        String storeScope,
        @Schema(description = "Number of report rows for an answered report result.")
        Integer rowCount,
        @Schema(description = "Coverage details for report-backed answers; null for non-report outcomes.")
        Coverage coverage
) {
    public static final String SCHEMA_VERSION = "tool-result.v1";

    public QueryAgentEvidence {
        coverage = coverage == null ? null : new Coverage(coverage.complete(), coverage.dataStatus(),
                coverage.warnings() == null ? List.of() : List.copyOf(coverage.warnings()));
    }

    public static QueryAgentEvidence from(PosAssistantGraphService.AssistantResult result) {
        String intent = result.intent() == null ? "" : result.intent().trim();
        String fastPath = result.fastPathId() == null ? "" : result.fastPathId().trim();
        String continuation = result.continuityIntent() == null ? "" : result.continuityIntent().trim();
        String capability = isReportCapability(intent) ? intent
                : (isReportCapability(continuation) ? continuation : null);
        String outcome = outcome(intent, fastPath, result.reportDataStatus());
        Integer rows = result.table() == null || result.table().rows() == null
                ? null : result.table().rows().size();
        Coverage coverage = null;
        if ("answered".equals(outcome) && capability != null) {
            String status = result.reportDataStatus() == null || result.reportDataStatus().isBlank()
                    ? "unknown" : result.reportDataStatus().trim().toLowerCase(Locale.ROOT);
            boolean complete = "available".equals(status) || "no_data".equals(status);
            List<String> warnings = new ArrayList<>();
            if (!complete) warnings.add("REPORT_DATA_" + status.toUpperCase(Locale.ROOT));
            coverage = new Coverage(complete, status, warnings);
        }
        return new QueryAgentEvidence(SCHEMA_VERSION, outcome, capability, fastPath, result.reportId(),
                emptyToNull(result.reportPeriodFrom()), emptyToNull(result.reportPeriodTo()),
                emptyToNull(result.reportTimeZone()), emptyToNull(result.dataAsOf()),
                emptyToNull(result.dataSource()), emptyToNull(result.storeScope()), rows, coverage);
    }

    private static String outcome(String intent, String fastPathId, String dataStatus) {
        if ("query_agent_clarify".equals(fastPathId)) return "needs_clarification";
        if ("query_agent_unsupported".equals(fastPathId) || "report_plan_rejected".equals(fastPathId)
                || "report_adhoc".equals(intent)) return "unsupported";
        if ("query_agent_unavailable".equals(fastPathId) || "unavailable".equalsIgnoreCase(dataStatus)) {
            return "unavailable";
        }
        if ("query_agent".equals(fastPathId) || ReportTemplateRegistry.TEMPLATE_INTENTS.contains(intent)) {
            return "answered";
        }
        if ("restricted_request".equals(fastPathId)) return "denied";
        return "not_applicable";
    }

    private static boolean isReportCapability(String intent) {
        return ReportTemplateRegistry.TEMPLATE_INTENTS.contains(intent);
    }

    private static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    public record Coverage(
            @Schema(description = "Whether the report source reports complete/usable coverage.")
            boolean complete,
            @Schema(description = "Raw report data status, e.g. available, no_data, incomplete or unavailable.")
            String dataStatus,
            @Schema(description = "Stable warning codes when coverage is not complete.")
            List<String> warnings) {}
}
