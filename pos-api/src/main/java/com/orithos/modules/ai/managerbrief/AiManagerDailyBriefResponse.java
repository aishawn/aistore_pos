package com.orithos.modules.ai.managerbrief;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public record AiManagerDailyBriefResponse(
        long id,
        LocalDate businessDate,
        String timezone,
        Instant dataAsOf,
        DataQuality dataQuality,
        int revision,
        String modelStatus,
        String summaryEn,
        String summaryZh,
        List<Card> cards,
        Instant createdAt
) {
    public record DataQuality(String status, Integer expectedProducts, Integer capturedProducts,
                              Double productCoverage, Integer observedDays, Integer gapDays,
                              Integer invalidSnapshots) { }

    public record Card(
            @Schema(description = "Card identifier.")
            String id,
            @Schema(description = "Card type.")
            String type,
            @Schema(description = "Display priority; higher values appear first.", example = "10")
            int priority,
            @Schema(description = "English card title.")
            String titleEn,
            @Schema(description = "Chinese card title.")
            String titleZh,
            @Schema(description = "English card summary.")
            String summaryEn,
            @Schema(description = "Chinese card summary.")
            String summaryZh,
            @Schema(description = "Related product identifier.", example = "42")
            Long productId,
            @Schema(description = "Related product display name.")
            String productName,
            @Schema(description = "Evidence values supporting the card.")
            Map<String, Object> evidence,
            @Schema(description = "Link to the detailed view.")
            String detailsHref,
            @Schema(description = "English action label.")
            String actionEn,
            @Schema(description = "Chinese action label.")
            String actionZh,
            @Schema(description = "Whether the card needs staff review.", example = "false")
            boolean requiresReview) { }

    public record Payload(String summaryEn, String summaryZh, DataQuality dataQuality, List<Card> cards) { }
}
