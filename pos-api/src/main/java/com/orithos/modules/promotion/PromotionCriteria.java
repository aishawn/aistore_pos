package com.orithos.modules.promotion;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class PromotionCriteria {
    @Schema(description = "Primary criteria identifier.")
    private Long id;
    @Schema(description = "Promotion identifier.")
    private Long promotionId;
    @Schema(description = "Criteria type.")
    private String type;
    @Schema(description = "Minimum or target buy amount.")
    private BigDecimal buyAmount;
    @Schema(description = "Maximum buy amount.")
    private BigDecimal buyAmountMax;
    @Schema(description = "Buy amount type.")
    private String buyAmountType;
    @Schema(description = "Discount amount.")
    private BigDecimal discountAmount;
    @Schema(description = "Minimum quantity.")
    private BigDecimal minQuantity;
    @Schema(description = "Quantity type.")
    private String quantityType;
    @Schema(description = "Whether criteria are mixed only.")
    private Boolean mixedOnly;
    @Schema(description = "Whether the criteria are optional.")
    private Boolean optional;
    @Schema(description = "Outlet that owns the criteria.")
    private Long outletId;
}
