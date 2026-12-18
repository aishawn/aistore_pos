package com.orithos.modules.report;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class Report {
    @Schema(description = "Report identifier.", example = "501")
    private Long id;
    @Schema(description = "Report display name.")
    private String name;
    @Schema(description = "Report type.")
    private String type;
    @Schema(description = "Stored report query.")
    private String query;
    @Schema(description = "Whether this is a special report.", example = "false")
    private Boolean special;
    @Schema(description = "Email delivery settings.")
    private String emailSettings;
    @Schema(description = "Saved report filter.")
    private String filter;
    @Schema(description = "User that owns the report.", example = "42")
    private Long ownerId;
    @Schema(description = "Creation timestamp.")
    private LocalDateTime createdAt;
}
