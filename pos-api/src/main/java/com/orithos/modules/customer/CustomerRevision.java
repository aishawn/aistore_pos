package com.orithos.modules.customer;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/** Audit entry for customer create/update events. */
@Data
public class CustomerRevision {
    @Schema(description = "Revision identifier.", example = "501")
    private Long id;
    @Schema(description = "Customer identifier.", example = "77")
    private Long customerId;
    @Schema(description = "User who made the change.", example = "42")
    private Long userId;
    @Schema(description = "User display name.")
    private String userName;
    @Schema(description = "Revision action, such as CREATE or UPDATE.", example = "UPDATE")
    private String action;
    @Schema(description = "Changed field name, when the revision tracks a single field.", example = "email")
    private String fieldName;
    @Schema(description = "Previous value.")
    private String oldValue;
    @Schema(description = "New value.")
    private String newValue;
    @Schema(description = "Human-readable summary of the change.")
    private String summary;
    @Schema(description = "Timestamp of the change.")
    private LocalDateTime createdAt;
}
