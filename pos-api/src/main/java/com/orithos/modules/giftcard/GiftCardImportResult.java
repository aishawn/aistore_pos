package com.orithos.modules.giftcard;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record GiftCardImportResult(
        @Schema(description = "Number of gift cards imported.", example = "12")
        int imported,
        @Schema(description = "Number of rows skipped.", example = "2")
        int skipped,
        @Schema(description = "Import errors.")
        List<GiftCardImportError> errors) {}
