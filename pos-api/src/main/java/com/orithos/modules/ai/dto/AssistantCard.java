package com.orithos.modules.ai.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

/** Additive in-chat result shape; answer/table remain compatibility fallbacks. */
public record AssistantCard(
        @Schema(description = "Card type.")
        String type,
        @Schema(description = "Card title.")
        String title,
        @Schema(description = "Card summary.")
        String summary,
        @Schema(description = "Card items keyed by column.")
        List<Map<String, Object>> items,
        @Schema(description = "Data source label.", example = "orithos_ledger")
        String source,
        @Schema(description = "Timestamp when the card data was generated.")
        String generatedAt,
        @Schema(description = "Reason the card has no items.")
        String emptyReason,
        @Schema(description = "Card data status.", example = "available")
        String status,
        @Schema(description = "Call-to-action label.")
        String ctaLabel,
        @Schema(description = "Call-to-action route.")
        String ctaRoute,
        @Schema(description = "Structured call-to-action.")
        AssistantCardCta cta,
        @Schema(description = "Whether the request can be retried.", example = "false")
        Boolean retryable
) {
    /** Source compatibility for callers using the card shape before retry guidance was added. */
    public AssistantCard(String type,
                         String title,
                         String summary,
                         List<Map<String, Object>> items,
                         String source,
                         String generatedAt,
                         String emptyReason,
                         String status,
                         String ctaLabel,
                         String ctaRoute,
                         AssistantCardCta cta) {
        this(type, title, summary, items, source, generatedAt, emptyReason, status,
                ctaLabel, ctaRoute, cta, null);
    }

    /** Binary/source compatibility for callers compiled against the original card shape. */
    public AssistantCard(String type,
                         String title,
                         String summary,
                         List<Map<String, Object>> items,
                         String source,
                         String generatedAt,
                         String emptyReason,
                         String status,
                         String ctaLabel,
                         String ctaRoute) {
        this(type, title, summary, items, source, generatedAt, emptyReason, status,
                ctaLabel, ctaRoute, null, null);
    }
}
