package com.orithos.modules.buyingperiod;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;
import java.math.BigDecimal;

@Data
public class BuyingPeriod {
    @Schema(description = "Buying period identifier.", example = "501")
    private Long id;
    @Schema(description = "Product identifier for the buying period.", example = "42")
    private Long itemId;
    @Schema(description = "Item type; currently PRODUCT.", example = "PRODUCT")
    private String itemType;
    @Schema(description = "Outlet identifier.", example = "1")
    private Long outletId;
    @Schema(description = "Supplier identifier.", example = "9")
    private Long supplierId;
    @Schema(description = "Buying period start timestamp.")
    private LocalDateTime start;
    @Schema(description = "Buying period end timestamp.")
    private LocalDateTime end;
    @Schema(description = "Expected purchase quantity.", example = "24")
    private BigDecimal quantity;
    @Schema(description = "Expected unit cost.", example = "12.50")
    private BigDecimal cost;
}
