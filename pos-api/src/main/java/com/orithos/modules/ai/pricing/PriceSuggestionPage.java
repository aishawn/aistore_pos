package com.orithos.modules.ai.pricing;

import java.util.List;

/** Paginated response for the server-side margin-review queue. */
public record PriceSuggestionPage(
        double marginTarget,
        List<PriceSuggestionView> items,
        long total,
        int page,
        int size,
        String generatedAt,
        String engineVersion
) {
}
