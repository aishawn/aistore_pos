package com.orithos.modules.ai.forecast;

import java.time.LocalDate;
import java.util.List;

/** Estimated lost sales during verified stockout days, using observed non-stockout demand. */
public record StockoutLossView(
        String status,
        String source,
        int lookbackDays,
        int baselineDays,
        LocalDate fromDate,
        LocalDate toDate,
        double estimatedLostUnits,
        double estimatedLostRevenueExGst,
        int productCount,
        List<Item> items
) {
    public record Item(
            long productId,
            String name,
            int baselineAvailableDays,
            int stockoutDays,
            double baselineDailyUnits,
            double soldOnStockoutDays,
            double estimatedLostUnits,
            double estimatedLostRevenueExGst,
            double netUnitPrice
    ) { }
}
