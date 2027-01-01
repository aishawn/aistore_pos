package com.orithos.modules.analytics;

import java.util.List;

/**
 * Governed retail metric definitions for the analytics read API.
 *
 * <p>Values are derived from the outlet-scoped Orithos sale ledger. Definitions
 * live here so dashboards, reports and later AI tools refer to the same key,
 * label, unit and calculation instead of inventing their own field names.</p>
 */
public final class AnalyticsMetricCatalog {

    /** Version of the governed definitions below. Bump when a formula or meaning changes. */
    public static final String DEFINITION_VERSION = "1.0";

    public static final String REVENUE = "revenue";
    public static final String NET_SALES = "netSales";
    public static final String GROSS_SALES = "grossSales";
    public static final String REFUNDS = "refunds";
    public static final String DISCOUNTS = "discounts";
    public static final String TAX = "tax";
    public static final String COST = "cost";
    public static final String GROSS_PROFIT = "grossProfit";
    public static final String GROSS_MARGIN = "grossMargin";
    public static final String TRANSACTIONS = "transactions";
    public static final String AVERAGE_SALE = "averageSale";
    public static final String REFUND_TRANSACTIONS = "refundTransactions";

    public static final String UNIT_CURRENCY = "currency";
    public static final String UNIT_COUNT = "count";
    public static final String UNIT_PERCENT = "percent";

    public record MetricDefinition(
            String key,
            String definitionId,
            String label,
            String description,
            String unit,
            boolean costSensitive) {
    }

    public static final List<MetricDefinition> DEFINITIONS = List.of(
            new MetricDefinition(REVENUE, "sales.takings_including_gst", "Sales",
                    "Shelf sales including GST, after discounts and refunds as recorded on the sale ledger.",
                    UNIT_CURRENCY, false),
            new MetricDefinition(NET_SALES, "sales.net_excluding_gst", "Net sales (ex GST)",
                    "Sales including GST minus recorded GST. Not available while GST coverage is incomplete.",
                    UNIT_CURRENCY, false),
            new MetricDefinition(GROSS_SALES, "sales.gross_including_gst", "Gross sales",
                    "Positive non-refund item sales including GST.",
                    UNIT_CURRENCY, false),
            new MetricDefinition(REFUNDS, "sales.refunds_including_gst", "Refunds",
                    "Absolute value of refunded sales including GST.",
                    UNIT_CURRENCY, false),
            new MetricDefinition(DISCOUNTS, "sales.discounts", "Discounts",
                    "Recorded discounts on reportable sales.",
                    UNIT_CURRENCY, false),
            new MetricDefinition(TAX, "sales.gst", "GST",
                    "Recorded GST on reportable sales. Not available while GST coverage is incomplete.",
                    UNIT_CURRENCY, false),
            new MetricDefinition(COST, "profit.cost_of_goods", "Cost of goods",
                    "Recorded item cost for reportable sales. Not available while cost coverage is incomplete.",
                    UNIT_CURRENCY, true),
            new MetricDefinition(GROSS_PROFIT, "profit.gross_profit_excluding_gst", "Gross profit (ex GST)",
                    "Net sales excluding GST minus cost of goods. Not available while cost or GST coverage is incomplete.",
                    UNIT_CURRENCY, true),
            new MetricDefinition(GROSS_MARGIN, "profit.gross_margin_excluding_gst", "Gross margin (ex GST)",
                    "Gross profit divided by net sales excluding GST, expressed as a percentage. Not available while cost or GST coverage is incomplete or net sales are not positive.",
                    UNIT_PERCENT, true),
            new MetricDefinition(TRANSACTIONS, "sales.transaction_count", "Transactions",
                    "Count of positive non-refund sale transactions.",
                    UNIT_COUNT, false),
            new MetricDefinition(AVERAGE_SALE, "sales.average_sale_including_gst", "Average sale",
                    "Gross sales including GST divided by transactions.",
                    UNIT_CURRENCY, false),
            new MetricDefinition(REFUND_TRANSACTIONS, "sales.refund_transaction_count", "Refund transactions",
                    "Count of refund transactions.",
                    UNIT_COUNT, false));

    private AnalyticsMetricCatalog() {
    }
}
