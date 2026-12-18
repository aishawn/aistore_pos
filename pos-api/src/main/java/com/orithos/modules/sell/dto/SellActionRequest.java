package com.orithos.modules.sell.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.orithos.common.LenientLongDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class SellActionRequest {
    /** Action key, e.g. OPEN_DRAWER, CASE_QUANTITY. */
    @Schema(description = "Action key, such as OPEN_DRAWER or CASE_QUANTITY.", example = "CASE_QUANTITY")
    private String action;
    @JsonDeserialize(using = LenientLongDeserializer.class)
    @Schema(description = "Product identifier.", example = "42")
    private Long productId;
    @Schema(description = "Register identifier.", example = "11")
    private Long registerId;
}
