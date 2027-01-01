package com.orithos.modules.analytics;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.orithos.modules.analytics.AnalyticsMetricCatalog.*;

/**
 * Projects one governed overview query into the public metric result and
 * insight envelope. It never queries a database or invents a metric: every
 * number and observation is derived from the overview already calculated by
 * {@link AnalyticsQueryService}.
 */
public final class AnalyticsInsightPresenter {

    private static final String METRIC_QUERY_EVIDENCE = "metric_query";

    private AnalyticsInsightPresenter() {
    }

    public static AnalyticsContracts.InsightEnvelopeV1 from(AnalyticsDtos.OverviewResponse overview) {
        AnalyticsContracts.MetricResultV1 result = new AnalyticsContracts.MetricResultV1(
                AnalyticsContracts.METRIC_RESULT_SCHEMA,
                AnalyticsContracts.SCHEMA_VERSION,
                overview.queryId(),
                overview.scope(),
                overview.period(),
                overview.comparison(),
                overview.metrics(),
                overview.series(),
                overview.topProducts(),
                overview.inventory(),
                overview.dataQuality(),
                overview.dataAsOf(),
                overview.generatedAt());

        return new AnalyticsContracts.InsightEnvelopeV1(
                AnalyticsContracts.INSIGHT_ENVELOPE_SCHEMA,
                AnalyticsContracts.SCHEMA_VERSION,
                "Business overview",
                summary(overview),
                result,
                charts(overview),
                insights(overview),
                List.of(),
                evidence(overview),
                limitations(overview),
                new AnalyticsContracts.Generation("deterministic_server_metrics", null, null),
                overview.generatedAt());
    }

    private static String summary(AnalyticsDtos.OverviewResponse overview) {
        if ("no_data".equals(overview.dataQuality().status())) {
            return "No reportable sales were recorded for this period.";
        }
        return "Sales overview from " + overview.period().from() + " to " + overview.period().to()
                + " (" + overview.period().currency() + ").";
    }

    private static List<AnalyticsContracts.ChartSpec> charts(AnalyticsDtos.OverviewResponse overview) {
        List<AnalyticsContracts.ChartSpec> charts = new ArrayList<>();

        List<AnalyticsContracts.ChartSeries> trendSeries = List.of(
                new AnalyticsContracts.ChartSeries(REVENUE, "Sales (incl. GST)"),
                new AnalyticsContracts.ChartSeries(REFUNDS, "Refunds (incl. GST)"));
        List<AnalyticsContracts.ChartRow> trendRows = new ArrayList<>();
        for (AnalyticsDtos.DailySeriesPoint point : overview.series()) {
            Map<String, BigDecimal> values = new LinkedHashMap<>();
            values.put(REVENUE, point.values().get(REVENUE));
            values.put(REFUNDS, point.values().get(REFUNDS));
            trendRows.add(new AnalyticsContracts.ChartRow(
                    point.date(), point.date(), Collections.unmodifiableMap(values)));
        }
        charts.add(new AnalyticsContracts.ChartSpec(
                "daily-sales", AnalyticsContracts.CHART_LINE, "Daily sales and refunds",
                "date", UNIT_CURRENCY, trendSeries, List.copyOf(trendRows)));

        List<AnalyticsContracts.ChartRow> transactionRows = new ArrayList<>();
        for (AnalyticsDtos.DailySeriesPoint point : overview.series()) {
            Map<String, BigDecimal> values = new LinkedHashMap<>();
            values.put(TRANSACTIONS, point.values().get(TRANSACTIONS));
            transactionRows.add(new AnalyticsContracts.ChartRow(
                    point.date(), point.date(), Collections.unmodifiableMap(values)));
        }
        charts.add(new AnalyticsContracts.ChartSpec(
                "daily-transactions", AnalyticsContracts.CHART_BAR, "Daily transactions",
                "date", UNIT_COUNT,
                List.of(new AnalyticsContracts.ChartSeries(TRANSACTIONS, "Transactions")),
                List.copyOf(transactionRows)));

        if (!overview.topProducts().isEmpty()) {
            List<AnalyticsContracts.ChartRow> productRows = new ArrayList<>();
            for (AnalyticsDtos.ProductRanking product : overview.topProducts()) {
                Map<String, BigDecimal> values = new LinkedHashMap<>();
                values.put(REVENUE, product.revenue());
                productRows.add(new AnalyticsContracts.ChartRow(
                        String.valueOf(product.id()), product.name(), Collections.unmodifiableMap(values)));
            }
            charts.add(new AnalyticsContracts.ChartSpec(
                    "top-products", AnalyticsContracts.CHART_RANKING, "Top products by sales",
                    "product", UNIT_CURRENCY,
                    List.of(new AnalyticsContracts.ChartSeries(REVENUE, "Sales (incl. GST)")),
                    List.copyOf(productRows)));
        }
        return List.copyOf(charts);
    }

