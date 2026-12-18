package com.orithos.modules.integration;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class Integration {
    private Long id;
    private String name;
    private String type;
    @Schema(description = "Whether the integration is enabled.", example = "true")
    private Boolean enabled;
    @Schema(description = "Integration configuration JSON.")
    private String config;
    private LocalDateTime createdAt;
}
