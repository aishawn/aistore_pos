package com.orithos.modules.ai.pricing;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PriceSuggestionMetricsTest {

    @Test
    void funnelCountsStatusesReasonsAndGuardCoverage() {
        List<PriceSuggestionView> views = List.of(
                view(1, "raise", List.of("MARGIN_BELOW_TARGET"), null, null),
                view(2, "ok", List.of("MARGIN_ON_TARGET"), null, null),
                view(3, "review_cooldown", List.of("MARGIN_BELOW_TARGET", "PRICE_CHANGE_COOLDOWN"), null, null),
                view(4, "review_locked", List.of("MANUAL_PRICE_LOCK"), null, null),
                view(5, "review_promotion", List.of("PROMOTION_ACTIVE"), null, null),
                view(6, "review_cost", List.of("COST_STALE"), null, null),
                view(7, "review_market", List.of("MARKET_REFERENCE_UNAVAILABLE"), "UNAVAILABLE", 0),
                view(8, "review_market", List.of("ABOVE_VERIFIED_MARKET"), "OK", 2),
                view(9, "review_cost", List.of("RAISE_EXCEEDS_MAX_STEP"), null, null),
                view(10, "missing_cost", List.of("MISSING_COST"), null, null),
                view(11, "lower", List.of("STRATEGY_SLOW_MOVING", "MARKET_REFERENCE_LOWER"), "OK", 2),
                view(12, "clearance", List.of("STRATEGY_CLEARANCE", "DEAD_OR_EXCESS_STOCK"), null, null));

        PriceSuggestionMetricsReport report = PriceSuggestionMetricsReport.from(
                0.30, views, Set.of(1L, 8L, 11L), "2026-12-31T00:00:00Z", "margin-review-v6");

        assertEquals(12, report.total());
        assertEquals(3, report.actionable());
        assertEquals(1, report.onTarget());
        assertEquals(7, report.needsReview());
        assertEquals(1, report.excluded());
        assertEquals(4, report.marketEvaluated());
        assertEquals(3, report.marketVerified());
        assertEquals(75.0, report.marketCoveragePct());
        assertEquals(1, report.costEvidenceReviews());
        assertEquals(1, report.cooldownHits());
        assertEquals(1, report.lockHits());
        assertEquals(1, report.promotionReviews());
        assertEquals(1, report.maxStepReviews());
        assertEquals(1L, report.byStatus().get("raise"));
        assertEquals(1L, report.byStatus().get("lower"));
        assertEquals(1L, report.byStatus().get("clearance"));
        assertEquals(2L, report.byStatus().get("review_market"));
        assertEquals(1L, report.reviewReasons().get("MARGIN_BELOW_TARGET"));
        assertEquals(1L, report.reviewReasons().get("COST_STALE"));
        assertEquals(1L, report.reviewReasons().get("MANUAL_PRICE_LOCK"));
        assertEquals("margin-review-v6", report.engineVersion());
    }

    @Test
    void emptyQueueHasNoCoveragePercentage() {
        PriceSuggestionMetricsReport report = PriceSuggestionMetricsReport.from(
                0.30, List.of(), Set.of(), "2026-12-31T00:00:00Z", "margin-review-v6");

        assertEquals(0, report.total());
        assertEquals(0, report.marketEvaluated());
        assertNull(report.marketCoveragePct());
    }

    private static PriceSuggestionView view(int id, String status, List<String> codes,
                                            String marketStatus, Integer marketSourceCount) {
        return new PriceSuggestionView(
                id, "Product " + id, "SKU" + id, null, null, null, "units",
                0d, 1d, 8d, 10d, 0.2,
                "raise".equals(status) ? 12.0 : null, "raise".equals(status) ? 0.33 : null,
                status, "reason", codes,
                10d, 0d, 12d, 0d, 10d, 12d,
                "product_cost.landed_cost", "AS_RECORDED", "2026-12-20T00:00:00Z", 25d, 10d,
                "STANDARD", "Wine", null, null,
                null, marketStatus, null, null, marketSourceCount, null);
    }
}
