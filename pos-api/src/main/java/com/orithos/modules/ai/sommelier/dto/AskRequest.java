package com.orithos.modules.ai.sommelier.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AskRequest(
        @io.swagger.v3.oas.annotations.media.Schema(description = "Product identifier.", example = "42")
        @NotNull Long productId,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Question about the product.")
        @NotBlank @Size(max = 500) String question
) {}
