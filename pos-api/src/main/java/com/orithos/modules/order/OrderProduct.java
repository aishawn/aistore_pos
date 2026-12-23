package com.orithos.modules.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class OrderProduct {
    @Schema(description = "Primary order-line identifier.", example = "9001")
    private Long id;
    @Schema(description = "Purchase order that owns this line.")
    private Long orderId;
    @Schema(description = "Outlet that owns the line.")
    private Long outletId;
    @Schema(description = "Product identifier.")
    private Long productId;
    @Schema(description = "Supplier identifier.")
    private Long supplierId;
    @Schema(description = "Supplier product code.")
    private String supplierCode;
    @Schema(description = "Units per case.", example = "12.0000")
    private BigDecimal caseQuantity;
    @Schema(description = "Quantity ordered.", example = "24.0000")
    private BigDecimal orderedQuantity;
    @Schema(description = "Quantity received.", example = "24.0000")
    private BigDecimal receivedQuantity;
    @Schema(description = "Cost per unit before ordering adjustments.", example = "10.0000")
    private BigDecimal baseCost;
    @Schema(description = "Ordered cost per unit.", example = "10.5000")
    private BigDecimal orderedCost;
    @Schema(description = "Supplier fees allocated to the line.", example = "0.0000")
    private BigDecimal fees;
    @Schema(description = "Freight allocated to the line.", example = "0.0000")
    private BigDecimal freight;
    @Schema(description = "Payment fees allocated to the line.", example = "0.0000")
    private BigDecimal paymentFees;
    @Schema(description = "Rebate allocated to the line.", example = "0.0000")
    private BigDecimal rebate;
}
