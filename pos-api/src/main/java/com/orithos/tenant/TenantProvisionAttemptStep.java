package com.orithos.tenant;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

public record TenantProvisionAttemptStep(
        @Schema(description = "Provisioning step identifier.")
        String stepId,
        @Schema(description = "Provisioning attempt identifier.")
        String attemptId,
        @Schema(description = "Step display name.")
        String stepName,
        @Schema(description = "Step outcome.", example = "SUCCEEDED")
        String outcome,
        @Schema(description = "Reference to the resource created or checked.")
        String resourceRef,
        @Schema(description = "Exception or failure type when the step failed.")
        String errorType,
        @Schema(description = "Short failure summary when the step failed.")
        String errorSummary,
        @Schema(description = "Step start timestamp.")
        LocalDateTime startedAt,
        @Schema(description = "Step completion timestamp.")
        LocalDateTime completedAt) {}
