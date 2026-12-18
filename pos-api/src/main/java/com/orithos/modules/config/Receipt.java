package com.orithos.modules.config;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class Receipt {
    @Schema(description = "Receipt template identifier.", example = "501")
    private Long id;
    @Schema(description = "Receipt template display name.")
    private String name;
    @Schema(description = "Receipt type.", example = "SALE")
    private String type;
    @Schema(description = "Receipt component configuration JSON.")
    private String components;
    @Schema(description = "Receipt width in millimetres.", example = "80")
    private Integer receiptWidth;
    @Schema(description = "Whether the template is for account receipts.", example = "false")
    private Boolean accountReceipt;
    @Schema(description = "Outlet that owns this receipt template.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
