package com.orithos.modules.ai.sommelier.dto;

import java.util.List;

public record AskResponse(
        @io.swagger.v3.oas.annotations.media.Schema(description = "Answer to the question.")
        String answer,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Alternative wine recommendations.")
        List<RecommendCard> alternatives
) {}
