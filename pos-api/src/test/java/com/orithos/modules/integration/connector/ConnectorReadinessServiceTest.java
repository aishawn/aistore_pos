package com.orithos.modules.integration.connector;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectorReadinessServiceTest {
    private final ConnectorReadinessService service = new ConnectorReadinessService(null);

    @Test
    void readyOnlyWhenMappedStockImportedSalesAndEnoughHistoryAllExist() {
        var ready = service.inventoryAdvice(25, 25, 420, 70, true, true);
        assertTrue(ready.ready());
        assertEquals("READY", ready.level());
        assertTrue(ready.reasons().isEmpty());
    }

    @Test
    void stagedSalesAloneAreNotReadyBecauseTheAiReadsTheCanonicalFacts() {
        var partial = service.inventoryAdvice(25, 25, 0, 0, true, true);
        assertFalse(partial.ready());
        assertEquals("PARTIAL", partial.level());
        assertTrue(partial.reasons().stream().anyMatch(reason -> reason.contains("staged")));
    }

    @Test
    void shortHistoryAndMissingCostsAreExplicitLimitsNotFakeReadiness() {
        var shortHistory = service.inventoryAdvice(25, 25, 120, 12, true, true);
        assertFalse(shortHistory.ready());
        assertTrue(shortHistory.reasons().stream().anyMatch(reason -> reason.contains("12 days")));

        var noStock = service.inventoryAdvice(25, 0, 120, 70, true, false);
        assertFalse(noStock.ready());
        assertTrue(noStock.reasons().stream().anyMatch(reason -> reason.contains("stock")));
    }

    @Test
    void noMappedDataIsBlockedRatherThanPartial() {
        var blocked = service.inventoryAdvice(0, 0, 0, 0, false, false);
        assertFalse(blocked.ready());
        assertEquals("BLOCKED", blocked.level());
    }

    @Test
    void pricingAdviceNeedsPricesCostsTaxActiveProductsAndSales() {
        var ready = service.pricingAdvice(25, 25, 25, 25, 25, 120);
        assertTrue(ready.ready());
        assertEquals("READY", ready.level());

        var missingCosts = service.pricingAdvice(25, 25, 10, 25, 25, 120);
        assertFalse(missingCosts.ready());
        assertEquals("PARTIAL", missingCosts.level());
        assertTrue(missingCosts.reasons().stream().anyMatch(reason -> reason.contains("15 mapped product(s) have no cost")));

        var noEconomics = service.pricingAdvice(25, 0, 0, 0, 0, 0);
        assertFalse(noEconomics.ready());
        assertEquals("BLOCKED", noEconomics.level());
        assertTrue(noEconomics.reasons().stream().anyMatch(reason -> reason.contains("shelf price")));
    }
}
