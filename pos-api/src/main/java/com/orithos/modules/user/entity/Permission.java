package com.orithos.modules.user.entity;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** Maps to table permission. */
@Data
public class Permission {
    private Integer id;
    private String name;
    @Schema(description = "Machine-safe permission name.")
    private String safeName;
    @Schema(description = "Permission section.")
    private String section;
}
