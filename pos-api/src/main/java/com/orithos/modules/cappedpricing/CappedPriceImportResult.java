package com.orithos.modules.cappedpricing;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record CappedPriceImportResult(
        @Schema(description = "Number of capped price rows imported.", example = "12")
        int imported,
        @Schema(description = "Number of rows skipped.", example = "2")
        int skipped,
        @Schema(description = "Import errors.")
        List<CappedPriceImportError> errors) {}
