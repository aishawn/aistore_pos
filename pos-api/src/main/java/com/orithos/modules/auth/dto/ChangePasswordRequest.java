package com.orithos.modules.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangePasswordRequest(
        @io.swagger.v3.oas.annotations.media.Schema(description = "Current account password.")
        @NotBlank @Size(max = 256) String currentPassword,
        @io.swagger.v3.oas.annotations.media.Schema(description = "New password, 12 to 72 characters.")
        @NotBlank @Size(min = 12, max = 72) String newPassword) {}
