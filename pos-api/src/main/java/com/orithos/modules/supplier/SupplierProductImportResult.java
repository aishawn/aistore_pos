package com.orithos.modules.supplier;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class SupplierProductImportResult {
    @Schema(description = "Number of products imported.", example = "12")
    private int imported;
    @Schema(description = "Number of rows skipped.", example = "2")
    private int skipped;
    @Schema(description = "Import errors.")
    private List<SupplierProductImportError> errors = new ArrayList<>();
}
