package com.orithos.modules.config;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class BarcodeTemplate {
    private Long id;
    private String name;
    private String template;
    private Boolean recalculateQuantity;
    @Schema(description = "Outlet that owns this barcode template.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
