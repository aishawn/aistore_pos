package com.orithos.modules.config;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class Receipt {
    private Long id;
    private String name;
    private String type;
    private String components;
    private Integer receiptWidth;
    private Boolean accountReceipt;
    @Schema(description = "Outlet that owns this receipt template.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
