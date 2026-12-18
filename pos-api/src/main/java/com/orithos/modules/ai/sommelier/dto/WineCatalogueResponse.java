package com.orithos.modules.ai.sommelier.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Coverage counters for the wine catalogue. Operators use these to see whether a
 * missing recommendation is a data problem or a matching problem.
 */
public record WineCatalogueResponse(
        @Schema(description = "Wine catalogue rows.")
        List<WineCatalogueRow> items,
        @Schema(description = "Total matching rows.", example = "420")
        int total,
        @Schema(description = "Maximum rows per page.", example = "50")
        int limit,
        @Schema(description = "Row offset for pagination.", example = "0")
        int offset,
        @Schema(description = "Catalogue coverage summary.")
        WineCatalogueSummary summary
) {
    public WineCatalogueResponse {
        items = items == null ? List.of() : List.copyOf(items);
    }

    public record WineCatalogueSummary(
            @Schema(description = "Number of wine-like products.", example = "420")
            int wineLike,
            @Schema(description = "Number of products with a wine profile.", example = "360")
            int withProfile,
            @Schema(description = "Number of curated wine profiles.", example = "120")
            int curated,
            @Schema(description = "Number of products with ABV recorded.", example = "310")
            int withAbv,
            @Schema(description = "Number of products with origin information.", example = "280")
            int withOrigin,
            @Schema(description = "Number of products with only a generic classification.", example = "40")
            int genericOnly
    ) {}
}
