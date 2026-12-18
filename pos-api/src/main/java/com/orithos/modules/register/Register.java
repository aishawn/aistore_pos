package com.orithos.modules.register;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;

@Data
public class Register {
    @Schema(description = "Register identifier.", example = "11")
    private Long id;
    @Schema(description = "Register display name.")
    private String name;
    @Schema(description = "Outlet identifier.", example = "1")
    private Long outletId;
    @Schema(description = "Next invoice number.", example = "1001")
    private String invoiceNumber;
    @Schema(description = "Register open time.")
    private LocalDateTime openTime;
    @Schema(description = "Whether the register is closed.", example = "false")
    private Boolean closed;
    @Schema(description = "Surcharging configuration JSON.")
    private String surcharging;
    @Schema(description = "Soft-deletion timestamp; null when active.")
    private LocalDateTime deletedAt;
}
