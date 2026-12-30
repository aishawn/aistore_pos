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
        @Schema(description = "Same-run forecast detail when detailProductId was requested; otherwise null.")
        ForecastDetail forecastDetail,
        @Schema(description = "Canonical store replenishment snapshot; identical to the assistant plugin numbers for the same store, scope and coverage.")
        ReplenishmentPlan snapshot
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
                inventoryHistory, forecast, purchaseWorkflow, catalogueCoverage, null, null);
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
            @Schema(description = "Source of the lead-time value: MANUAL, DERIVED_PO_DUE_DATE or null when unrecorded.",
                    example = "MANUAL")
            String leadTimeSource,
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
            String confidence,
            @Schema(description = "One-sentence explanation suitable for a list or order card.")
            String shortReason,
            @Schema(description = "Non-blocking assumptions or caveats, such as LEAD_TIME_MISSING.")
            List<String> warnings,
            @Schema(description = "Unrounded demand gap: target stock minus available stock, when ordering is structurally valid.",
                    example = "36")
            double demandShortfallQuantity,
            @Schema(description = "Candidate order quantity after case/minimum-order rounding, before commercial data blockers.")
            double candidateOrderQuantity,
            @Schema(description = "Whether the target excludes lead-time days because no confirmed supplier lead time is recorded.")
            boolean coverageOnlyTarget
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
                    supplierId, supplierName, caseQuantity, onOrder, leadTimeDays, null,
                    null, null, null, null, null, null, null, 0d, 0d, false);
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
            @Schema(description = "Native Orithos product identifier.")
            long productId,
            @Schema(description = "Generation timestamp shared with the surrounding plan response.")
            String generatedAt,
            @Schema(description = "Forecast model version.")
            String modelVersion,
            @Schema(description = "Forecast status, such as AVAILABLE or UNAVAILABLE.")
            String status,
            @Schema(description = "Observed daily sales history; null when it could not be loaded.")
            ForecastHistory history,
            @Schema(description = "Forecast horizon and p50/p80/p90 points from the same run.")
            ForecastSeries forecast,
            @Schema(description = "Model, confidence and recent-demand basis for the suggestion.")
            ForecastBasis basis,
            @Schema(description = "Structured inputs behind the suggested quantity.")
            ForecastCalculation calculation,
            @Schema(description = "Warning codes such as LEAD_TIME_MISSING or LOW_CONFIDENCE.")
            List<String> warnings) { }

    public record ForecastHistory(
            @Schema(description = "First observed business date in the history window.")
            java.time.LocalDate startDate,
            @Schema(description = "Last observed business date, including today when it is in progress.")
            java.time.LocalDate endDate,
            @Schema(description = "Last fully completed business date in the history window.")
            java.time.LocalDate completeThrough,
            @Schema(description = "Store business timezone used for the dates.")
            String timezone,
            @Schema(description = "Stockout-history source or quality classification.")
            String stockoutDataQuality,
            @Schema(description = "Daily net sales observations in date order.")
            List<ForecastHistoryPoint> points) { }

    public record ForecastHistoryPoint(
            @Schema(description = "Business date of the observation.")
            java.time.LocalDate date,
            @Schema(description = "Completed POS net sales in units for the business day.")
            double units,
            @Schema(description = "Whether the business day is complete; today is false while in progress.")
            boolean isComplete,
            @Schema(description = "Whether the day was flagged as a stockout (sales are censored demand).")
            boolean isStockout,
            @Schema(description = "Whether the store was closed on this trading day.")
            boolean isClosed) { }

    public record ForecastSeries(
            @Schema(description = "Number of forecast days returned by the model.")
            int horizonDays,
            @Schema(description = "Protection period used in the suggested order calculation (selected review coverage plus recorded lead time).")
            int effectiveCoverageDays,
            @Schema(description = "Whether a usable AI forecast was applied; rules fallback is false.")
            boolean applied,
            @Schema(description = "Forecast points in date order; empty when rules fallback is in use.")
            List<ForecastSeriesPoint> points) { }

    public record ForecastSeriesPoint(
            @Schema(description = "Forecast date.")
            java.time.LocalDate date,
            @Schema(description = "50th percentile forecast in units.")
            double p50,
            @Schema(description = "80th percentile forecast in units.")
            double p80,
            @Schema(description = "90th percentile forecast in units.")
            double p90,
            @Schema(description = "Whether the forecast day is a trading closure (p50/p80/p90 are zero).")
            boolean isClosed) { }

    public record ForecastBasis(
            @Schema(description = "Raw model identifier, or rules_v1_weighted_velocity when rules were used.")
            String model,
            @Schema(description = "Forecast confidence label, such as HIGH, MEDIUM or LOW.")
            String confidence,
            @Schema(description = "Forecast quality classification, such as VALID or CENSORED_DEMAND.")
            String quality,
            @Schema(description = "Observed history days loaded for this product.")
            int historyDays,
            @Schema(description = "Units sold in the most recent 28 days.")
            double recent28Units,
            @Schema(description = "Units sold in the 28 days before the recent period.")
            double previous28Units,
            @Schema(description = "Stockout-flagged days in the last 28 days.")
            int stockoutDaysLast28,
            @Schema(description = "Closed trading days in the last 28 days.")
            int closedDaysLast28,
            @Schema(description = "Model selection status reported by the forecast plan.")
            String selectionStatus,
            @Schema(description = "Metric used for model selection, when available.")
            String selectionMetric) { }

    public record ForecastCalculation(
            @Schema(description = "Displayed daily demand rate (two decimal places).")
            double dailyDemand,
            @Schema(description = "Protection-period days used in the calculation (review coverage plus recorded lead time).")
            int coverageDays,
            @Schema(description = "Central (P50) forecast demand over the protection period before stock is deducted.")
            double forecastDemandUnits,
            @Schema(description = "Units currently on hand.")
            double onHand,
            @Schema(description = "Units currently on order.")
            double onOrder,
            @Schema(description = "Final suggested order quantity after case/unit rounding.")
            double suggestedQuantity,
            @Schema(description = "Supplier case pack quantity, when known.")
            Double caseQuantity,
            @Schema(description = "Rounding mode: CASE or WHOLE_UNIT.")
            String roundedBy,
            @Schema(description = "Review coverage selected by the user, in days.")
            int reviewDays,
            @Schema(description = "Supplier lead time used in days; zero when not recorded.")
            int leadTimeDays,
            @Schema(description = "Whether the lead time was missing and omitted from the target.")
            boolean leadTimeAssumed,
            @Schema(description = "Upper-forecast uncertainty buffer (P80 minus P50) over the protection period.")
            double safetyBufferUnits,
            @Schema(description = "Target stock: central forecast demand plus the uncertainty buffer.")
            double targetUnits,
            @Schema(description = "Available stock: on hand plus on order.")
            double availableUnits) { }
}
