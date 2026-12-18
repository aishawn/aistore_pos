package com.orithos.modules.report;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * One-day sales aggregate. JSON field names are English camelCase.
 */
public record DailySalesReport(
        @Schema(description = "Business date for the aggregate.", example = "2026-12-18")
        LocalDate date,
        @Schema(description = "Total sales amount.", example = "5160.89")
        BigDecimal totalSales,
        @Schema(description = "Cost of goods sold.", example = "3972.30")
        BigDecimal cost,
        @Schema(description = "Number of transactions.", example = "189")
        long transactionCount,
        @Schema(description = "Gross profit (total sales minus cost).", example = "1188.59")
        BigDecimal grossProfit,
        @Schema(description = "Gross profit margin percentage.", example = "23.03")
        BigDecimal grossProfitMargin
) {
    static DailySalesReport of(LocalDate date, BigDecimal totalSales, BigDecimal cost, long transactionCount) {
        BigDecimal sales = scaleMoney(totalSales);
        BigDecimal cogs = scaleMoney(cost);
        BigDecimal profit = sales.subtract(cogs).setScale(2, RoundingMode.HALF_UP);
        BigDecimal margin = sales.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : profit.multiply(BigDecimal.valueOf(100)).divide(sales, 2, RoundingMode.HALF_UP);
        return new DailySalesReport(date, sales, cogs, transactionCount, profit, margin);
    }

    private static BigDecimal scaleMoney(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }
}
