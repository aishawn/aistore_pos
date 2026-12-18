package com.orithos.modules.supplier;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;
import java.util.List;

@Data
public class Supplier {
    @Schema(description = "Primary supplier identifier.", example = "401")
    private Long id;
    @Schema(description = "Supplier display name.", example = "Example Supplier")
    private String name;
    @Schema(description = "Legacy source-system identifier.")
    private Integer mdbId;
    @Schema(description = "Supplier lifecycle status.", example = "ACTIVE")
    private String status;
    @Schema(description = "Primary contact record identifier.")
    private Long contactId;
    @Schema(description = "Business or ABN number.")
    private String businessNumber;
    @Schema(description = "Supplier account number used on invoices.")
    private String accountNumber;
    @Schema(description = "Supplier phone number.")
    private String phone;
    @Schema(description = "Supplier email address.")
    private String email;
    @Schema(description = "Notes printed on purchase orders.")
    private String orderNotes;
    @Schema(description = "Supplier comments.")
    private String comments;
    @Schema(description = "Minimum purchase-order value.", example = "0.00")
    private BigDecimal minimumOrderValue;
    @Schema(description = "Default payment terms in days.", example = "30")
    private Integer defaultDaysUntilDue;
    /**
     * Distinct non-deleted products linked via product_supplier, core_supplier_id,
     * or historical order_product lines for this supplier.
     */
    @Schema(description = "Count of active products linked to this supplier.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Integer productCount;
    /** Units sold per Adelaide business day for the past 30 days (oldest → newest). */
    @Schema(description = "Units sold per store business day over the last 30 days, oldest first.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private List<Double> performance30d;
}
