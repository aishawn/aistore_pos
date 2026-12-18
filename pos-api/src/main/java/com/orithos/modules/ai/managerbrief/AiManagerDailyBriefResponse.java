package com.orithos.modules.ai.managerbrief;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public record AiManagerDailyBriefResponse(
        @Schema(description = "Daily brief identifier.", example = "501")
        long id,
        @Schema(description = "Business date the brief covers.", example = "2026-12-18")
        LocalDate businessDate,
        @Schema(description = "Business timezone used for the brief.", example = "Australia/Melbourne")
        String timezone,
        @Schema(description = "Timestamp describing when the underlying data was current.")
        Instant dataAsOf,
        @Schema(description = "Data quality metadata.")
        DataQuality dataQuality,
        @Schema(description = "Brief revision number.", example = "1")
        int revision,
        @Schema(description = "Model generation status.", example = "COMPLETED")
        String modelStatus,
        @Schema(description = "English summary of the brief.")
        String summaryEn,
        @Schema(description = "Chinese summary of the brief.")
        String summaryZh,
        @Schema(description = "Brief cards.")
        List<Card> cards,
        @Schema(description = "Timestamp when the brief was created.")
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
