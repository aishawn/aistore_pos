package com.orithos.modules.quickmenu;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class QuickMenuItem {
    @Schema(description = "Quick menu item identifier.", example = "501")
    private Long id;
    @Schema(description = "Owner user identifier.", example = "42")
    private Long userId;
    @Schema(description = "Quick menu item display name.")
    private String name;
    @Schema(description = "URL or route the item opens.", example = "/sell")
    private String url;
    @Schema(description = "Whether the URL opens an external site.", example = "false")
    private Boolean external;
    @Schema(description = "Display sort position.", example = "1")
    private Integer position;
    @Schema(description = "Outlet that owns this quick menu item.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
