package com.orithos.modules.supplier;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class SupplierProductImportError {
    @io.swagger.v3.oas.annotations.media.Schema(description = "Line number in the import file.", example = "3")
    private int line;
    private String message;
}
