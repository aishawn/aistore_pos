package com.orithos.modules.analytics;

import com.orithos.modules.report.ReportQueryService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tenant-scoped analytics queries. Scope is always supplied by the controller
 * from the authenticated principal; the caller cannot choose a vendor or outlet.
 */
@Service
public class AnalyticsQueryService {

    private static final int MAX_RANGE_DAYS = 366;

    private final ReportQueryService reportQuery;

    public AnalyticsQueryService(ReportQueryService reportQuery) {
        this.reportQuery = reportQuery;
    }

    public AnalyticsDtos.OverviewResponse overview(
            long vendorId, long outletId, LocalDate from, LocalDate to, boolean comparePrevious) {
        validateRange(from, to);
        Map<String, Object> current = reportQuery.nativeOverview(vendorId, outletId, from, to);

        LocalDate previousFrom = null;
        LocalDate previousTo = null;
        Map<String, Object> previous = null;
        if (comparePrevious) {
            long days = ChronoUnit.DAYS.between(from, to) + 1;
            previousTo = from.minusDays(1);
            previousFrom = previousTo.minusDays(days - 1);
            previous = reportQuery.nativeOverview(vendorId, outletId, previousFrom, previousTo);
        }

        String timezone = string(current.get("timezone"));
        if (timezone == null || timezone.isBlank()) timezone = reportQuery.zoneForVendor(vendorId).getId();
        String status = status(current);
        boolean costAvailable = Boolean.TRUE.equals(current.get("costAvailable"));
        boolean taxAvailable = Boolean.TRUE.equals(current.get("taxAvailable"));

        Map<String, BigDecimal> currentValues = AnalyticsMetricEngine.summary(current);
        Map<String, BigDecimal> previousValues = previous == null
                ? Map.of() : AnalyticsMetricEngine.summary(previous);
        List<AnalyticsDtos.MetricValue> metrics = new ArrayList<>();
        for (AnalyticsMetricCatalog.MetricDefinition definition : AnalyticsMetricCatalog.DEFINITIONS) {
            BigDecimal value = currentValues.get(definition.key());
            BigDecimal previousValue = previousValues.get(definition.key());
            boolean available = value != null;
            BigDecimal change = available
                    && !AnalyticsMetricCatalog.UNIT_PERCENT.equals(definition.unit())
                    ? AnalyticsMetricEngine.changePct(value, previousValue) : null;
            metrics.add(new AnalyticsDtos.MetricValue(
                    definition.key(),
                    definition.definitionId(),
                    AnalyticsMetricCatalog.DEFINITION_VERSION,
                    definition.label(),
                    definition.description(),
                    definition.unit(),
                    value,
                    previousValue,
                    change,
                    available,
                    available ? null : unavailableReason(definition.key())));
        }

        List<AnalyticsDtos.DailySeriesPoint> series = new ArrayList<>();
        Object daily = current.get("dailyTrend");
        if (daily instanceof List<?> rows) {
            for (Object item : rows) {
                if (!(item instanceof Map<?, ?> rawRow)) continue;
                Map<String, Object> row = new LinkedHashMap<>();
                rawRow.forEach((key, value) -> row.put(String.valueOf(key), value));
                series.add(new AnalyticsDtos.DailySeriesPoint(
                        string(row.get("date")), AnalyticsMetricEngine.day(row)));
            }
        }

        List<AnalyticsDtos.ProductRanking> products = new ArrayList<>();
        Object topProducts = current.get("topProducts");
        if (topProducts instanceof List<?> rows) {
            for (Object item : rows) {
                if (!(item instanceof Map<?, ?> rawRow)) continue;
                Map<String, Object> row = new LinkedHashMap<>();
                rawRow.forEach((key, value) -> row.put(String.valueOf(key), value));
                products.add(new AnalyticsDtos.ProductRanking(
                        number(row.get("id")).longValue(),
                        string(row.getOrDefault("name", "Unknown product")),
                        money(row.get("revenue")),
                        number(row.get("quantity"))));
            }
        }

        List<String> issues = new ArrayList<>();
        if ("no_data".equals(status)) issues.add("no_sales");
        if (!costAvailable) issues.add("cost_incomplete");
        if (!taxAvailable) issues.add("tax_incomplete");
        if ("incomplete".equals(status) && costAvailable && taxAvailable) {
            issues.add("sales_breakdown_incomplete");
        }

        return new AnalyticsDtos.OverviewResponse(
                AnalyticsDtos.SCHEMA_VERSION,
                UUID.randomUUID().toString(),
                new AnalyticsDtos.Scope(outletId),
                new AnalyticsDtos.Period(from.toString(), to.toString(), timezone, "AUD"),
                previousFrom == null ? null : new AnalyticsDtos.Comparison(
                        previousFrom.toString(), previousTo.toString()),
                List.copyOf(metrics),
                List.copyOf(series),
                List.copyOf(products),
                inventory(current),
                new AnalyticsDtos.DataQuality(status, costAvailable, taxAvailable, List.copyOf(issues)),
                instantString(current.get("dataAsOf")),
                Instant.now().toString());
    }

