package com.orithos.modules.ai.sommelier.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

/**
 * One catalogue row as an operator sees it: what the store knows about the
 * bottle, and which parts are still missing.
 */
public record WineCatalogueRow(
        @Schema(description = "Store product identifier.", example = "42")
        long productId,
        @Schema(description = "Product display name.")
        String name,
        @Schema(description = "Brand display name.")
        String brandName,
        @Schema(description = "Category display name.")
        String categoryName,
        @Schema(description = "Wine type, such as RED or WHITE.", example = "RED")
        String wineType,
        @Schema(description = "Grape varietal or blend.", example = "Shiraz")
        String varietal,
        @Schema(description = "Wine region.", example = "Barossa Valley")
        String region,
        @Schema(description = "Vintage label.", example = "2023")
        String vintage,
        @Schema(description = "Alcohol by volume percentage.", example = "14.5")
        Double abv,
        @Schema(description = "Dryness profile score from 0 to 1.", example = "0.3")
        Double dryness,
        @Schema(description = "Body profile score from 0 to 1.", example = "0.6")
        Double body,
        @Schema(description = "Tannin profile score from 0 to 1.", example = "0.5")
        Double tannin,
        @Schema(description = "Oak profile score from 0 to 1.", example = "0.3")
        Double oak,
        @Schema(description = "Fruitiness profile score from 0 to 1.", example = "0.7")
        Double fruitiness,
        @Schema(description = "Food-pairing descriptor tags.")
        List<String> foodTags,
        @Schema(description = "Source of the wine profile: curated, parsed or none.", example = "curated")
        String profileSource,
        @Schema(description = "Whether the wine profile was inferred rather than verified.", example = "false")
        boolean inferred,
        @Schema(description = "Whether the product is currently in stock.", example = "true")
        boolean inStock,
        @Schema(description = "Current selling price.", example = "24.99")
        BigDecimal price,
        @Schema(description = "Date of the last known update.", example = "2026-12-18")
        String updatedOn
) {
    public WineCatalogueRow {
        foodTags = foodTags == null ? List.of() : List.copyOf(foodTags);
    }
}
