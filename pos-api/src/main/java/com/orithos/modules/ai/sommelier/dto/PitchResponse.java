package com.orithos.modules.ai.sommelier.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record PitchResponse(
        @Schema(description = "Product identifier.", example = "42")
        Long productId,
        @Schema(description = "Pitch length.", example = "card")
        String length,
        @Schema(description = "Generated pitch text.")
        String text
) {}
