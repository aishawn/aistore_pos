package com.orithos.modules.ai.dto;

import com.orithos.modules.ai.PosAssistantGraphService;
import com.orithos.modules.ai.answer.DirectAnswerCapabilities;
import com.orithos.modules.ai.report.ReportTemplateRegistry;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Additive, machine-readable evidence envelope for an assistant result.
 * It describes what produced the answer and how complete the underlying data
 * is; it does not contain a new copy of the numeric table or any private data.
 *
 * <p>Single-question responses describe their one tool result. A compound
 * response carries one envelope per {@code parts[i].evidence}; its top-level
 * envelope is a coarse aggregate: {@code answered} means at least one clause
 * answered, and its coverage is complete only when every clause answered
 * completely. Callers that need the precise per-clause outcome must inspect
 * the parts.</p>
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
        Coverage coverage,
        @Schema(description = "What kind of answer this is: fact, forecast, external_observation. Null for non-answered outcomes.")
        String answerKind
) {
    public static final String SCHEMA_VERSION = "tool-result.v1";

    /** Backward-compatible constructor for callers/tests created before answerKind was added. */
    public QueryAgentEvidence(String schemaVersion, String outcome, String capability, String fastPathId,
                              Long reportId, String periodFrom, String periodTo, String timeZone,
                              String dataAsOf, String dataSource, String storeScope, Integer rowCount,
                              Coverage coverage) {
        this(schemaVersion, outcome, capability, fastPathId, reportId, periodFrom, periodTo, timeZone,
                dataAsOf, dataSource, storeScope, rowCount, coverage, null);
    }

    public QueryAgentEvidence {
        coverage = coverage == null ? null : new Coverage(coverage.complete(), coverage.dataStatus(),
                coverage.warnings() == null ? List.of() : List.copyOf(coverage.warnings()));
    }

    public static QueryAgentEvidence from(PosAssistantGraphService.AssistantResult result) {
        String intent = result.intent() == null ? "" : result.intent().trim();
        String fastPath = result.fastPathId() == null ? "" : result.fastPathId().trim();
        if ("compound_questions".equals(fastPath) && result.parts() != null && !result.parts().isEmpty()) {
            return fromCompound(result, fastPath);
        }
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
        String answerKind = "answered".equals(outcome)
                ? ("capability_directory".equals(fastPath) || "forecast_readiness".equals(fastPath)
                    || "tax_rate_setting".equals(fastPath) ? "help"
                    : DirectAnswerCapabilities.answerKind(capability) == null ? "fact"
                    : DirectAnswerCapabilities.answerKind(capability))
                : null;
        return new QueryAgentEvidence(SCHEMA_VERSION, outcome, capability, fastPath, result.reportId(),
                emptyToNull(result.reportPeriodFrom()), emptyToNull(result.reportPeriodTo()),
                emptyToNull(result.reportTimeZone()), emptyToNull(result.dataAsOf()),
                emptyToNull(result.dataSource()), emptyToNull(result.storeScope()), rows, coverage, answerKind);
    }

    /** Evidence for a compound clause whose isolated execution failed. */
    public static QueryAgentEvidence unavailablePart() {
        return new QueryAgentEvidence(SCHEMA_VERSION, "unavailable", null, "compound_part_unavailable",
                null, null, null, null, null, null, null, null, null);
    }

    /**
     * Coarse aggregate for a compound response. Per-part envelopes remain the
     * source of truth; this lets a consumer distinguish a fully complete
     * multi-question answer from a partial one without reading every part.
     */
    private static QueryAgentEvidence fromCompound(PosAssistantGraphService.AssistantResult result, String fastPath) {
        List<AssistantAnswerPart> parts = result.parts();
        List<String> partOutcomes = parts.stream().map(QueryAgentEvidence::outcomeOf).toList();
        int answered = (int) partOutcomes.stream().filter("answered"::equals).count();
        String outcome;
        if (answered > 0) {
            outcome = "answered";
        } else if (partOutcomes.contains("needs_clarification")) {
            outcome = "needs_clarification";
        } else if (partOutcomes.contains("unavailable")) {
            outcome = "unavailable";
        } else if (partOutcomes.contains("unsupported")) {
            outcome = "unsupported";
        } else if (partOutcomes.contains("denied")) {
            outcome = "denied";
        } else {
            outcome = "not_applicable";
        }

        Coverage coverage = null;
        Integer rowCount = null;
        if (answered > 0) {
            boolean complete = answered == parts.size();
            List<String> warnings = new ArrayList<>();
            int rows = 0;
            boolean anyRowCountKnown = false;
            for (int i = 0; i < parts.size(); i++) {
                QueryAgentEvidence partEvidence = parts.get(i).evidence();
                String partOutcome = partOutcomes.get(i);
                String prefix = "PART_" + (i + 1) + "_";
                if ("answered".equals(partOutcome)) {
                    if (partEvidence == null) {
                        complete = false;
                        warnings.add(prefix + "EVIDENCE_MISSING");
                    } else {
                        if (partEvidence.coverage() == null) {
                            complete = false;
                            warnings.add(prefix + "COVERAGE_MISSING");
                        } else if (!partEvidence.coverage().complete()) {
                            complete = false;
                            for (String warning : partEvidence.coverage().warnings()) {
                                warnings.add(prefix + warning);
                            }
                        }
                        if (partEvidence.rowCount() == null) {
                            complete = false;
                            warnings.add(prefix + "ROW_COUNT_MISSING");
                        } else {
                            rows += partEvidence.rowCount();
                            anyRowCountKnown = true;
                        }
                    }
                } else {
                    complete = false;
                    warnings.add(prefix + partOutcome.toUpperCase(Locale.ROOT));
                }
            }
            coverage = new Coverage(complete, complete ? "available" : "incomplete", warnings);
            rowCount = anyRowCountKnown ? rows : null;
        }

        // A compound response spans at least two clause results, so there is no
        // single report id or capability to attribute to the top-level envelope.
        return new QueryAgentEvidence(SCHEMA_VERSION, outcome, null, fastPath, null,
                emptyToNull(result.reportPeriodFrom()), emptyToNull(result.reportPeriodTo()),
                emptyToNull(result.reportTimeZone()), emptyToNull(result.dataAsOf()),
                emptyToNull(result.dataSource()), emptyToNull(result.storeScope()), rowCount, coverage);
    }

    private static String outcomeOf(AssistantAnswerPart part) {
        QueryAgentEvidence evidence = part.evidence();
        if (evidence != null && evidence.outcome() != null) {
            return evidence.outcome();
        }
        if (part.failed()) return "unavailable";
        return outcome(part.intent() == null ? "" : part.intent(),
                part.fastPathId() == null ? "" : part.fastPathId(), part.reportDataStatus());
    }

    private static String outcome(String intent, String fastPathId, String dataStatus) {
        if ("query_agent_clarify".equals(fastPathId)
                || "comparison_clarification".equals(fastPathId)
                || "reference_clarification".equals(fastPathId)
                || "product_reference_clarification".equals(fastPathId)
                || "pack_quantity_clarification".equals(fastPathId)
                || "customer_directory_clarify".equals(fastPathId)
                || "forecast_clarification".equals(fastPathId)
                || "competitor_price_clarification".equals(fastPathId)) return "needs_clarification";
        if ("query_agent_unsupported".equals(fastPathId) || "report_plan_rejected".equals(fastPathId)
                || fastPathId.startsWith("unsupported_")
                || "report_adhoc".equals(intent)) return "unsupported";
        if ("query_agent_unavailable".equals(fastPathId) || "compound_part_unavailable".equals(fastPathId)
                || "historical_stock_unavailable".equals(fastPathId)
                || "forecast_store_unavailable".equals(fastPathId)
                || "forecast_sku_unavailable".equals(fastPathId)
                || "competitor_price_unavailable".equals(fastPathId)
                || fastPathId.startsWith("unavailable_")
                || "unavailable".equalsIgnoreCase(dataStatus)) {
            return "unavailable";
        }
        if ("competitor_price_denied".equals(fastPathId) || "tax_rate_denied".equals(fastPathId)) return "denied";
        if ("forecast_store_sales".equals(fastPathId) || "competitor_price_observed".equals(fastPathId)) {
            return "answered";
        }
        if ("capability_directory".equals(fastPathId) || "forecast_readiness".equals(fastPathId)
                || "tax_rate_setting".equals(fastPathId)) return "answered";
        if ("query_agent".equals(fastPathId) || isReportCapability(intent)) {
            return "answered";
        }
        if ("restricted_request".equals(fastPathId)) return "denied";
        return "not_applicable";
    }

    private static boolean isReportCapability(String intent) {
        return ReportTemplateRegistry.TEMPLATE_INTENTS.contains(intent)
                || DirectAnswerCapabilities.isDirect(intent);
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
