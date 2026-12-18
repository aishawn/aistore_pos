package com.orithos.modules.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Payload for POST /api/orders/receives when recording a supplier stock receipt (invoice). */
@Data
public class CreateReceiveRequest {
    /** Supplier id. */
    @Schema(description = "Supplier identifier.", example = "9")
    private Long fromId;
    /** Destination outlet id. */
    @Schema(description = "Destination outlet identifier.", example = "1")
    private Long toId;
    @Schema(description = "Supplier invoice date.", example = "2026-12-18")
    private LocalDate invoiceDate;
    @Schema(description = "Payment due date.", example = "2026-12-31")
    private LocalDate dueDate;
    /** Supplier invoice number (stored as invoice_number). */
    @Schema(description = "Supplier invoice number.", example = "INV-2026-001")
    private String invoiceNumber;
    @Schema(description = "Reference shown on the receive.")
    private String reference;
    @Schema(description = "Notes printed on or associated with the receive.")
    private String notes;
    @Schema(description = "Internal notes for staff.")
    private String internalNotes;
    @Schema(description = "How the receive was entered.", example = "MANUAL")
    private String enteredAs;
    @Schema(description = "Total cost of the received stock.", example = "1250.00")
    private BigDecimal totalCost;
    /** Optional invoice lines; when present they are persisted on the receive. */
    @Schema(description = "Optional received lines; persisted on the receive.")
    private List<ReceiveLineRequest> products;
}
