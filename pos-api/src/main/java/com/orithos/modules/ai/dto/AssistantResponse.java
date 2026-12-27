package com.orithos.modules.ai.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;
import java.util.List;

public record AssistantResponse(
        @Schema(description = "Conversation thread identifier; reuse it for follow-up questions.", example = "501")
        String threadId,
        @Schema(description = "Classified assistant intent key.", example = "sales_summary")
        String intent,
        @Schema(description = "Human-readable summary of the classified intent.")
        String intentSummary,
        @Schema(description = "Assistant answer text.")
        String answer,
        @Schema(description = "Extracted conversation slots such as dates, products or intents.")
        Map<String, String> slots,
        @Schema(description = "Optional UI action for the client dispatcher.")
        UiAction ui,
        @Schema(description = "Compatibility table payload; prefer cards when present.")
        ReportTable table,
        @Schema(description = "Report query identifier when the answer came from a report.", example = "77")
        Long reportId,
        @Schema(description = "Additive in-chat cards; answer and table remain compatibility fallbacks.")
        List<AssistantCard> cards,
        @Schema(description = "Write actions the assistant requested but did not execute.")
        List<String> writeRequests,
        @Schema(description = "Identifier of the deterministic fast path that answered, when used.")
        String fastPathId,
        @Schema(description = "Answer source, such as fast_path or llm.", example = "fast_path")
        String source,
        @Schema(description = "Whether the answer came from an LLM fallback.", example = "false")
        boolean llmFallback,
        @Schema(description = "Timestamp or label describing when the answer data was current.")
        String dataAsOf,
        @Schema(description = "Data source label for the answer.", example = "orithos_ledger")
        String dataSource,
        @Schema(description = "Store scope used for the answer.", example = "outlet:1")
        String storeScope,
        @Schema(description = "Report period start date.", example = "2026-12-14")
        String reportPeriodFrom,
        @Schema(description = "Report period end date.", example = "2026-12-18")
        String reportPeriodTo,
        @Schema(description = "Timezone used for report periods.", example = "Australia/Melbourne")
        String reportTimeZone,
        @Schema(description = "Report data status, such as complete or partial.", example = "complete")
        String reportDataStatus,
        @Schema(description = "Independently answered clauses when one message contains multiple questions.")
        List<AssistantAnswerPart> parts,
        @Schema(description = "Persisted assistant message id; used to acknowledge which clauses were rendered.")
        Long assistantMessageId,
        @Schema(description = "Structured evidence/coverage envelope for this single-question result.")
        QueryAgentEvidence evidence
) {
    /** Compatibility constructor for callers that do not populate the additive fields. */
    public AssistantResponse(String threadId, String intent, String intentSummary, String answer,
                             Map<String, String> slots, UiAction ui, ReportTable table, Long reportId,
                             List<AssistantCard> cards, List<String> writeRequests, String fastPathId,
                             String source, boolean llmFallback, String dataAsOf, String dataSource,
                             String storeScope, String reportPeriodFrom, String reportPeriodTo,
                             String reportTimeZone, String reportDataStatus,
                             List<AssistantAnswerPart> parts) {
        this(threadId, intent, intentSummary, answer, slots, ui, table, reportId, cards, writeRequests,
                fastPathId, source, llmFallback, dataAsOf, dataSource, storeScope, reportPeriodFrom,
                reportPeriodTo, reportTimeZone, reportDataStatus, parts, null, null);
    }

    /** Compatibility constructor for callers written before the persisted message id was exposed. */
    public AssistantResponse(String threadId, String intent, String intentSummary, String answer,
                             Map<String, String> slots, UiAction ui, ReportTable table, Long reportId,
                             List<AssistantCard> cards, List<String> writeRequests, String fastPathId,
                             String source, boolean llmFallback, String dataAsOf, String dataSource,
                             String storeScope, String reportPeriodFrom, String reportPeriodTo,
                             String reportTimeZone, String reportDataStatus,
                             List<AssistantAnswerPart> parts, QueryAgentEvidence evidence) {
        this(threadId, intent, intentSummary, answer, slots, ui, table, reportId, cards, writeRequests,
                fastPathId, source, llmFallback, dataAsOf, dataSource, storeScope, reportPeriodFrom,
                reportPeriodTo, reportTimeZone, reportDataStatus, parts, null, evidence);
    }
}
