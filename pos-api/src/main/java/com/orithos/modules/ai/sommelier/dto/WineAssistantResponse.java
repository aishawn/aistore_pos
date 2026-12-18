package com.orithos.modules.ai.sommelier.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

public record WineAssistantResponse(
        @Schema(description = "Store product identifier.", example = "42")
        Long productId,
        @Schema(description = "Product display name.")
        String name,
        @Schema(description = "Brand display name.")
        String brandName,
        @Schema(description = "Product category name.")
        String categoryName,
        @Schema(description = "Product image URL.")
        String image,
        @Schema(description = "Regular shelf price.", example = "29.99")
        BigDecimal listPrice,
        @Schema(description = "Effective selling price.", example = "24.99")
        BigDecimal sellPrice,
        @Schema(description = "Whether the product is currently on promotion.", example = "true")
        boolean onPromotion,
        @Schema(description = "Stock on hand for the current outlet.", example = "12")
        BigDecimal stockQuantity,
        @Schema(description = "Units per case.", example = "6")
        BigDecimal caseQuantity,
        @Schema(description = "Wine type, such as RED or WHITE.", example = "RED")
        String wineType,
        @Schema(description = "Grape varietal or blend.", example = "Shiraz")
        String varietal,
        @Schema(description = "Wine region.", example = "Barossa Valley")
        String region,
        @Schema(description = "Vintage year.", example = "2023")
        String vintage,
        @Schema(description = "Human-readable dryness label.", example = "Dry")
        String drynessLabel,
        @Schema(description = "Human-readable body label.", example = "Full")
        String bodyLabel,
        @Schema(description = "Aroma descriptor tags.")
        List<String> aromaTags,
        @Schema(description = "Palate descriptor tags.")
        List<String> palateTags,
        @Schema(description = "Food-pairing descriptor tags.")
        List<String> foodTags,
        @Schema(description = "Short finish note for the wine.")
        String finishNote,
        @Schema(description = "Short card pitch for the wine.")
        String pitch,
        @Schema(description = "Ten-second sales pitch; null when long pitches were not requested.")
        String pitch10s,
        @Schema(description = "Thirty-second sales pitch; null when long pitches were not requested.")
        String pitch30s,
        @Schema(description = "Whether the wine profile was inferred rather than verified from source data.",
                example = "false")
        boolean inferred,
        @Schema(description = "Verified promotion end date, when available.", example = "2026-12-31")
        String promotionEndsAt,
        @Schema(description = "Promotion end-date verification status: UNVERIFIED, VERIFIED_END_DATE or NO_END_DATE.",
                example = "UNVERIFIED")
        String promotionEndDateStatus
) {
    public WineAssistantResponse(Long productId, String name, String brandName, String categoryName,
                                 String image, BigDecimal listPrice, BigDecimal sellPrice, boolean onPromotion,
                                 BigDecimal stockQuantity, BigDecimal caseQuantity, String wineType, String varietal,
                                 String region, String vintage, String drynessLabel, String bodyLabel,
                                 List<String> aromaTags, List<String> palateTags, List<String> foodTags,
                                 String finishNote, String pitch, String pitch10s, String pitch30s, boolean inferred) {
        this(productId, name, brandName, categoryName, image, listPrice, sellPrice, onPromotion, stockQuantity,
                caseQuantity, wineType, varietal, region, vintage, drynessLabel, bodyLabel, aromaTags, palateTags,
                foodTags, finishNote, pitch, pitch10s, pitch30s, inferred, null, "UNVERIFIED");
    }

    public WineAssistantResponse(Long productId, String name, String brandName, String categoryName,
                                 String image, BigDecimal listPrice, BigDecimal sellPrice, boolean onPromotion,
                                 BigDecimal stockQuantity, BigDecimal caseQuantity, String wineType, String varietal,
                                 String region, String vintage, String drynessLabel, String bodyLabel,
                                 List<String> aromaTags, List<String> palateTags, List<String> foodTags,
                                 String finishNote, String pitch, String pitch10s, String pitch30s, boolean inferred,
                                 String promotionEndsAt) {
        this(productId, name, brandName, categoryName, image, listPrice, sellPrice, onPromotion, stockQuantity,
                caseQuantity, wineType, varietal, region, vintage, drynessLabel, bodyLabel, aromaTags, palateTags,
                foodTags, finishNote, pitch, pitch10s, pitch30s, inferred, promotionEndsAt,
                promotionEndsAt == null ? "UNVERIFIED" : "VERIFIED_END_DATE");
    }
}
