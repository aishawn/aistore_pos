package com.orithos.modules.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/** Payload for POST /api/orders when creating a stock order from the UI. */
@Data
public class CreateOrderRequest {
    /** Supplier id; null means "All Suppliers". */
    @Schema(description = "Supplier identifier; null means All Suppliers.", example = "9")
    private Long fromId;
    /** Destination outlet / transferee id. */
    @Schema(description = "Destination outlet or transferee identifier.", example = "1")
    private Long toId;
    @Schema(description = "Date the order was raised.", example = "2026-12-18")
    private LocalDate orderDate;
    @Schema(description = "Date the order is due.", example = "2026-12-31")
    private LocalDate dueDate;
    /** User-facing order number (stored as invoice_number). */
    @Schema(description = "User-facing order number.", example = "PO-2026-001")
    private String invoiceNumber;
    @Schema(description = "External or internal order reference.")
    private String reference;
    @Schema(description = "Notes printed on or associated with the order.")
    private String notes;
    @Schema(description = "Internal notes for staff.")
    private String internalNotes;
    /**
     * Optional stock-generation source (REORDER_LEVEL, MINIMUM_STOCK, BUYING_PERIOD).
     * Reserved for future line-generation; not persisted on the order header today.
     */
    @Schema(description = "Optional stock-generation source (REORDER_LEVEL, MINIMUM_STOCK, BUYING_PERIOD); "
            + "reserved for line generation and not persisted on the order header.")
    private String generateStockFrom;
    /** Optional purchase lines (product, quantity, unit price) created with the order header. */
    @Schema(description = "Optional purchase lines created with the order header.")
    private List<ReceiveLineRequest> lines;
}
