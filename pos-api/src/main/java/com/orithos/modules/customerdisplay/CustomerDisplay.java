package com.orithos.modules.customerdisplay;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class CustomerDisplay {
    private Long id;
    private String name;
    private String mainColour;
    private String textColour;
    private String idle;
    private String sale;
    private LocalDateTime createdAt;
    @Schema(description = "Outlet that owns this customer display configuration.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
