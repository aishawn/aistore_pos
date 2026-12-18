package com.orithos.modules.apikey;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

public record ApiTokenAuditEntry(
        @Schema(description = "Primary audit event identifier.")
        long id,
        @Schema(description = "API token identifier.")
        Long tokenId,
        @Schema(description = "Audit action, such as created, revoked, request, auth_failed, or rate_limited.")
        String action,
        @Schema(description = "HTTP method for request audit events.")
        String method,
        @Schema(description = "Request path for request audit events.")
        String path,
        @Schema(description = "HTTP status code for request audit events.")
        Integer statusCode,
        @Schema(description = "Client IP address.")
        String ip,
        @Schema(description = "Request correlation identifier.")
        String correlationId,
        @Schema(description = "Request duration in milliseconds.")
        Integer durationMs,
        @Schema(description = "Additional human-readable audit detail.")
        String detail,
        @Schema(description = "Audit event timestamp.")
        LocalDateTime createdAt) {
}
