package com.orithos.modules.stocklist;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class StockListRow {
    @Schema(description = "Product identifier.", example = "1001")
    private Long id;
    @Schema(description = "Product name.", example = "Example Gin 700mL")
    private String name;
    @Schema(description = "Category name.")
    private String categoryName;
    @Schema(description = "Price set name for the current outlet.")
    private String priceSetName;
    @Schema(description = "Units per case.")
    private BigDecimal caseQuantity;
    @Schema(description = "Whole cases on hand.")
    private BigDecimal casesOnHand;
    @Schema(description = "Items on hand.")
    private BigDecimal itemsOnHand;
    @Schema(description = "Quantity represented by the listed price.")
    private BigDecimal priceQuantity;
    @Schema(description = "Price row identifier for updates.")
    private Long priceId;
    @Schema(description = "Unit cost.")
    private BigDecimal cost;
    @Schema(description = "Selling price.")
    private BigDecimal price;
}
