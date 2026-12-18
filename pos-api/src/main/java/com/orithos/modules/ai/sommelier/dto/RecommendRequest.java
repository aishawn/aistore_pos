package com.orithos.modules.ai.sommelier.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

/**
 * Structured wine request. New optional fields are appended so existing clients
 * that omit them keep working.
 */
public record RecommendRequest(
        @Schema(description = "Wine type filter, such as red, white, sparkling or not_sure.", example = "red")
        String wineType,
        @Schema(description = "Minimum budget.", example = "15.00")
        BigDecimal budgetMin,
        @Schema(description = "Maximum budget.", example = "30.00")
        BigDecimal budgetMax,
        @Schema(description = "Desired dryness score from 0 (sweet) to 1 (dry).", example = "0.7")
        Double dryness,
        @Schema(description = "Desired body score from 0 (light) to 1 (full).", example = "0.6")
        Double body,
        @Schema(description = "Desired fruitiness score from 0 to 1.", example = "0.6")
        Double fruitiness,
        @Schema(description = "Desired oak score from 0 to 1.", example = "0.3")
        Double oak,
        @Schema(description = "Desired tannin score from 0 to 1.", example = "0.5")
        Double tannin,
        @Schema(description = "Food pairing keywords or dishes.")
        List<String> food,
        @Schema(description = "Occasion description or keyword.", example = "dinner party")
        String occasion,
        @Schema(description = "Maximum acceptable alcohol by volume percentage.", example = "14.0")
        Double abvMax
) {
    public RecommendRequest {
        food = food == null ? List.of() : List.copyOf(food);
    }

    /** Pre-ABV call sites: keep the ten-slot shape working. */
    public RecommendRequest(String wineType, BigDecimal budgetMin, BigDecimal budgetMax, Double dryness,
                            Double body, Double fruitiness, Double oak, Double tannin,
                            List<String> food, String occasion) {
        this(wineType, budgetMin, budgetMax, dryness, body, fruitiness, oak, tannin, food, occasion, null);
    }
}
