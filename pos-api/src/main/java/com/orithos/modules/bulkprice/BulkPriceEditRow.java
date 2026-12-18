package com.orithos.modules.bulkprice;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Data
public class BulkPriceEditRow {
    @Schema(description = "Product identifier.", example = "1001")
    private Long productId;
    @Schema(description = "Product name.", example = "Example Gin 700mL")
    private String productName;
    @Schema(description = "Units per case.")
    private BigDecimal caseQuantity;
    @Schema(description = "Price set name for the current outlet.")
    private String priceSetName;
    @Schema(description = "Price breaks for the current outlet.")
    private List<BulkPriceBreak> prices = new ArrayList<>();

    @Data
    public static class BulkPriceBreak {
        @Schema(description = "Price row identifier.")
        private Long priceId;
        @Schema(description = "Quantity represented by this price break.", example = "1")
        private BigDecimal quantity;
        @Schema(description = "Selling price.", example = "25.00")
        private BigDecimal price;
    }
}
