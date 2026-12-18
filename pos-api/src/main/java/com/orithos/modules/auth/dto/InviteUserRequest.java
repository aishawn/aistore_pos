package com.orithos.modules.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import io.swagger.v3.oas.annotations.media.Schema;

public record InviteUserRequest(
        @Schema(description = "Display name.")
        @Size(max = 120) String name,
        @Schema(description = "Login username.", example = "clerk")
        @NotBlank @Size(max = 120) String username,
        @Schema(description = "Email address.", example = "clerk@example.com")
        @NotBlank @Email @Size(max = 255) String email,
        @Schema(description = "Assigned role identifier.", example = "3")
        Long roleId,
        @Schema(description = "Whether the user is a store administrator.", example = "false")
        Boolean isAdmin,
        @Schema(description = "Outlet identifier for the user.", example = "1")
        Long outletId) {}
