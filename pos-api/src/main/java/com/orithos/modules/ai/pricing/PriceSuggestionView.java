package com.orithos.modules.ai.pricing;

import java.util.List;

/** One server-computed price suggestion for the price-review page and API clients. */
public record PriceSuggestionView(
        long id,
        String name,
        String sku,
        Double abv,
        Integer volumeMl,
        String vintage,
        String unit,
        Double soldUnits,
        double onHand,
        Double cost,
        Double currentPrice,
        Double currentMargin,
        Double suggestedPrice,
        Double suggestedMargin,
        String status,
        String reason,
        List<String> reasonCodes,
        Double currentNetPrice,
        Double currentGst,
        Double suggestedNetPrice,
        Double suggestedGst,
        Double currentListPrice,
        Double suggestedListPrice,
        String costSource,
        String costBasis,
        String costObservedAt,
        Double costSampleUnits,
        Double taxPercent,
        String type,
        String categoryName,
        String suggestionId,
        String inputsHash
) {
}
