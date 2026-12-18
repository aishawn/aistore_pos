package com.orithos.modules.classification;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** Brand / Category / Family / Tag share this shape. */
@Data
public class Classification {
    @Schema(description = "Classification identifier.", example = "42")
    private Long id;
    @Schema(description = "Classification display name.")
    private String name;
    @Schema(description = "Legacy MDB identifier.", example = "12")
    private Integer mdbId;
    /** brand | category | family | tag — set by list responses for the UI table. */
    @Schema(description = "Classification type: brand, category, family or tag.", example = "CATEGORY")
    private String type;
    /** Non-deleted products linked to this classification in the caller's outlet. */
    @Schema(description = "Number of non-deleted products linked in the caller's outlet.", example = "24")
    private Integer productCount;
    /** Units sold per Adelaide business day for the past 30 days (oldest → newest). */
    @Schema(description = "Units sold per business day for the past 30 days (oldest to newest).")
    private List<BigDecimal> performance30d;
}
