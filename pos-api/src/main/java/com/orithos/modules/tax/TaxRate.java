package com.orithos.modules.tax;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class TaxRate {
    @Schema(description = "Tax rate identifier.", example = "3")
    private Long id;
    @Schema(description = "Tax rate display name.", example = "GST")
    private String name;
    @Schema(description = "Tax rate percentage.", example = "10.00")
    private BigDecimal amount;
    @Schema(description = "Legacy MDB identifier.", example = "12")
    private Integer mdbId;
    @Schema(description = "Whether this is the default tax rate.", example = "true")
    private Boolean isDefault;
    @Schema(description = "Outlet that owns the tax rate.", example = "1")
    private Long outletId;
}
