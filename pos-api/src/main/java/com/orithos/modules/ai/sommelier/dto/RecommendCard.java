package com.orithos.modules.ai.sommelier.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

public record RecommendCard(
        @Schema(description = "Store product identifier.", example = "42")
        Long productId,
        @Schema(description = "Product display name.")
        String name,
        @Schema(description = "Recommendation tier, such as best, good-value or premium.", example = "best")
        String tier,
        @Schema(description = "Short badge label shown on the recommendation card.", example = "Pick")
        String badge,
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
        @Schema(description = "Overall match percentage from 0 to 100.", example = "92")
        int matchPct,
        @Schema(description = "Dryness match percentage from 0 to 100.", example = "35")
        int drynessPct,
        @Schema(description = "Body match percentage from 0 to 100.", example = "60")
        int bodyPct,
        @Schema(description = "Food-pairing match percentage from 0 to 100.", example = "80")
        int foodPct,
        @Schema(description = "Business-fit percentage from 0 to 100.", example = "75")
        int businessFitPct,
        @Schema(description = "Recommendation confidence percentage from 0 to 100.", example = "88")
        int confidencePct,
        @Schema(description = "Wine type, such as RED or WHITE.", example = "RED")
        String wineType,
        @Schema(description = "Grape varietal or blend.", example = "Shiraz")
        String varietal,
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
        @Schema(description = "Sales pitch for the recommendation.")
        String pitch,
        @Schema(description = "Reason this card is an upgrade over the previous tier pick, when applicable.")
        String whyUpgrade,
        @Schema(description = "Whether the wine profile was inferred rather than verified from source data.",
                example = "false")
        boolean inferred,
        @Schema(description = "Verified promotion end date, when available.", example = "2026-12-31")
        String promotionEndsAt,
        @Schema(description = "Promotion end-date verification status: UNVERIFIED, VERIFIED_END_DATE or NO_END_DATE.",
                example = "UNVERIFIED")
        String promotionEndDateStatus
) {
    public RecommendCard(Long productId, String name, String tier, String badge, BigDecimal listPrice,
                         BigDecimal sellPrice, boolean onPromotion, BigDecimal stockQuantity,
                         BigDecimal caseQuantity, int matchPct, int drynessPct, int bodyPct, int foodPct,
                         int businessFitPct, int confidencePct, String wineType, String varietal,
                         String drynessLabel, String bodyLabel, List<String> aromaTags, List<String> palateTags,
                         List<String> foodTags, String finishNote, String pitch, String whyUpgrade, boolean inferred) {
        this(productId, name, tier, badge, listPrice, sellPrice, onPromotion, stockQuantity, caseQuantity,
                matchPct, drynessPct, bodyPct, foodPct, businessFitPct, confidencePct, wineType, varietal,
                drynessLabel, bodyLabel, aromaTags, palateTags, foodTags, finishNote, pitch, whyUpgrade,
                inferred, null, "UNVERIFIED");
    }

    public RecommendCard(Long productId, String name, String tier, String badge, BigDecimal listPrice,
                         BigDecimal sellPrice, boolean onPromotion, BigDecimal stockQuantity,
                         BigDecimal caseQuantity, int matchPct, int drynessPct, int bodyPct, int foodPct,
                         int businessFitPct, int confidencePct, String wineType, String varietal,
                         String drynessLabel, String bodyLabel, List<String> aromaTags, List<String> palateTags,
                         List<String> foodTags, String finishNote, String pitch, String whyUpgrade, boolean inferred,
                         String promotionEndsAt) {
        this(productId, name, tier, badge, listPrice, sellPrice, onPromotion, stockQuantity, caseQuantity,
                matchPct, drynessPct, bodyPct, foodPct, businessFitPct, confidencePct, wineType, varietal,
                drynessLabel, bodyLabel, aromaTags, palateTags, foodTags, finishNote, pitch, whyUpgrade,
                inferred, promotionEndsAt, promotionEndsAt == null ? "UNVERIFIED" : "VERIFIED_END_DATE");
    }
}
