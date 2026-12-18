package com.orithos.modules.utility;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Maps to table future_cost (mirrors future_price shape for cost). */
@Data
public class FutureCost {
    @Schema(description = "Future cost identifier.", example = "501")
    private Long id;
    @Schema(description = "Product identifier.", example = "42")
    private Long productId;
    @Schema(description = "Supplier identifier.", example = "9")
    private Long supplierId;
    @Schema(description = "Pricing tier quantity.", example = "1")
    private BigDecimal quantity;
    @Schema(description = "Future cost including GST.", example = "12.50")
    private BigDecimal cost;
    @Schema(description = "Future cost excluding GST.", example = "11.36")
    private BigDecimal costEx;
    @Schema(description = "User that created the future cost.", example = "42")
    private Long userId;
    @Schema(description = "Timestamp when the future cost becomes effective.")
    private LocalDateTime effectiveTime;
    @Schema(description = "Outlet that owns this future cost row.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