    private static List<AnalyticsContracts.Insight> insights(AnalyticsDtos.OverviewResponse overview) {
        List<AnalyticsContracts.Insight> insights = new ArrayList<>();
        if ("no_data".equals(overview.dataQuality().status())) {
            insights.add(new AnalyticsContracts.Insight(
                    "no-data", "data_quality",
                    "No reportable sales were recorded in this period.",
                    List.of(REVENUE), List.of(evidenceId(REVENUE))));
            return List.copyOf(insights);
        }

        AnalyticsDtos.MetricValue revenue = overview.metrics().stream()
                .filter(metric -> REVENUE.equals(metric.key()))
                .findFirst()
                .orElse(null);
        if (revenue != null && revenue.available() && revenue.previousValue() != null
                && revenue.changePct() != null) {
            BigDecimal change = revenue.changePct();
            String comparison;
            if (change.signum() > 0) {
                comparison = change.toPlainString() + "% higher than the previous period";
            } else if (change.signum() < 0) {
                comparison = change.abs().toPlainString() + "% lower than the previous period";
            } else {
                comparison = "unchanged compared with the previous period";
            }
            insights.add(new AnalyticsContracts.Insight(
                    "sales-comparison", "comparison",
                    "Sales including GST were " + comparison + ".",
                    List.of(REVENUE), List.of(evidenceId(REVENUE))));
        }
        return List.copyOf(insights);
    }

    private static List<AnalyticsContracts.Evidence> evidence(AnalyticsDtos.OverviewResponse overview) {
        List<AnalyticsContracts.Evidence> evidence = new ArrayList<>();
        for (AnalyticsDtos.MetricValue metric : overview.metrics()) {
            evidence.add(new AnalyticsContracts.Evidence(
                    evidenceId(metric.key()),
                    METRIC_QUERY_EVIDENCE,
                    overview.queryId(),
                    metric.key(),
                    metric.definitionId(),
                    metric.definitionVersion(),
                    overview.period().from(),
                    overview.period().to(),
                    overview.dataAsOf()));
        }
        return List.copyOf(evidence);
    }

    private static List<String> limitations(AnalyticsDtos.OverviewResponse overview) {
        Set<String> limitations = new LinkedHashSet<>();
        for (AnalyticsDtos.MetricValue metric : overview.metrics()) {
            if (!metric.available() && metric.unavailableReason() != null) {
                limitations.add(metric.unavailableReason());
            }
        }
        if ("no_data".equals(overview.dataQuality().status())) {
            limitations.add("No reportable sales were recorded for this period.");
        } else if ("incomplete".equals(overview.dataQuality().status())
                && overview.dataQuality().issues().contains("sales_breakdown_incomplete")) {
            limitations.add("The sales breakdown is incomplete for this period.");
        }
        if (!overview.inventory().available()) {
            limitations.add("The inventory snapshot is unavailable for this period.");
        }
        return List.copyOf(limitations);
    }

    private static String evidenceId(String metricKey) {
        return "metric:" + metricKey;
    }
}
