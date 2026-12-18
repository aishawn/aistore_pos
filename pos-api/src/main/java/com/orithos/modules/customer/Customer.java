package com.orithos.modules.customer;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class Customer {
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
    @Schema(description = "Whether the customer opted in to marketing email.")
    private Boolean allowMarketingEmails;
    @Schema(description = "Primary email address.", example = "customer@example.com")
    private String email;
    @Schema(description = "Primary phone number.")
    private String phone;
    @Schema(description = "Mobile phone number.")
    private String mobile;
    @Schema(description = "Customer group identifier.")
    private Long customerGroupId;
    @Schema(description = "Whether loyalty is enabled for this customer.")
    private Boolean loyaltyEnabled;
    @Schema(description = "Current loyalty points balance.")
    private BigDecimal loyaltyPoints;
    @Schema(description = "Price list identifier.")
    private Long priceListId;
    @Schema(description = "Account credit limit.")
    private BigDecimal accountLimit;
    @Schema(description = "Current account balance owing.")
    private BigDecimal currentOwing;
    @Schema(description = "Creation timestamp.", accessMode = Schema.AccessMode.READ_ONLY)
    private LocalDateTime createdAt;
    /** Joined for display. */
    @Schema(description = "Customer group name for display.", accessMode = Schema.AccessMode.READ_ONLY)
    private String customerGroupName;
    /** Units sold per Adelaide business day over the past 30 days (oldest → newest). */
    @Schema(description = "Units sold per store business day over the last 30 days, oldest first.",
            accessMode = Schema.AccessMode.READ_ONLY)
    private List<Double> performance30d;
}
