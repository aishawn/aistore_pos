package com.orithos.modules.order;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class OrderLineAmountsTest {

    @Test
    void shopfrontQuantitiesAreStockingUnitsAndBaseCostIsPerCaseIncludingTax() {
        OrderProduct line = line("263.74", "6", "6", "263.74", "10");
        line.setReceivedQuantity(new BigDecimal("6"));

        OrderLineAmounts.apply(line, true);

        assertAmount("239.76", line.getBaseCostExTax());
        assertAmount("263.74", line.getOrderedTotalIncTax());
        assertAmount("239.76", line.getOrderedTotalExTax());
        assertAmount("263.74", line.getTotalIncTax());
        assertAmount("239.76", line.getTotalExTax());
    }

    @Test
    void shopfrontExTaxTotalsAreCalculatedBeforeRoundingNotFromRoundedUnitExTax() {
        // 47.34 / 1.1 = 43.036...; rounding the unit ex-tax first would wrongly
        // produce 43.04 × 2 = 86.08 instead of the source total 94.68 / 1.1 = 86.07.
        OrderProduct line = line("47.34", "6", "12", "47.34", "10");
        line.setReceivedQuantity(new BigDecimal("12"));

        OrderLineAmounts.apply(line, true);

        assertAmount("94.68", line.getOrderedTotalIncTax());
        assertAmount("86.07", line.getOrderedTotalExTax());
        assertAmount("94.68", line.getTotalIncTax());
        assertAmount("86.07", line.getTotalExTax());
    }

    @Test
    void shopfrontKeepsSourcePrecisionWhenComputingCaseTotals() {
        // The source UI displays base cost as $145.27 but retains extra
        // precision when multiplying by two cases, producing $290.53.
        OrderProduct line = line("145.265", "24", "48", "145.265", "10");
        line.setReceivedQuantity(new BigDecimal("48"));

        OrderLineAmounts.apply(line, true);

        assertAmount("290.53", line.getOrderedTotalIncTax());
        assertAmount("264.12", line.getOrderedTotalExTax());
        assertAmount("290.53", line.getTotalIncTax());
        assertAmount("264.12", line.getTotalExTax());
    }

    @Test
    void shopfrontTotalUsesReceivedValueAndSourceLineAdjustments() {
        OrderProduct line = line("10.00", "1", "2", "20.00", "10");
        line.setReceivedQuantity(new BigDecimal("1"));
        line.setFees(new BigDecimal("1.00"));
        line.setFreight(new BigDecimal("2.00"));
        line.setPaymentFees(new BigDecimal("0.50"));
        line.setRebate(new BigDecimal("0.25"));

        OrderLineAmounts.apply(line, true);

        assertAmount("20.00", line.getOrderedTotalIncTax());
        assertAmount("18.18", line.getOrderedTotalExTax());
        assertAmount("13.25", line.getTotalIncTax());
        assertAmount("12.05", line.getTotalExTax());
    }

    @Test
    void missingPurchaseTaxRateLeavesExTaxAmountsUnknown() {
        OrderProduct line = line("263.74", "6", "6", "263.74", null);
        line.setReceivedQuantity(new BigDecimal("6"));

        OrderLineAmounts.apply(line, true);

        assertNull(line.getBaseCostExTax());
        assertNull(line.getOrderedTotalExTax());
        assertNull(line.getTotalExTax());
        assertAmount("263.74", line.getOrderedTotalIncTax());
        assertAmount("263.74", line.getTotalIncTax());
    }

    @Test
    void nativeOrderQuantityIsCaseCountAndKeepsExistingCaseBasedTotal() {
        OrderProduct line = line(null, "6", "2", "12.50", "10");
        line.setReceivedQuantity(new BigDecimal("1"));

        OrderLineAmounts.apply(line, false);

        assertAmount("11.36", line.getBaseCostExTax());
        assertAmount("25.00", line.getOrderedTotalIncTax());
        assertAmount("22.73", line.getOrderedTotalExTax());
        assertAmount("25.00", line.getTotalIncTax());
        assertAmount("22.73", line.getTotalExTax());
    }

    @Test
    void shopfrontLineWithoutAPackFallsBackToTheExistingStoredCostMath() {
        OrderProduct line = line(null, "0", "2", "9.75", "10");
        line.setReceivedQuantity(new BigDecimal("1"));
        line.setFreight(new BigDecimal("5.00"));

        OrderLineAmounts.apply(line, true);

        assertAmount("19.50", line.getOrderedTotalIncTax());
        assertAmount("17.73", line.getOrderedTotalExTax());
        assertAmount("19.50", line.getTotalIncTax());
        assertAmount("17.73", line.getTotalExTax());
    }

    private static OrderProduct line(String baseCost, String pack, String ordered,
                                     String orderedCost, String taxRate) {
        OrderProduct line = new OrderProduct();
        line.setBaseCost(decimal(baseCost));
        line.setCaseQuantity(decimal(pack));
        line.setOrderedQuantity(decimal(ordered));
        line.setOrderedCost(decimal(orderedCost));
        line.setCostTaxRate(decimal(taxRate));
        line.setFees(BigDecimal.ZERO);
        line.setFreight(BigDecimal.ZERO);
        line.setPaymentFees(BigDecimal.ZERO);
        line.setRebate(BigDecimal.ZERO);
        return line;
    }

    private static BigDecimal decimal(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertEquals(new BigDecimal(expected), actual);
    }
}