    /**
     * Same query and authenticated scope as {@link #overview}, projected into
     * the versioned metric result and insight-envelope contract for renderers.
     */
    public AnalyticsContracts.InsightEnvelopeV1 insightOverview(
            long vendorId, long outletId, LocalDate from, LocalDate to, boolean comparePrevious) {
        return AnalyticsInsightPresenter.from(overview(vendorId, outletId, from, to, comparePrevious));
    }

    private static void validateRange(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("from and to are required.");
        }
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) + 1 > MAX_RANGE_DAYS) {
            throw new IllegalArgumentException("Choose a valid range of up to 366 days.");
        }
    }

    private static AnalyticsDtos.InventorySnapshot inventory(Map<String, Object> payload) {
        boolean available = Boolean.TRUE.equals(payload.get("inventoryAvailable"));
        if (!available) {
            return new AnalyticsDtos.InventorySnapshot(false, null, null, null, null, null, null, "unavailable");
        }
        return new AnalyticsDtos.InventorySnapshot(
                true,
                nullableLong(payload.get("inventoryUnits")),
                nullableLong(payload.get("inventoryCaseLevel")),
                nullableLong(payload.get("inventoryItemLevel")),
                nullableLong(payload.get("inventorySkuCount")),
                nullableLong(payload.get("inventoryPositiveSkuCount")),
                nullableLong(payload.get("negativeStockProducts")),
                string(payload.getOrDefault("inventoryStatus", "complete")));
    }

    private static String status(Map<String, Object> payload) {
        String status = string(payload.get("reportDataStatus"));
        if ("available".equals(status) || "incomplete".equals(status) || "no_data".equals(status)) {
            return status;
        }
        boolean cost = Boolean.TRUE.equals(payload.get("costAvailable"));
        boolean tax = Boolean.TRUE.equals(payload.get("taxAvailable"));
        Object daily = payload.get("dailyTrend");
        if (!(daily instanceof List<?> rows) || rows.isEmpty()) return "no_data";
        return cost && tax ? "available" : "incomplete";
    }

    private static String unavailableReason(String key) {
        return switch (key) {
            case AnalyticsMetricCatalog.COST -> "Cost coverage is incomplete for this period.";
            case AnalyticsMetricCatalog.TAX, AnalyticsMetricCatalog.NET_SALES ->
                    "GST coverage is incomplete for this period.";
            case AnalyticsMetricCatalog.GROSS_PROFIT, AnalyticsMetricCatalog.GROSS_MARGIN ->
                    "Cost or GST coverage is incomplete for this period.";
            case AnalyticsMetricCatalog.AVERAGE_SALE -> "No transactions in this period.";
            default -> "Not available for this period.";
        };
    }

    private static BigDecimal money(Object value) {
        return number(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal number(Object value) {
        if (value == null) return BigDecimal.ZERO;
        if (value instanceof BigDecimal decimal) return decimal;
        if (value instanceof Number number) return new BigDecimal(number.toString());
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException ignored) {
            return BigDecimal.ZERO;
        }
    }

    private static Long nullableLong(Object value) {
        if (value == null) return null;
        return number(value).setScale(0, RoundingMode.HALF_UP).longValue();
    }

    private static String instantString(Object value) {
        if (value == null) return null;
        String raw = value.toString();
        try {
            return OffsetDateTime.parse(raw).toInstant().toString();
        } catch (DateTimeParseException ignored) {
            try {
                return Instant.parse(raw).toString();
            } catch (DateTimeParseException ignoredAgain) {
                return raw;
            }
        }
    }

    private static String string(Object value) {
        return value == null ? null : value.toString();
    }
}
