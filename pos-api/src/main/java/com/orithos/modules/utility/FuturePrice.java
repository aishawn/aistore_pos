package com.orithos.modules.utility;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Maps to table future_price. */
@Data
public class FuturePrice {
    @Schema(description = "Future price identifier.", example = "501")
    private Long id;
    @Schema(description = "Product identifier.", example = "42")
    private Long productId;
    @Schema(description = "Price set identifier.", example = "3")
    private Long priceSetId;
    @Schema(description = "Pricing tier quantity.", example = "1")
    private BigDecimal quantity;
    @Schema(description = "Future price including GST.", example = "24.99")
    private BigDecimal price;
    @Schema(description = "Future price excluding GST.", example = "22.72")
    private BigDecimal priceEx;
    @Schema(description = "User that created the future price.", example = "42")
    private Long userId;
    @Schema(description = "Timestamp when the future price becomes effective.")
    private LocalDateTime effectiveTime;
    @Schema(description = "Outlet that owns this future price row.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
