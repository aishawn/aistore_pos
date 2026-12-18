package com.orithos.modules.config;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class Statement {
    private Long id;
    private String name;
    private String components;
    private String signature;
    private String replyTo;
    private String subject;
    @Schema(description = "Outlet that owns this statement template.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
