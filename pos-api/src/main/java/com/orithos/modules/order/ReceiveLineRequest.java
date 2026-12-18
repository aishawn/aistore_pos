package com.orithos.modules.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

/** One supplier-invoice line on a stock receive. */
@Data
public class ReceiveLineRequest {
    @Schema(description = "Product identifier.", example = "42")
    private Long productId;
    @Schema(description = "Line description.")
    private String description;
    @Schema(description = "Number of cases received.", example = "4")
    private BigDecimal caseQuantity;
    @Schema(description = "Quantity received in base units.", example = "24")
    private BigDecimal quantity;
    @Schema(description = "Unit price.", example = "75.00")
    private BigDecimal unitPrice;
}
