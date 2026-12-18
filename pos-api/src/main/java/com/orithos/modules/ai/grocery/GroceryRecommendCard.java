package com.orithos.modules.ai.grocery;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

public record GroceryRecommendCard(
        @Schema(description = "Store product identifier.", example = "42")
        long productId,
        @Schema(description = "Product display name.")
        String name,
        @Schema(description = "Recommendation tier: match, value, balanced, premium or out_of_stock.",
                example = "match")
        String tier,
        @Schema(description = "Short badge label shown on the card.", example = "Best match")
        String badge,
        @Schema(description = "Product category name.")
        String category,
        @Schema(description = "Regular price for the baseline quantity.", example = "12.99")
        BigDecimal listPrice,
        @Schema(description = "Effective selling price for the offer.", example = "10.99")
        BigDecimal sellPrice,
        @Schema(description = "Stock on hand in baseline units.", example = "24")
        BigDecimal stockQuantity,
        @Schema(description = "Number of units the listed sale price applies to.", example = "2")
        BigDecimal saleQuantity,
        @Schema(description = "Units per case.", example = "12")
        BigDecimal caseQuantity,
        @Schema(description = "Match percentage from 0 to 100.", example = "92")
        int matchPct,
        @Schema(description = "Human-readable reason for the recommendation.")
        String reason,
        @Schema(description = "Promotion name when the price comes from a promotion.")
        String promotionName,
        @Schema(description = "Promotion end timestamp or date, when known.", example = "2026-12-31")
        String promotionEndsAt
) {
    public GroceryRecommendCard(long productId, String name, String tier, String badge, String category,
                                BigDecimal listPrice, BigDecimal sellPrice, BigDecimal stockQuantity,
                                BigDecimal saleQuantity, BigDecimal caseQuantity, int matchPct, String reason) {
        this(productId, name, tier, badge, category, listPrice, sellPrice, stockQuantity, saleQuantity,
                caseQuantity, matchPct, reason, null, null);
    }
}
