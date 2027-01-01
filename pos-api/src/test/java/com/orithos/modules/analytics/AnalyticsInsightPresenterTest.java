package com.orithos.modules.analytics;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnalyticsInsightPresenterTest {

    @Test
    void projectsOneGovernedQueryIntoVersionedResultChartsAndTraceableEvidence() {
        AnalyticsDtos.MetricValue revenue = metric(
                "revenue", "sales.takings_including_gst", "1100.00", "1000.00", "10.00", true, null);
        AnalyticsDtos.MetricValue grossProfit = metric(
                "grossProfit", "profit.gross_profit_excluding_gst", null, "500.00", null, false,
                "Cost or GST coverage is incomplete for this period.");
        AnalyticsDtos.MetricValue margin = metric(
                "grossMargin", "profit.gross_margin_excluding_gst", null, "50.00", null, false,
                "Cost or GST coverage is incomplete for this period.");
        AnalyticsDtos.OverviewResponse overview = new AnalyticsDtos.OverviewResponse(
                1,
                "query-1",
                new AnalyticsDtos.Scope(70L),
                new AnalyticsDtos.Period("2027-01-01", "2027-01-07", "Australia/Melbourne", "AUD"),
                new AnalyticsDtos.Comparison("2026-12-25", "2026-12-31"),
                List.of(revenue, grossProfit, margin),
                List.of(new AnalyticsDtos.DailySeriesPoint("2027-01-01",
                        Map.of("revenue", new BigDecimal("1100.00"),
                                "refunds", BigDecimal.ZERO,
                                "transactions", BigDecimal.TEN))),
                List.of(new AnalyticsDtos.ProductRanking(5L, "Product", new BigDecimal("1100.00"),
                        new BigDecimal("2"))),
                new AnalyticsDtos.InventorySnapshot(true, 12L, 1L, 2L, 3L, 3L, 0L, "complete"),
                new AnalyticsDtos.DataQuality("incomplete", false, true, List.of("cost_incomplete")),
                "2027-01-01T00:00:00Z",
                "2027-01-01T00:01:00Z");

        AnalyticsContracts.InsightEnvelopeV1 envelope = AnalyticsInsightPresenter.from(overview);

        assertEquals("insight_envelope_v1", envelope.schema());
        assertEquals(1, envelope.schemaVersion());
        assertEquals("metric_result_v1", envelope.result().schema());
        assertEquals("query-1", envelope.result().queryId());
        assertEquals(List.of(revenue, grossProfit, margin), envelope.result().metrics());
        assertEquals("2027-01-01T00:01:00Z", envelope.generatedAt());
        assertEquals("deterministic_server_metrics", envelope.generation().source());
        assertNull(envelope.generation().modelVersion());
        assertNull(envelope.generation().promptVersion());
        assertTrue(envelope.recommendations().isEmpty());

        assertFalse(envelope.charts().isEmpty());
        assertTrue(envelope.charts().stream()
                .allMatch(chart -> AnalyticsContracts.CHART_TYPES.contains(chart.type())));
        AnalyticsContracts.ChartSpec trend = envelope.charts().stream()
                .filter(chart -> "daily-sales".equals(chart.id())).findFirst().orElseThrow();
        assertEquals(List.of("revenue", "refunds"),
                trend.series().stream().map(AnalyticsContracts.ChartSeries::key).toList());
        assertEquals(new BigDecimal("1100.00"), trend.rows().get(0).values().get("revenue"));
        assertEquals(BigDecimal.ZERO, trend.rows().get(0).values().get("refunds"));

        assertEquals(3, envelope.evidence().size());
        AnalyticsContracts.Evidence revenueEvidence = envelope.evidence().stream()
                .filter(item -> "revenue".equals(item.metricKey())).findFirst().orElseThrow();
        assertEquals("metric_query", revenueEvidence.type());
        assertEquals("query-1", revenueEvidence.queryId());
        assertEquals("sales.takings_including_gst", revenueEvidence.metricId());
        assertEquals("1.0", revenueEvidence.definitionVersion());
        assertEquals("2027-01-01", revenueEvidence.from());
        assertEquals("2027-01-07", revenueEvidence.to());

        AnalyticsContracts.Insight comparison = envelope.insights().stream()
                .filter(item -> "sales-comparison".equals(item.id())).findFirst().orElseThrow();
        assertEquals("comparison", comparison.kind());
        assertEquals("Sales including GST were 10.00% higher than the previous period.", comparison.text());
        assertEquals(List.of("revenue"), comparison.metricKeys());
        assertEquals(List.of("metric:revenue"), comparison.evidenceIds());
        assertTrue(envelope.limitations().contains("Cost or GST coverage is incomplete for this period."));
    }

    @Test
    void noDataProducesAnExplicitObservationWithoutInventedNumbersOrRecommendations() {
        AnalyticsDtos.OverviewResponse overview = new AnalyticsDtos.OverviewResponse(
                1, "query-empty", new AnalyticsDtos.Scope(70L),
                new AnalyticsDtos.Period("2027-01-01", "2027-01-01", "Australia/Melbourne", "AUD"),
                null, List.of(), List.of(), List.of(),
                new AnalyticsDtos.InventorySnapshot(false, null, null, null, null, null, null, "unavailable"),
                new AnalyticsDtos.DataQuality("no_data", false, false, List.of("no_sales", "cost_incomplete")),
                null, "2027-01-02T00:00:00Z");

        AnalyticsContracts.InsightEnvelopeV1 envelope = AnalyticsInsightPresenter.from(overview);

        assertEquals("No reportable sales were recorded for this period.", envelope.summary());
        assertEquals("data_quality", envelope.insights().get(0).kind());
        assertTrue(envelope.recommendations().isEmpty());
        assertTrue(envelope.limitations().contains("No reportable sales were recorded for this period."));
        assertTrue(envelope.limitations().contains("The inventory snapshot is unavailable for this period."));
        assertTrue(envelope.evidence().isEmpty());
        assertEquals(2, envelope.charts().size());
        assertTrue(envelope.charts().stream().allMatch(chart -> chart.rows().isEmpty()));
    }

    private static AnalyticsDtos.MetricValue metric(
            String key, String definitionId, String value, String previous, String change,
            boolean available, String reason) {
        return new AnalyticsDtos.MetricValue(
                key, definitionId, "1.0", key, key, "currency",
                value == null ? null : new BigDecimal(value),
                previous == null ? null : new BigDecimal(previous),
                change == null ? null : new BigDecimal(change),
                available, reason);
    }
}
