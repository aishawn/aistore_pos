package com.orithos.modules.cappedpricing;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class CappedPriceRow {
    @Schema(description = "Capped price record identifier.", example = "501")
    private Long id;
    @Schema(description = "Product identifier.", example = "42")
    private Long productId;
    @Schema(description = "Matching product price row identifier.", example = "77")
    private Long priceId;
    @Schema(description = "Product display name.")
    private String productName;
    @Schema(description = "Price set display name.")
    private String priceSetName;
    @Schema(description = "Source of the capped price record.")
    private String source;
    @Schema(description = "Source type: PROVIDED or IMPORTED.", example = "PROVIDED")
    private String sourceType;
    @Schema(description = "Capped price effective start date.", example = "2026-12-01")
    private LocalDate startDate;
    @Schema(description = "Capped price effective end date.", example = "2026-12-31")
    private LocalDate endDate;
    @Schema(description = "Pricing tier quantity.", example = "1")
    private BigDecimal quantity;
    @Schema(description = "Maximum allowed price for the product and quantity.", example = "24.99")
    private BigDecimal cappedPrice;
    @Schema(description = "Current selling price.", example = "26.99")
    private BigDecimal currentPrice;
    @Schema(description = "Unit cost.", example = "12.50")
    private BigDecimal cost;
}
