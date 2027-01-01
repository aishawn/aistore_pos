package com.orithos.modules.analytics;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Versioned contracts shared by governed analytics results, renderers and
 * (later) AI explanations. Charts are declarative data only: there is no
 * executable option, SQL, HTML or JavaScript field in this contract.
 */
public final class AnalyticsContracts {

    public static final int SCHEMA_VERSION = 1;
    public static final String METRIC_RESULT_SCHEMA = "metric_result_v1";
    public static final String INSIGHT_ENVELOPE_SCHEMA = "insight_envelope_v1";

    public static final String CHART_LINE = "line";
    public static final String CHART_BAR = "bar";
    public static final String CHART_STACKED_BAR = "stacked_bar";
    public static final String CHART_RANKING = "ranking";
    public static final String CHART_TABLE = "table";

    public static final List<String> CHART_TYPES = List.of(
            CHART_LINE, CHART_BAR, CHART_STACKED_BAR, CHART_RANKING, CHART_TABLE);

    public record MetricResultV1(
            String schema,
            int schemaVersion,
            String queryId,
            AnalyticsDtos.Scope scope,
            AnalyticsDtos.Period period,
            AnalyticsDtos.Comparison comparison,
            List<AnalyticsDtos.MetricValue> metrics,
            List<AnalyticsDtos.DailySeriesPoint> series,
            List<AnalyticsDtos.ProductRanking> topProducts,
            AnalyticsDtos.InventorySnapshot inventory,
            AnalyticsDtos.DataQuality dataQuality,
            String dataAsOf,
            String generatedAt) {
    }

    public record InsightEnvelopeV1(
            String schema,
            int schemaVersion,
            String title,
            String summary,
            MetricResultV1 result,
            List<ChartSpec> charts,
            List<Insight> insights,
            List<Recommendation> recommendations,
            List<Evidence> evidence,
            List<String> limitations,
            Generation generation,
            String generatedAt) {
    }

    /**
     * A chart contains only a type from {@link #CHART_TYPES}, a unit, series
     * metadata and category rows. Units are one of the metric catalog units.
     */
    public record ChartSpec(
            String id,
            String type,
            String title,
            String dimension,
            String unit,
            List<ChartSeries> series,
            List<ChartRow> rows) {
    }

    public record ChartSeries(String key, String label) {
    }

    public record ChartRow(String key, String label, Map<String, BigDecimal> values) {
    }

    /** Every insight names the governed metrics and evidence records it relies on. */
    public record Insight(
            String id,
            String kind,
            String text,
            List<String> metricKeys,
            List<String> evidenceIds) {
    }

    /**
     * A future AI recommendation must carry its rationale, constraints and the
     * human-confirmation requirement. No numeric, uncalibrated confidence is emitted.
     */
    public record Recommendation(
            String id,
            String action,
            String rationale,
            List<String> constraints,
            boolean requiresHumanConfirmation) {
    }

    /** Traceability record for one governed metric value in the query result. */
    public record Evidence(
            String id,
            String type,
            String queryId,
            String metricKey,
            String metricId,
            String definitionVersion,
            String from,
            String to,
            String dataAsOf) {
    }

    /** AI/provenance metadata. Model and prompt versions stay null for deterministic output. */
    public record Generation(String source, String modelVersion, String promptVersion) {
    }

    /** Store options the current analytics user is allowed to scope a report to. */
    public record OutletOption(long id, String name) {
    }

    private AnalyticsContracts() {
    }
}
