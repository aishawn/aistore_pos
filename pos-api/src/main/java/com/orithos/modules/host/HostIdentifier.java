package com.orithos.modules.host;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class HostIdentifier {
    @Schema(description = "Host identifier mapping identifier.", example = "501")
    private Long id;
    @Schema(description = "Host connection identifier.", example = "9")
    private Long hostConnectionId;
    @Schema(description = "Local Orithos entity identifier.", example = "42")
    private Long localId;
    @Schema(description = "External host entity identifier.", example = "123456")
    private Long hostId;
    @Schema(description = "Entity type.", example = "PRODUCT")
    private String type;
}
