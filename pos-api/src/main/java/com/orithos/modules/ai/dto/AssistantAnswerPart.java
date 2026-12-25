package com.orithos.modules.ai.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

/**
 * One independently routed, computed and report-backed answer inside a compound assistant turn.
 * Existing top-level answer/table fields remain unchanged for single-question responses.
 */
public record AssistantAnswerPart(
        @Schema(description = "One-based position in the user's original compound question.", example = "1")
        int index,
        @Schema(description = "The user's clause, before any internal date-context completion.")
        String question,
        @Schema(description = "Classified intent for this clause.", example = "report_sales")
        String intent,
        @Schema(description = "Human-readable intent summary for this clause.")
        String intentSummary,
        @Schema(description = "Answer text for this clause.")
        String answer,
        @Schema(description = "Slots resolved for this clause.")
        Map<String, String> slots,
        @Schema(description = "Additive cards produced for this clause.")
        List<AssistantCard> cards,
        @Schema(description = "Report snapshot id for this clause, when available.")
        Long reportId,
        @Schema(description = "Structured report rows for this clause.")
        ReportTable table,
        @Schema(description = "Identifier of the deterministic or fast intent path used.")
        String fastPathId,
        @Schema(description = "Answer source for this clause.")
        String source,
        @Schema(description = "Whether this clause used an LLM fallback.")
        boolean llmFallback,
        @Schema(description = "Whether this clause could not be answered.")
        boolean failed,
        @Schema(description = "Timestamp or label describing when this clause's data was current.")
        String dataAsOf,
        @Schema(description = "Data source label for this clause.")
        String dataSource,
        @Schema(description = "Store scope used for this clause.")
        String storeScope,
        @Schema(description = "Report period start date for this clause.")
        String reportPeriodFrom,
        @Schema(description = "Report period end date for this clause.")
        String reportPeriodTo,
        @Schema(description = "Timezone used by this clause's report period.")
        String reportTimeZone,
        @Schema(description = "Data status for this clause.")
        String reportDataStatus,
        @Schema(description = "Structured evidence/coverage envelope for this clause.")
        QueryAgentEvidence evidence
) {
    /**
     * Compatibility constructor for callers that do not populate the additive
     * per-clause evidence envelope.
     */
    public AssistantAnswerPart(
            int index, String question, String intent, String intentSummary, String answer,
            Map<String, String> slots, List<AssistantCard> cards, Long reportId,
            ReportTable table, String fastPathId, String source, boolean llmFallback,
            boolean failed, String dataAsOf, String dataSource, String storeScope,
            String reportPeriodFrom, String reportPeriodTo, String reportTimeZone,
            String reportDataStatus) {
        this(index, question, intent, intentSummary, answer, slots, cards, reportId, table,
                fastPathId, source, llmFallback, failed, dataAsOf, dataSource, storeScope,
                reportPeriodFrom, reportPeriodTo, reportTimeZone, reportDataStatus, null);
    }

    public AssistantAnswerPart {
        slots = slots == null ? Map.of() : Map.copyOf(slots);
        cards = cards == null ? List.of() : List.copyOf(cards);
    }
}
