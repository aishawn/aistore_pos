package com.orithos.modules.ai.sommelier.dto;

import java.util.List;

public record SimilarResponse(
        @io.swagger.v3.oas.annotations.media.Schema(description = "Product identifier.", example = "42")
        Long productId,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Similarity direction: cheaper or premium.",
                example = "cheaper")
        String direction,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Similar wine cards.")
        List<RecommendCard> items
) {}
