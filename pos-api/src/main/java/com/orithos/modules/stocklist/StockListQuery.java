package com.orithos.modules.stocklist;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class StockListQuery {
    /** Matches product name or category name. */
    private String search;
    private Long categoryId;
    private Boolean inStockOnly;
    private int page = 1;
    private int size = 10;
    /** Set by the controller from the authenticated work context. */
    @Schema(hidden = true)
    private Long vendorId;
    @Schema(hidden = true)
    private Long outletId;

    @Schema(hidden = true)
    public int getOffset() {
        return Math.max(0, (page - 1) * size);
    }
}
