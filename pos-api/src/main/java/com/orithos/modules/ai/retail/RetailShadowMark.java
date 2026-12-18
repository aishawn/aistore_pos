package com.orithos.modules.ai.retail;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * An owner decision recorded against one shadow replenishment suggestion.
 *
 * @param mark {@code ORDERED} when the owner already bought the stock,
 *             {@code IGNORED} when the suggestion should stay out of the list
 */
public record RetailShadowMark(
        @Schema(description = "SKU identifier in the retail platform.", example = "SKU-001")
        String skuId,
        @Schema(description = "Product display name.")
        String productName,
        @Schema(description = "Owner mark: ORDERED or IGNORED.", example = "ORDERED")
        String mark,
        @Schema(description = "Marked quantity.", example = "12")
        BigDecimal quantity,
        @Schema(description = "Owner note.")
        String note,
        @Schema(description = "Timestamp when the mark was recorded.")
        Instant markedAt,
        @Schema(description = "Timestamp when the mark expires.")
        Instant expiresAt) {

    public static final String ORDERED = "ORDERED";
    public static final String IGNORED = "IGNORED";

    public static boolean isValidMark(String value) {
        return ORDERED.equals(value) || IGNORED.equals(value);
    }
}
