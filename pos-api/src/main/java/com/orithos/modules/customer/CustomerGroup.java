package com.orithos.modules.customer;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;

@Data
public class CustomerGroup {
    @Schema(description = "Outlet that owns this customer group.", accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
    @Schema(description = "Primary customer group identifier.", example = "50")
    private Long id;
    @Schema(description = "Customer group name.", example = "Retail")
    private String name;
    /** Populated on list queries only. */
    @Schema(description = "Number of customers in this group; populated on list queries.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long customerCount;
    @Schema(description = "Default receipt template identifier.")
    private Long defaultReceiptId;
    @Schema(description = "Email receipt template identifier.")
    private Long emailReceiptId;
    @Schema(description = "Payment receipt template identifier.")
    private Long paymentReceiptId;
    @Schema(description = "Statement template identifier.")
    private Long statementTemplateId;
    @Schema(description = "Price list identifier.")
    private Long priceListId;
    @Schema(description = "Whether loyalty is enabled for the group.")
    private Boolean loyaltyEnabled;
    @Schema(description = "Whether promotions are disabled for the group.")
    private Boolean disablePromotions;
    @Schema(description = "Whether account sales are allowed.")
    private Boolean allowAccountSales;
    @Schema(description = "Account credit limit for the group.")
    private BigDecimal accountLimit;
    @Schema(description = "Whether receipts are printed automatically.")
    private Boolean autoPrintReceipt;
    @Schema(description = "Whether parked-sale receipts are printed automatically.")
    private Boolean autoPrintParkedReceipt;
    @Schema(description = "Whether receipts are emailed automatically.")
    private Boolean autoEmailReceipt;
    @Schema(description = "Whether payment receipts are printed automatically.")
    private Boolean autoPrintPaymentReceipt;
    @Schema(description = "Whether an order reference is required.")
    private Boolean requireOrderReference;
    @Schema(description = "Credit terms text.")
    private String creditTerms;
}
