package com.orithos.modules.ai.replenishment;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

/** JSON shape aligned with OdooReplenishmentPage ReplenishmentData. */
public record ReplenishmentWorkspaceView(
        @Schema(description = "Outlet (company) display name used for the workspace.")
        String company,
        @Schema(description = "Number of history days loaded.", example = "56")
        int historyDays,
        @Schema(description = "Effective period length in days; matches coverageDays in this version.",
                example = "21")
        int periodDays,
        @Schema(description = "Effective coverage days used for suggestions (21 by default, capped at 180).",
                example = "21")
        int coverageDays,
        @Schema(description = "Products in the workspace.")
        List<ReplenishmentWorkspaceProduct> products,
        @Schema(description = "Whether the response is filtered to exception products.", example = "false")
        boolean exceptionMode,
        @Schema(description = "Number of exception products; 0 when exceptionMode is false.", example = "0")
        int exceptionCount,
        @Schema(description = "Whether the product list was truncated.", example = "false")
        boolean truncated,
        @Schema(description = "Sales history metadata.")
        SalesHistory salesHistory,
        @Schema(description = "Number of products flagged for review.", example = "3")
        int reviewRequiredCount,
        @Schema(description = "Issue counts keyed by issue code.")
        Map<String, Integer> reviewIssueCounts,
        @Schema(description = "Workspace generation timestamp (ISO-8601).", example = "2026-12-18T01:02:03Z")
        String generatedAt,
        @Schema(description = "Inventory history metadata.")
        InventoryHistory inventoryHistory,
        @Schema(description = "Forecast model metadata.")
        Forecast forecast,
        @Schema(description = "Purchase draft workflow state.")
        PurchaseWorkflow purchaseWorkflow,
        @Schema(description = "Catalogue coverage summary.")
        CatalogueCoverage catalogueCoverage,
        ForecastDetail forecastDetail
) {
    /** Backwards-compatible constructor for callers that only need the store plan. */
    public ReplenishmentWorkspaceView(
            String company, int historyDays, int periodDays, int coverageDays,
            List<ReplenishmentWorkspaceProduct> products, boolean exceptionMode, int exceptionCount,
            boolean truncated, SalesHistory salesHistory, int reviewRequiredCount,
            Map<String, Integer> reviewIssueCounts, String generatedAt, InventoryHistory inventoryHistory,
            Forecast forecast, PurchaseWorkflow purchaseWorkflow, CatalogueCoverage catalogueCoverage) {
        this(company, historyDays, periodDays, coverageDays, products, exceptionMode, exceptionCount,
                truncated, salesHistory, reviewRequiredCount, reviewIssueCounts, generatedAt,
                inventoryHistory, forecast, purchaseWorkflow, catalogueCoverage, null);
    }
    public record ReplenishmentWorkspaceProduct(
            @Schema(description = "Product identifier.", example = "42")
            long id,
            @Schema(description = "Product display name.")
            String name,
            @Schema(description = "Stock keeping unit.", example = "SKU-001")
            String sku,
            @Schema(description = "Unit label used for quantities.", example = "Units")
            String unit,
            @Schema(description = "Units sold in the recent 7-day period.", example = "12")
            double soldUnits,
            @Schema(description = "Units sold in the most recent 28-day period.", example = "64")
            double recentUnits,
            @Schema(description = "Units sold in the 28 days before the recent period.", example = "55")
            double previousUnits,
            @Schema(description = "Effective demand in units per day used for the recommendation.", example = "2.4")
            double unitsPerDay,
            @Schema(description = "Percentage change between the recent and previous 28-day periods.", example = "16.4")
            Double trendPercent,
            @Schema(description = "Trend direction: new, up, down or steady.", example = "up")
            String trend,
            @Schema(description = "Units currently on hand.", example = "24")
            double onHand,
            @Schema(description = "Available stock used for the suggestion (on hand plus on order).", example = "30")
            double forecastStock,
            @Schema(description = "Days of cover based on on-hand stock and effective daily demand.", example = "10.0")
            Double daysOfStock,
            @Schema(description = "Replenishment recommendation status, such as READY, NO_DEMAND or REVIEW_DATA.",
                    example = "READY")
            String recommendationStatus,
            @Schema(description = "Data-quality issue codes affecting the product.")
            List<String> dataIssues,
            @Schema(description = "Suggested order quantity after coverage, case and minimum-order rules.",
                    example = "24")
            double suggestedQuantity,
            @Schema(description = "Human-readable primary reason for the suggestion.")
            String reason,
            @Schema(description = "Structured components contributing to the suggestion reason.")
            List<String> reasonParts,
            @Schema(description = "Calculation method used: forecast model or rules-based demand.")
            String method,
            @Schema(description = "Landed unit cost used for the suggestion.", example = "12.50")
            Double unitCost,
            @Schema(description = "Current selling unit price.", example = "19.99")
            Double unitPrice,
            @Schema(description = "Stockout risk level: HIGH, MEDIUM, LOW or UNKNOWN.", example = "LOW")
            String risk,
            @Schema(description = "Attention level: REVIEW, HIGH, MEDIUM or LOW.", example = "LOW")
            String attentionLevel,
            @Schema(description = "Issue codes driving the attention level.")
            List<String> attentionReasons,
            @Schema(description = "Supplier identifier.", example = "9")
            Long supplierId,
            @Schema(description = "Supplier display name.")
            String supplierName,
            @Schema(description = "Units per case.", example = "6")
            Double caseQuantity,
            @Schema(description = "Units already on order.", example = "6")
            double onOrder,
            @Schema(description = "Supplier lead time in days.", example = "5")
            Integer leadTimeDays,
            @Schema(description = "Forecast quality classification, such as VALID, CENSORED_DEMAND or INSUFFICIENT_HISTORY.",
                    example = "VALID")
            String forecastQuality,
            @Schema(description = "Forecast confidence label.", example = "HIGH")
            String forecastConfidence,
            @Schema(description = "Selection status reported by the forecast model.")
            String selectionStatus,
            @Schema(description = "Model metric used to select the forecast.")
            String selectionMetric,
            @Schema(description = "Overall recommendation confidence label.", example = "HIGH")
            String confidence
    ) {
        public ReplenishmentWorkspaceProduct(
                long id, String name, String sku, String unit, double soldUnits, double recentUnits,
                double previousUnits, double unitsPerDay, Double trendPercent, String trend, double onHand,
                double forecastStock, Double daysOfStock, String recommendationStatus,
                List<String> dataIssues, double suggestedQuantity, String reason, List<String> reasonParts,
                String method, Double unitCost, Double unitPrice, String risk, String attentionLevel,
                List<String> attentionReasons, Long supplierId, String supplierName, Double caseQuantity,
                double onOrder, Integer leadTimeDays) {
            this(id, name, sku, unit, soldUnits, recentUnits, previousUnits, unitsPerDay, trendPercent, trend,
                    onHand, forecastStock, daysOfStock, recommendationStatus, dataIssues, suggestedQuantity,
                    reason, reasonParts, method, unitCost, unitPrice, risk, attentionLevel, attentionReasons,
                    supplierId, supplierName, caseQuantity, onOrder, leadTimeDays,
                    null, null, null, null, null);
        }
    }

    public record SalesHistory(
            @Schema(description = "Business timezone used for sales history.", example = "Australia/Melbourne")
            String timezone,
            @Schema(description = "Whether the timezone was verified.", example = "true")
            boolean timezoneVerified,
            @Schema(description = "Sales history data source.", example = "ORITHOS_COMPLETED_POS_SALES")
            String source,
            @Schema(description = "First business date in the sales history.", example = "2026-10-24")
            java.time.LocalDate startDate,
            @Schema(description = "Exclusive end date of the sales history.", example = "2026-12-19")
            java.time.LocalDate endDateExclusive,
            @Schema(description = "Whether only complete days are included.", example = "false")
            boolean completeDaysOnly,
            @Schema(description = "How refunds are treated in sales history.", example = "SIGNED_NET_UNITS")
            String refunds
    ) { }

    public record InventoryHistory(
            @Schema(description = "Inventory history readiness status.")
            String status,
            @Schema(description = "Timestamp of the last successful snapshot capture.")
            String lastSuccessAt,
            @Schema(description = "Business timezone used for inventory history.", example = "Australia/Melbourne")
            String businessTimezone,
            @Schema(description = "Products expected in the snapshot.", example = "10875")
            Integer expectedProducts,
            @Schema(description = "Products captured in the snapshot.", example = "10875")
            Integer capturedProducts,
            @Schema(description = "Fraction of expected products captured (0 to 1).", example = "1.0")
            Double productCoverage,
            @Schema(description = "Number of business days with valid snapshots.", example = "28")
            Integer observedDays,
            @Schema(description = "Number of missing business days.", example = "0")
            Integer gapDays,
            @Schema(description = "Number of invalid snapshots.", example = "0")
            Integer invalidSnapshots,
            @Schema(description = "Missing-field counts keyed by field name.")
            Map<String, Integer> missingFields,
            @Schema(description = "First business date covered by history.", example = "2026-11-21")
            java.time.LocalDate firstBusinessDate,
            @Schema(description = "Latest business date covered by history.", example = "2026-12-18")
            java.time.LocalDate latestBusinessDate
    ) { }

    public record Forecast(
            @Schema(description = "Whether forecasting is enabled.", example = "true")
            boolean enabled,
            @Schema(description = "Selected forecast model.")
            String modelSelection,
            @Schema(description = "Forecast model status.")
            String status,
            @Schema(description = "Forecast model version.")
            String modelVersion
    ) { }

    public record PurchaseWorkflow(
            @Schema(description = "Whether draft purchase orders can be created.", example = "true")
            boolean draftEnabled,
            @Schema(description = "Workflow mode, such as DRAFT_RFQ or READ_ONLY_PREVIEW.", example = "DRAFT_RFQ")
            String mode,
            @Schema(description = "Reason draft creation is disabled, when applicable.")
            String disabledReason) { }

    public record CatalogueCoverage(
            @Schema(description = "Coverage status.", example = "COMPLETE")
            String status,
            @Schema(description = "Number of loaded products.", example = "10875")
            int loadedProducts,
            @Schema(description = "Number of eligible products.", example = "10875")
            int eligibleProducts,
            @Schema(description = "Number of forecasted products.", example = "1200")
            int forecastedProducts) { }

    /**
     * On-demand detail for one product in the current store plan. The history
     * is observed net sales; forecast points are the same p50/p80/p90 values
     * used to choose the suggestion in this run. Percentiles are labelled by
     * their names, never as a confidence interval.
     */
    public record ForecastDetail(
            long productId,
            String generatedAt,
            String modelVersion,
            String status,
            ForecastHistory history,
            ForecastSeries forecast,
            ForecastBasis basis,
            ForecastCalculation calculation,
            List<String> warnings) { }

    public record ForecastHistory(
            java.time.LocalDate startDate,
            java.time.LocalDate endDate,
            java.time.LocalDate completeThrough,
            String timezone,
            String stockoutDataQuality,
            List<ForecastHistoryPoint> points) { }

    public record ForecastHistoryPoint(
            java.time.LocalDate date,
            double units,
            boolean isComplete,
            boolean isStockout,
            boolean isClosed) { }

    public record ForecastSeries(
            int horizonDays,
            int effectiveCoverageDays,
            boolean applied,
            List<ForecastSeriesPoint> points) { }

    public record ForecastSeriesPoint(
            java.time.LocalDate date,
            double p50,
            double p80,
            double p90,
            boolean isClosed) { }

    public record ForecastBasis(
            String model,
            String confidence,
            String quality,
            int historyDays,
            double recent28Units,
            double previous28Units,
            int stockoutDaysLast28,
            int closedDaysLast28,
            String selectionStatus,
            String selectionMetric) { }

    public record ForecastCalculation(
            double dailyDemand,
            int coverageDays,
            double forecastDemandUnits,
            double onHand,
            double onOrder,
            double suggestedQuantity,
            Double caseQuantity,
            String roundedBy) { }
}
