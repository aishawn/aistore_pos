package com.orithos.modules.ai.sommelier.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record WineProfileProductOption(
        @Schema(description = "Product identifier.", example = "42")
        Long productId,
        @Schema(description = "GTIN or barcode.", example = "9300000000000")
        String gtin,
        @Schema(description = "Product display name.")
        String name,
        @Schema(description = "Brand display name.")
        String brandName) {}
