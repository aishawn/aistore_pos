package com.orithos.modules.register;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record RegisterSessionSummary(
        @Schema(description = "Register session identifier.", example = "501")
        Long sessionId,
        @Schema(description = "Register identifier.", example = "11")
        Long registerId,
        @Schema(description = "Timestamp when the session opened.")
        LocalDateTime openedAt,
        @Schema(description = "Opening cash float.", example = "200.00")
        BigDecimal openingFloat,
        @Schema(description = "Net cash movements during the session.", example = "120.00")
        BigDecimal cashMovements,
        @Schema(description = "Expected cash in the drawer.", example = "950.00")
        BigDecimal expectedCash,
        @Schema(description = "Number of transactions in the session.", example = "189")
        int transactionCount,
        @Schema(description = "Number of unsettled sales.", example = "0")
        int unsettledSales,
        @Schema(description = "Number of payments without a mapped payment method.", example = "0")
        int unmappedPayments,
        @Schema(description = "Tender totals expected in the session.")
        List<Tender> tenders) {

    public record Tender(
            @Schema(description = "Payment method identifier.", example = "3")
            Long paymentMethodId,
            @Schema(description = "Payment method display name.", example = "Cash")
            String name,
            @Schema(description = "Payment method type.", example = "CASH")
            String type,
            @Schema(description = "Expected amount for this tender.", example = "620.00")
            BigDecimal expectedAmount) {}
}
