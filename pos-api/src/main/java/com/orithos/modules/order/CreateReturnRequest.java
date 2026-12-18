package com.orithos.modules.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDate;

/** Payload for POST /api/orders/returns when creating a stock return to a supplier. */
@Data
public class CreateReturnRequest {
    /** Source outlet id. */
    @Schema(description = "Source outlet identifier.", example = "1")
    private Long fromId;
    /** Destination supplier id. */
    @Schema(description = "Destination supplier identifier.", example = "9")
    private Long toId;
    @Schema(description = "Return order date.", example = "2026-12-18")
    private LocalDate orderDate;
    @Schema(description = "Return due date.", example = "2026-12-31")
    private LocalDate dueDate;
    /** Return order number (stored as invoice_number). */
    @Schema(description = "Return order number.", example = "RET-2026-001")
    private String orderNumber;
    @Schema(description = "External or internal return reference.")
    private String reference;
    @Schema(description = "Notes printed on or associated with the return.")
    private String notes;
    @Schema(description = "Internal notes for staff.")
    private String internalNotes;
}
