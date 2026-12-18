package com.orithos.modules.ai.sommelier.dto;

import com.orithos.modules.ai.sommelier.CustomerWineProfile;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record RecommendResponse(
        @Schema(description = "Customer wine profile used for the recommendation.")
        CustomerWineProfile profile,
        @Schema(description = "Recommended wine cards.")
        List<RecommendCard> recommendations,
        @Schema(description = "Reason no recommendations were returned.")
        String emptyReason,
        @Schema(description = "Whether recommendations are based on verified knowledge.", example = "true")
        boolean knowledgeBased,
        @Schema(description = "Number of verified wine profiles used.", example = "12")
        int verifiedProfileCount
) {
    public RecommendResponse(CustomerWineProfile profile, List<RecommendCard> recommendations, String emptyReason) {
        this(profile, recommendations, emptyReason, false, 0);
    }
}
