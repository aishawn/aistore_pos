package com.orithos.tenant;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

public record PlatformAlert(
        @Schema(description = "Stable fingerprint used to group alerts for the same failure.")
        String fingerprint,
        @Schema(description = "Deployment environment, such as production.", example = "production")
        String environment,
        @Schema(description = "Service that raised the alert.", example = "pos-api")
        String service,
        @Schema(description = "Affected tenant identifier, when known.", example = "55")
        Long tenantId,
        @Schema(description = "Alert lifecycle status.", example = "OPEN")
        String status,
        @Schema(description = "Assignee responsible for the alert.")
        String assignee,
        @Schema(description = "Note recorded when the alert was acknowledged.")
        String acknowledgementNote,
        @Schema(description = "Note recorded when the alert was resolved.")
        String resolutionNote,
        @Schema(description = "First occurrence timestamp.")
        LocalDateTime firstSeenAt,
        @Schema(description = "Latest occurrence timestamp.")
        LocalDateTime lastSeenAt,
        @Schema(description = "Number of occurrences for this alert.", example = "3")
        Long occurrenceCount,
        @Schema(description = "Correlation identifier of the latest occurrence.")
        String latestCorrelationId,
        @Schema(description = "Runtime commit that produced the latest occurrence.", example = "c68d046d")
        String runtimeCommit,
        @Schema(description = "Timestamp when the alert was acknowledged.")
        LocalDateTime acknowledgedAt,
        @Schema(description = "Timestamp when the alert was resolved.")
        LocalDateTime resolvedAt,
        @Schema(description = "Timestamp of the last alert update.")
        LocalDateTime updatedAt) {}
