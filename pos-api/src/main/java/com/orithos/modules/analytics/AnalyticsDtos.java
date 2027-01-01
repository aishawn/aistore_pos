package com.orithos.modules.analytics;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Public response contract for the tenant-scoped analytics read API. */
public final class AnalyticsDtos {

    public static final int SCHEMA_VERSION = 1;

    public record OverviewResponse(
            int schemaVersion,
            String queryId,
            Scope scope,
            Period period,
            Comparison comparison,
            List<MetricValue> metrics,
            List<DailySeriesPoint> series,
            List<ProductRanking> topProducts,
            InventorySnapshot inventory,
            DataQuality dataQuality,
            String dataAsOf,
            String generatedAt) {
    }

    public record Scope(long outletId) {
    }

    public record Period(String from, String to, String timezone, String currency) {
    }

    public record Comparison(String from, String to) {
    }

    public record MetricValue(
            String key,
            String definitionId,
            String definitionVersion,
            String label,
            String description,
            String unit,
            BigDecimal value,
            BigDecimal previousValue,
            BigDecimal changePct,
            boolean available,
            String unavailableReason) {
    }

    public record DailySeriesPoint(String date, Map<String, BigDecimal> values) {
    }

    public record ProductRanking(long id, String name, BigDecimal revenue, BigDecimal quantity) {
    }

    public record InventorySnapshot(
            boolean available,
            Long units,
            Long caseLevel,
            Long itemLevel,
            Long skuCount,
            Long positiveSkuCount,
            Long negativeStockProducts,
            String status) {
    }

    public record DataQuality(String status, boolean costAvailable, boolean taxAvailable, List<String> issues) {
    }

    private AnalyticsDtos() {
    }
}
