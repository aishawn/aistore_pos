package com.orithos.modules.ai.sommelier;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

public record CustomerWineProfile(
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
    public CustomerWineProfile {
        food = food == null ? List.of() : List.copyOf(food);
        wineType = wineType == null || wineType.isBlank() ? "not_sure" : wineType.trim().toLowerCase();
        occasion = occasion == null || occasion.isBlank() ? null : occasion.trim().toLowerCase();
    }

    /** Pre-ABV call sites: keep the ten-slot shape working. */
    public CustomerWineProfile(String wineType, BigDecimal budgetMin, BigDecimal budgetMax, Double dryness,
                               Double body, Double fruitiness, Double oak, Double tannin,
                               List<String> food, String occasion) {
        this(wineType, budgetMin, budgetMax, dryness, body, fruitiness, oak, tannin, food, occasion, null);
    }

    public boolean hasTypeFilter() {
        return wineType != null && !"not_sure".equals(wineType) && !"unknown".equals(wineType);
    }

    public boolean hasBudget() {
        return budgetMin != null || budgetMax != null;
    }

    /**
     * Any ABV ceiling needs recorded evidence. A "no alcohol" claim is the
     * strongest case, but a low-alcohol request must not be answered with a
     * bottle whose strength is unknown either — the customer would be told the
     * pick is low-alcohol when the store has not verified it.
     */
    public boolean requiresKnownAbv() {
        return abvMax != null;
    }
}
