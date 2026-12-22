package com.orithos.modules.ai.pricing;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PriceSuggestionPolicyTest {

    private static PriceSuggestionPolicy.Input input(double price, double cost, double tax, double onHand,
                                                    String type, String category) {
        return new PriceSuggestionPolicy.Input(type, category, price, cost, tax, onHand, "product_cost.landed_cost");
    }

    private static PriceSuggestionPolicy.Input input(double price, double cost, double tax) {
        return new PriceSuggestionPolicy.Input("STANDARD", "Wine", price, cost, tax, 5,
                "product_cost.landed_cost");
    }

    @Test
    void raisesBelowTargetUsingGstInclusiveShelfAndReturnsEveryMoneyStep() {
        PriceSuggestionPolicy.Evaluation result = PriceSuggestionPolicy.evaluate(input(10, 8, 10), 0.30);

        assertEquals(PriceSuggestionPolicy.RAISE, result.status());
        assertEquals(9.09, result.currentNetPrice());
        assertEquals(0.91, result.currentGst());
        assertEquals((9.09 - 8d) / 9.09, result.currentMargin(), 1e-9);
        assertEquals(12.60, result.suggestedPrice());
        assertEquals(11.45, result.suggestedNetPrice());
        assertEquals(1.15, result.suggestedGst());
        assertTrue(result.suggestedMargin() >= 0.30);
        assertTrue(result.reasonCodes().contains("MARGIN_BELOW_TARGET"));
        assertTrue(result.reason().contains("12.0%"));
        assertTrue(result.reason().contains("30%"));
    }

    @Test
    void keepsZeroRatedProductsOnTargetWithoutInventingTax() {
        PriceSuggestionPolicy.Evaluation result = PriceSuggestionPolicy.evaluate(input(15, 10, 0), 0.30);

        assertEquals(PriceSuggestionPolicy.OK, result.status());
        assertEquals(15.0, result.currentNetPrice());
        assertEquals(0.0, result.currentGst());
        assertEquals(1d / 3d, result.currentMargin(), 1e-9);
        assertNull(result.suggestedPrice());
        assertEquals(15.0, result.suggestedNetPrice());
        assertEquals(0.0, result.suggestedGst());
        assertEquals(result.currentMargin(), result.suggestedMargin());
    }

    @Test
    void blocksFixedDenominationProductsBeforeCostOrMarginRules() {
        for (PriceSuggestionPolicy.Evaluation result : new PriceSuggestionPolicy.Evaluation[]{
                PriceSuggestionPolicy.evaluate(input(5, 1, 0, 50, "INTEGRATED", "Gift card"), 0.30),
                PriceSuggestionPolicy.evaluate(input(5, 1, 0, 50, "STANDARD", "EPAY "), 0.30)
        }) {
            assertEquals(PriceSuggestionPolicy.FIXED_PRICE, result.status());
            assertNull(result.suggestedPrice());
            assertTrue(result.reasonCodes().contains("FIXED_DENOMINATION"));
        }
    }

    @Test
    void negativeStockBlocksARaiseThatWouldOtherwiseBeSuggested() {
        PriceSuggestionPolicy.Evaluation result = PriceSuggestionPolicy.evaluate(
                input(5, 4, 10, -13, "STANDARD", "Wine"), 0.30);

        assertEquals(PriceSuggestionPolicy.REVIEW_STOCK, result.status());
        assertNull(result.suggestedPrice());
        assertNull(result.suggestedMargin());
        assertTrue(result.reasonCodes().contains("NEGATIVE_STOCK"));
        assertTrue(result.reason().toLowerCase().contains("reconcile"));
    }

    @Test
    void refusesToPriceMissingOrPercentageCosts() {
        PriceSuggestionPolicy.Evaluation missing = PriceSuggestionPolicy.evaluate(input(10, 0, 10), 0.30);
        assertEquals(PriceSuggestionPolicy.MISSING_COST, missing.status());
        assertTrue(missing.reasonCodes().contains("MISSING_COST"));

        PriceSuggestionPolicy.Input percentage = new PriceSuggestionPolicy.Input(
                "STANDARD", "Wine", 10d, null, 10d, 5, "cost_percentage");
        PriceSuggestionPolicy.Evaluation result = PriceSuggestionPolicy.evaluate(percentage, 0.30);
        assertEquals(PriceSuggestionPolicy.MISSING_COST, result.status());
        assertTrue(result.reasonCodes().contains("COST_PERCENTAGE_UNSUPPORTED"));
        assertTrue(result.reason().contains("cost-percentage"));
    }

    @Test
    void requiresTaxReviewForMissingOrNegativeTax() {
        PriceSuggestionPolicy.Input noTax = new PriceSuggestionPolicy.Input(
                "STANDARD", "Wine", 10d, 8d, null, 5, "product_cost.landed_cost");
        assertEquals(PriceSuggestionPolicy.REVIEW_TAX,
                PriceSuggestionPolicy.evaluate(noTax, 0.30).status());
        assertEquals(PriceSuggestionPolicy.REVIEW_TAX,
                PriceSuggestionPolicy.evaluate(input(10, 8, -1), 0.30).status());
        assertNull(PriceSuggestionPolicy.evaluate(noTax, 0.30).suggestedPrice());
    }

    @Test
    void halftPointToleranceAvoidsChurnAroundTheTarget() {
        assertEquals(PriceSuggestionPolicy.OK,
                PriceSuggestionPolicy.evaluate(input(10, 7.04, 0), 0.30).status());
        assertEquals(PriceSuggestionPolicy.RAISE,
                PriceSuggestionPolicy.evaluate(input(10, 7.06, 0), 0.30).status());
    }

    @Test
    void priceAboveTargetNeverProducesADecrease() {
        PriceSuggestionPolicy.Evaluation result = PriceSuggestionPolicy.evaluate(input(20, 8, 10), 0.30);

        assertEquals(PriceSuggestionPolicy.OK, result.status());
        assertNull(result.suggestedPrice());
        assertTrue(result.currentMargin() > 0.30);
        assertFalse(result.reasonCodes().contains("MARGIN_BELOW_TARGET"));
    }

    @Test
    void suggestedShelfNeverUndercutsTheTargetAfterFiveCentRounding() {
        for (int cents = 100; cents <= 5000; cents += 137) {
            for (double margin : new double[]{0.20, 0.25, 0.30, 0.35, 0.40}) {
                double cost = cents / 100d;
                PriceSuggestionPolicy.Evaluation result = PriceSuggestionPolicy.evaluate(
                        input(15.0, cost, 10), margin);
                if (PriceSuggestionPolicy.RAISE.equals(result.status())) {
                    assertNotNull(result.suggestedPrice());
                    assertTrue(result.suggestedMargin() + 1e-9 >= margin,
                            "cost=" + cost + " margin=" + margin + " suggestedMargin=" + result.suggestedMargin());
                    assertEquals(0, Math.round(result.suggestedPrice() * 100) % 5,
                            "GST-inclusive suggestions must land on a five-cent step");
                }
            }
        }
    }
}
