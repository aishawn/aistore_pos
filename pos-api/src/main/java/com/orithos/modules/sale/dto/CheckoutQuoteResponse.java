package com.orithos.modules.sale.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

/** Server-authoritative, read-only price and GST quote for a new POS sale. */
public record CheckoutQuoteResponse(
        @Schema(description = "Quoted sale lines.")
        List<Line> lines,
        @Schema(description = "Subtotal excluding GST.", example = "22.72")
        BigDecimal subtotalExGst,
        @Schema(description = "GST amount.", example = "2.27")
        BigDecimal gst,
        @Schema(description = "Total including GST.", example = "24.99")
        BigDecimal total,
        @Schema(description = "Whether the promotion snapshot has expired.", example = "false")
        boolean promotionSnapshotExpired) {
    public record Line(Long productId, String name, BigDecimal quantity,
                       BigDecimal unitPrice, BigDecimal discountPercent, BigDecimal total, BigDecimal taxRate,
                       BigDecimal gst) {}
}
