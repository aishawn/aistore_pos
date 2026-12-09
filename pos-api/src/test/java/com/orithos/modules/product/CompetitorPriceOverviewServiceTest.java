package com.orithos.modules.product;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompetitorPriceOverviewServiceTest {
    private static final String OBSERVED_AT = "2026-12-08T00:00:00Z";

    @Test
    void comparesTheStoreCaseTierWithTheSameCompetitorPackTier() {
        var product = new CompetitorPriceOverviewService.ProductRow(
                1L, "Test Lager 375mL", 375, 4.5, null, 24, 120, 3.50);
        var tiers = List.of(
                new CompetitorPriceOverviewService.Tier(1, 4.99, 4.99),
                new CompetitorPriceOverviewService.Tier(24, 3.7496, 89.99));
        var quotes = List.of(
                quote(1L, "dan-murphys", 24, 79.99, "VERIFIED"),
                quote(2L, "liquorland", 1, 5.99, "PENDING_REVIEW"));

        var comparison = CompetitorPriceOverviewService.compare(product, tiers, quotes);

        assertEquals(24, comparison.ourQuantity());
        assertEquals(3.7496, comparison.ourUnitPrice(), 0.0001);
        assertEquals(89.99, comparison.ourPackPrice(), 0.0001);
        assertEquals(1, comparison.sources().size(), "a single-unit quote must not be compared with a case tier");
        var dm = comparison.sources().get(0);
        assertEquals("dan-murphys", dm.sourceKey());
        assertEquals(3.3329, dm.unitPrice(), 0.0001);
        assertEquals(0.125, dm.gapPct(), 0.0005);
        assertEquals(3.3329, comparison.dmUnitPrice(), 0.0001);
        assertTrue(comparison.dmBelowCost(), "DM per-unit price below cost + 8% must block a recommendation");
    }

    @Test
    void prefersVerifiedAndStandardQuotesPerSource() {
        var product = new CompetitorPriceOverviewService.ProductRow(
                1L, "Test Lager 375mL", 375, 4.5, null, 24, 120, 3.00);
        var tiers = List.of(new CompetitorPriceOverviewService.Tier(24, 3.7496, 89.99));
        var quotes = List.of(
                quote(1L, "dan-murphys", 24, 90.00, "PENDING_REVIEW"),
                quote(2L, "dan-murphys", 24, 79.99, "VERIFIED"));

        var comparison = CompetitorPriceOverviewService.compare(product, tiers, quotes);

        assertEquals(1, comparison.sources().size());
        assertEquals(79.99, comparison.sources().get(0).packPrice(), 0.0001);
        assertEquals("VERIFIED", comparison.sources().get(0).reviewStatus());
        assertFalse(comparison.dmBelowCost());
    }

    @Test
    void reportsNoComparisonWhenTheStoreHasNoMatchingCaseTier() {
        var product = new CompetitorPriceOverviewService.ProductRow(
                1L, "Test Lager 375mL", 375, 4.5, null, 24, 120, 3.50);
        var tiers = List.of(new CompetitorPriceOverviewService.Tier(1, 4.99, 4.99));
        var quotes = List.of(quote(1L, "dan-murphys", 24, 79.99, "VERIFIED"));

        var comparison = CompetitorPriceOverviewService.compare(product, tiers, quotes);

        assertEquals(1, comparison.ourQuantity());
        assertTrue(comparison.sources().isEmpty());
        assertNotNull(comparison.ourUnitPrice());
    }

    private static CompetitorPriceOverviewService.Quote quote(long id, String sourceKey, int packSize,
                                                              double price, String reviewStatus) {
        return new CompetitorPriceOverviewService.Quote(
                id, 1L, 1L, sourceKey, sourceKey, "RETAILER", "Competitor product", null, 375,
                packSize, "STANDARD", price, null, price * 1000d / (375d * packSize), "PER_LITRE",
                price * 1000d / (375d * packSize), OBSERVED_AT, reviewStatus, "ATTRIBUTE", 0.95,
                "https://example.com/p/1", "https://example.com/p/1", "3004", "DELIVERY", 10L,
                "INCLUDES_GST");
    }
}
