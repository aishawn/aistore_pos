package com.orithos.modules.ai.sommelier.dto;

import java.util.List;

/**
 * Coverage counters for the wine catalogue. Operators use these to see whether a
 * missing recommendation is a data problem or a matching problem.
 */
public record WineCatalogueResponse(
        List<WineCatalogueRow> items,
        int total,
        int limit,
        int offset,
        WineCatalogueSummary summary
) {
    public WineCatalogueResponse {
        items = items == null ? List.of() : List.copyOf(items);
    }

    public record WineCatalogueSummary(
            int wineLike,
            int withProfile,
            int curated,
            int withAbv,
            int withOrigin,
            int genericOnly
    ) {}
}
