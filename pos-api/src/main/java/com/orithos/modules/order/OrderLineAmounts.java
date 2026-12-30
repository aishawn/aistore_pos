package com.orithos.modules.order;

import com.orithos.common.GstMath;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Read-only purchase-order line amounts for the order detail table.
 *
 * <p>Shopfront stores quantities in stocking units and base cost per case.
 * Native Orithos orders store quantities in cases and cost per case. The
 * inclusive-cost arithmetic mirrors the order list's source-aware line total.
 * Ex-tax amounts are only derived when the product has an explicit purchase
 * tax rate; a missing rate is never replaced with a guessed GST percentage.</p>
 */
public final class OrderLineAmounts {

    private static final int ORDERED_SCALE = 10;
    private static final int SHOPFRONT_TOTAL_SCALE = 4;

    private OrderLineAmounts() {
    }

    public static void apply(OrderProduct line, boolean shopfront) {
        if (line == null) {
            return;
        }
        BigDecimal rate = line.getCostTaxRate();
        BigDecimal baseForDisplay = firstNonNull(line.getBaseCost(), line.getOrderedCost());
        line.setBaseCostExTax(exclusive(baseForDisplay, rate));

        BigDecimal orderedInc;
        BigDecimal totalInc;
        if (shopfront) {
            BigDecimal pack = nz(line.getCaseQuantity());
            if (pack.signum() > 0) {
                orderedInc = nz(line.getBaseCost())
                        .multiply(nz(line.getOrderedQuantity()))
                        .divide(pack, ORDERED_SCALE, RoundingMode.HALF_UP);
                totalInc = nz(line.getBaseCost())
                        .multiply(nz(line.getReceivedQuantity()))
                        .divide(pack, SHOPFRONT_TOTAL_SCALE, RoundingMode.HALF_UP)
                        .add(nz(line.getFees()))
                        .add(nz(line.getFreight()))
                        .add(nz(line.getPaymentFees()))
                        .subtract(nz(line.getRebate()));
            } else {
                orderedInc = nz(line.getOrderedCost()).multiply(nz(line.getOrderedQuantity()));
                totalInc = orderedInc;
            }
        } else {
            orderedInc = nz(line.getOrderedCost()).multiply(nz(line.getOrderedQuantity()));
            totalInc = orderedInc;
        }

        BigDecimal orderedIncRounded = money(orderedInc);
        BigDecimal totalIncRounded = money(totalInc);
        line.setOrderedTotalIncTax(orderedIncRounded);
        line.setOrderedTotalExTax(exclusive(orderedIncRounded, rate));
        line.setTotalIncTax(totalIncRounded);
        line.setTotalExTax(exclusive(totalIncRounded, rate));
    }

    private static BigDecimal exclusive(BigDecimal taxInclusive, BigDecimal rate) {
        if (taxInclusive == null || rate == null || rate.signum() < 0) {
            return null;
        }
        return GstMath.exclusiveOfGst(taxInclusive, rate);
    }

    private static BigDecimal money(BigDecimal value) {
        return nz(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal firstNonNull(BigDecimal first, BigDecimal fallback) {
        return first != null ? first : fallback;
    }
}
