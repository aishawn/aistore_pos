package com.orithos.modules.ai.forecast;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkuDemandShadowPromotionGateTest {
    @Test
    void promotionRequiresFourCellsWapeAndBiasNotWorseWithMinimumRuns() {
        var criteria = SkuDemandShadowPromotionGate.frozenCriteria();
        List<SkuDemandShadowService.Summary> summaries = List.of(
                summary(87, 7, 8, 0.50, 0.48, 0.02, 0.01),
                summary(87, 28, 8, 0.40, 0.39, -0.03, -0.02),
                summary(205, 7, 8, 0.55, 0.54, 0.05, 0.04),
                summary(205, 28, 8, 0.35, 0.34, -0.04, -0.03));
        var evaluation = SkuDemandShadowPromotionGate.evaluate(criteria, summaries);
        assertTrue(evaluation.readyForPromotionReview());
        assertEquals(4, evaluation.promotedCells());
    }

    @Test
    void worseBiasBlocksPromotionEvenWhenWapeImproves() {
        var criteria = SkuDemandShadowPromotionGate.frozenCriteria();
        List<SkuDemandShadowService.Summary> summaries = List.of(
                summary(87, 7, 8, 0.50, 0.48, 0.02, 0.06),
                summary(87, 28, 8, 0.40, 0.39, -0.03, -0.02),
                summary(205, 7, 8, 0.55, 0.54, 0.05, 0.04),
                summary(205, 28, 8, 0.35, 0.34, -0.04, -0.03));
        var evaluation = SkuDemandShadowPromotionGate.evaluate(criteria, summaries);
        assertFalse(evaluation.readyForPromotionReview());
        assertTrue(evaluation.cells().stream().filter(c -> c.outletId() == 87 && c.horizonDays() == 7)
                .findFirst().orElseThrow().blockers().contains("BIAS_WORSE_THAN_BASELINE"));
    }

    private static SkuDemandShadowService.Summary summary(long outlet, int horizon, int scoredRuns,
            double baselineWape, double candidateWape, double baselineBias, double candidateBias) {
        return new SkuDemandShadowService.Summary(outlet, horizon, scoredRuns, baselineWape, candidateWape,
                baselineBias, candidateBias, 1000d);
    }
}