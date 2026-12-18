package com.orithos.modules.pricing;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class PriceSet {
    private Long id;
    private String name;
    @Schema(description = "Parent price set identifier, when this set inherits prices.", example = "1")
    private Long parentId;
    @Schema(description = "Outlet that owns this price set.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
