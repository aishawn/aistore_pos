package com.orithos.modules.promotion;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class PromotionCategory {
    @Schema(description = "Primary promotion category identifier.", example = "9101")
    private Long id;
    @Schema(description = "Promotion category name.", example = "General")
    private String name;
    @Schema(description = "Legacy source-system identifier.")
    private Integer mdbId;
    @Schema(description = "Whether the category is shown on orders.")
    private Boolean showOnOrder;
    @Schema(description = "Whether the category is included in integrations.")
    private Boolean includeInIntegrations;
    @Schema(description = "Outlet that owns the category.")
    private Long outletId;
}
