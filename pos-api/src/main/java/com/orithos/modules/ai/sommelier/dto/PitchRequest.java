package com.orithos.modules.ai.sommelier.dto;

import jakarta.validation.constraints.NotNull;
import io.swagger.v3.oas.annotations.media.Schema;

public record PitchRequest(
        @Schema(description = "Product identifier.", example = "42")
        @NotNull Long productId,
        @Schema(description = "Pitch length: card, 10s or 30s.", example = "card")
        String length,
        @Schema(description = "Customer wine profile used to tailor the pitch.")
        RecommendRequest profile
) {
    public PitchRequest {
        length = (length == null || length.isBlank()) ? "card" : length.trim().toLowerCase();
    }
}
