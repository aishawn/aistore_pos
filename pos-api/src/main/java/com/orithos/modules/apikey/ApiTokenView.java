package com.orithos.modules.apikey;

import java.time.LocalDateTime;
import java.util.List;

/** Safe token metadata for management screens; never includes the secret or hash. */
public record ApiTokenView(
        long id,
        String name,
        String tokenPrefix,
        List<String> scopes,
        String status,
        LocalDateTime expiresAt,
        LocalDateTime revokedAt,
        LocalDateTime lastUsedAt,
        LocalDateTime createdAt,
        int rateLimitPerMinute,
        int dailyQuota) {
}
