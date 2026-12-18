package com.orithos.modules.product;

public record ProductImportError(
        @io.swagger.v3.oas.annotations.media.Schema(description = "Row number in the import file.", example = "3")
        int row,
        @io.swagger.v3.oas.annotations.media.Schema(description = "Human-readable error message.")
        String message) {}
