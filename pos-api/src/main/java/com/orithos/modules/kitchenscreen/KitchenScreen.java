package com.orithos.modules.kitchenscreen;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class KitchenScreen {
    private Long id;
    private String name;
    @Schema(description = "Kitchen screen display rules.")
    private String rules;
    private LocalDateTime createdAt;
    @Schema(description = "Outlet that owns this kitchen screen.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
