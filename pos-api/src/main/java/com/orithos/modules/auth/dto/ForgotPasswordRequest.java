package com.orithos.modules.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ForgotPasswordRequest(
        @io.swagger.v3.oas.annotations.media.Schema(description = "Username or email address that identifies the account.")
        @NotBlank @Size(max = 120) String identifier) {}
