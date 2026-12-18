package com.orithos.modules.customer;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Flattened sale line item for the customer detail "Last 10 Sales" table. */
@Data
public class CustomerRecentSaleLine {
    @Schema(description = "Timestamp of the sale.")
    private LocalDateTime timestamp;
    @Schema(description = "User who made the sale.")
    private String userName;
    @Schema(description = "Quantity sold.", example = "2")
    private BigDecimal quantity;
    @Schema(description = "Product or item display name.")
    private String item;
    @Schema(description = "Line price.", example = "24.99")
    private BigDecimal price;
}
