package com.orithos.modules.pricing;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.math.BigDecimal;

@Data
public class PriceListItem {
    @JsonIgnore
    @Schema(description = "Outlet that owns the price list item.")
    private Long outletId;
    @Schema(description = "Price list item identifier.", example = "501")
    private Long id;
    @Schema(description = "Price list identifier.", example = "301")
    private Long priceListId;
    @Schema(description = "Classification type the item applies to.", example = "CATEGORY")
    private String classificationType;
    @Schema(description = "Classification item identifier.", example = "42")
    private Long itemId;
    @Schema(description = "Whether the item is excluded from the price list.", example = "false")
    private Boolean exclude;
    @Schema(description = "Pricing rule applied to the item.")
    private String rule;
    @Schema(description = "Rule amount.", example = "5.00")
    private BigDecimal amount;
}
