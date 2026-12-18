package com.orithos.modules.order;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

public record PurchaseReceiptResult(
        @Schema(description = "Purchase receipt identifier.", example = "77")
        Long receiptId,
        @Schema(description = "Purchase order identifier.", example = "501")
        Long orderId,
        @Schema(description = "Receipt status.", example = "RECEIVED")
        String status,
        @Schema(description = "Timestamp when the receipt was recorded.")
        LocalDateTime receivedAt,
        @Schema(description = "Whether this response replayed an earlier receipt.", example = "false")
        boolean replayed) {}
