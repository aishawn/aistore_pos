package com.orithos.tenant;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

public record PlatformFailureEvent(
        @Schema(description = "Stable fingerprint used to group occurrences of the same failure.")
        String fingerprint,
        @Schema(description = "Deployment environment, such as production.", example = "production")
        String environment,
        @Schema(description = "Service that raised the failure.", example = "pos-api")
        String service,
        @Schema(description = "Affected tenant identifier, when known.", example = "55")
        Long tenantId,
        @Schema(description = "Affected tenant display name, when known.")
        String tenantName,
        @Schema(description = "Affected tenant slug, when known.", example = "skr")
        String tenantSlug,
        @Schema(description = "HTTP method of the failing request.", example = "GET")
        String httpMethod,
        @Schema(description = "Request path of the failing request.", example = "/api/reports/daily-sales")
        String requestPath,
        @Schema(description = "HTTP status returned for the failure.", example = "503")
        Integer httpStatus,
        @Schema(description = "Orithos business error code, when available.", example = "50320")
        Integer errorCode,
        @Schema(description = "Exception or failure type.", example = "BadSqlGrammarException")
        String errorType,
        @Schema(description = "Short failure summary safe for operator display.")
        String errorSummary,
        @Schema(description = "Number of occurrences grouped under this fingerprint.", example = "3")
        Long occurrences,
        @Schema(description = "Duration of the latest occurrence in milliseconds.", example = "42")
        Long latestDurationMs,
        @Schema(description = "First occurrence timestamp.", example = "2026-12-18T01:02:03")
        LocalDateTime firstSeenAt,
        @Schema(description = "Latest occurrence timestamp.", example = "2026-12-18T02:03:04")
        LocalDateTime lastSeenAt,
        @Schema(description = "Correlation identifier of the latest occurrence.")
        String latestCorrelationId,
        @Schema(description = "Runtime commit that produced the latest occurrence.", example = "c68d046d")
        String runtimeCommit) {}
