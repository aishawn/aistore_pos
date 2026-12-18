package com.orithos.modules.quickmenu;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class QuickMenuItem {
    private Long id;
    private Long userId;
    private String name;
    private String url;
    private Boolean external;
    private Integer position;
    @Schema(description = "Outlet that owns this quick menu item.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
