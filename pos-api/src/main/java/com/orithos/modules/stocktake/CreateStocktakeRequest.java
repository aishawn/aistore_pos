package com.orithos.modules.stocktake;

import lombok.Data;

@Data
public class CreateStocktakeRequest {
    private String name;
    private Long outletId;
    @io.swagger.v3.oas.annotations.media.Schema(description = "Whether expected counts are shown to staff.", example = "false")
    private Boolean displayExpected;
    /** ADVANCED or EXPRESS; defaults to ADVANCED. */
    private String type;
}
