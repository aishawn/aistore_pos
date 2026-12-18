package com.orithos.modules.product;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class ProductInventory {
    @Schema(description = "Outlet identifier.")
    private Long outletId;
    @Schema(description = "Outlet name.")
    private String outletName;
    @Schema(description = "On-hand quantity.")
    private BigDecimal quantity;
    @Schema(description = "Reorder threshold.")
    private BigDecimal reorderLevel;
    @Schema(description = "Reorder amount.")
    private BigDecimal reorderAmount;
    @Schema(description = "Maximum reorder quantity.")
    private BigDecimal reorderLimit;
    @Schema(description = "Maximum stock quantity.")
    private BigDecimal maxQuantity;
    @Schema(description = "Quantity already on order.")
    private BigDecimal onOrder;
    @Schema(description = "Reorder rounding mode.", allowableValues = {"NONE", "CASE", "ITEM"})
    private String reorderRounding;
}
