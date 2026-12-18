package com.orithos.modules.customerdisplay;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class CustomerDisplay {
    @Schema(description = "Customer display identifier.", example = "501")
    private Long id;
    @Schema(description = "Customer display display name.")
    private String name;
    @Schema(description = "Main display colour.", example = "#0f172a")
    private String mainColour;
    @Schema(description = "Text colour.", example = "#ffffff")
    private String textColour;
    @Schema(description = "Idle screen configuration.")
    private String idle;
    @Schema(description = "Sale screen configuration.")
    private String sale;
    @Schema(description = "Creation timestamp.")
    private LocalDateTime createdAt;
    @Schema(description = "Outlet that owns this customer display configuration.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
