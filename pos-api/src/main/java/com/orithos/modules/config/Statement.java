package com.orithos.modules.config;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class Statement {
    @Schema(description = "Statement template identifier.", example = "501")
    private Long id;
    @Schema(description = "Statement template display name.")
    private String name;
    @Schema(description = "Statement component configuration JSON.")
    private String components;
    @Schema(description = "Signature block text.")
    private String signature;
    @Schema(description = "Reply-to email address.")
    private String replyTo;
    @Schema(description = "Email subject line.")
    private String subject;
    @Schema(description = "Outlet that owns this statement template.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
}
