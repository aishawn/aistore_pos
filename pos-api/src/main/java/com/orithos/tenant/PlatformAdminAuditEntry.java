package com.orithos.tenant;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

public record PlatformAdminAuditEntry(
        @Schema(description = "Audit entry identifier.", example = "501")
        Long id,
        @Schema(description = "Stable audit event identifier.")
        String eventId,
        @Schema(description = "Correlation identifier linking the audit entry to the request.")
        String correlationId,
        @Schema(description = "Affected tenant identifier, when applicable.", example = "55")
        Long tenantId,
        @Schema(description = "Affected tenant display name, when applicable.")
        String tenantName,
        @Schema(description = "Affected tenant slug, when applicable.", example = "skr")
        String tenantSlug,
        @Schema(description = "Platform actor identifier.", example = "1")
        Long actorId,
        @Schema(description = "Platform actor username.")
        String actorUsername,
        @Schema(description = "Audited platform action.", example = "tenant.provision")
        String action,
        @Schema(description = "Type of the target object.", example = "tenant")
        String targetType,
        @Schema(description = "Identifier of the target object.")
        String targetId,
        @Schema(description = "Reason recorded by the actor for the action.")
        String reason,
        @Schema(description = "Action outcome, such as SUCCESS or FAILURE.", example = "SUCCESS")
        String outcome,
        @Schema(description = "Summary of the target state before the action.")
        String beforeSummary,
        @Schema(description = "Summary of the target state after the action.")
        String afterSummary,
        @Schema(description = "Orithos error code when the action failed.", example = "0")
        Integer errorCode,
        @Schema(description = "Exception or failure type when the action failed.")
        String errorType,
        @Schema(description = "Timestamp when the action started.", example = "2026-12-18T01:02:03")
        LocalDateTime createdAt,
        @Schema(description = "Timestamp when the action completed.", example = "2026-12-18T01:02:04")
        LocalDateTime completedAt) {}
