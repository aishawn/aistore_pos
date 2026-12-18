package com.orithos.modules.apikey;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;

/** Safe token metadata for management screens; never includes the secret or hash. */
public record ApiTokenView(
        @Schema(description = "Primary API token identifier.", example = "12")
        long id,
        @Schema(description = "Human-readable token name.", example = "Warehouse integration")
        String name,
        @Schema(description = "Public token prefix used to identify the credential.", example = "a1b2c3d4e5f60708")
        String tokenPrefix,
        @Schema(description = "Granted module scopes.")
        List<String> scopes,
        @Schema(description = "Current status: active, expired, or revoked.", example = "active",
                allowableValues = {"active", "expired", "revoked"})
        String status,
        @Schema(description = "Expiration timestamp; null when the token does not expire.")
        LocalDateTime expiresAt,
        @Schema(description = "Revocation timestamp; null while the token is active.")
        LocalDateTime revokedAt,
        @Schema(description = "Last authenticated request timestamp.")
        LocalDateTime lastUsedAt,
        @Schema(description = "Creation timestamp.")
        LocalDateTime createdAt,
        @Schema(description = "Per-minute request limit.", example = "120")
        int rateLimitPerMinute,
        @Schema(description = "Daily request quota.", example = "10000")
        int dailyQuota) {
}
