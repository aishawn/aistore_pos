package com.orithos.modules.order;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

    public record PurchaseReceiptRequest(
            @io.swagger.v3.oas.annotations.media.Schema(description = "Received lines.")
            List<Line> lines) {
    public record Line(Long orderProductId, BigDecimal quantity, List<Batch> batches) {
        public Line(Long orderProductId, BigDecimal quantity) {
            this(orderProductId, quantity, List.of());
        }
    }

    public enum DateType { USE_BY, BEST_BEFORE }

    public record Batch(
            @io.swagger.v3.oas.annotations.media.Schema(description = "Batch code.")
            String code,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Batch expiry date.", example = "2027-06-30")
            LocalDate expiryDate,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Batch quantity.", example = "12")
            BigDecimal quantity,
            @io.swagger.v3.oas.annotations.media.Schema(description = "Expiry date type: USE_BY or BEST_BEFORE.",
                    example = "USE_BY")
            DateType dateType) {
        public Batch(String code, LocalDate expiryDate, BigDecimal quantity) {
            this(code, expiryDate, quantity, null);
        }
    }
}
