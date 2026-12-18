package com.orithos.modules.utility;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/** Maps to table security_event. */
@Data
public class SecurityEvent {
    @Schema(description = "Security event identifier.", example = "501")
    private Long id;
    @Schema(description = "Outlet identifier.", example = "1")
    private Long outletId;
    @Schema(description = "Register identifier.", example = "11")
    private Long registerId;
    @Schema(description = "User identifier.", example = "42")
    private Long userId;
    @Schema(description = "Device identifier.", example = "7")
    private Long deviceId;
    @Schema(description = "Event code or name.", example = "LOGIN_SUCCESS")
    private String event;
    @Schema(description = "JSON metadata for the event.")
    private String metaData;
    @Schema(description = "IPv4 address.", example = "203.0.113.10")
    private String ipv4;
    @Schema(description = "IPv6 address.")
    private String ipv6;
    @Schema(description = "HTTP user agent.")
    private String userAgent;
    @Schema(description = "Event timestamp.")
    private LocalDateTime timestamp;
}
