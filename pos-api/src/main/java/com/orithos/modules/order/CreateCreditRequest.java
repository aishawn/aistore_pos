package com.orithos.modules.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDate;

/** Payload for POST /api/orders/credits when creating a supplier credit note. */
@Data
public class CreateCreditRequest {
    /** Supplier id. */
    @Schema(description = "Supplier identifier.", example = "9")
    private Long fromId;
    /** Destination outlet id. */
    @Schema(description = "Destination outlet identifier.", example = "1")
    private Long toId;
    @Schema(description = "Credit note date.", example = "2026-12-18")
    private LocalDate creditNoteDate;
    @Schema(description = "Payment due date.", example = "2026-12-31")
    private LocalDate dueDate;
    /** Credit note number (stored as invoice_number). */
    @Schema(description = "Credit note number.", example = "CN-2026-001")
    private String creditNoteNumber;
    @Schema(description = "External or internal credit reference.")
    private String reference;
    @Schema(description = "Notes printed on or associated with the credit note.")
    private String notes;
    @Schema(description = "Internal notes for staff.")
    private String internalNotes;
}
