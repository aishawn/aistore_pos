package com.orithos.modules.product;

import lombok.Data;

/** One selectable value for the Products page filter dropdowns. */
@Data
public class ProductFilterOption {
    /** Entity id (as string) or product type code. */
    private String id;
    private String name;
    /** Non-deleted products that use this value. */
    @io.swagger.v3.oas.annotations.media.Schema(description = "Number of non-deleted products using this value.",
            example = "24")
    private Integer productCount;
}
