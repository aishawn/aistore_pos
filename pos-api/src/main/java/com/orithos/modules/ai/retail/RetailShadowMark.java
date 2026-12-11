package com.orithos.modules.ai.retail;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * An owner decision recorded against one shadow replenishment suggestion.
 *
 * @param mark {@code ORDERED} when the owner already bought the stock,
 *             {@code IGNORED} when the suggestion should stay out of the list
 */
public record RetailShadowMark(
        String skuId,
        String productName,
        String mark,
        BigDecimal quantity,
        String note,
        Instant markedAt,
        Instant expiresAt) {

    public static final String ORDERED = "ORDERED";
    public static final String IGNORED = "IGNORED";

    public static boolean isValidMark(String value) {
        return ORDERED.equals(value) || IGNORED.equals(value);
    }
}
