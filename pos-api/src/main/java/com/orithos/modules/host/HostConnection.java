package com.orithos.modules.host;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class HostConnection {
    @Schema(description = "Host connection identifier.", example = "501")
    private Long id;
    @Schema(description = "Host connection type.")
    private String type;
    @Schema(description = "Outlet identifier.", example = "1")
    private Long outletId;
    @Schema(description = "Price set identifier.", example = "3")
    private Long priceSetId;
    @Schema(description = "User identifier.", example = "42")
    private Long userId;
    @Schema(description = "Connection metadata JSON.")
    private String metadata;
    @Schema(description = "Connection settings JSON.")
    private String settings;
    @Schema(description = "Stored connection credentials.")
    private String credentials;
    @Schema(description = "Creation timestamp.")
    private LocalDateTime createdAt;
}
