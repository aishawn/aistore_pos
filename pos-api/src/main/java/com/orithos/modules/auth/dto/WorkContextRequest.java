package com.orithos.modules.auth.dto;

import jakarta.validation.constraints.NotNull;

public record WorkContextRequest(
        @NotNull Long outletId,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Register identifier.", example = "11")
        Long registerId,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Whether global mode is enabled.", example = "false")
        boolean globalMode
) {}
