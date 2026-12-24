package com.orithos.modules.order;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Mirrors the {@code purchase_order} table (ORDER is reserved, so the table is named purchase_order). */
@Data
public class Order {
    @Schema(description = "Primary purchase-order identifier.", example = "501")
    private Long id;
    @Schema(description = "Purchase-order type, such as purchase or receive.", example = "PURCHASE")
    private String type;
    @Schema(description = "Purchase-order lifecycle status.", example = "DRAFT")
    private String status;
    @Schema(description = "Source outlet or supplier identifier.")
    private Long fromId;
    @Schema(description = "Destination outlet or supplier identifier.")
    private Long toId;
    @Schema(description = "Date the order was raised.", example = "2026-12-18")
    private LocalDate orderDate;
    @Schema(description = "Date the order is due.", example = "2026-12-31")
    private LocalDate dueDate;
    @Schema(description = "Channel or mode used to enter the order.", example = "MANUAL")
    private String enteredAs;
    @Schema(description = "Supplier invoice number, when known.")
    private String invoiceNumber;
    @Schema(description = "External or internal order reference.")
    private String reference;
    @Schema(description = "Notes printed on or associated with the order.")
    private String notes;
    @Schema(description = "Internal order notes.")
    private String internalNotes;
    @Schema(description = "Whether freight is included in the order totals.", example = "true")
    private Boolean includeFreight;
    @Schema(description = "Total purchase cost.", example = "1250.00")
    private BigDecimal totalCost;
    @Schema(description = "Expected total before receiving.", example = "1300.00")
    private BigDecimal expectedTotal;
    @Schema(description = "Fee percentage applied to the order.", example = "0.00")
    private BigDecimal feePercentage;
    /** Source-aware line total (Shopfront Total(inc) includes line adjustments). */
    @Schema(description = "Sum of computed line totals; Shopfront lines include source fees/freight/rebates.",
            example = "1200.00")
    private BigDecimal linesTotalCost;
    @Schema(description = "Number of order lines.", example = "12")
    private Integer lineCount;
    @Schema(description = "Number of lines still awaiting receipt (ordered quantity exceeds received quantity).",
            example = "3")
    private Integer outstandingLineCount;
    @Schema(description = "User who created the order.")
    private Long createdById;
    @Schema(description = "User who sent the order.")
    private Long sentById;
    @Schema(description = "User who last received the order.")
    private Long receivedById;
    @Schema(description = "Purchase order this order was merged into, if any.")
    private Long mergedIntoId;
    @Schema(description = "Outlet that owns the purchase order.", example = "1")
    private Long outletId;
    @JsonIgnore
    @Schema(description = "Vendor that owns the purchase order.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long vendorId;
    @Schema(description = "Order creation timestamp.", example = "2026-12-18T10:15:30")
    private LocalDateTime createdAt;
    @Schema(description = "Timestamp when the order was sent.")
    private LocalDateTime sentAt;
    @Schema(description = "Timestamp when the order was last received.")
    private LocalDateTime receivedAt;

    /** Resolved display name for list views (supplier/outlet). */
    @Schema(description = "Resolved source name for display.", example = "Example Supplier")
    private String fromName;
    /** Resolved display name for list views (outlet, supplier, or transferee). */
    @Schema(description = "Resolved destination name for display.", example = "Example Outlet")
    private String toName;

    /** Populated on detail fetch via a second mapper query. */
    @Schema(description = "Order lines; populated on detail reads.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private List<OrderProduct> products;
    @Schema(description = "Received batches; populated on detail reads.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private List<ReceivedBatch> receivedBatches;

    public record ReceivedBatch(
            @Schema(description = "Purchase receipt identifier.") Long receiptId,
            @Schema(description = "Order line identifier.") Long orderProductId,
            @Schema(description = "Batch or lot code.") String batchCode,
            @Schema(description = "Batch expiry date.") LocalDate expiryDate,
            @Schema(description = "Quantity added to inventory from the batch.") BigDecimal inventoryQuantity,
            @Schema(description = "How the expiry date was interpreted.") PurchaseReceiptRequest.DateType dateType) {}
}
