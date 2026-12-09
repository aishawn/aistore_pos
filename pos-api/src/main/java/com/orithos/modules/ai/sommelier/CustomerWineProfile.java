package com.orithos.modules.ai.sommelier;

import java.math.BigDecimal;
import java.util.List;

public record CustomerWineProfile(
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
     * A "no alcohol" request must not be answered from products whose ABV is
     * unknown: claiming 0% without evidence is a safety problem, not a ranking
     * problem.
     */
    public boolean requiresKnownAbv() {
        return abvMax != null && abvMax < 1.0;
    }
}
