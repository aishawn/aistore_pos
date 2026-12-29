package com.orithos.modules.ai.forecast;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.report.TenantContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
public class ForecastService {
    private static final int MAX_FORECAST_REQUEST_BYTES = 12 * 1024 * 1024;
    // Mirrors the deployed retail-platform forecast policy. The legacy
    // /api/ai/forecast/sales endpoint otherwise leaves model choice to the
    // provider's flat two-stage fallback, which under-uses the certified
    // segment models already available there.
    private static final double BEST_SELLER_MIN_DAILY_UNITS = 1.0;
    private static final double INTERMITTENT_MAX_OCCURRENCE_RATE = 0.30;
    private static final int SEGMENT_MIN_HISTORY_DAYS = 28;
    // The certified evaluation classifies on the latest eight weeks and fits
    // the occurrence baseline on that same window. Best sellers keep the full
    // year for their weekday profile. These must stay aligned with
    // ForecastPolicy in the retail platform.
    private static final int SEGMENT_CLASSIFICATION_DAYS = 56;
    private static final int SEGMENT_MODEL_HISTORY_DAYS = 56;
    private static final int SEASONAL_SHIFT_DAYS = 364;
    private static final double SEASONAL_FACTOR_MIN = 0.75;
    private static final double SEASONAL_FACTOR_MAX = 1.35;
    // A zero end-of-day snapshot is a stockout proxy only for products that
    // recently sold. Partial capture coverage is labelled in the payload; a
    // series with no verified snapshot history gets no censoring flags rather
    // than a fabricated all-false availability record.
    private static final int STOCKOUT_LOOKBACK_DAYS = 90;
    // Advisory forecasts may use partial native snapshots once there are two
    // weeks of complete captures. Automatic replenishment still requires the
    // longer production acceptance window.
    private static final int STOCKOUT_MIN_COMPLETE_DAYS = 14;
    private static final String STOCKOUT_QUALITY_PARTIAL = "PARTIAL_NATIVE_DAILY_SNAPSHOTS";
    private static final String STOCKOUT_QUALITY_INSUFFICIENT = "INSUFFICIENT_NATIVE_DAILY_SNAPSHOTS";
    private static final String STOCKOUT_SOURCE_SHOPFRONT = "SHOPFRONT_INVENTORY_AT_DATE";
    private static final Logger log = LoggerFactory.getLogger(ForecastService.class);
    private final JdbcTemplate jdbc;
    private final ForecastClient client;
    private final ObjectMapper mapper;
    private final boolean enabled;
    private final int maxHistoryDays;
    private final int maxProducts;
    private final BusinessTimezoneService businessTimezone;

    public ForecastService(JdbcTemplate jdbc, ForecastClient client, ObjectMapper mapper,
                           @Value("${app.ai.forecast.enabled:false}") boolean enabled,
                           @Value("${app.ai.forecast.max-history-days:365}") int maxHistoryDays,
                           @Value("${app.ai.forecast.max-products:500}") int maxProducts,
                           BusinessTimezoneService businessTimezone) {
        this.jdbc = jdbc; this.client = client; this.mapper = mapper; this.enabled = enabled;
        this.maxHistoryDays = Math.max(14, Math.min(maxHistoryDays, 730));
        this.maxProducts = Math.max(1, Math.min(maxProducts, 2000));
        this.businessTimezone = businessTimezone;
    }

