package com.orithos.modules.promotion;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class Promotion {
    @Schema(description = "Primary promotion identifier.", example = "9001")
    private Long id;
    @Schema(description = "Promotion display name.", example = "Example promotion")
    private String name;
    @Schema(description = "Legacy source-system identifier.")
    private Integer mdbId;
    @Schema(description = "Customer or client identifier.")
    private Long clientId;
    @Schema(description = "Promotion category identifier.")
    private Long promotionCategoryId;
    @Schema(description = "Promotion start timestamp.")
    private LocalDateTime start;
    @Schema(description = "Promotion end timestamp.")
    private LocalDateTime end;
    @Schema(description = "Whether the promotion is an express promotion.")
    private Boolean express;
    @Schema(description = "Whether promotion criteria are mixed.")
    private Boolean mixCriteria;
    @Schema(description = "Whether the promotion is active.")
    private Boolean active;
    @Schema(description = "Maximum number of times the promotion may be applied to a sale.")
    private Integer saleMaxApplicationCount;
    @Schema(description = "Outlet that owns the promotion.")
    private Long outletId;
    @Schema(description = "Promotion criteria; populated on detail reads.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private List<PromotionCriteria> criteria;
}
