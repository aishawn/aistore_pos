package com.orithos.modules.customer;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Full customer payload for read/write, including joined contact address data. */
@Data
public class CustomerDetail {
    /** Store scope assigned by the authenticated outlet; never accepted from browser input. */
    @Schema(description = "Outlet that owns this customer.", accessMode = Schema.AccessMode.READ_ONLY)
    private Long outletId;
    @Schema(description = "Primary customer identifier.", example = "1001")
    private Long id;
    @Schema(description = "Display name (company or combined contact name).", example = "Example Customer")
    private String name;
    @Schema(description = "Given name.")
    private String firstName;
    @Schema(description = "Family name.")
    private String lastName;
    @Schema(description = "Customer code used on receipts or integrations.", example = "CUST-1001")
    private String code;
    @Schema(description = "Company name.")
    private String company;
    @Schema(description = "Company or ABN/business number.")
    private String businessNumber;
    @Schema(description = "Customer birthday.", example = "1980-01-01")
    private LocalDate birthday;
    @Schema(description = "Customer gender.")
    private String gender;
    @Schema(description = "Primary email address.", example = "customer@example.com")
    private String email;
    /** All email addresses for this customer (primary is also stored in {@link #email}). */
    @Schema(description = "All email addresses for this customer; the primary is also in `email`.")
    private List<String> emails;
    @Schema(description = "Primary phone number.")
    private String phone;
    @Schema(description = "Mobile phone number.")
    private String mobile;
    @Schema(description = "Fax number.")
    private String fax;
    @Schema(description = "Whether the customer opted in to marketing email.")
    private Boolean allowMarketingEmails;
    @Schema(description = "Customer group identifier.")
    private Long customerGroupId;
    @Schema(description = "Whether this customer overrides its group defaults.")
    private Boolean overrideCustomerGroup;
    @Schema(description = "Customer group name for display.", accessMode = Schema.AccessMode.READ_ONLY)
    private String customerGroupName;
    @Schema(description = "Whether loyalty is enabled for this customer.")
    private Boolean loyaltyEnabled;
    @Schema(description = "Current loyalty points balance.")
    private BigDecimal loyaltyPoints;
    @Schema(description = "Whether promotions are disabled for this customer.")
    private Boolean disablePromotions;
    @Schema(description = "Price list identifier.")
    private Long priceListId;
    @Schema(description = "Price list name for display.", accessMode = Schema.AccessMode.READ_ONLY)
    private String priceListName;
    @Schema(description = "Message printed on customer invoices.")
    private String invoiceMessage;
    @Schema(description = "Internal customer notes.")
    private String comments;
    @Schema(description = "Account credit limit.")
    private BigDecimal accountLimit;
    @Schema(description = "Current account balance owing.")
    private BigDecimal currentOwing;
    @Schema(description = "Creation timestamp.", accessMode = Schema.AccessMode.READ_ONLY)
    private LocalDateTime createdAt;

    /** Internal FK fields used when persisting contacts. */
    @Schema(description = "Billing contact identifier.", accessMode = Schema.AccessMode.READ_ONLY)
    private Long billingContactId;
    @Schema(description = "Delivery contact identifier.", accessMode = Schema.AccessMode.READ_ONLY)
    private Long deliveryContactId;

    @Schema(description = "Website URL.")
    private String website;
    @Schema(description = "Twitter/X profile.")
    private String twitter;
    @Schema(description = "Facebook profile.")
    private String facebook;

    @Schema(description = "Billing address line 1.")
    private String billingStreetAddress1;
    @Schema(description = "Billing address line 2.")
    private String billingStreetAddress2;
    @Schema(description = "Billing suburb.")
    private String billingSuburb;
    @Schema(description = "Billing postal code.")
    private String billingPostCode;
    @Schema(description = "Billing region or state.")
    private String billingRegion;
    @Schema(description = "Billing country.")
    private String billingCountry;

    @Schema(description = "Delivery address line 1.")
    private String deliveryStreetAddress1;
    @Schema(description = "Delivery address line 2.")
    private String deliveryStreetAddress2;
    @Schema(description = "Delivery suburb.")
    private String deliverySuburb;
    @Schema(description = "Delivery postal code.")
    private String deliveryPostCode;
    @Schema(description = "Delivery region or state.")
    private String deliveryRegion;
    @Schema(description = "Delivery country.")
    private String deliveryCountry;
}
