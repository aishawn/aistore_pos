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
    public static final String PRODUCT_RESULT_SCHEMA = "product_result_v1";
    public static final String DATA_QUALITY_RESULT_SCHEMA = "data_quality_result_v1";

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

    /**
     * Governed product profitability result. Store totals are the same
     * governed metrics as the overview; rankings only include inventory-
     * tracked products whose sale lines have both recorded cost and GST.
     */
    public record ProductResultV1(
            String schema,
            int schemaVersion,
            String queryId,
            AnalyticsDtos.Scope scope,
            AnalyticsDtos.Period period,
            List<AnalyticsDtos.MetricValue> metrics,
            List<ProductPerformance> topByProfit,
            List<ProductPerformance> topByMargin,
            List<ChartSpec> charts,
            ProductRankingQuality rankingQuality,
            List<String> limitations,
            String dataAsOf,
            String rankingDataAsOf,
            String generatedAt) {
    }

    /** One product's complete merchandise gross-profit result for the period. */
    public record ProductPerformance(
            long id,
            String name,
            BigDecimal unitsSold,
            BigDecimal netRevenueExGst,
            BigDecimal recordedCogs,
            BigDecimal grossProfit,
            BigDecimal grossMarginPct) {
    }

    /** Cost and GST line coverage of the product ranking candidate set. */
    public record ProductRankingQuality(
            boolean complete,
            long missingCostLines,
            long missingTaxLines,
            long totalLines) {
    }

    /**
     * Read-only audit of the exact sale lines that withhold product rankings.
     * The scope matches the product gross-profit candidate set: reportable
     * sales for inventory-tracked products with a resolved product identity.
     */
    public record DataQualityResultV1(
            String schema,
            int schemaVersion,
            String queryId,
            AnalyticsDtos.Scope scope,
            AnalyticsDtos.Period period,
            DataQualitySummary summary,
            DataQualityFilter filter,
            List<ProductDataGap> products,
            List<DataQualityLine> lines,
            DataQualityPage page,
            List<String> limitations,
            String dataAsOf,
            String generatedAt) {
    }

    /** Summary always describes the whole period scope, independent of list filters. */
    public record DataQualitySummary(
            boolean complete,
            long totalLines,
            long affectedLines,
            long missingCostLines,
            long missingTaxLines,
            long affectedProducts) {
    }

    public record DataQualityFilter(String issue, Long productId) {
    }

    /** One affected product. Amounts include only the lines matching the selected issue. */
    public record ProductDataGap(
            long productId,
            String name,
            long missingCostLines,
            long missingTaxLines,
            long affectedLines,
            BigDecimal affectedUnits,
            BigDecimal knownAffectedNetSalesExGst,
            BigDecimal knownAffectedTax,
            String firstBusinessDate,
            String lastBusinessDate) {
    }

    /** A single reportable sale line. No source ledger value is inferred or corrected. */
    public record DataQualityLine(
            long saleId,
            long saleItemId,
            long productId,
            String productName,
            String businessDate,
            BigDecimal quantity,
            BigDecimal lineTotal,
            BigDecimal recordedTax,
            BigDecimal recordedUnitCost,
            List<String> issues,
            String sourceSystem,
            String saleStatus,
            String invoiceId,
            String sourceReference) {
    }

    public record DataQualityPage(int page, int pageSize, long totalRows, boolean hasMore) {
    }

    private AnalyticsContracts() {
    }
}
