package com.orithos.modules.product;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

/** Full-catalog Inventory On Hand footer totals (not page-window sums). */
@Data
public class ProductOnHandSummary {
    @Schema(description = "Number of products included.", example = "24")
    private long productCount;
    @Schema(description = "Total on-hand units at case level.")
    private BigDecimal caseLevelTotal;
    @Schema(description = "Total on-hand units at item level.")
    private BigDecimal itemLevelTotal;
    @Schema(description = "Total value including the last cost.")
    private BigDecimal valueIncLastTotal;
}