    public ForecastDtos.Response forecast(TenantContext tenant, int horizonDays) {
        if (!enabled) throw new BusinessException(50332, "AI forecast is disabled.");
        long startedAt = System.nanoTime();
        int horizon = Math.max(1, Math.min(horizonDays, 90));
        LocalDate forecastStartDate = businessTimezone.today(tenant.vendorId());
        // The best-seller weekday profile uses the configured year, while the
        // year-over-year cohort factor needs one extra horizon on both sides of
        // the same calendar period. Load both so the live path can apply the
        // same factor as the certified retail-platform evaluation.
        int historyLoadDays = Math.max(maxHistoryDays, 2 * horizon + SEASONAL_SHIFT_DAYS);
        List<ForecastDtos.Series> series = new ArrayList<>();
        Map<Long, List<Daily>> grouped = new LinkedHashMap<>();
        jdbc.query("""
                SELECT si.product_id,
                       COALESCE(s.business_date, s.local_sold_at::date) AS business_date,
                       SUM(si.quantity) AS units_sold
                FROM sale s
                JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                JOIN product p ON p.id = si.product_id AND p.outlet_id = s.outlet_id AND p.deleted_at IS NULL
                WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.refund_reason IS NULL
                  AND s.linked_sale_id IS NULL AND COALESCE(s.total_price, 0) >= 0
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                  AND COALESCE(s.business_date, s.local_sold_at::date)
                      >= (CURRENT_TIMESTAMP AT TIME ZONE ?)::date - ?
                GROUP BY si.product_id, COALESCE(s.business_date, s.local_sold_at::date)
                ORDER BY si.product_id, business_date
                """, (org.springframework.jdbc.core.RowCallbackHandler) rs -> grouped.computeIfAbsent(rs.getLong("product_id"), ignored -> new ArrayList<>())
                .add(new Daily(rs.getDate("business_date").toLocalDate(), rs.getDouble("units_sold"), false)),
                tenant.vendorId(), tenant.requireOutletId(), businessTimezone.zoneForVendor(tenant.vendorId()).getId(),
                historyLoadDays);
        log.info("AI forecast history loaded vendorId={} outletId={} products={} elapsedMs={}",
                tenant.vendorId(), tenant.requireOutletId(), grouped.size(), elapsedMs(startedAt));
        Set<LocalDate> tradingClosures = tradingClosures(tenant,
                forecastStartDate.minusDays(historyLoadDays + horizon + 1L),
                forecastStartDate.plusDays(horizon + 1L));
        int shopfrontStockoutDays = shopfrontStockoutDays(tenant);
        boolean useShopfrontStockouts = shopfrontStockoutDays >= STOCKOUT_MIN_COMPLETE_DAYS;
        int completeSnapshotDays = useShopfrontStockouts ? 0 : completeSnapshotDays(tenant);
        boolean stockoutHistoryUsable = useShopfrontStockouts
                || completeSnapshotDays >= STOCKOUT_MIN_COMPLETE_DAYS;
        Map<Long, Set<LocalDate>> knownZeroStockDays = useShopfrontStockouts
                ? shopfrontKnownZeroStockDays(tenant)
                : stockoutHistoryUsable ? knownZeroStockDays(tenant) : Map.of();
        String stockoutDataQuality = useShopfrontStockouts
                ? STOCKOUT_SOURCE_SHOPFRONT
                : stockoutHistoryUsable ? STOCKOUT_QUALITY_PARTIAL : STOCKOUT_QUALITY_INSUFFICIENT;
        Map<Long, Map<LocalDate, Double>> historyByProduct = new LinkedHashMap<>();
        List<PreparedSeries> prepared = new ArrayList<>();
        LocalDate recentStart = forecastStartDate.minusDays(SEGMENT_CLASSIFICATION_DAYS - 1L);
        for (Map.Entry<Long, List<Daily>> entry : grouped.entrySet()) {
            if (entry.getValue().size() < 2) continue;
            Map<LocalDate, Double> byDate = new HashMap<>();
            for (Daily daily : entry.getValue()) byDate.put(daily.date(), daily.units());
            historyByProduct.put(entry.getKey(), byDate);
            List<Double> recentUnits = dailyUnits(byDate, recentStart, forecastStartDate);
            prepared.add(new PreparedSeries(entry.getKey(), byDate, segmentModel(recentUnits)));
        }
        Set<Long> bestSellers = prepared.stream()
                .filter(item -> "seasonal_naive_ew_v1".equals(item.segment()))
                .map(PreparedSeries::productId)
                .collect(java.util.stream.Collectors.toSet());
        double bestSellerFactor = bestSellers.isEmpty()
                ? 1.0
                : seasonalFactor(historyByProduct, bestSellers, forecastStartDate, horizon);
        for (PreparedSeries item : prepared) {
            boolean bestSeller = bestSellers.contains(item.productId());
            int modelHistoryDays = bestSeller ? maxHistoryDays : SEGMENT_MODEL_HISTORY_DAYS;
            LocalDate start = forecastStartDate.minusDays(modelHistoryDays - 1L);
            List<LocalDate> dates = dailyDates(start, forecastStartDate);
            List<Double> units = dailyUnits(item.byDate(), start, forecastStartDate);
            List<Boolean> stockoutFlags = stockoutHistoryUsable
                    ? stockoutFlags(dates, knownZeroStockDays.getOrDefault(item.productId(), Set.of()))
                    : List.of();
            List<Boolean> closedFlags = dates.stream().map(tradingClosures::contains).toList();
            series.add(new ForecastDtos.Series(item.productId(), dates, units, stockoutFlags,
                    closedFlags, item.segment(), stockoutDataQuality, bestSeller ? bestSellerFactor : 1.0));
        }
        if (series.isEmpty()) throw new BusinessException(40431, "No valid daily sales history is available.");
        String sourceVersion = loadSourceVersion(tenant);
        requireVerifiedSourceVersion(sourceVersion);
        Set<Long> expectedProducts = new HashSet<>();
        series.forEach(item -> expectedProducts.add(item.productId()));
        List<ForecastDtos.Item> items = new ArrayList<>();
        ForecastDtos.Response firstBatch = null;
        List<List<ForecastDtos.Series>> requestBatches = requestBatches(
                series, tenant, horizon, sourceVersion, forecastStartDate);
        ExecutorService executor = Executors.newFixedThreadPool(Math.min(4, requestBatches.size()));
        try {
            List<Future<ForecastDtos.Response>> responses = new ArrayList<>();
            for (List<ForecastDtos.Series> batch : requestBatches) {
                responses.add(executor.submit(() -> client.forecast(new ForecastDtos.Request(
                        tenant.vendorId(), tenant.requireOutletId(), horizon, sourceVersion, forecastStartDate, batch))));
            }
            for (int index = 0; index < requestBatches.size(); index++) {
                List<ForecastDtos.Series> batch = requestBatches.get(index);
                ForecastDtos.Response batchResponse;
                try {
                    batchResponse = responses.get(index).get(120, TimeUnit.SECONDS);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    log.warn("AI forecast batch interrupted vendorId={} outletId={} batch={} of {} products={} elapsedMs={}",
                            tenant.vendorId(), tenant.requireOutletId(), index + 1, requestBatches.size(), batch.size(), elapsedMs(startedAt));
                    throw new BusinessException(50331, "Forecast service was interrupted.");
                } catch (ExecutionException | TimeoutException error) {
                    Throwable cause = error instanceof ExecutionException && error.getCause() != null
                            ? error.getCause() : error;
                    log.warn("AI forecast batch failed vendorId={} outletId={} batch={} of {} products={} causeType={} elapsedMs={}",
                            tenant.vendorId(), tenant.requireOutletId(), index + 1, requestBatches.size(), batch.size(),
                            cause.getClass().getSimpleName(), elapsedMs(startedAt));
                    throw new BusinessException(50331, "Forecast service is temporarily unavailable.");
                }
                log.info("AI forecast batch completed vendorId={} outletId={} batch={} of {} products={} elapsedMs={}",
                        tenant.vendorId(), tenant.requireOutletId(), index + 1, requestBatches.size(), batch.size(), elapsedMs(startedAt));
                validateBatchCoverage(batch, batchResponse);
                if (firstBatch == null) firstBatch = batchResponse;
                items.addAll(batchResponse.items());
            }
        } finally {
            executor.shutdownNow();
        }
        items = applyTradingClosures(items, tradingClosures);
        ForecastDtos.Response response = new ForecastDtos.Response(firstBatch.model(), firstBatch.modelVersion(),
                sourceVersion, horizon, items);
        if (items.size() != expectedProducts.size()
                || items.stream().map(ForecastDtos.Item::productId).distinct().count() != expectedProducts.size()) {
            throw new BusinessException(50331, "Forecast results do not cover the requested products.");
        }
        persistSnapshot(tenant, response);
        log.info("AI forecast completed vendorId={} outletId={} products={} elapsedMs={}",
                tenant.vendorId(), tenant.requireOutletId(), items.size(), elapsedMs(startedAt));
        return response;
    }

