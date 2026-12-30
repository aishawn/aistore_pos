package com.orithos.modules.product;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class ProductPrice {
    @Schema(description = "Price row identifier.")
    private Long id;
    @Schema(description = "Product identifier.")
    private Long productId;
    @Schema(description = "Quantity represented by this price.")
    private BigDecimal quantity;
    @Schema(description = "Selling price.")
    private BigDecimal price;
    @Schema(description = "Shopfront price set name this tier belongs to.")
    private String priceSetName;
}
