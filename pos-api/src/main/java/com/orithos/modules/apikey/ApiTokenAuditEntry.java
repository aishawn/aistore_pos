package com.orithos.modules.apikey;

import java.time.LocalDateTime;

public record ApiTokenAuditEntry(
        long id,
        Long tokenId,
        String action,
        String method,
        String path,
        Integer statusCode,
        String ip,
        String correlationId,
        Integer durationMs,
        String detail,
        LocalDateTime createdAt) {
}
