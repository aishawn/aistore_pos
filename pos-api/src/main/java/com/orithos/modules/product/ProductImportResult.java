package com.orithos.modules.product;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record ProductImportResult(
        @Schema(description = "Number of products imported.", example = "12")
        int imported,
        @Schema(description = "Number of rows skipped.", example = "2")
        int skipped,
        @Schema(description = "Import errors.")
        List<ProductImportError> errors) {}
