package com.orithos.modules.product;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompetitorPricingPolicyTest {
    private static final long NOW = 1_800_000_000L;
    private static final CompetitorPricingPolicy.Config CONFIG = CompetitorPricingPolicy.Config.defaults();

    private static CompetitorPricingPolicy.SourcePrice dm(double perLitre) {
        return new CompetitorPricingPolicy.SourcePrice("danmurphys", perLitre, 24);
    }

    private static CompetitorPricingPolicy.SourcePrice ll(double perLitre) {
        return new CompetitorPricingPolicy.SourcePrice("liquorland", perLitre, 24);
    }

    @Test
    void lowersAShelfPriceThatSitsAboveBothTheMarketAndTheMarginTarget() {
        // 375ml, cost $2.00, shelf $5.99; market per-litre $13.33 => $5.00 per bottle.
        var decision = CompetitorPricingPolicy.evaluate(1, 5.99, 2.00, 375,
                List.of(dm(13.33), ll(13.33)), NOW - 3600, NOW, false, CONFIG);

        assertEquals("OK", decision.status());
        assertEquals("LOWER", decision.action());
        assertEquals(5.40, decision.suggestedUnitPrice(), 0.0001); // max(floor 2.53, ref*1.05 5.25, ours*0.9 5.39)
        assertTrue(decision.reasons().contains("ABOVE_MARKET_15PCT"));
    }

    @Test
    void raisesAPriceThatIsUnderTheMarketAndBelowTheMarginTarget() {
        // shelf $3.00, cost $2.00 -> 26.7% margin, target 30%; market $4.00 per bottle.
        var decision = CompetitorPricingPolicy.evaluate(1, 3.00, 2.00, 375,
                List.of(dm(10.67), ll(10.67)), NOW - 3600, NOW, false, CONFIG);

        assertEquals("RAISE", decision.action());
        assertEquals(3.15, decision.suggestedUnitPrice(), 0.0001);
        assertTrue(decision.reasons().contains("BELOW_MARKET_15PCT"));
        assertTrue(decision.reasons().contains("LOW_MARGIN"));
    }

    @Test
    void blocksPriceChangesWhenDanMurphysIsAtOrBelowOurCost() {
        var decision = CompetitorPricingPolicy.evaluate(1, 5.99, 2.00, 375,
                List.of(dm(1.50), ll(13.33)), NOW - 3600, NOW, false, CONFIG);

        assertEquals("REVIEW_PURCHASE", decision.status());
        assertEquals("HOLD", decision.action());
        assertNull(decision.suggestedUnitPrice());
        assertTrue(decision.reasons().contains("DM_BELOW_COST"));
    }

    @Test
    void refusesToPriceFromStaleOrSingleSourceData() {
        var stale = CompetitorPricingPolicy.evaluate(1, 5.99, 2.00, 375,
                List.of(dm(13.33), ll(13.33)), NOW - 20 * 86_400L, NOW, false, CONFIG);
        assertEquals("STALE", stale.status());
        assertNull(stale.suggestedUnitPrice());

        var single = CompetitorPricingPolicy.evaluate(1, 5.99, 2.00, 375,
                List.of(ll(13.33)), NOW - 3600, NOW, false, CONFIG);
        assertEquals("STALE", single.status());
        assertTrue(single.reasons().contains("SINGLE_SOURCE"));
    }

    @Test
    void locksPriceWhileAPromotionIsActive() {
        var decision = CompetitorPricingPolicy.evaluate(1, 5.99, 2.00, 375,
                List.of(dm(20.0), ll(20.0)), NOW - 3600, NOW, true, CONFIG);

        assertEquals("PROMOTION_LOCK", decision.status());
        assertNull(decision.suggestedUnitPrice());
    }

    @Test
    void neverSuggestsADropLargerThanTenPercentInOneCycle() {
        var decision = CompetitorPricingPolicy.evaluate(1, 9.99, 2.00, 375,
                List.of(dm(20.0), ll(20.0)), NOW - 3600, NOW, false, CONFIG);

        assertEquals("LOWER", decision.action());
        assertEquals(9.00, decision.suggestedUnitPrice(), 0.0001); // 9.99 * 0.9 = 8.991 -> 9.00
    }

    @Test
    void holdsWhenTheMarketGapIsInsideTheDeadBand() {
        var decision = CompetitorPricingPolicy.evaluate(1, 5.99, 2.00, 375,
                List.of(dm(15.8), ll(15.8)), NOW - 3600, NOW, false, CONFIG);

        assertEquals("OK", decision.status());
        assertEquals("HOLD", decision.action());
        assertNull(decision.suggestedUnitPrice());
    }

    @Test
    void recognisesTheSeededDanMurphysSourceKey() {
        assertTrue(CompetitorPricingPolicy.isDanMurphys("dan-murphys"));
        assertTrue(CompetitorPricingPolicy.isDanMurphys("DanMurphys"));
        assertFalse(CompetitorPricingPolicy.isDanMurphys("bws"));
    }

    @Test
    void appliesTheDedicatedDanMurphysWeightToTheSeededKey() {
        // 20/L * 0.40 + 10/L * 0.20 over 0.60 = 16.667/L. Without the DM weight it is 15/L.
        var decision = CompetitorPricingPolicy.evaluate(1, 5.99, 2.00, 375,
                List.of(new CompetitorPricingPolicy.SourcePrice("dan-murphys", 20.0, 24),
                        new CompetitorPricingPolicy.SourcePrice("liquorland", 10.0, 24)),
                NOW - 3600, NOW, false, CONFIG);

        assertEquals(16.6667, decision.referencePerLitre(), 0.01);
        assertEquals("OK", decision.status());
    }
}
