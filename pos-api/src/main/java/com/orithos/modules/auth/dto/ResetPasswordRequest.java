package com.orithos.modules.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(
        @NotBlank @Size(max = 128) String token,
        @io.swagger.v3.oas.annotations.media.Schema(description = "New password, 12 to 72 characters.")
        @NotBlank @Size(min = 12, max = 72) String newPassword,
        /** "reset" (default) or "invite" */
        @io.swagger.v3.oas.annotations.media.Schema(description = "Purpose: reset (default) or invite.", example = "reset")
        String purpose) {}
