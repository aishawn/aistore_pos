package com.orithos.modules.ai.replenishment;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public record AssistantStoreOpportunitiesBriefResponse(
        @Schema(description = "Data source label for the brief.", example = "orithos_ledger")
        String dataSource,
        @Schema(description = "Store scope label for the brief.", example = "current_authenticated_store")
        String storeScope,
        @Schema(description = "Report period start date.", example = "2026-11-21")
        LocalDate reportPeriodFrom,
        @Schema(description = "Report period end date.", example = "2026-12-18")
        LocalDate reportPeriodTo,
        @Schema(description = "Timezone used for report periods.", example = "Australia/Melbourne")
        String reportTimeZone,
        @Schema(description = "Report data status: available, incomplete or no_data.", example = "available")
        String reportDataStatus,
        @Schema(description = "Data freshness timestamp or date.", example = "2026-12-18T01:02:03Z")
        String dataAsOf,
        @Schema(description = "Sales section of the brief.")
        OpportunitiesSalesSection sales,
        @Schema(description = "Replenishment section of the brief.")
        OpportunitiesReplenishmentSection replenishment
) {
    public record OpportunitiesSalesSection(
            @Schema(description = "Total revenue for the period.", example = "5160.89")
            String revenue,
            @Schema(description = "Number of transactions for the period.", example = "189")
            long transactions,
            @Schema(description = "Currency of the revenue amount.", example = "AUD")
            String currency,
            @Schema(description = "Report data status for the sales section.", example = "available")
            String reportDataStatus,
            @Schema(description = "Data freshness timestamp or date for the sales section.")
            String dataAsOf
    ) {}

    public record OpportunitiesReplenishmentSection(
            @Schema(description = "Coverage days used for replenishment suggestions.", example = "21")
            int coverageDays,
            @Schema(description = "Number of items needing an order.", example = "12")
            int itemsNeedingOrder,
            @Schema(description = "Number of items that can be actioned now.", example = "12")
            int actionableItemCount,
            @Schema(description = "Count of data gaps affecting the section.", example = "2")
            int dataGapCount,
            @Schema(description = "Count of inventory data gaps.", example = "1")
            int inventoryGapCount,
            @Schema(description = "Count of supplier data gaps.", example = "1")
            int supplierGapCount,
            @Schema(description = "Count of cost data gaps.", example = "0")
            int costGapCount,
            @Schema(description = "Top replenishment suggestions.")
            List<ReplenishmentSuggestion> top,
            @Schema(description = "Report data status for the replenishment section.", example = "available")
            String reportDataStatus,
            @Schema(description = "Data freshness timestamp or date for the replenishment section.")
            String dataAsOf,
            @Schema(description = "Report period start date.", example = "2026-11-21")
            LocalDate reportPeriodFrom,
            @Schema(description = "Report period end date.", example = "2026-12-18")
            LocalDate reportPeriodTo,
            @Schema(description = "Timezone used for report periods.", example = "Australia/Melbourne")
            String reportTimeZone,
            @Schema(description = "Total suggested units across order-ready lines, same definition as the workspace page.", example = "12342")
            double toOrderUnits,
            @Schema(description = "Count of product lines at high stockout risk, same definition as the workspace page.", example = "278")
            int urgentStockoutCount,
            @Schema(description = "Count of REVIEW_DATA lines with zero recent demand after earlier demand.")
            int recentDemandGapCount,
            @Schema(description = "Per-issue counts across REVIEW_DATA lines.")
            Map<String, Integer> reviewIssueCounts,
            @Schema(description = "Inventory history status: FRESH, REVIEW, STALE or UNAVAILABLE.")
            String inventoryStatus
    ) {}
}
