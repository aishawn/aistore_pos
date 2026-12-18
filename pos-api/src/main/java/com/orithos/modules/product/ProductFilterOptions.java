package com.orithos.modules.product;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

/**
 * Filter facets derived from values actually referenced by non-deleted products
 * (including soft-deleted master rows still linked from products).
 */
@Data
public class ProductFilterOptions {
    @Schema(description = "Brand filter options.")
    private List<ProductFilterOption> brands;
    @Schema(description = "Category filter options.")
    private List<ProductFilterOption> categories;
    @Schema(description = "Family filter options.")
    private List<ProductFilterOption> families;
    @Schema(description = "Tag filter options.")
    private List<ProductFilterOption> tags;
    @Schema(description = "Supplier filter options.")
    private List<ProductFilterOption> suppliers;
    @Schema(description = "Product type filter options.")
    private List<ProductFilterOption> types;
    @Schema(description = "Selling tax rate filter options.")
    private List<ProductFilterOption> taxRates;
    @Schema(description = "Purchase tax rate filter options.")
    private List<ProductFilterOption> costTaxRates;
}
