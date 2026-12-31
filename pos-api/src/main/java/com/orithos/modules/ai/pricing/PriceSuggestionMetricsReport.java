package com.orithos.modules.ai.pricing;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Queue-level funnel for the server-side price-review engine.
 *
 * <p>Counts are computed from the same {@link PriceSuggestionService#evaluate}
 * path that produces the page, so review statuses and reason codes here cannot
 * drift from the items an operator sees. Market coverage is measured only for
 * rows that reached the market guard (an executable raise, a controlled lower
 * or a {@code review_market} item); a row is verified only when the guard
 * actually received a fresh reference with at least two sources.
 */
public record PriceSuggestionMetricsReport(
        double marginTarget,
        long total,
        long actionable,
        long onTarget,
        long needsReview,
        long excluded,
        Map<String, Long> byStatus,
        Map<String, Long> reviewReasons,
        long marketEvaluated,
        long marketVerified,
        Double marketCoveragePct,
        long costEvidenceReviews,
        long cooldownHits,
        long lockHits,
        long promotionReviews,
        long maxStepReviews,
        String generatedAt,
        String engineVersion) {

    static PriceSuggestionMetricsReport from(double marginTarget, List<PriceSuggestionView> views,
                                             Set<Long> verifiedMarketProductIds,
                                             String generatedAt, String engineVersion) {
        List<PriceSuggestionView> safeViews = views == null ? List.of() : views;
        long actionable = 0;
        long onTarget = 0;
        long needsReview = 0;
        long marketEvaluated = 0;
        long marketVerified = 0;
        long costEvidenceReviews = 0;
        long cooldownHits = 0;
        long lockHits = 0;
        long promotionReviews = 0;
        long maxStepReviews = 0;
        Map<String, Long> byStatus = new TreeMap<>();
        Map<String, Long> reviewReasons = new TreeMap<>();
        for (PriceSuggestionView view : safeViews) {
            if (view == null || view.status() == null) continue;
            String status = view.status();
            List<String> codes = view.reasonCodes() == null ? List.of() : view.reasonCodes();
            byStatus.merge(status, 1L, Long::sum);
            boolean review = status.startsWith("review_");
            boolean marketCandidate = PriceSuggestionPolicy.RAISE.equals(status)
                    || PriceSuggestionPolicy.LOWER.equals(status)
                    || PriceSuggestionPolicy.REVIEW_MARKET.equals(status);
            if (marketCandidate) {
                marketEvaluated++;
                if (verifiedMarketProductIds != null && verifiedMarketProductIds.contains(view.id())) {
                    marketVerified++;
                }
            }
            if (PriceSuggestionPolicy.RAISE.equals(status)
                    || PriceSuggestionPolicy.LOWER.equals(status)
                    || PriceSuggestionPolicy.CLEARANCE.equals(status)) {
                actionable++;
            } else if (PriceSuggestionPolicy.OK.equals(status)) {
                onTarget++;
            } else if (review) {
                needsReview++;
                for (String code : codes) {
                    if (code != null) reviewReasons.merge(code, 1L, Long::sum);
                }
            }
            if (PriceSuggestionPolicy.REVIEW_COST.equals(status)
                    && codes.stream().anyMatch(code -> code != null && code.startsWith("COST_"))) {
                costEvidenceReviews++;
            }
            if (codes.contains("PRICE_CHANGE_COOLDOWN")) cooldownHits++;
            if (codes.contains("MANUAL_PRICE_LOCK")) lockHits++;
            if (PriceSuggestionPolicy.REVIEW_PROMOTION.equals(status)) promotionReviews++;
            if (codes.contains("RAISE_EXCEEDS_MAX_STEP")) maxStepReviews++;
        }
        long total = safeViews.size();
        long excluded = Math.max(0, total - actionable - onTarget - needsReview);
        Double coverage = marketEvaluated == 0 ? null
                : Math.round(marketVerified * 1000.0 / marketEvaluated) / 10.0;
        return new PriceSuggestionMetricsReport(
                marginTarget, total, actionable, onTarget, needsReview, excluded,
                Map.copyOf(byStatus), Map.copyOf(reviewReasons),
                marketEvaluated, marketVerified, coverage,
                costEvidenceReviews, cooldownHits, lockHits, promotionReviews, maxStepReviews,
                generatedAt, engineVersion);
    }
}
