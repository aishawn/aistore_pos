package com.orithos.modules.ai.sommelier.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Structured wine request. New optional fields are appended so existing clients
 * that omit them keep working.
 */
public record RecommendRequest(
        String wineType,
        BigDecimal budgetMin,
        BigDecimal budgetMax,
        Double dryness,
        Double body,
        Double fruitiness,
        Double oak,
        Double tannin,
        List<String> food,
        String occasion,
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
