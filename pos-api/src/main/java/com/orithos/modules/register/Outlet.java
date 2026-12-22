package com.orithos.modules.register;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class Outlet {
    @Schema(description = "Outlet identifier.", example = "1")
    private Long id;
    @Schema(description = "Store (vendor) identifier.", example = "55")
    private Long vendorId;
    @Schema(description = "Outlet display name.")
    private String name;
    @Schema(description = "Primary contact identifier.")
    private Long contactId;
    @Schema(description = "Logo image URL.")
    private String logo;
    @Schema(description = "Business or ABN number.")
    private String businessNumber;
    @Schema(description = "Whether loyalty is enabled for the outlet.", example = "true")
    private Boolean loyaltyEnabled;
    @Schema(description = "Loyalty program display name.")
    private String loyaltyName;
    @Schema(description = "Loyalty points earned per unit spent.", example = "1.00")
    private BigDecimal loyaltyEarnRate;
    @Schema(description = "Loyalty redemption value per point.", example = "0.01")
    private BigDecimal loyaltyRedeemRate;
    @Schema(description = "Whether the outlet has a kitchen screen.", example = "false")
    private Boolean hasKitchenScreen;
    @Schema(description = "Price set used for ticketing.", example = "3")
    private Long ticketingPriceSetId;
    @Schema(description = "Creation timestamp.")
    private LocalDateTime createdAt;
    @Schema(description = "Soft-deletion timestamp; null when active.")
    private LocalDateTime deletedAt;
    @Schema(description = "Workspace mode: AI_ONLY (read-only AI with the existing POS as source of truth) or POS_ENABLED (Orithos native ledger).")
    private String workspaceMode;
}
