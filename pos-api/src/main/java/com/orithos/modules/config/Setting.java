package com.orithos.modules.config;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;

@Data
public class Setting {
    @Schema(description = "Setting identifier.", example = "501")
    private Long id;
    @Schema(description = "Scope type of the setting.", example = "OUTLET")
    private String scopeType;
    @Schema(description = "Scope identifier.", example = "1")
    private Long scopeId;
    @Schema(description = "Setting name.", example = "company.timezone")
    private String name;
    @Schema(description = "Setting value.", example = "Australia/Melbourne")
    private String value;
    @Schema(description = "Setting data type.", example = "string")
    private String datatype;
    @Schema(description = "Last update timestamp.")
    private LocalDateTime updatedAt;
}
