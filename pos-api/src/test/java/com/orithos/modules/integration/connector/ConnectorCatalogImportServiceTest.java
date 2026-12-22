package com.orithos.modules.integration.connector;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectorCatalogImportServiceTest {

    @Test
    void acceptsCanonicalAudEconomicsAndNeverCoercesMissingToZero() {
        var plan = ConnectorCatalogImportService.plan(new BigDecimal("24.99"), new BigDecimal("13.50"),
                new BigDecimal("10"), "AUD");
        assertTrue(plan.ok());
        assertEquals(new BigDecimal("24.99"), plan.price());
        assertEquals(new BigDecimal("13.50"), plan.cost());
        assertEquals(new BigDecimal("10"), plan.taxRate());

        var priceOnly = ConnectorCatalogImportService.plan(new BigDecimal("9.00"), null, null, null);
        assertTrue(priceOnly.ok());
        assertNull(priceOnly.cost());
        assertNull(priceOnly.taxRate());
    }

    @Test
    void skipsNonAudNegativeTaxOrEmptyRows() {
        assertFalse(ConnectorCatalogImportService.plan(BigDecimal.TEN, BigDecimal.ONE,
                BigDecimal.TEN, "NZD").ok());
        assertFalse(ConnectorCatalogImportService.plan(new BigDecimal("-1"), BigDecimal.ONE,
                BigDecimal.TEN, "AUD").ok());
        assertFalse(ConnectorCatalogImportService.plan(BigDecimal.TEN, new BigDecimal("-0.01"),
                BigDecimal.TEN, "AUD").ok());
        assertFalse(ConnectorCatalogImportService.plan(BigDecimal.TEN, BigDecimal.ONE,
                new BigDecimal("101"), "AUD").ok());
        assertFalse(ConnectorCatalogImportService.plan(null, null, null, "AUD").ok());
    }
}
