package com.orithos.modules.sale;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class SaleItem {
    @Schema(description = "Primary sale item identifier.")
    private Long id;
    @Schema(description = "Sale identifier.")
    private Long saleId;
    @Schema(description = "Original sale item identifier for a refund line.")
    private Long refundOfSaleItemId;
    @Schema(description = "Outlet that owns the sale item.")
    private Long outletId;
    @Schema(description = "Product identifier.")
    private Long productId;
    @Schema(description = "Quantity sold.", example = "1")
    private BigDecimal quantity;
    @Schema(description = "Quantity still available to refund.", accessMode = Schema.AccessMode.READ_ONLY)
    private BigDecimal refundableQuantity;
    @Schema(description = "Amount still available to refund.", accessMode = Schema.AccessMode.READ_ONLY)
    private BigDecimal refundableAmount;
    @Schema(description = "Tax still available to refund.", accessMode = Schema.AccessMode.READ_ONLY)
    private BigDecimal refundableTax;
    @Schema(description = "Units per case at the time of sale.")
    private BigDecimal caseQuantity;
    @Schema(description = "Unit cost at the time of sale.")
    private BigDecimal cost;
    @Schema(description = "Base unit price before line adjustments.", example = "25.00")
    private BigDecimal basePrice;
    @Schema(description = "Line total.", example = "25.00")
    private BigDecimal totalPrice;
    @Schema(description = "Discount or savings on the line.")
    private BigDecimal savings;
    @Schema(description = "Tax included on the line.", example = "2.27")
    private BigDecimal tax;
    @Schema(description = "Tax rate identifier.")
    private Long taxRateId;
    @Schema(description = "Discount amount text.")
    private String discountAmount;
    @Schema(description = "Discount reason.")
    private String discountReason;
    @Schema(description = "Line note.")
    private String note;
}
