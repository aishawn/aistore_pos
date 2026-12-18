package com.orithos.modules.host;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class HostChange {
    private Long id;
    @io.swagger.v3.oas.annotations.media.Schema(description = "Host connection identifier.", example = "9")
    private Long hostConnectionId;
    private String type;
    private String status;
    private String data;
    private LocalDateTime createdAt;
}
