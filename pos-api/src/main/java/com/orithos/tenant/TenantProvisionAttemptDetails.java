package com.orithos.tenant;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.List;

public record TenantProvisionAttemptDetails(
        @Schema(description = "Provisioning attempt identifier.")
        String attemptId,
        @Schema(description = "Provisioned tenant identifier, when available.", example = "55")
        Long tenantId,
        @Schema(description = "Provisioned tenant display name.")
        String tenantName,
        @Schema(description = "Provisioned tenant slug.", example = "skr")
        String tenantSlug,
        @Schema(description = "What triggered the provisioning attempt.", example = "ADMIN")
        String triggerType,
        @Schema(description = "Platform actor identifier that triggered the attempt.")
        Long actorId,
        @Schema(description = "Platform actor username.")
        String actorUsername,
        @Schema(description = "Correlation identifier linking the attempt to the request.")
        String correlationId,
        @Schema(description = "Attempt outcome, such as SUCCESS or FAILURE.", example = "SUCCESS")
        String outcome,
        @Schema(description = "Current or final provisioning step.")
        String currentStep,
        @Schema(description = "Exception or failure type when the attempt failed.")
        String errorType,
        @Schema(description = "Short failure summary when the attempt failed.")
        String errorSummary,
        @Schema(description = "Timestamp when the attempt started.")
        LocalDateTime startedAt,
        @Schema(description = "Timestamp when the attempt completed.")
        LocalDateTime completedAt,
        @Schema(description = "Provisioning steps recorded for the attempt.")
        List<TenantProvisionAttemptStep> steps) {}
