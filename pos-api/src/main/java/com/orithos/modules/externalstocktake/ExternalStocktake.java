package com.orithos.modules.externalstocktake;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ExternalStocktake {
    @Schema(description = "External stocktake identifier.", example = "501")
    private Long id;
    @Schema(description = "Outlet identifier.", example = "1")
    private Long outletId;
    @Schema(description = "User identifier.", example = "42")
    private Long userId;
    @Schema(description = "Completed stocktake identifier, when completed.")
    private Long completedId;
    @Schema(description = "Whether uncounted products are set to zero.", example = "false")
    private Boolean zeroStock;
    @Schema(description = "Whether counted stock overrides existing stock.", example = "true")
    private Boolean overrideStock;
    @Schema(description = "Stocktake status.", example = "PENDING")
    private String status;
    @Schema(description = "Stocktake timestamp.")
    private LocalDateTime timestamp;
    /** Joined from outlet.name for list display. */
    @Schema(description = "Outlet display name joined for list display.")
    private String outletName;
}
