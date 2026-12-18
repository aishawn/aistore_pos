package com.orithos.modules.ai.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.Map;

public record AiReportSnapshotResponse(
        @Schema(description = "Snapshot identifier.", example = "501")
        Long id,
        @Schema(description = "AI report intent.", example = "sales_summary")
        String intent,
        @Schema(description = "Original user question.")
        String question,
        @Schema(description = "Report title.")
        String title,
        @Schema(description = "Report table.")
        ReportTable table,
        @Schema(description = "Extracted report slots.")
        Map<String, String> slots,
        @Schema(description = "Creation timestamp.")
        LocalDateTime createdAt
) {}
