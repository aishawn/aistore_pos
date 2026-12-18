package com.orithos.modules.product;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class ProductBarcode {
    @Schema(description = "Barcode row identifier.")
    private Long id;
    @Schema(description = "Barcode value.", example = "9300000000001")
    private String code;
}
