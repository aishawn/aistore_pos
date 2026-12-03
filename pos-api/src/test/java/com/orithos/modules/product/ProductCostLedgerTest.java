package com.orithos.modules.product;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ProductCostLedgerTest {

    @Test
    void dividesTheCasePriceByThePackSize() {
        assertEquals(new BigDecimal("2.3083"), ProductCostLedger.landedUnitCost(
                new BigDecimal("55.40"), new BigDecimal("24"),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
    }

    @Test
    void spreadsFeesFreightAndRebateAcrossTheUnits() {
        // (55.40 + 6 + 4 - 2) / 24
        assertEquals(new BigDecimal("2.6417"), ProductCostLedger.landedUnitCost(
                new BigDecimal("55.40"), new BigDecimal("24"),
                new BigDecimal("6"), new BigDecimal("4"), new BigDecimal("2")));
    }

    @Test
    void keepsASingleUnitCaseUnchanged() {
        assertEquals(new BigDecimal("12.5000"), ProductCostLedger.landedUnitCost(
                new BigDecimal("12.5"), BigDecimal.ONE, null, null, null));
    }

    @Test
    void refusesInputsThatCannotProduceATrustworthyCost() {
        assertNull(ProductCostLedger.landedUnitCost(null, new BigDecimal("24"), null, null, null));
        assertNull(ProductCostLedger.landedUnitCost(new BigDecimal("55.40"), null, null, null, null));
        assertNull(ProductCostLedger.landedUnitCost(BigDecimal.ZERO, new BigDecimal("24"), null, null, null));
        assertNull(ProductCostLedger.landedUnitCost(new BigDecimal("55.40"), BigDecimal.ZERO, null, null, null));
        // A rebate larger than the line total must not produce a negative cost.
        assertNull(ProductCostLedger.landedUnitCost(new BigDecimal("10"), new BigDecimal("24"),
                null, null, new BigDecimal("11")));
    }
}
