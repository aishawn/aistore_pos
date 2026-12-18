package com.orithos.modules.sell.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class SellActionResponse {
    @Schema(description = "Action performed.", example = "CASE_QUANTITY")
    private String action;
    @Schema(description = "Human-readable result message.")
    private String message;
    /** For CASE_QUANTITY — how many units to add for the selected product. */
    @Schema(description = "Number of units to add for CASE_QUANTITY actions.", example = "6")
    private BigDecimal caseQuantity;
    @Schema(description = "Whether the action succeeded.", example = "true")
    private boolean success;
}
