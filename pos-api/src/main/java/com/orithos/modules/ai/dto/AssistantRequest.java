package com.orithos.modules.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import io.swagger.v3.oas.annotations.media.Schema;

public record AssistantRequest(
        @Schema(description = "User question.", example = "How many Amstel 500mL do we have in stock?")
        @NotBlank @Size(max = 4000) String question,
        @Schema(description = "Conversation thread identifier for follow-up questions.")
        @Size(max = 128) String threadId,
        @Schema(description = "Optional UI surface hint; never a tenant key.", example = "sell")
        /** Optional UI surface hint (sell/products/stock/…); never a tenant key. */
        @Size(max = 32) String surface,
        @Schema(description = "Response language preference: auto, en or zh.", example = "auto")
        @Pattern(regexp = "auto|en|zh") String responseLanguage,
        @Schema(description = "Response length preference: concise, standard or detailed.",
                example = "standard")
        @Pattern(regexp = "concise|standard|detailed") String responseLength,
        @Schema(description = "Optional AI Today review-card identifier. The answer is grounded in the authenticated "
                + "store's stored daily-brief evidence for this card.", example = "inventory-coverage")
        @Size(max = 160) String attentionCardId,
        @Schema(description = "Optional client-generated id for one logical question. Reusing it retries idempotently.",
                example = "turn-4ae8c7f2-95c1-46a4-abde-650c56d036c1")
        @Pattern(regexp = "[A-Za-z0-9._:-]{8,128}") String clientTurnId
) {
    public AssistantRequest(String question, String threadId, String surface,
                            String responseLanguage, String responseLength) {
        this(question, threadId, surface, responseLanguage, responseLength, null, null);
    }

    public AssistantRequest(String question, String threadId, String surface,
                            String responseLanguage, String responseLength, String attentionCardId) {
        this(question, threadId, surface, responseLanguage, responseLength, attentionCardId, null);
    }

    public AssistantRequest(String question, String threadId) {
        this(question, threadId, null, "auto", "standard", null, null);
    }

    public AssistantRequest(String question, String threadId, String surface) {
        this(question, threadId, surface, "auto", "standard", null, null);
    }
}
