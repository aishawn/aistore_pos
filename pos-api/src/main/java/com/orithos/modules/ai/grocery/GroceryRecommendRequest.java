package com.orithos.modules.ai.grocery;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

public record GroceryRecommendRequest(
        @Schema(description = "Product category filter.", example = "BEER")
        String category,
        @Schema(description = "Minimum budget.", example = "10.00")
        BigDecimal budgetMin,
        @Schema(description = "Maximum budget.", example = "30.00")
        BigDecimal budgetMax,
        @Schema(description = "Occasion description or keyword.", example = "barbecue")
        String occasion
) {}
