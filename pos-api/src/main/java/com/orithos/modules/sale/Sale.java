package com.orithos.modules.sale;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class Sale {
    @Schema(description = "Primary sale identifier.", example = "17")
    private Long id;
    @Schema(description = "Linked original sale identifier for a refund or linked sale.")
    private Long linkedSaleId;
    @Schema(description = "Refund reason for a refund sale.")
    private String refundReason;
    @Schema(description = "Invoice or receipt identifier.", example = "INV-17")
    private String invoiceId;
    @Schema(description = "Sale status.", example = "COMPLETED",
            allowableValues = {"PENDING", "ACTIVE", "PARKED", "COMPLETED", "VOIDED", "REFUNDED"})
    private String status;
    @Schema(description = "Sale total including tax.", example = "25.00")
    private BigDecimal totalPrice;
    @Schema(description = "Total tax included in the sale.", example = "2.27")
    private BigDecimal totalTax;
    @Schema(description = "Total discount applied to the sale.")
    private BigDecimal totalDiscount;
    @Schema(description = "Total cash rounding applied to the sale.")
    private BigDecimal totalRounding;
    @Schema(description = "Amount still outstanding on the sale.")
    private BigDecimal outstanding;
    @Schema(description = "Total change returned to the customer.")
    private BigDecimal totalChange;
    @Schema(description = "Cash-out amount paid with the sale.")
    private BigDecimal cashout;
    @Schema(description = "Store business date of the sale.", example = "2026-12-18")
    private java.time.LocalDate businessDate;
    @Schema(description = "Local timestamp when the sale was completed.")
    private LocalDateTime localSoldAt;
    @Schema(description = "Total number of units sold.")
    private Integer totalQuantity;
    @Schema(description = "Sale note.")
    private String note;
    @Schema(description = "User who completed the sale.", accessMode = Schema.AccessMode.READ_ONLY)
    private Long userId;
    @Schema(description = "Customer identifier.")
    private Long customerId;
    @Schema(description = "Register identifier.")
    private Long registerId;
    /** Store the sale belongs to. Daily Sales filters on this column. */
    @Schema(description = "Outlet that owns the sale.", accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
    @Schema(description = "Creation timestamp.", accessMode = Schema.AccessMode.READ_ONLY)
    private LocalDateTime createdAt;
    @Schema(description = "User name for display.", accessMode = Schema.AccessMode.READ_ONLY)
    private String userName;
    @Schema(description = "Customer name for display.", accessMode = Schema.AccessMode.READ_ONLY)
    private String customerName;
    /** Line items — populated on single-fetch and accepted on create. */
    @Schema(description = "Sale line items; populated on single-sale reads.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private List<SaleItem> items;
    /** True when this parked sale is from a previous business day and still within the keep window. */
    @Schema(description = "Whether this parked sale is stale for the current business day.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Boolean stale;
    /** Sydney business date on which an overdue parked sale is voided. */
    @Schema(description = "Business date on which an overdue parked sale is voided.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private java.time.LocalDate clearsOn;
}