    /**
     * Observed daily sales for one product over the recent history window.
     *
     * <p>This deliberately does not call the forecast client. A product detail
     * is opened after the store plan has already produced the forecast; this
     * method only reuses the same sales/stockout/closure inputs so the chart's
     * history is comparable with the plan's forecast. Today is retained as an
     * in-progress observation and is never reported as a completed day.
     */
    public ForecastDtos.History history(TenantContext tenant, long productId, int historyDays) {
        int days = Math.max(1, Math.min(historyDays, maxHistoryDays));
        var zone = businessTimezone.zoneForVendor(tenant.vendorId());
        LocalDate today = businessTimezone.today(tenant.vendorId());
        LocalDate start = today.minusDays(days - 1L);
        Map<LocalDate, Double> byDate = new HashMap<>();
        jdbc.query("""
                SELECT COALESCE(s.business_date, s.local_sold_at::date) AS business_date,
                       SUM(si.quantity) AS units_sold
                FROM sale s
                JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                JOIN product p ON p.id = si.product_id AND p.outlet_id = s.outlet_id AND p.deleted_at IS NULL
                WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.refund_reason IS NULL
                  AND s.linked_sale_id IS NULL AND COALESCE(s.total_price, 0) >= 0
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                  AND si.product_id = ?
                  AND COALESCE(s.business_date, s.local_sold_at::date) >= ?
                  AND COALESCE(s.business_date, s.local_sold_at::date) <= ?
                GROUP BY 1
                ORDER BY 1
                """, (org.springframework.jdbc.core.RowCallbackHandler) rs ->
                        byDate.put(rs.getDate("business_date").toLocalDate(), rs.getDouble("units_sold")),
                tenant.vendorId(), tenant.requireOutletId(), productId, start, today);
        List<LocalDate> dates = dailyDates(start, today);
        List<Double> units = dailyUnits(byDate, start, today);
        int shopfrontStockoutDays = shopfrontStockoutDays(tenant);
        boolean useShopfrontStockouts = shopfrontStockoutDays >= STOCKOUT_MIN_COMPLETE_DAYS;
        int completeSnapshotDays = useShopfrontStockouts ? 0 : completeSnapshotDays(tenant);
        boolean stockoutHistoryUsable = useShopfrontStockouts
                || completeSnapshotDays >= STOCKOUT_MIN_COMPLETE_DAYS;
        Set<LocalDate> zeroStockDays = useShopfrontStockouts
                ? shopfrontKnownZeroStockDays(tenant).getOrDefault(productId, Set.of())
                : stockoutHistoryUsable ? knownZeroStockDays(tenant).getOrDefault(productId, Set.of()) : Set.of();
        String stockoutDataQuality = useShopfrontStockouts
                ? STOCKOUT_SOURCE_SHOPFRONT
                : stockoutHistoryUsable ? STOCKOUT_QUALITY_PARTIAL : STOCKOUT_QUALITY_INSUFFICIENT;
        Set<LocalDate> closedDays = tradingClosures(tenant, start, today);
        List<ForecastDtos.HistoryPoint> points = new ArrayList<>(dates.size());
        for (int index = 0; index < dates.size(); index++) {
            LocalDate day = dates.get(index);
            points.add(new ForecastDtos.HistoryPoint(day, units.get(index), !day.equals(today),
                    stockoutHistoryUsable && zeroStockDays.contains(day), closedDays.contains(day)));
        }
        return new ForecastDtos.History(start, today, today.minusDays(1), zone.getId(),
                stockoutDataQuality, points);
    }

