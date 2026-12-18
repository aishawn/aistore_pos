package com.orithos.modules.backorder;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;
import java.math.BigDecimal;

@Data
public class ProductBackorder {
    @Schema(description = "Backorder identifier.", example = "501")
    private Long id;
    @Schema(description = "Product identifier.", example = "42")
    private Long productId;
    @Schema(description = "Customer identifier.", example = "77")
    private Long customerId;
    @Schema(description = "Outlet identifier.", example = "1")
    private Long outletId;
    @Schema(description = "Linked on-order identifier, when available.")
    private Long onOrderId;
    @Schema(description = "Backorder quantity.", example = "2")
    private BigDecimal quantity;
    @Schema(description = "Recurring period for repeat orders.")
    private String recurringPeriod;
    @Schema(description = "Next due date for the backorder.")
    private LocalDateTime nextDueDate;
    @Schema(description = "Backorder notes.")
    private String notes;
    @Schema(description = "Creation timestamp.")
    private LocalDateTime createdAt;
    @Schema(description = "Last update timestamp.")
    private LocalDateTime updatedAt;
}
