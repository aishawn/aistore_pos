package com.orithos.modules.ai.sommelier.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * One catalogue row as an operator sees it: what the store knows about the
 * bottle, and which parts are still missing.
 */
public record WineCatalogueRow(
        long productId,
        String name,
        String brandName,
        String categoryName,
        String wineType,
        String varietal,
        String region,
        String vintage,
        Double abv,
        Double dryness,
        Double body,
        Double tannin,
        Double oak,
        Double fruitiness,
        List<String> foodTags,
        String profileSource,
        boolean inferred,
        boolean inStock,
        BigDecimal price,
        String updatedOn
) {
    public WineCatalogueRow {
        foodTags = foodTags == null ? List.of() : List.copyOf(foodTags);
    }
}
