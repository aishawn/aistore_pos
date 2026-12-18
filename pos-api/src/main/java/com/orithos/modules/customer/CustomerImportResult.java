package com.orithos.modules.customer;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record CustomerImportResult(
        @Schema(description = "Number of customers imported.", example = "12")
        int imported,
        @Schema(description = "Number of rows skipped.", example = "2")
        int skipped,
        @Schema(description = "Import errors.")
        List<CustomerImportError> errors) {}
