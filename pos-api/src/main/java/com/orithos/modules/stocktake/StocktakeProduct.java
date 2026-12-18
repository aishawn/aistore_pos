package com.orithos.modules.stocktake;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class StocktakeProduct {
    @Schema(description = "Stocktake product row identifier.", example = "501")
    private Long id;
    @Schema(description = "Stocktake identifier.", example = "301")
    private Long stocktakeId;
    @Schema(description = "Product identifier.", example = "42")
    private Long productId;
    @Schema(description = "Unit cost.", example = "12.50")
    private BigDecimal cost;
    @Schema(description = "Units per case.", example = "6")
    private BigDecimal caseQuantity;
    @Schema(description = "Whether the product was scanned.", example = "true")
    private Boolean scanned;
    @Schema(description = "Expected quantity before counting.", example = "24")
    private BigDecimal expectedCount;
    @Schema(description = "Expected stock value before counting.", example = "300.00")
    private BigDecimal expectedValue;
    @Schema(description = "Counted quantity.", example = "22")
    private BigDecimal actualCount;
    @Schema(description = "Counted stock value.", example = "275.00")
    private BigDecimal actualValue;
}
