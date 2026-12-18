package com.orithos.modules.supplychain;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** MyBatis row types for the supply-chain tables and the read models they join. */
public final class SupplyChainRows {
    private SupplyChainRows() {
    }

    @Data
    public static class DemandRow {
        private Long productId;
        private String productName;
        private BigDecimal caseQuantity;
        private Long coreSupplierId;
        private BigDecimal currentStock;
        private BigDecimal incomingStock;
        private BigDecimal reorderLevel;
        private BigDecimal lastCost;
    }

    @Data
    public static class SalesRow {
        private Long productId;
        private BigDecimal qty;
    }

    @Data
    public static class LinkRow {
        private Long productId;
        private Long supplierId;
        private String supplierSku;
        private Integer moq;
    }

    @Data
    public static class SupplierRow {
        @Schema(description = "Supplier identifier.", example = "9")
        private Long id;
        @Schema(description = "Supplier display name.")
        private String name;
        @Schema(description = "Supplier email address.")
        private String email;
        @Schema(description = "Freight cost per case.", example = "2.50")
        private BigDecimal freightPerCase;
    }

    @Data
    public static class PriceRow {
        @Schema(description = "Supplier price identifier.", example = "701")
        private Long id;
        @Schema(description = "Outlet that owns the price.", example = "1")
        private Long outletId;
        @Schema(description = "Product identifier.", example = "42")
        private Long productId;
        @Schema(description = "Product display name.")
        private String productName;
        @Schema(description = "Supplier identifier.", example = "9")
        private Long supplierId;
        @Schema(description = "Supplier display name.")
        private String supplierName;
        @Schema(description = "Supplier SKU for the product.", example = "SUP-001")
        private String supplierSku;
        @Schema(description = "Base cost per case.", example = "75.00")
        private BigDecimal basePrice;
        @Schema(description = "Units per case.", example = "6")
        private BigDecimal caseSize;
        @Schema(description = "Price effective start date.", example = "2026-12-01")
        private LocalDate effectiveFrom;
        @Schema(description = "Price effective end date.", example = "2026-12-31")
        private LocalDate effectiveTo;
        @Schema(description = "Source of the price record, such as MANUAL, PRICE_FILE or LAST_COST.",
                example = "MANUAL")
        private String source;
    }

    @Data
    public static class DealRow {
        @Schema(description = "Deal identifier.", example = "301")
        private Long id;
        @Schema(description = "Outlet that owns the deal.", example = "1")
        private Long outletId;
        @Schema(description = "Supplier offering the deal.", example = "9")
        private Long supplierId;
        @Schema(description = "Supplier display name.")
        private String supplierName;
        @Schema(description = "Deal display name.")
        private String name;
        @Schema(description = "Deal type: BUY_X_GET_Y, PERCENT or AMOUNT_OFF.", example = "BUY_X_GET_Y")
        private String dealType;
        @Schema(description = "Quantity that must be bought for BUY_X_GET_Y deals.", example = "3")
        private Integer buyQuantity;
        @Schema(description = "Free quantity received for BUY_X_GET_Y deals.", example = "1")
        private Integer freeQuantity;
        @Schema(description = "Percentage discount for PERCENT deals.", example = "5.00")
        private BigDecimal discountPercent;
        @Schema(description = "Fixed amount off per case for AMOUNT_OFF deals.", example = "2.50")
        private BigDecimal discountAmount;
        @Schema(description = "Eligible product identifiers or description.")
        private String eligibleProducts;
        @Schema(description = "Whether the deal requires a sales representative.", example = "false")
        private Boolean requiresRep;
        @Schema(description = "Whether the deal applies across mixed products.", example = "false")
        private Boolean mixMatch;
        @Schema(description = "Deal start date.", example = "2026-12-01")
        private LocalDate validFrom;
        @Schema(description = "Deal end date.", example = "2026-12-31")
        private LocalDate validTo;
    }

    @Data
    public static class PrefRow {
        @Schema(description = "Preference identifier.", example = "501")
        private Long id;
        @Schema(description = "Supplier identifier.", example = "9")
        private Long supplierId;
        @Schema(description = "Supplier display name.")
        private String supplierName;
        @Schema(description = "Supplier preference priority.", example = "1")
        private Integer priority;
        @Schema(description = "Price difference threshold for switching suppliers.", example = "0.05")
        private BigDecimal switchThreshold;
        @Schema(description = "Preferred order channel: API, EMAIL or OTHER.", example = "EMAIL")
        private String channel;
    }

    @Data
    public static class RuleRow {
        @Schema(description = "Rule identifier.", example = "501")
        private Long id;
        @Schema(description = "Product identifier.", example = "42")
        private Long productId;
        @Schema(description = "Product display name.")
        private String productName;
        @Schema(description = "Supplier mode: LOCKED or OPTIMIZE.", example = "LOCKED")
        private String supplierMode;
        @Schema(description = "Locked supplier identifier.", example = "9")
        private Long supplierId;
        @Schema(description = "Locked supplier display name.")
        private String supplierName;
    }

    @Data
    public static class EventRow {
        @Schema(description = "Demand event identifier.", example = "501")
        private Long id;
        @Schema(description = "Outlet identifier.", example = "1")
        private Long outletId;
        @Schema(description = "Event date.", example = "2026-12-25")
        private LocalDate eventDate;
        @Schema(description = "Event display name.")
        private String name;
        @Schema(description = "Demand adjustment applied for the event.")
        private BigDecimal demandAdjustment;
        /** Percent points for the settings form. Not a database column. */
        @Schema(description = "Percent points for the settings form.")
        private BigDecimal adjustmentPercent;
    }

    @Data
    public static class PlanRow {
        private Long id;
        private Long outletId;
        private LocalDate weekStart;
        private LocalDate weekEnd;
        private String status;
        private Integer productCount;
        private BigDecimal totalUnits;
        private BigDecimal estimatedSpend;
        private BigDecimal estimatedSaving;
        private String holidayNote;
    }

    @Data
    public static class LineRow {
        private Long id;
        private Long planId;
        private Long outletId;
        private Long productId;
        private String productName;
        private Long supplierId;
        private String supplierName;
        private String supplierSku;
        private String channel;
        private BigDecimal lastWeekSales;
        private BigDecimal currentStock;
        private BigDecimal incomingStock;
        private BigDecimal expectedDemand;
        private BigDecimal safetyStock;
        private BigDecimal orderQty;
        private BigDecimal caseQty;
        private BigDecimal caseSize;
        private BigDecimal unitCost;
        private BigDecimal lineCost;
        private BigDecimal saving;
        private Integer confidence;
        private Boolean unusual;
        private String reason;
        private String decision;
        private String comparisonJson;
        private String status;
        private Long orderId;
    }

    @Data
    public static class DraftRow {
        private Long id;
        private Long planId;
        private Long outletId;
        private Long supplierId;
        private String supplierName;
        private String toEmail;
        private String subject;
        private String body;
        private String status;
        private Integer skuCount;
    }
}
