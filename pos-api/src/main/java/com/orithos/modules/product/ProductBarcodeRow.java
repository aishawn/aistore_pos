package com.orithos.modules.product;

import lombok.Data;

/** Barcode row with its owning product, used when attaching barcodes to a page of products. */
@Data
public class ProductBarcodeRow {
    private Long productId;
    private Long id;
    private String code;
}
