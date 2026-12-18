package com.orithos.modules.utility;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/** Maps to table notification. */
@Data
public class Notification {
    @Schema(description = "Notification identifier.", example = "501")
    private Long id;
    @Schema(description = "Type of the notifiable entity.", example = "user")
    private String notifiableType;
    @Schema(description = "Identifier of the notifiable entity.", example = "42")
    private Long notifiableId;
    @Schema(description = "Notification payload JSON.")
    private String data;
    @Schema(description = "Timestamp when the notification was read.")
    private LocalDateTime readAt;
    @Schema(description = "Creation timestamp.")
    private LocalDateTime createdAt;
    @Schema(description = "Last-update timestamp.")
    private LocalDateTime updatedAt;
}
