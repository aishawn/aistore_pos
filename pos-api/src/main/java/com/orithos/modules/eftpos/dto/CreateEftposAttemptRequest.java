package com.orithos.modules.eftpos.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

public record CreateEftposAttemptRequest(
        @Schema(description = "Order UUID for the payment attempt.")
        String orderUuid,
        @Schema(description = "Expected total amount.", example = "24.99")
        BigDecimal expectedTotal,
        @Schema(description = "Signature of the checkout quote the attempt is based on.")
        String quoteSignature
) {
}
