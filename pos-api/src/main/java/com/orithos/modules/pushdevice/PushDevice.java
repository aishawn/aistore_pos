package com.orithos.modules.pushdevice;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class PushDevice {
    private Long id;
    private String name;
    private String endpoint;
    private String notifications;
    private LocalDateTime createdAt;
    @Schema(description = "Outlet that owns this push device.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
