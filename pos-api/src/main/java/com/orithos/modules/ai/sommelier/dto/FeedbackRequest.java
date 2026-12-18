package com.orithos.modules.ai.sommelier.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import io.swagger.v3.oas.annotations.media.Schema;

public record FeedbackRequest(
        @Schema(description = "Product identifier.", example = "42")
        @NotNull Long productId,
        @Schema(description = "Reaction to the recommendation, such as LIKE or DISLIKE.", example = "LIKE")
        @NotBlank String reaction,
        @Schema(description = "Customer wine profile used for the recommendation.")
        RecommendRequest profile
) {}
