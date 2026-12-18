package com.orithos.modules.sell.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.orithos.common.LenientLongDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.util.List;

@Data
public class ParkSaleRequest {
    @Schema(description = "Register identifier.", example = "11")
    private Long registerId;
    @Schema(description = "Cashier user identifier.", example = "42")
    private Long userId;
    @JsonDeserialize(using = LenientLongDeserializer.class)
    @Schema(description = "Customer identifier.", example = "77")
    private Long customerId;
    @Schema(description = "Parked sale note.")
    private String note;
    @Schema(description = "Cart items.")
    private List<SellCartItem> items;
}
