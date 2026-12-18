package com.orithos.modules.stocktake;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Data
public class ExpressStocktakeDetail {
    @Schema(description = "Stocktake identifier.", example = "301")
    private Long id;
    @Schema(description = "Stocktake display name.")
    private String name;
    @Schema(description = "Outlet identifier.", example = "1")
    private Long outletId;
    @Schema(description = "Outlet display name.")
    private String outletName;
    @Schema(description = "Stocktake status.", example = "IN_PROGRESS")
    private String status;
    @Schema(description = "Stocktake type.", example = "EXPRESS")
    private String type;
    @Schema(description = "Whether expected counts are shown to staff.", example = "false")
    private Boolean displayExpected;
    @Schema(description = "Stocktake product lines.")
    private List<StocktakeProductLine> products;
}
