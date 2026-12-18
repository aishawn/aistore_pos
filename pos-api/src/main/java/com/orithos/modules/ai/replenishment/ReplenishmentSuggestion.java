package com.orithos.modules.ai.replenishment;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One restock line for an in-chat brief (read-only; not a purchase order).
 */
public record ReplenishmentSuggestion(
        @Schema(description = "Product identifier.", example = "42")
        long productId,
        @Schema(description = "Product display name.")
        String name,
        @Schema(description = "Unit label for quantities.", example = "Units")
        String unit,
        @Schema(description = "Suggested order quantity in units.", example = "24")
        double suggestedQuantity,
        @Schema(description = "Days of stock cover remaining.", example = "10.0")
        Double daysOfStock,
        @Schema(description = "Average units sold per day.", example = "2.4")
        double unitsPerDay,
        @Schema(description = "Units currently on hand.", example = "24")
        Double onHand,
        @Schema(description = "Whether a forecast is available for the product.", example = "true")
        Double forecastAvailable,
        @Schema(description = "Supplier lead time in days.", example = "5")
        Integer leadTimeDays,
        @Schema(description = "Units per case.", example = "6")
        Double caseQuantity
) {
    public ReplenishmentSuggestion(long productId, String name, String unit, double suggestedQuantity,
                                   Double daysOfStock, double unitsPerDay, Double onHand,
                                   Double forecastAvailable, Integer leadTimeDays) {
        this(productId, name, unit, suggestedQuantity, daysOfStock, unitsPerDay, onHand,
                forecastAvailable, leadTimeDays, null);
    }

    public ReplenishmentSuggestion(long productId, String name, String unit, double suggestedQuantity,
                                   Double daysOfStock, double unitsPerDay, Double onHand, Double forecastAvailable) {
        this(productId, name, unit, suggestedQuantity, daysOfStock, unitsPerDay,
                onHand, forecastAvailable, null, null);
    }

    public ReplenishmentSuggestion(long productId, String name, String unit, double suggestedQuantity,
                                   Double daysOfStock, double unitsPerDay) {
        this(productId, name, unit, suggestedQuantity, daysOfStock, unitsPerDay, null, null, null, null);
    }
}
