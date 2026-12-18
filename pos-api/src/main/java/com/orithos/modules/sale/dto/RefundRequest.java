package com.orithos.modules.sale.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

public record RefundRequest(
        @Schema(description = "Register identifier.", example = "11")
        Long registerId,
        @Schema(description = "Refund reason.")
        String reason,
        @Schema(description = "Refund lines.")
        List<Line> lines) {
    public record Line(Long saleItemId, BigDecimal quantity) {}
}
