package com.orithos.modules.ai.sommelier.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record IdentifyImageResponse(
        @Schema(description = "Extracted product name.")
        String extractedName,
        @Schema(description = "Extracted brand.")
        String brand,
        @Schema(description = "Extracted vintage.")
        String vintage,
        @Schema(description = "Extracted varietal.")
        String varietal,
        @Schema(description = "Extracted barcode.")
        String barcode,
        @Schema(description = "Search queries suggested for the wine.")
        List<String> queries,
        @Schema(description = "Matched wine assistant candidates.")
        List<WineAssistantResponse> items,
        @Schema(description = "Additional note for the operator.")
        String note
) {
    public IdentifyImageResponse {
        queries = queries == null ? List.of() : List.copyOf(queries);
        items = items == null ? List.of() : List.copyOf(items);
    }
}
