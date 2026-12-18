package com.orithos.modules.ai.sommelier.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record SimilarRequest(
        @io.swagger.v3.oas.annotations.media.Schema(description = "Product identifier.", example = "42")
        @NotNull Long productId,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Similarity direction: cheaper or premium.",
                example = "cheaper")
        @NotBlank String direction
) {}
