package com.orithos.modules.ai.invoice;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class InvoiceScanLine {
    @Schema(description = "Matched Orithos product identifier.", example = "42")
    private Long productId;
    @Schema(description = "Line description.")
    private String description;
    @Schema(description = "Brand printed on the invoice line.")
    private String brand;
    @Schema(description = "Units per pack.", example = "6")
    private BigDecimal packQty;
    @Schema(description = "Number of cases or packs.", example = "4")
    private BigDecimal qtyCases;
    @Schema(description = "Unit price on the invoice line.", example = "75.00")
    private BigDecimal unitPrice;
    @Schema(description = "Line total on the invoice.", example = "300.00")
    private BigDecimal lineTotal;
    @Schema(description = "Whether the line should create a product.", example = "false")
    private boolean createProduct;
}
