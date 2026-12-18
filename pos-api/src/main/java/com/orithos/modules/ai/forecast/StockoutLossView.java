package com.orithos.modules.ai.forecast;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

/** Estimated lost sales during verified stockout days, using observed non-stockout demand. */
public record StockoutLossView(
        @Schema(description = "Calculation status.", example = "available")
        String status,
        @Schema(description = "Sales data source.", example = "orithos_ledger")
        String source,
        @Schema(description = "Number of days examined.", example = "56")
        int lookbackDays,
        @Schema(description = "Number of days used for the baseline.", example = "28")
        int baselineDays,
        @Schema(description = "First date in the lookback window.", example = "2026-10-24")
        LocalDate fromDate,
        @Schema(description = "Last date in the lookback window.", example = "2026-12-18")
        LocalDate toDate,
        @Schema(description = "Estimated units lost during stockout days.", example = "120")
        double estimatedLostUnits,
        @Schema(description = "Estimated lost revenue excluding GST.", example = "1850.00")
        double estimatedLostRevenueExGst,
        @Schema(description = "Number of products included.", example = "8")
        int productCount,
        @Schema(description = "Per-product stockout loss details.")
        List<Item> items
) {
    public record Item(
            @Schema(description = "Product identifier.", example = "42")
            long productId,
            @Schema(description = "Product display name.")
            String name,
            @Schema(description = "Days with a baseline sales observation.", example = "20")
            int baselineAvailableDays,
            @Schema(description = "Days observed out of stock.", example = "4")
            int stockoutDays,
            @Schema(description = "Baseline units sold per day.", example = "3.2")
            double baselineDailyUnits,
            @Schema(description = "Units actually sold on stockout days.", example = "1.0")
            double soldOnStockoutDays,
            @Schema(description = "Estimated units lost during stockout days.", example = "12")
            double estimatedLostUnits,
            @Schema(description = "Estimated lost revenue excluding GST.", example = "180.00")
            double estimatedLostRevenueExGst,
            @Schema(description = "Net unit price used for the estimate.", example = "15.00")
            double netUnitPrice
    ) { }
}
