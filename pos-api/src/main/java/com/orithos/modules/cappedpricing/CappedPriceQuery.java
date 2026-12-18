package com.orithos.modules.cappedpricing;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class CappedPriceQuery {
    /** PROVIDED, IMPORTED, or ALL (both). */
    private String sourceType = "PROVIDED";
    private int page = 1;
    private int size = 10;
    /** Populated from the authenticated principal; never trusted from request input. */
    @Schema(hidden = true)
    private Long outletId;

    @Schema(hidden = true)
    public int getOffset() {
        return Math.max(0, (page - 1) * size);
    }
}
