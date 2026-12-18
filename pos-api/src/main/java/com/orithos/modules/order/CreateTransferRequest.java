package com.orithos.modules.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDate;

/** Payload for POST /api/orders/transfers when creating a stock transfer from the UI. */
@Data
public class CreateTransferRequest {
    /** Source outlet id. */
    @Schema(description = "Source outlet identifier.", example = "1")
    private Long fromId;
    /** Destination outlet id. */
    @Schema(description = "Destination outlet identifier.", example = "87")
    private Long toId;
    @Schema(description = "Transfer date.", example = "2026-12-18")
    private LocalDate transferDate;
    @Schema(description = "Transfer due date.", example = "2026-12-31")
    private LocalDate dueDate;
    /** User-facing transfer number (stored as invoice_number). */
    @Schema(description = "User-facing transfer number.", example = "TR-2026-001")
    private String transferNumber;
    @Schema(description = "External or internal transfer reference.")
    private String reference;
    @Schema(description = "Notes printed on or associated with the transfer.")
    private String notes;
    @Schema(description = "Internal notes for staff.")
    private String internalNotes;
}
