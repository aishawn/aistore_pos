package com.orithos.modules.apikey;

import java.time.LocalDateTime;
import java.util.Set;

/** Persisted metadata for a scoped store API token. The secret itself is never stored. */
public record ApiToken(
        long id,
        long vendorId,
        long outletId,
        Long createdBy,
        String ownerUsername,
        String name,
        String tokenPrefix,
        Set<String> scopes,
        LocalDateTime expiresAt,
        LocalDateTime revokedAt,
        LocalDateTime lastUsedAt,
        LocalDateTime createdAt,
        Integer rateLimitPerMinute,
        Integer dailyQuota) {

    public boolean isUsable(LocalDateTime now) {
        return revokedAt == null && (expiresAt == null || expiresAt.isAfter(now));
    }

    public String status(LocalDateTime now) {
        if (revokedAt != null) {
            return "revoked";
        }
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            return "expired";
        }
        return "active";
    }

    public boolean allows(String module, boolean write) {
        return ApiScopeCatalog.allows(scopes, module, write);
    }
}
