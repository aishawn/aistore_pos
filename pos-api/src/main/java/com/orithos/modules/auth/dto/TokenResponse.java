package com.orithos.modules.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record TokenResponse(
        String accessToken,
        String refreshToken,
        long expiresIn,
        UserInfo user,
        String redirectHost,
        String bootstrapToken) {

    public TokenResponse(String accessToken, String refreshToken, long expiresIn, UserInfo user) {
        this(accessToken, refreshToken, expiresIn, user, null, null);
    }

    public record UserInfo(
            @Schema(description = "User identifier.", example = "42")
            Long id,
            @Schema(description = "User display name.")
            String name,
            @Schema(description = "Login username.", example = "admin")
            String username,
            @Schema(description = "Whether the user is a store administrator.", example = "false")
            boolean isAdmin,
            @Schema(description = "Current outlet identifier.", example = "1")
            Long outletId,
            @Schema(description = "Store (vendor) identifier.", example = "55")
            Long vendorId,
            @Schema(description = "Email address.", example = "user@example.com")
            String email,
            @Schema(description = "Whether a password reset is pending.", example = "false")
            boolean pendingPasswordReset,
            @Schema(description = "Whether the user is a platform operator.", example = "false")
            boolean platformOperator,
            @Schema(description = "Resolved role code, such as ADMIN, MANAGER or CLERK.", example = "MANAGER")
            String roleCode,
            @Schema(description = "Effective permission safe names.")
            List<String> permissions) {}
}
