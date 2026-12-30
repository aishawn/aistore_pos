package com.orithos.modules.supplier;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** Full supplier payload for read/write, including joined contact data. */
@Data
public class SupplierDetail {
    @Schema(description = "Primary supplier identifier.", example = "401")
    private Long id;
    @JsonIgnore
    @Schema(description = "Outlet that owns the supplier.", example = "1",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
    @Schema(description = "Supplier display name.", example = "Example Supplier")
    private String name;
    @Schema(description = "Legacy source-system identifier.")
    private Integer mdbId;
    @Schema(description = "Supplier lifecycle status.", example = "ACTIVE")
    private String status;
    @Schema(description = "Business or ABN number.")
    private String businessNumber;
    @Schema(description = "Supplier account number used on invoices.")
    private String accountNumber;
    @Schema(description = "Notes printed on purchase orders.")
    private String orderNotes;
    @Schema(description = "Internal purchase-order notes.")
    private String internalOrderNotes;
    @Schema(description = "Whether purchase orders are automatically emailed to the supplier.")
    private Boolean orderAutomaticEmail;
    @Schema(description = "Default tax treatment for purchase orders.")
    private String defaultOrderTax;
    @Schema(description = "Preferred email format for supplier documents.")
    private String emailFormat;
    @Schema(description = "Supplier comments.")
    private String comments;
    @Schema(description = "Default supplier fee amount.", example = "0.00")
    private BigDecimal feeAmount;
    @Schema(description = "How supplier fees are distributed across order lines.")
    private String distributeFees;
    @Schema(description = "How freight is distributed across order lines.")
    private String distributeFreight;
    @Schema(description = "Whether freight is included on supplier invoices.")
    private Boolean freightIncludedOnInvoices;
    @Schema(description = "Tax rate identifier applied to freight.")
    private Long freightTaxId;
    @Schema(description = "Tax rate identifier applied to supplier fees.")
    private Long feesTaxId;
    @Schema(description = "Whether orders below the minimum value are allowed.")
    private Boolean allowOrderBelowMinimum;
    @Schema(description = "Minimum purchase-order value.", example = "0.00")
    private BigDecimal minimumOrderValue;
    @Schema(description = "Maximum purchase-order value.")
    private BigDecimal maximumOrderValue;
    @Schema(description = "Default payment terms in days.", example = "30")
    private Integer defaultDaysUntilDue;
    @Schema(description = "Expected lead time in days.", example = "7")
    private Integer leadTimeDays;
    @Schema(description = "Source of the lead-time value: MANUAL, DERIVED_PO_DUE_DATE or null when unrecorded.",
            example = "MANUAL", accessMode = Schema.AccessMode.READ_ONLY)
    private String leadTimeSource;
    @JsonIgnore
    @Schema(description = "Internal flag indicating whether leadTimeDays was supplied.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private boolean leadTimeDaysProvided;

    public void setLeadTimeDays(Integer leadTimeDays) {
        this.leadTimeDays = leadTimeDays;
        this.leadTimeDaysProvided = true;
    }
    @Schema(description = "Fixed freight cost per case.", example = "0.00")
    private BigDecimal freightFixedCostPerCase;

    /** Internal FK used when persisting contact. */
    @Schema(description = "Contact record identifier used when persisting the supplier contact.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private Long contactId;

    @Schema(description = "Supplier email address.", example = "orders@example.com")
    private String email;
    @Schema(description = "Supplier fax number.")
    private String fax;
    @Schema(description = "Supplier phone number.")
    private String phone;
    @Schema(description = "Supplier mobile number.")
    private String mobile;
    @Schema(description = "Supplier website URL.")
    private String website;
    @Schema(description = "Supplier Twitter handle or URL.")
    private String twitter;
    @Schema(description = "Supplier Facebook page or handle.")
    private String facebook;
    @Schema(description = "Primary street address line 1.")
    private String streetAddress1;
    @Schema(description = "Primary street address line 2.")
    private String streetAddress2;
    @Schema(description = "Address suburb.")
    private String suburb;
    @Schema(description = "Address city.")
    private String city;
    @Schema(description = "Address postcode.")
    private String postCode;
    @Schema(description = "Address state or region.")
    private String region;
    @Schema(description = "Address country.", example = "AU")
    private String country;

    @Schema(description = "Supplier portal account number used for ordering authentication.")
    private String authAccountNumber;
    @Schema(description = "Supplier portal username.")
    private String username;
    /** Write-only; never returned from the API. */
    @Schema(description = "Write-only supplier portal password.",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String password;
    @Schema(description = "Additional authentication settings for the supplier portal.")
    private String additionalAuth;
    @Schema(description = "Additional supplier contact records.")
    private List<SupplierAdditionalContact> additionalContacts;
}
