package com.orithos.modules.analytics;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.orithos.modules.analytics.AnalyticsMetricCatalog.*;

/**
 * Pure metric calculations shared by summary and daily series results.
 *
 * <p>Money is returned with two decimal places; ratios use two decimal
 * percentage places with HALF_UP rounding. A missing prerequisite is returned
 * as {@code null}, never as zero.</p>
 */
public final class AnalyticsMetricEngine {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private AnalyticsMetricEngine() {
    }

    public static Map<String, BigDecimal> summary(Map<String, Object> payload) {
        boolean taxAvailable = Boolean.TRUE.equals(payload.get("taxAvailable"));
        boolean costAvailable = Boolean.TRUE.equals(payload.get("costAvailable"));
        BigDecimal revenue = money(payload.get("revenue"));
        BigDecimal grossSales = money(payload.containsKey("grossSales")
                ? payload.get("grossSales") : payload.get("revenue"));
        BigDecimal refunds = money(payload.containsKey("refunds")
                ? payload.get("refunds") : payload.get("refundAmount"));
        BigDecimal tax = taxAvailable ? money(payload.get("tax")) : null;
        BigDecimal cost = costAvailable ? money(payload.get("cost")) : null;
        long transactions = count(payload.get("transactions")).longValue();
        long refundTransactions = count(payload.get("refundTransactions")).longValue();
        return metrics(revenue, grossSales, refunds, money(payload.get("discount")),
                tax, cost, taxAvailable, costAvailable, transactions, refundTransactions);
    }

    public static Map<String, BigDecimal> day(Map<String, Object> row) {
        boolean taxAvailable = Boolean.TRUE.equals(row.get("taxAvailable"));
        boolean costAvailable = Boolean.TRUE.equals(row.get("costAvailable"));
        BigDecimal revenue = money(row.get("revenue"));
        BigDecimal grossSales = money(row.containsKey("salesAmount")
                ? row.get("salesAmount") : row.get("revenue"));
        BigDecimal refunds = money(row.containsKey("refundAmount")
                ? row.get("refundAmount") : row.get("refund_amount"));
        BigDecimal tax = taxAvailable ? money(row.get("tax")) : null;
        BigDecimal cost = costAvailable ? money(row.get("cost")) : null;
        long transactions = count(row.containsKey("transaction_count")
                ? row.get("transaction_count") : row.get("transactions")).longValue();
        long refundTransactions = count(row.containsKey("refundTransactions")
                ? row.get("refundTransactions") : row.get("refund_transaction_count")).longValue();
        return metrics(revenue, grossSales, refunds, money(row.get("discount")),
                tax, cost, taxAvailable, costAvailable, transactions, refundTransactions);
    }

    private static Map<String, BigDecimal> metrics(
            BigDecimal revenue,
            BigDecimal grossSales,
            BigDecimal refunds,
            BigDecimal discounts,
            BigDecimal tax,
            BigDecimal cost,
            boolean taxAvailable,
            boolean costAvailable,
            long transactions,
            long refundTransactions) {
        BigDecimal netSales = taxAvailable ? money(revenue.subtract(tax)) : null;
        BigDecimal grossProfit = costAvailable && taxAvailable
                ? money(netSales.subtract(cost)) : null;
        BigDecimal grossMargin = grossProfit != null && netSales.signum() > 0
                ? percentage(grossProfit.multiply(HUNDRED).divide(netSales, 6, RoundingMode.HALF_UP))
                : null;
        BigDecimal averageSale = transactions > 0
                ? money(grossSales.divide(BigDecimal.valueOf(transactions), 6, RoundingMode.HALF_UP))
                : null;

        Map<String, BigDecimal> values = new LinkedHashMap<>();
        values.put(REVENUE, revenue);
        values.put(NET_SALES, netSales);
        values.put(GROSS_SALES, grossSales);
        values.put(REFUNDS, refunds);
        values.put(DISCOUNTS, discounts);
        values.put(TAX, tax);
        values.put(COST, cost);
        values.put(GROSS_PROFIT, grossProfit);
        values.put(GROSS_MARGIN, grossMargin);
        values.put(TRANSACTIONS, count(transactions));
        values.put(AVERAGE_SALE, averageSale);
        values.put(REFUND_TRANSACTIONS, count(refundTransactions));
        return values;
    }

    /**
     * Change relative to the prior period. A zero or unavailable base has no
     * comparable percentage change and returns {@code null}.
     */
    public static BigDecimal changePct(BigDecimal current, BigDecimal previous) {
        if (current == null || previous == null || previous.signum() == 0) return null;
        return percentage(current.subtract(previous).multiply(HUNDRED)
                .divide(previous.abs(), 6, RoundingMode.HALF_UP));
    }

    private static BigDecimal count(Object value) {
        return decimal(value).setScale(0, RoundingMode.HALF_UP);
    }

    private static BigDecimal count(long value) {
        return BigDecimal.valueOf(value).setScale(0, RoundingMode.HALF_UP);
    }

    private static BigDecimal money(Object value) {
        return decimal(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal percentage(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) return BigDecimal.ZERO;
        if (value instanceof BigDecimal decimal) return decimal;
        if (value instanceof Number number) return new BigDecimal(number.toString());
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException ignored) {
            return BigDecimal.ZERO;
        }
    }
}
