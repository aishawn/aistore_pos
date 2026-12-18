package com.orithos.modules.utility;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/** Maps to table trashed_item. */
@Data
public class TrashedItem {
    private Long id;
    @Schema(description = "Type of the trashed item.", example = "PRODUCT")
    private String itemType;
    @Schema(description = "Identifier of the trashed item.", example = "42")
    private Long itemId;
    private String name;
    private LocalDateTime deletedAt;
}
