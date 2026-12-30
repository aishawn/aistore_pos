package com.orithos.modules.ai.replenishment;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Read-only replenishment snapshot shared by the purchase workspace page, the
 * assistant Q&A briefs, the quick command preview and the review/shadow
 * decision previews.
 *
 * <p>Every number in this snapshot uses the same definitions as the purchase
 * workspace list:
 * <ul>
 *   <li>{@code itemsNeedingOrder} / {@code top} / {@code toOrderUnits}: product lines with
 *       {@code recommendationStatus == READY} and {@code suggestedQuantity > 0}.</li>
 *   <li>{@code urgentStockoutCount}: product lines with {@code risk == HIGH} or a non-positive
 *       on-hand stock that still sold in the last 7 days.</li>
 *   <li>{@code dataGapCount}: product lines with {@code recommendationStatus == REVIEW_DATA}.</li>
 *   <li>{@code inventoryGapCount}, {@code supplierGapCount}, {@code costGapCount},
 *       {@code recentDemandGapCount}: REVIEW_DATA lines carrying the corresponding issue code.</li>
 * </ul>
 */
public record ReplenishmentPlan(
        int coverageDays,
        int itemsNeedingOrder,
        List<ReplenishmentSuggestion> top,
        String dataQualityStatus,
        List<String> dataGaps,
        Instant dataAsOf,
        int dataGapCount,
        int inventoryGapCount,
        int supplierGapCount,
        int costGapCount,
        LocalDate periodFrom,
        LocalDate periodTo,
        String timeZone,
        Instant salesDataAsOf,
        Instant inventoryDataAsOf,
        double toOrderUnits,
        int urgentStockoutCount,
        int recentDemandGapCount,
        Map<String, Integer> reviewIssueCounts,
        String inventoryStatus,
        double demandShortfallUnits,
        double candidateOrderUnits
) {
    public ReplenishmentPlan(int coverageDays, int itemsNeedingOrder, List<ReplenishmentSuggestion> top) {
        this(coverageDays, itemsNeedingOrder, top, "VALID", List.of(), null, 0, 0, 0,
                0, null, null, null, null, null);
    }

    public ReplenishmentPlan(int coverageDays, int itemsNeedingOrder, List<ReplenishmentSuggestion> top,
                             String dataQualityStatus, List<String> dataGaps, Instant dataAsOf) {
        this(coverageDays, itemsNeedingOrder, top, dataQualityStatus, dataGaps, dataAsOf,
                dataGaps == null ? 0 : dataGaps.size(), 0, 0, 0, null, null, null, null, null);
    }

    public ReplenishmentPlan(int coverageDays, int itemsNeedingOrder, List<ReplenishmentSuggestion> top,
                             String dataQualityStatus, List<String> dataGaps, Instant dataAsOf,
                             int dataGapCount) {
        this(coverageDays, itemsNeedingOrder, top, dataQualityStatus, dataGaps, dataAsOf,
                dataGapCount, 0, 0, 0, null, null, null, null, null);
    }

    public ReplenishmentPlan(int coverageDays, int itemsNeedingOrder, List<ReplenishmentSuggestion> top,
                             String dataQualityStatus, List<String> dataGaps, Instant dataAsOf,
                             int dataGapCount, int inventoryGapCount, int supplierGapCount) {
        this(coverageDays, itemsNeedingOrder, top, dataQualityStatus, dataGaps, dataAsOf,
                dataGapCount, inventoryGapCount, supplierGapCount, 0, null, null, null, null, null);
    }

    public ReplenishmentPlan(int coverageDays, int itemsNeedingOrder, List<ReplenishmentSuggestion> top,
                             String dataQualityStatus, List<String> dataGaps, Instant dataAsOf,
                             int dataGapCount, int inventoryGapCount, int supplierGapCount, int costGapCount,
                             LocalDate periodFrom, LocalDate periodTo, String timeZone) {
        this(coverageDays, itemsNeedingOrder, top, dataQualityStatus, dataGaps, dataAsOf,
                dataGapCount, inventoryGapCount, supplierGapCount, costGapCount,
                periodFrom, periodTo, timeZone, null, null);
    }

    /** Legacy shape without the canonical order/review counters; counters default from the list. */
    public ReplenishmentPlan(int coverageDays, int itemsNeedingOrder, List<ReplenishmentSuggestion> top,
                             String dataQualityStatus, List<String> dataGaps, Instant dataAsOf,
                             int dataGapCount, int inventoryGapCount, int supplierGapCount, int costGapCount,
                             LocalDate periodFrom, LocalDate periodTo, String timeZone,
                             Instant salesDataAsOf, Instant inventoryDataAsOf) {
        this(coverageDays, itemsNeedingOrder, top, dataQualityStatus, dataGaps, dataAsOf, dataGapCount,
                inventoryGapCount, supplierGapCount, costGapCount, periodFrom, periodTo, timeZone,
                salesDataAsOf, inventoryDataAsOf, sumSuggested(top), 0, 0, Map.of(), null, 0d, 0d);
    }

    /** Backwards-compatible shape before demand-gap and candidate-order counters were exposed. */
    public ReplenishmentPlan(int coverageDays, int itemsNeedingOrder, List<ReplenishmentSuggestion> top,
                             String dataQualityStatus, List<String> dataGaps, Instant dataAsOf,
                             int dataGapCount, int inventoryGapCount, int supplierGapCount, int costGapCount,
                             LocalDate periodFrom, LocalDate periodTo, String timeZone,
                             Instant salesDataAsOf, Instant inventoryDataAsOf, double toOrderUnits,
                             int urgentStockoutCount, int recentDemandGapCount,
                             Map<String, Integer> reviewIssueCounts, String inventoryStatus) {
        this(coverageDays, itemsNeedingOrder, top, dataQualityStatus, dataGaps, dataAsOf, dataGapCount,
                inventoryGapCount, supplierGapCount, costGapCount, periodFrom, periodTo, timeZone,
                salesDataAsOf, inventoryDataAsOf, toOrderUnits, urgentStockoutCount, recentDemandGapCount,
                reviewIssueCounts, inventoryStatus, 0d, 0d);
    }

    public ReplenishmentPlan {
        dataQualityStatus = dataQualityStatus == null || dataQualityStatus.isBlank()
                ? "VALID" : dataQualityStatus;
        top = top == null ? List.of() : List.copyOf(top);
        dataGaps = dataGaps == null ? List.of() : List.copyOf(dataGaps);
        dataGapCount = Math.max(dataGapCount, dataGaps.size());
        inventoryGapCount = Math.max(0, inventoryGapCount);
        supplierGapCount = Math.max(0, supplierGapCount);
        costGapCount = Math.max(0, costGapCount);
        toOrderUnits = Double.isFinite(toOrderUnits) ? Math.max(0d, toOrderUnits) : 0d;
        urgentStockoutCount = Math.max(0, urgentStockoutCount);
        recentDemandGapCount = Math.max(0, recentDemandGapCount);
        reviewIssueCounts = reviewIssueCounts == null ? Map.of() : Map.copyOf(reviewIssueCounts);
        demandShortfallUnits = Double.isFinite(demandShortfallUnits) ? Math.max(0d, demandShortfallUnits) : 0d;
        candidateOrderUnits = Double.isFinite(candidateOrderUnits) ? Math.max(0d, candidateOrderUnits) : 0d;
    }

    private static double sumSuggested(List<ReplenishmentSuggestion> top) {
        if (top == null) return 0d;
        double total = 0d;
        for (ReplenishmentSuggestion item : top) {
            if (item != null && Double.isFinite(item.suggestedQuantity())) {
                total += Math.max(0d, item.suggestedQuantity());
            }
        }
        return total;
    }
}