    /** Trading-calendar closures used when a detail response labels forecast days. */
    public Set<LocalDate> tradingClosureDates(TenantContext tenant, LocalDate from, LocalDate to) {
        return tradingClosures(tenant, from, to);
    }

    public ForecastDtos.RevenueResponse revenueForecast(TenantContext tenant, int horizonDays) {
        if (!enabled) throw new BusinessException(50332, "AI forecast is disabled.");
        int horizon = Math.max(1, Math.min(horizonDays, 90));
        LocalDate today = businessTimezone.today(tenant.vendorId());
        Map<LocalDate, Double> revenueByDate = new HashMap<>();
        jdbc.query("""
                SELECT COALESCE(s.business_date, s.local_sold_at::date) AS business_date,
                       SUM(si.total_price - COALESCE(si.tax, 0))::double precision AS net_revenue
                FROM sale s
                JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.refund_reason IS NULL
                  AND s.linked_sale_id IS NULL AND COALESCE(s.total_price, 0) >= 0
                  AND COALESCE(s.business_date, s.local_sold_at::date)
                      >= (CURRENT_TIMESTAMP AT TIME ZONE ?)::date - ?
                GROUP BY 1
                ORDER BY 1
                """, rs -> {
                    revenueByDate.put(rs.getDate("business_date").toLocalDate(),
                            Math.max(0d, rs.getDouble("net_revenue")));
                },
                tenant.vendorId(), tenant.requireOutletId(),
                businessTimezone.zoneForVendor(tenant.vendorId()).getId(), maxHistoryDays);
        if (revenueByDate.isEmpty()) {
            throw new BusinessException(40431, "No valid daily net revenue history is available.");
        }
        LocalDate end = revenueByDate.keySet().stream().max(LocalDate::compareTo).orElseThrow();
        LocalDate start = end.minusDays(maxHistoryDays - 1L);
        List<LocalDate> dates = new ArrayList<>();
        List<Double> revenue = new ArrayList<>();
        for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
            dates.add(day);
            revenue.add(revenueByDate.getOrDefault(day, 0d));
        }
        Set<LocalDate> tradingClosures = tradingClosures(tenant,
                today.minusDays(maxHistoryDays + horizon + 1L), today.plusDays(horizon + 1L));
        List<Boolean> closedFlags = dates.stream().map(tradingClosures::contains).toList();
        String sourceVersion = loadSourceVersion(tenant);
        requireVerifiedSourceVersion(sourceVersion);
        ForecastDtos.Response response = client.forecast(new ForecastDtos.Request(
                tenant.vendorId(), tenant.requireOutletId(), horizon, sourceVersion, today,
                List.of(new ForecastDtos.Series(
                        tenant.requireOutletId(), dates, revenue, List.of(), closedFlags,
                        "seasonal_naive_v1", null))));
        if (response == null || response.items() == null || response.items().size() != 1) {
            throw new BusinessException(50331, "Forecast service returned an incomplete revenue forecast.");
        }
        List<ForecastDtos.Item> revenueItems = applyTradingClosures(response.items(), tradingClosures);
        response = new ForecastDtos.Response(response.model(), response.modelVersion(),
                response.sourceVersion(), response.horizonDays(), revenueItems);
        ForecastDtos.Item item = revenueItems.getFirst();
        if (item == null || item.productId() != tenant.requireOutletId() || item.forecast() == null
                || item.forecast().size() != horizon) {
            throw new BusinessException(50331, "Forecast service returned an invalid revenue forecast.");
        }
        for (int index = 0; index < item.forecast().size(); index++) {
            ForecastDtos.Point point = item.forecast().get(index);
            if (point == null || point.p50() < 0d || point.p80() < 0d || point.p90() < 0d
                    || !today.plusDays(index + 1L).equals(point.date())) {
                throw new BusinessException(50331, "Forecast service returned an invalid revenue forecast.");
            }
        }
        persistRevenueSnapshot(tenant, response, item.model());
        return new ForecastDtos.RevenueResponse(
                item.model(), response.modelVersion(), response.sourceVersion(), "NET_REVENUE_EX_GST",
                horizon, item.forecast(), item.dataQuality(), item.confidence(),
                item.selectionStatus(), item.selectionMetric());
    }

    private String loadSourceVersion(TenantContext tenant) {
        return jdbc.query("""
                SELECT MAX(s.updated_at)::text FROM sale s
                JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.refund_reason IS NULL
                  AND s.linked_sale_id IS NULL AND COALESCE(s.total_price, 0) >= 0
                """, rs -> {
                    if (!rs.next()) return "unknown";
                    String updatedAt = rs.getString(1);
                    return updatedAt == null || updatedAt.isBlank() ? "unknown" : "orithos-ledger-" + updatedAt;
                },
                tenant.vendorId(), tenant.requireOutletId());
    }

    static void requireVerifiedSourceVersion(String sourceVersion) {
        if (sourceVersion == null || !sourceVersion.startsWith("orithos-ledger-")) {
            throw new BusinessException(40431,
                    "Orithos does not have verified completed sales history for this store.");
        }
    }

    static String segmentModel(List<Double> units) {
        if (units == null || units.size() < SEGMENT_MIN_HISTORY_DAYS) return null;
        int start = Math.max(0, units.size() - SEGMENT_CLASSIFICATION_DAYS);
        int observed = units.size() - start;
        double daily = 0d;
        int soldDays = 0;
        for (int index = start; index < units.size(); index++) {
            Double value = units.get(index);
            double clean = value == null ? 0d : Math.max(0d, value);
            daily += clean;
            if (clean > 0d) soldDays++;
        }
        if (soldDays == 0) return null;
        daily /= observed;
        double occurrence = (double) soldDays / observed;
        if (daily >= BEST_SELLER_MIN_DAILY_UNITS) return "seasonal_naive_ew_v1";
        if (occurrence < INTERMITTENT_MAX_OCCURRENCE_RATE) return "recency_weighted_mean_v1";
        return "two_stage_occurrence_v1";
    }

    static List<LocalDate> dailyDates(LocalDate start, LocalDate end) {
        List<LocalDate> dates = new ArrayList<>();
        for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
            dates.add(day);
        }
        return dates;
    }

    static List<Double> dailyUnits(Map<LocalDate, Double> unitsByDate, LocalDate start, LocalDate end) {
        List<Double> units = new ArrayList<>();
        for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
            units.add(Math.max(0d, unitsByDate.getOrDefault(day, 0d)));
        }
        return units;
    }

    static double seasonalFactor(Map<Long, Map<LocalDate, Double>> historyByProduct,
                                 Set<Long> cohort, LocalDate origin, int horizon) {
        if (cohort.isEmpty()) return 1.0;
        LocalDate previousStart = origin.minusDays(horizon - 1L + SEASONAL_SHIFT_DAYS);
        LocalDate previousEnd = origin.minusDays(SEASONAL_SHIFT_DAYS);
        LocalDate futureStart = origin.plusDays(1L - SEASONAL_SHIFT_DAYS);
        LocalDate futureEnd = origin.plusDays(horizon - SEASONAL_SHIFT_DAYS);
        double previous = 0d;
        double future = 0d;
        for (Long productId : cohort) {
            Map<LocalDate, Double> unitsByDate = historyByProduct.get(productId);
            if (unitsByDate == null) continue;
            previous += sumUnits(unitsByDate, previousStart, previousEnd);
            future += sumUnits(unitsByDate, futureStart, futureEnd);
        }
        if (previous <= 0d || future <= 0d) return 1.0;
        return Math.min(SEASONAL_FACTOR_MAX, Math.max(SEASONAL_FACTOR_MIN, future / previous));
    }

    private static double sumUnits(Map<LocalDate, Double> unitsByDate, LocalDate start, LocalDate end) {
        double total = 0d;
        for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
            total += Math.max(0d, unitsByDate.getOrDefault(day, 0d));
        }
        return total;
    }

    static List<Boolean> stockoutFlags(List<LocalDate> dates, Set<LocalDate> knownZeroStockDays) {
        List<Boolean> flags = new ArrayList<>(dates.size());
        for (LocalDate day : dates) {
            flags.add(knownZeroStockDays.contains(day));
        }
        return flags;
    }

    private int shopfrontStockoutDays(TenantContext tenant) {
        Integer days = jdbc.queryForObject("""
                SELECT COUNT(DISTINCT s.business_date)
                FROM ai_forecast_stockout_source_day s
                JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                WHERE s.outlet_id = ? AND s.source = ? AND s.complete = TRUE
                  AND s.business_date >= (CURRENT_TIMESTAMP AT TIME ZONE ?)::date - ?
                """, Integer.class, tenant.vendorId(), tenant.requireOutletId(), STOCKOUT_SOURCE_SHOPFRONT,
                businessTimezone.zoneForVendor(tenant.vendorId()).getId(), STOCKOUT_LOOKBACK_DAYS);
        return days == null ? 0 : days;
    }

    private Map<Long, Set<LocalDate>> shopfrontKnownZeroStockDays(TenantContext tenant) {
        Map<Long, Set<LocalDate>> result = new HashMap<>();
        jdbc.query("""
                SELECT day.product_id, day.business_date
                FROM ai_forecast_stockout_day day
                JOIN shopfront_inventory_history h
                  ON h.outlet_id = day.outlet_id AND h.source = day.source
                 AND h.product_id = day.product_id AND h.business_date = day.business_date
                JOIN outlet o ON o.id = day.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                WHERE day.outlet_id = ? AND day.source = ?
                  AND h.quantity = 0
                  AND day.business_date >= (CURRENT_TIMESTAMP AT TIME ZONE ?)::date - ?
                """, (org.springframework.jdbc.core.RowCallbackHandler) rs -> result
                        .computeIfAbsent(rs.getLong("product_id"), ignored -> new HashSet<>())
                        .add(rs.getDate("business_date").toLocalDate()),
                tenant.vendorId(), tenant.requireOutletId(), STOCKOUT_SOURCE_SHOPFRONT,
                businessTimezone.zoneForVendor(tenant.vendorId()).getId(), STOCKOUT_LOOKBACK_DAYS);
        return result;
    }

    private Set<LocalDate> tradingClosures(TenantContext tenant, LocalDate from, LocalDate to) {
        Set<LocalDate> result = new HashSet<>();
        jdbc.query("""
                SELECT c.calendar_date
                FROM ai_forecast_trading_closure c
                JOIN outlet o ON o.id = c.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                WHERE c.outlet_id = ? AND c.calendar_date BETWEEN ? AND ?
                """, (org.springframework.jdbc.core.RowCallbackHandler) rs ->
                        result.add(rs.getDate("calendar_date").toLocalDate()),
                tenant.vendorId(), tenant.requireOutletId(), from, to);
        return result;
    }

    static List<ForecastDtos.Item> applyTradingClosures(List<ForecastDtos.Item> items,
                                                         Set<LocalDate> closures) {
        if (closures.isEmpty()) return items;
        List<ForecastDtos.Item> adjusted = new ArrayList<>(items.size());
        for (ForecastDtos.Item item : items) {
            List<ForecastDtos.Point> points = new ArrayList<>(item.forecast().size());
            boolean changed = false;
            for (ForecastDtos.Point point : item.forecast()) {
                if (closures.contains(point.date())) {
                    points.add(new ForecastDtos.Point(point.date(), 0d, 0d, 0d));
                    changed = true;
                } else {
                    points.add(point);
                }
            }
            adjusted.add(changed
                    ? new ForecastDtos.Item(item.productId(), points, item.dataQuality(), item.confidence(),
                            item.model(), item.selectionStatus(), item.selectionMetric())
                    : item);
        }
        return adjusted;
    }

    private int completeSnapshotDays(TenantContext tenant) {
        Integer days = jdbc.queryForObject("""
                SELECT COUNT(DISTINCT c.business_date)
                FROM inventory_snapshot_capture c
                JOIN outlet o ON o.id = c.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                WHERE c.outlet_id = ? AND c.capture_status = 'COMPLETE'
                  AND c.business_date >= (CURRENT_TIMESTAMP AT TIME ZONE ?)::date - ?
                """, Integer.class, tenant.vendorId(), tenant.requireOutletId(),
                businessTimezone.zoneForVendor(tenant.vendorId()).getId(), STOCKOUT_LOOKBACK_DAYS);
        return days == null ? 0 : days;
    }

    private Map<Long, Set<LocalDate>> knownZeroStockDays(TenantContext tenant) {
        Map<Long, Set<LocalDate>> result = new HashMap<>();
        jdbc.query("""
                SELECT snap.product_id, snap.business_date
                FROM inventory_daily_snapshot snap
                JOIN inventory_snapshot_capture c
                  ON c.outlet_id = snap.outlet_id AND c.business_date = snap.business_date
                 AND c.capture_status = 'COMPLETE'
                JOIN outlet o ON o.id = snap.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                WHERE snap.outlet_id = ? AND snap.quantity = 0
                  AND snap.business_date >= (CURRENT_TIMESTAMP AT TIME ZONE ?)::date - ?
                """, (org.springframework.jdbc.core.RowCallbackHandler) rs -> result
                        .computeIfAbsent(rs.getLong("product_id"), ignored -> new HashSet<>())
                        .add(rs.getDate("business_date").toLocalDate()),
                tenant.vendorId(), tenant.requireOutletId(),
                businessTimezone.zoneForVendor(tenant.vendorId()).getId(), STOCKOUT_LOOKBACK_DAYS);
        return result;
    }

    private static long elapsedMs(long startedAt) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
    }

    static void validateBatchCoverage(List<ForecastDtos.Series> requested, ForecastDtos.Response response) {
        if (response == null || response.items() == null) {
            throw new BusinessException(50331, "Forecast service returned an incomplete result.");
        }
        Set<Long> requestedIds = requested.stream().map(ForecastDtos.Series::productId)
                .collect(java.util.stream.Collectors.toSet());
        Set<Long> returnedIds = new HashSet<>();
        for (ForecastDtos.Item item : response.items()) {
            if (item == null || !returnedIds.add(item.productId())) {
                throw new BusinessException(50331, "Forecast service returned duplicate or invalid products.");
            }
        }
        if (!requestedIds.equals(returnedIds)) {
            throw new BusinessException(50331, "Forecast results do not match the requested products.");
        }
    }

    static List<List<ForecastDtos.Series>> batches(List<ForecastDtos.Series> series, int batchSize) {
        if (batchSize < 1) throw new IllegalArgumentException("batchSize must be positive");
        List<List<ForecastDtos.Series>> batches = new ArrayList<>();
        for (int offset = 0; offset < series.size(); offset += batchSize) {
            batches.add(List.copyOf(series.subList(offset, Math.min(series.size(), offset + batchSize))));
        }
        return List.copyOf(batches);
    }

    static List<List<ForecastDtos.Series>> batchesByPayloadSize(List<ForecastDtos.Series> series,
                                                                 int maxProducts, int maxRequestBytes,
                                                                 int emptyRequestBytes,
                                                                 ToIntFunction<ForecastDtos.Series> seriesSizeBytes) {
        if (maxProducts < 1) throw new IllegalArgumentException("maxProducts must be positive");
        if (maxRequestBytes < 1 || emptyRequestBytes < 0) {
            throw new IllegalArgumentException("request byte limits must be positive");
        }
        List<List<ForecastDtos.Series>> result = new ArrayList<>();
        List<ForecastDtos.Series> current = new ArrayList<>();
        int currentRequestBytes = emptyRequestBytes;
        for (ForecastDtos.Series item : series) {
            int itemBytes = seriesSizeBytes.applyAsInt(item);
            if (itemBytes < 0) throw new IllegalArgumentException("series size must not be negative");
            int candidateBytes = currentRequestBytes + (current.isEmpty() ? 0 : 1) + itemBytes;
            if (!current.isEmpty() && (current.size() >= maxProducts || candidateBytes > maxRequestBytes)) {
                result.add(List.copyOf(current));
                current.clear();
                currentRequestBytes = emptyRequestBytes;
                candidateBytes = currentRequestBytes + itemBytes;
            }
            if (candidateBytes > maxRequestBytes) {
                throw new IllegalArgumentException("a forecast series exceeds the request byte limit");
            }
            current.add(item);
            currentRequestBytes = candidateBytes;
        }
        if (!current.isEmpty()) result.add(List.copyOf(current));
        return List.copyOf(result);
    }

    private List<List<ForecastDtos.Series>> requestBatches(List<ForecastDtos.Series> series,
                                                            TenantContext tenant, int horizon,
                                                            String sourceVersion, LocalDate forecastStartDate) {
        try {
            int emptyRequestBytes = mapper.writeValueAsBytes(new ForecastDtos.Request(
                    tenant.vendorId(), tenant.requireOutletId(), horizon, sourceVersion,
                    forecastStartDate, List.of())).length;
            return batchesByPayloadSize(series, maxProducts, MAX_FORECAST_REQUEST_BYTES, emptyRequestBytes,
                    item -> serializedSize(item));
        } catch (JsonProcessingException error) {
            throw new BusinessException(50331, "Forecast request could not be prepared.");
        }
    }

    private int serializedSize(ForecastDtos.Series series) {
        try {
            return mapper.writeValueAsBytes(series).length;
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("forecast series JSON encoding failed", error);
        }
    }

    void persistSnapshot(TenantContext tenant, ForecastDtos.Response response) {
        try {
            jdbc.update("""
                    INSERT INTO ai_forecast_snapshot
                      (id, vendor_id, outlet_id, forecast_type, model_name, model_version,
                       source_version, horizon_days, data_as_of, status, forecast_json)
                    VALUES (?, ?, ?, 'SALES', ?, ?, ?, ?, ?, 'COMPLETED', ?::jsonb)
                    """, java.util.UUID.randomUUID(), tenant.vendorId(), tenant.requireOutletId(),
                    response.model(), response.modelVersion(), response.sourceVersion(), response.horizonDays(),
                    Timestamp.from(Instant.now()), json(response));
        } catch (RuntimeException error) {
            // Forecasts remain read-only and usable when audit storage is temporarily unavailable.
            log.warn("AI forecast snapshot persistence failed vendorId={} outletId={} causeType={}",
                    tenant.vendorId(), tenant.requireOutletId(), error.getClass().getSimpleName());
        }
    }

    void persistRevenueSnapshot(TenantContext tenant, ForecastDtos.Response response, String modelName) {
        try {
            jdbc.update("""
                    INSERT INTO ai_forecast_snapshot
                      (id, vendor_id, outlet_id, forecast_type, model_name, model_version,
                       source_version, horizon_days, data_as_of, status, forecast_json)
                    VALUES (?, ?, ?, 'REVENUE', ?, ?, ?, ?, ?, 'COMPLETED', ?::jsonb)
                    """, java.util.UUID.randomUUID(), tenant.vendorId(), tenant.requireOutletId(),
                    modelName, response.modelVersion(), response.sourceVersion(), response.horizonDays(),
                    Timestamp.from(Instant.now()), json(response));
        } catch (RuntimeException error) {
            log.warn("AI revenue forecast snapshot persistence failed vendorId={} outletId={} causeType={}",
                    tenant.vendorId(), tenant.requireOutletId(), error.getClass().getSimpleName());
        }
    }

    private String json(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (JsonProcessingException error) { throw new IllegalArgumentException("forecast JSON encoding failed", error); }
    }

    private record PreparedSeries(long productId, Map<LocalDate, Double> byDate, String segment) { }
    private record Daily(LocalDate date, double units, boolean stockoutFlag) { }
}
