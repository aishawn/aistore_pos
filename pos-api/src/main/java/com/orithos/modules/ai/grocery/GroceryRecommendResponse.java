package com.orithos.modules.ai.grocery;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record GroceryRecommendResponse(
        @Schema(description = "Grocery recommendation profile used.")
        GroceryRecommendRequest profile,
        @Schema(description = "Recommended grocery cards.")
        List<GroceryRecommendCard> recommendations,
        @Schema(description = "Reason no recommendations were returned.")
        String emptyReason
) {}
