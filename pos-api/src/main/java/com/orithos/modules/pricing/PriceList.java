package com.orithos.modules.pricing;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class PriceList {
    @Schema(description = "Outlet that owns the price list.", example = "1")
    private Long outletId;
    @Schema(description = "Price list identifier.", example = "301")
    private Long id;
    @Schema(description = "Price list display name.")
    private String name;
    @Schema(description = "Whether the price list is active.", example = "true")
    private Boolean active;
    @Schema(description = "Whether prices may be higher than the base price.", example = "false")
    private Boolean allowHigherPrice;
    @Schema(description = "Whether promotions may discount prices on this list.", example = "true")
    private Boolean allowDiscountingPromotions;
    @Schema(description = "Creation timestamp.")
    private LocalDateTime createdAt;
    @Schema(description = "Last-update timestamp.")
    private LocalDateTime updatedAt;
    /** Assigned active customers for this price list (list views). */
    @Schema(description = "Number of assigned active customers.", example = "22")
    private Long customerCount;
    @Schema(description = "Price list items.")
    private List<PriceListItem> items;
}
