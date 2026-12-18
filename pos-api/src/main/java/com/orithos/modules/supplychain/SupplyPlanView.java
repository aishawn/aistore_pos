package com.orithos.modules.supplychain;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class SupplyPlanView {
    @Schema(description = "Supply plan identifier.", example = "501")
    private Long id;
    @Schema(description = "First date of the plan week.", example = "2026-12-14")
    private LocalDate weekStart;
    @Schema(description = "Last date of the plan week.", example = "2026-12-20")
    private LocalDate weekEnd;
    @Schema(description = "Holiday note applied to demand for the plan week.")
    private String holidayNote;
    @Schema(description = "Number of products in the plan.", example = "24")
    private int productCount;
    @Schema(description = "Total suggested order units.")
    private BigDecimal totalUnits;
    @Schema(description = "Estimated spend for the plan.")
    private BigDecimal estimatedSpend;
    @Schema(description = "Estimated saving from the plan.")
    private BigDecimal estimatedSaving;
    @Schema(description = "Supplier groups ready for ordering.")
    private List<SupplierGroup> ready = new ArrayList<>();
    @Schema(description = "Draft supplier emails.")
    private List<EmailDraft> emails = new ArrayList<>();
    @Schema(description = "Plan lines not ready for ordering.")
    private List<Line> other = new ArrayList<>();
    @Schema(description = "All plan lines.")
    private List<Line> lines = new ArrayList<>();

    @Data
    public static class SupplierGroup {
        @Schema(description = "Supplier identifier.", example = "9")
        private Long supplierId;
        @Schema(description = "Supplier display name.")
        private String supplierName;
        @Schema(description = "Number of SKUs in the group.", example = "6")
        private int skuCount;
        @Schema(description = "Estimated spend for the supplier group.")
        private BigDecimal spend;
        @Schema(description = "Estimated saving for the supplier group.")
        private BigDecimal saving;
        @Schema(description = "Purchase order identifier created for the group, if any.", example = "501")
        private Long orderId;
    }

    @Data
    public static class EmailDraft {
        @Schema(description = "Draft email identifier.", example = "301")
        private Long id;
        @Schema(description = "Supplier identifier.", example = "9")
        private Long supplierId;
        @Schema(description = "Supplier display name.")
        private String supplierName;
        @Schema(description = "Recipient email address.", example = "orders@example.com")
        private String toEmail;
        @Schema(description = "Email subject.")
        private String subject;
        @Schema(description = "Email body text.")
        private String body;
        @Schema(description = "Draft email status.", example = "DRAFT")
        private String status;
        @Schema(description = "Number of SKUs included in the email.", example = "6")
        private int skuCount;
    }

    @Data
    public static class Line {
        @Schema(description = "Plan line identifier.", example = "801")
        private Long id;
        @Schema(description = "Product identifier.", example = "42")
        private Long productId;
        @Schema(description = "Product display name.")
        private String productName;
        @Schema(description = "Supplier identifier chosen for the line.", example = "9")
        private Long supplierId;
        @Schema(description = "Supplier display name.")
        private String supplierName;
        @Schema(description = "Supplier SKU for the product.", example = "SUP-001")
        private String supplierSku;
        @Schema(description = "Order channel: API, EMAIL or OTHER.", example = "EMAIL")
        private String channel;
        @Schema(description = "Units sold in the last seven days.", example = "12")
        private BigDecimal lastWeekSales;
        @Schema(description = "Units currently on hand.", example = "4")
        private BigDecimal currentStock;
        @Schema(description = "Units already incoming.", example = "0")
        private BigDecimal incomingStock;
        @Schema(description = "Expected demand for the plan week.", example = "18")
        private BigDecimal expectedDemand;
        @Schema(description = "Safety stock target.", example = "6")
        private BigDecimal safetyStock;
        @Schema(description = "Suggested order quantity in units.", example = "24")
        private BigDecimal orderQty;
        @Schema(description = "Suggested order quantity in cases.", example = "4")
        private BigDecimal caseQty;
        @Schema(description = "Units per case.", example = "6")
        private BigDecimal caseSize;
        @Schema(description = "Effective cost per case for the selected supplier quote.", example = "75.00")
        private BigDecimal unitCost;
        @Schema(description = "Total cost for the line.", example = "300.00")
        private BigDecimal lineCost;
        @Schema(description = "Estimated saving versus the next-best supplier quote.", example = "12.00")
        private BigDecimal saving;
        @Schema(description = "Confidence score from 35 to 99.", example = "86")
        private int confidence;
        @Schema(description = "Confidence label: High, Medium or Low.", example = "High")
        private String confidenceLabel;
        @Schema(description = "Whether the suggested quantity is unusual compared with recent sales.",
                example = "false")
        private boolean unusual;
        @Schema(description = "Human-readable reason for the suggestion.")
        private String reason;
        @Schema(description = "Optimizer decision text for supplier and pricing.")
        private String decision;
        @Schema(description = "JSON summary of the supplier quote comparison.")
        private String comparisonJson;
        @Schema(description = "Line status: AI_RECOMMENDED or NEEDS_REVIEW.", example = "AI_RECOMMENDED")
        private String status;
        @Schema(description = "Purchase order identifier created from the line, if any.", example = "501")
        private Long orderId;
    }
}
