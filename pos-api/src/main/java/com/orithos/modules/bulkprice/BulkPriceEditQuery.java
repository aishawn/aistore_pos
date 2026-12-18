package com.orithos.modules.bulkprice;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class BulkPriceEditQuery {
    @Schema(description = "Product or category name search.")
    private String search;
    @Schema(description = "Category identifier filter.")
    private Long categoryId;
    @Schema(description = "When true, only products with stock in the current outlet.")
    private Boolean inStockOnly;
    @Schema(hidden = true)
    private Long vendorId;
    @Schema(hidden = true)
    private Long outletId;
    @Schema(description = "One-based page number.")
    private int page = 1;
    @Schema(description = "Maximum number of products per page.")
    private int size = 10;

    @Schema(hidden = true)
    public int getOffset() {
        return Math.max(0, (page - 1) * size);
    }
}
