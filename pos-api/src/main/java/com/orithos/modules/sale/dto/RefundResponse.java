package com.orithos.modules.sale.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

public record RefundResponse(
        @Schema(description = "Sale identifier created for the refund.")
        Long refundSaleId,
        @Schema(description = "Original sale identifier.")
        Long originalSaleId,
        @Schema(description = "Invoice or receipt identifier of the refund.")
        String invoiceId,
        @Schema(description = "Refund total.")
        BigDecimal amount,
        @Schema(description = "Tax included in the refund.")
        BigDecimal gst,
        @Schema(description = "Cash paid back to the customer.")
        BigDecimal cashPaid,
        @Schema(description = "Refund reason.")
        String reason) {}
