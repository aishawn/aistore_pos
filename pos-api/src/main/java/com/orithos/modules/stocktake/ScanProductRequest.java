package com.orithos.modules.stocktake;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class ScanProductRequest {
    /** Product name or barcode text from the search field. */
    @io.swagger.v3.oas.annotations.media.Schema(description = "Product name or barcode text from the search field.")
    private String query;
    /** When the user picks from search results. */
    @io.swagger.v3.oas.annotations.media.Schema(description = "Product identifier chosen from search results.",
            example = "42")
    private Long productId;
}
