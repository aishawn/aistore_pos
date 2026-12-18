package com.orithos.modules.sell.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.orithos.common.LenientLongDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

/** A cart line shared by park / resume / search-add flows on the Sell pad. */
@Data
public class SellCartItem {
    @JsonDeserialize(using = LenientLongDeserializer.class)
    @Schema(description = "Product identifier.", example = "42")
    private Long productId;
    private String name;
    private BigDecimal quantity;
    @Schema(description = "Unit price.", example = "24.99")
    private BigDecimal unitPrice;
}
