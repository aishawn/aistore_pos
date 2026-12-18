package com.orithos.modules.stocktake;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class Stocktake {
    @Schema(description = "Stocktake identifier.", example = "301")
    private Long id;
    @Schema(description = "Stocktake display name.")
    private String name;
    @Schema(description = "Stocktake type.")
    private String type;
    @Schema(description = "Outlet identifier.", example = "1")
    private Long outletId;
    @Schema(description = "Stocktake status.", example = "IN_PROGRESS")
    private String status;
    @Schema(description = "Whether expected counts are shown to staff.", example = "false")
    private Boolean displayExpected;
    @Schema(description = "Whether the count has been applied to inventory.", example = "false")
    private Boolean applied;
    @Schema(description = "User that completed the stocktake.", example = "42")
    private Long completedById;
    @Schema(description = "Creation timestamp.")
    private LocalDateTime createdAt;
    @Schema(description = "Completion timestamp.")
    private LocalDateTime completedAt;
    @Schema(description = "Stocktake products.")
    private List<StocktakeProduct> products;
}
