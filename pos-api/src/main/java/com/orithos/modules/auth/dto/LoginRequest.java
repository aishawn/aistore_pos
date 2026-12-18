package com.orithos.modules.auth.dto;

import jakarta.validation.constraints.NotBlank;
import io.swagger.v3.oas.annotations.media.Schema;

public record LoginRequest(
        @Schema(description = "Login username.", example = "admin")
        @NotBlank String username,
        @Schema(description = "Account password.")
        String password,
        /**
         * Unused on store hosts (tenant comes from Host).
         * Optional on the control plane for backward compatibility; when omitted,
         * login uses the platform-operator vendor.
         */
        @Schema(description = "Optional tenant subdomain; unused on store hosts.")
        String subdomain) {}
