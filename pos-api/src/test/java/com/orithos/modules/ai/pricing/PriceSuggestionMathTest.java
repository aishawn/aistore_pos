package com.orithos.modules.ai.pricing;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PriceSuggestionMathTest {
    private static final SuggestionTax INCLUDED_GST = new SuggestionTax(
            1, 10, "percent", true, false);
    private static final SuggestionTax EXCLUDED_GST = new SuggestionTax(
            2, 10, "percent", false, false);

    @Test
    void roundsGstInclusiveShelfUpToFiveCentsWithoutUndercuttingTheTarget() {
        Double shelf = PriceSuggestionMath.suggestedListPrice(10, 0.30, List.of(INCLUDED_GST));
        PriceSuggestionMath.TaxTotals totals = PriceSuggestionMath.computeSimpleTaxTotals(shelf, List.of(INCLUDED_GST));

        assertEquals(15.75, shelf);
        assertEquals(14.32, totals.totalExcluded());
        assertEquals(15.75, totals.totalIncluded());
        assertEquals(true, PriceSuggestionMath.netMargin(totals.totalExcluded(), 10) >= 0.30);
    }

    @Test
    void roundsGstExclusiveListPricesToCentsAndAddsDisplayTax() {
        Double list = PriceSuggestionMath.suggestedListPrice(10, 0.30, List.of(EXCLUDED_GST));
        PriceSuggestionMath.TaxTotals totals = PriceSuggestionMath.computeSimpleTaxTotals(list, List.of(EXCLUDED_GST));

        assertEquals(14.29, list);
        assertEquals(14.29, totals.totalExcluded());
        assertEquals(15.72, totals.totalIncluded());
    }

    @Test
    void supportsAdditiveSimplePercentTaxes() {
        List<SuggestionTax> taxes = List.of(INCLUDED_GST, new SuggestionTax(3, 5, "percent", true, false));
        Double shelf = PriceSuggestionMath.suggestedListPrice(10, 0.30, taxes);
        PriceSuggestionMath.TaxTotals totals = PriceSuggestionMath.computeSimpleTaxTotals(shelf, taxes);

        assertEquals(16.45, shelf);
        assertEquals(14.30, totals.totalExcluded());
        assertEquals(16.45, totals.totalIncluded());
    }

    @Test
    void returnsNullForInvalidInputsOrUnsupportedTaxShapes() {
        assertNull(PriceSuggestionMath.suggestedListPrice(0, 0.30, List.of(INCLUDED_GST)));
        assertNull(PriceSuggestionMath.suggestedListPrice(10, 0, List.of(INCLUDED_GST)));
        assertNull(PriceSuggestionMath.suggestedListPrice(10, 1, List.of(INCLUDED_GST)));
        assertNull(PriceSuggestionMath.suggestedListPrice(10, 0.30, List.of()));
        assertNull(PriceSuggestionMath.suggestedListPrice(10, 0.30, List.of(
                new SuggestionTax(4, 10, "fixed", true, false))));
        assertNull(PriceSuggestionMath.suggestedListPrice(10, 0.30, List.of(
                new SuggestionTax(5, 10, "percent", true, true))));
        assertNull(PriceSuggestionMath.computeSimpleTaxTotals(10, List.of(INCLUDED_GST, EXCLUDED_GST)));
        assertNull(PriceSuggestionMath.netMargin(0, 10));
        assertNull(PriceSuggestionMath.netMargin(10, 0));
    }
}
