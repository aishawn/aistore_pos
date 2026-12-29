package com.orithos.modules.ai.forecast;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.report.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only store-level sales outlook. It never calls the per-product model
 * and never derives revenue by multiplying forecast units by a shelf price.
 */
@Service
public class StoreSalesForecastService {
    private static final Logger log = LoggerFactory.getLogger(StoreSalesForecastService.class);
    private static final int MAX_HORIZON_DAYS = 90;
    private static final int MAX_LOOKBACK_DAYS = 1920;
    private static final int LOOKBACK_WARMUP_DAYS = 90;
    private static final int RECENT_CATEGORY_DAYS = 28;
    private static final int MAX_CATEGORY_ROWS = 6;
    private static final List<String> LIMITATIONS_LEGACY = List.of(
            "No public holiday, school holiday, event or promotion calendar is applied; only explicit store closures in the Orithos trading calendar become zero forecast days. Annual season and holiday features start once at least 365 completed days are available.",
            "No annual seasonality or growth trend is fitted in the fallback. The median is the average of the last four non-closed observations for each weekday.",
            "Daily and horizon planning bounds are heuristic upper ranges based on recent rolling-origin errors; they are not guarantees and are not additive across days.",
            "Retail net sales excludes configured non-merchandise/accounting ledger lines; raw ledger values remain available for reconciliation. Units are net sold quantity, forecast independently of revenue.",
            "Today is still in progress and is excluded from both training and the completed-day accuracy check.");
    private static final List<String> LIMITATIONS_SEASONAL = List.of(
            "Retail net sales excludes configured non-merchandise/accounting ledger lines; raw ledger values remain available for reconciliation. No promotion, school-holiday, weather, event, price or stockout features are applied.",
            "Net sales uses a recency-weighted ridge model with weekday, multi-harmonic annual seasonality (higher harmonics more strongly penalised), VIC public-holiday type effects and a separate recurring retail-calendar effect for Christmas Eve (24 December). Some store/horizon profiles apply a small causal correction using only previously completed rolling-origin errors. Units use the recent four-week same-weekday average. Explicit closures are zero; no long-term growth trend is extrapolated.",
            "Daily and horizon planning bounds are heuristic upper ranges from rolling weekly-origin residuals; they are not guarantees and are not additive across days.",
            "Retail net sales and units are ex-GST AUD from reportable Orithos ledger lines; units are forecast independently of revenue.",
            "Today is still in progress and is excluded from both training and the completed-day accuracy check.");
    private static final List<String> BACKTEST_LIMITATIONS = List.of(
            "Reconstructed retroactively from the current reportable ledger series using the production model profile; these are not archived forecasts that were published on each historical date.",
            "Each forecast cycle is fitted only on completed sales before its first day. Later ledger corrections may change the reconstructed history.",
            "Closed days are zero in both actual and backtest. Retrospective accuracy is not a guarantee of future performance.");
    private static final String MODEL_NOTE =
            "Store-level net revenue and units forecast; independent of per-SKU replenishment.";

    private final JdbcTemplate jdbc;
    private final BusinessTimezoneService businessTimezone;
    private final ObjectMapper mapper;
    private final StoreSalesForecastPublicationRepository publications;
    private final int maxHistoryDays;

    public StoreSalesForecastService(JdbcTemplate jdbc, BusinessTimezoneService businessTimezone,
                                     ObjectMapper mapper,
                                     @Value("${app.ai.forecast.store-sales.max-history-days:1830}") int maxHistoryDays,
                                     StoreSalesForecastPublicationRepository publications) {
        this.jdbc = jdbc;
        this.businessTimezone = businessTimezone;
        this.mapper = mapper;
        this.publications = publications;
        this.maxHistoryDays = Math.max(StoreSalesForecastEngine.MIN_HISTORY_DAYS,
                Math.min(maxHistoryDays, MAX_LOOKBACK_DAYS - LOOKBACK_WARMUP_DAYS));
    }

    public StoreSalesForecastDtos.Response forecast(TenantContext tenant, int requestedHorizon) {
        int horizon = clampHorizon(requestedHorizon);
        return currentPublished(tenant, horizon).orElseGet(() -> computeBundle(tenant, horizon)).response();
    }

    /**
     * Same deterministic outlook and history as {@link #forecast}, without
     * writing another audit snapshot. When today's daily version is final this
     * returns the frozen response and the exact evidence inputs stored with it;
     * otherwise it returns a provisional on-demand computation.
     */
    ForecastBundle forecastForExplanation(TenantContext tenant, int requestedHorizon) {
        int horizon = clampHorizon(requestedHorizon);
        return currentPublished(tenant, horizon).orElseGet(() -> computeBundle(tenant, horizon));
    }

    /**
     * Reconstructed daily backtest for the current production model profile.
     * Weekly cycles for 7d and non-overlapping four-week cycles for 28d make
     * every completed day appear exactly once. This endpoint is read-only and
     * never creates or mutates daily forecast publications.
     */
    public StoreSalesForecastDtos.BacktestHistory backtestHistory(TenantContext tenant, int requestedHorizon) {
        int horizon = backtestHorizon(requestedHorizon);
        long vendorId = tenant.vendorId();
        long outletId = tenant.requireOutletId();
        ZoneId zone = businessTimezone.zoneForVendor(vendorId);
        LocalDate today = businessTimezone.today(vendorId);
        LocalDate completeThrough = today.minusDays(1);
        int lookbackDays = Math.min(MAX_LOOKBACK_DAYS, maxHistoryDays + LOOKBACK_WARMUP_DAYS);
        LocalDate loadedFrom = today.minusDays(lookbackDays - 1L);
        Map<LocalDate, DailyRow> loaded = loadDailyRows(tenant, loadedFrom, today);
        LocalDate earliestActual = loaded.keySet().stream().min(LocalDate::compareTo).orElse(null);
        List<LocalDate> allCompletedDates = new ArrayList<>();
        if (earliestActual != null && !earliestActual.isAfter(completeThrough)) {
            for (LocalDate day = earliestActual; !day.isAfter(completeThrough); day = day.plusDays(1)) {
                allCompletedDates.add(day);
            }
        }
        List<LocalDate> modelDates = allCompletedDates.size() > maxHistoryDays
                ? allCompletedDates.subList(allCompletedDates.size() - maxHistoryDays, allCompletedDates.size())
                : allCompletedDates;
        Instant generatedAt = Instant.now();
        String timezone = zone.getId();
        if (modelDates.size() < StoreSalesSeasonalForecastEngine.MIN_SEASONAL_HISTORY_DAYS) {
            return new StoreSalesForecastDtos.BacktestHistory("INSUFFICIENT_HISTORY",
                    StoreSalesSeasonalForecastEngine.MODEL, StoreSalesSeasonalForecastEngine.MODEL_VERSION,
                    "AUD", timezone, generatedAt, completeThrough, null, horizon, 0, List.of(), BACKTEST_LIMITATIONS);
        }

        List<Double> revenue = new ArrayList<>(modelDates.size());
        List<Double> units = new ArrayList<>(modelDates.size());
        for (LocalDate day : modelDates) {
            DailyRow row = loaded.get(day);
            revenue.add(netRevenue(row));
            units.add(row == null ? 0d : row.units());
        }
        Set<LocalDate> closures = tradingClosures(tenant, loadedFrom, completeThrough);
        Map<LocalDate, String> holidayTypes = publicHolidayTypes(modelDates.getFirst(), completeThrough);
        List<StoreSalesForecastDtos.BacktestPoint> series = StoreSalesSeasonalForecastEngine.backtestHistory(
                modelDates, revenue, units, closures, holidayTypes, horizon,
                StoreSalesSeasonalForecastEngine.configForOutlet(outletId, horizon));
        String status = series.isEmpty() ? "INSUFFICIENT_HISTORY" : "VALID";
        int cycles = series.isEmpty() ? 0 : series.getLast().cycle();
        LocalDate evaluatedThrough = series.isEmpty() ? null : series.getLast().date();
        return new StoreSalesForecastDtos.BacktestHistory(status,
                StoreSalesSeasonalForecastEngine.MODEL, StoreSalesSeasonalForecastEngine.MODEL_VERSION,
                "AUD", timezone, generatedAt, completeThrough, evaluatedThrough, horizon, cycles, series, BACKTEST_LIMITATIONS);
    }

    private int backtestHorizon(int requestedHorizon) {
        if (requestedHorizon == 7 || requestedHorizon == 28) return requestedHorizon;
        throw new IllegalArgumentException("Backtest horizon must be 7 or 28 days.");
    }

    /** Computes a fresh, unsaved provisional forecast and its grounding inputs. */
    ForecastBundle computeBundle(TenantContext tenant, int horizonDays) {
        long vendorId = tenant.vendorId();
        long outletId = tenant.requireOutletId();
        try {
            // Preserve what today's promotion schedule looked like before the
            // next sync overwrites the latest-only source snapshot. This is
            // history capture only; it does not change the baseline forecast.
            PromotionCalendarSnapshots.captureLatestIfMissing(jdbc, mapper, outletId);
        } catch (RuntimeException error) {
            log.warn("Promotion calendar history capture skipped outletId={} causeType={}",
                    outletId, error.getClass().getSimpleName());
        }
        ZoneId zone = businessTimezone.zoneForVendor(vendorId);
        LocalDate today = businessTimezone.today(vendorId);
        LocalDate completeThrough = today.minusDays(1);
        // Load a warm-up buffer before the modelled window. The service then
        // keeps the last maxHistoryDays completed dates so 7d and 28d see the
        // same training window (and the backtest can use identical origins).
        int lookbackDays = Math.min(MAX_LOOKBACK_DAYS, maxHistoryDays + LOOKBACK_WARMUP_DAYS);
        LocalDate loadedFrom = today.minusDays(lookbackDays - 1L);

        Map<LocalDate, DailyRow> loaded = loadDailyRows(tenant, loadedFrom, today);
        LocalDate earliestActual = loaded.keySet().stream().min(LocalDate::compareTo).orElse(null);
        List<LocalDate> allCompletedDates = new ArrayList<>();
        Map<LocalDate, StoreSalesForecastDtos.DailyHistory> allCompleted = new LinkedHashMap<>();
        if (earliestActual != null && !earliestActual.isAfter(completeThrough)) {
            for (LocalDate day = earliestActual; !day.isAfter(completeThrough); day = day.plusDays(1)) {
                DailyRow row = loaded.get(day);
                double net = netRevenue(row);
                double units = row == null ? 0d : row.units();
                allCompletedDates.add(day);
                allCompleted.put(day, new StoreSalesForecastDtos.DailyHistory(day,
                        StoreSalesForecastEngine.round(net, true), StoreSalesForecastEngine.round(units, false)));
            }
        }

        List<LocalDate> modelDates = allCompletedDates.size() > maxHistoryDays
                ? allCompletedDates.subList(allCompletedDates.size() - maxHistoryDays, allCompletedDates.size())
                : allCompletedDates;
        List<Double> revenue = new ArrayList<>(modelDates.size());
        List<Double> units = new ArrayList<>(modelDates.size());
        int missingTaxDays = 0;
        for (LocalDate day : modelDates) {
            DailyRow row = loaded.get(day);
            revenue.add(netRevenue(row));
            units.add(row == null ? 0d : row.units());
            if (row != null && row.taxMissingSales() > 0) missingTaxDays++;
        }

        LocalDate horizonStart = completeThrough.plusDays(1);
        LocalDate horizonEnd = horizonStart.plusDays(horizonDays - 1L);
        Set<LocalDate> closures = tradingClosures(tenant, loadedFrom, horizonEnd);
        boolean seasonal = modelDates.size() >= StoreSalesSeasonalForecastEngine.MIN_SEASONAL_HISTORY_DAYS;
        String modelName = seasonal ? StoreSalesSeasonalForecastEngine.MODEL : StoreSalesForecastEngine.MODEL;
        String modelVersion = seasonal ? StoreSalesSeasonalForecastEngine.MODEL_VERSION : StoreSalesForecastEngine.MODEL_VERSION;
        List<String> limitations = seasonal ? LIMITATIONS_SEASONAL : LIMITATIONS_LEGACY;
        String sourceVersion = loadSourceVersion(tenant);
        String timezone = zone.getId();
        Instant generatedAt = Instant.now();
        List<StoreSalesForecastDtos.DailyHistory> chartHistory = allCompleted.values().stream()
                .skip(Math.max(0, allCompleted.size() - StoreSalesForecastEngine.CHART_HISTORY_DAYS)).toList();
        DailyRow todayRow = loaded.get(today);
        StoreSalesForecastDtos.TodaySales todaySales = new StoreSalesForecastDtos.TodaySales(
                today, StoreSalesForecastEngine.round(netRevenue(todayRow), true),
                StoreSalesForecastEngine.round(todayRow == null ? 0d : todayRow.units(), false));

        if (modelDates.size() < StoreSalesForecastEngine.MIN_HISTORY_DAYS) {
            StoreSalesForecastDtos.Response insufficient = new StoreSalesForecastDtos.Response(
                    "INSUFFICIENT_HISTORY", modelName, modelVersion,
                    sourceVersion, "AUD", timezone, generatedAt, completeThrough, horizonStart, horizonEnd,
                    horizonDays, modelDates.size(), "INSUFFICIENT_HISTORY", "LOW",
                    chartHistory, todaySales, List.of(), List.of(), List.of(), null,
                    new StoreSalesForecastDtos.Backtest(0, StoreSalesForecastEngine.MIN_BACKTEST_TRAIN_DAYS,
                            null, null, emptyMetric(), emptyMetric()),
                    emptyComparisons(horizonStart, horizonEnd), limitations,
                    StoreSalesForecastDtos.Publication.provisional());
            return new ForecastBundle(insufficient, allCompleted, Map.of());
        }

        StoreSalesForecastEngine.Computation computation;
        Map<LocalDate, String> holidayTypes = Map.of();
        if (seasonal) {
            holidayTypes = publicHolidayTypes(modelDates.getFirst(), horizonEnd);
            computation = StoreSalesSeasonalForecastEngine.compute(modelDates, revenue, units, closures, holidayTypes,
                    horizonDays, StoreSalesSeasonalForecastEngine.configForOutlet(outletId, horizonDays));
        } else {
            computation = StoreSalesForecastEngine.compute(modelDates, revenue, units, closures, horizonDays);
        }
        boolean incompleteTax = missingTaxDays > 0;
        String dataQuality = incompleteTax ? "INCOMPLETE" : "VALID";
        String confidence = incompleteTax ? "LOW"
                : StoreSalesForecastEngine.confidence(modelDates.size(), computation.backtest());
        List<StoreSalesForecastDtos.CategoryContribution> categories = categoryContributions(
                tenant, completeThrough.minusDays(RECENT_CATEGORY_DAYS - 1L), completeThrough,
                computation.totals() == null ? 0d : computation.totals().netRevenue().p50());
        StoreSalesForecastDtos.Comparisons comparisons = StoreSalesForecastEngine.comparisons(
                allCompleted, computation.forecast(), computation.totals());

        StoreSalesForecastDtos.Response response = new StoreSalesForecastDtos.Response(
                "VALID", modelName, modelVersion, sourceVersion,
                "AUD", timezone, generatedAt, completeThrough, horizonStart, horizonEnd, horizonDays,
                modelDates.size(), dataQuality, confidence, chartHistory, todaySales,
                computation.forecast(), computation.weeks(), categories, computation.totals(),
                computation.backtest(), comparisons, limitations,
                StoreSalesForecastDtos.Publication.provisional());
        log.info("Store sales forecast vendorId={} outletId={} horizonDays={} historyDays={} missingTaxDays={} quality={} confidence={} model={}",
                vendorId, outletId, horizonDays, modelDates.size(), missingTaxDays, dataQuality, confidence, modelName);
        return new ForecastBundle(response, allCompleted, holidayTypes);
    }

    private int clampHorizon(int requestedHorizon) {
        return Math.max(1, Math.min(requestedHorizon, MAX_HORIZON_DAYS));
    }

    private Optional<ForecastBundle> currentPublished(TenantContext tenant, int horizonDays) {
        try {
            LocalDate publicationDate = businessTimezone.today(tenant.vendorId());
            Optional<StoreSalesForecastPublicationRepository.StoredForecast> stored = publications.current(
                    tenant.vendorId(), tenant.requireOutletId(), horizonDays, publicationDate);
            return stored.map(StoreSalesForecastPublicationRepository.StoredForecast::bundle);
        } catch (RuntimeException error) {
            // The deterministic provisional computation remains available if
            // publication storage is temporarily unavailable.
            log.warn("Daily store sales publication lookup failed vendorId={} outletId={} horizonDays={} causeType={}",
                    tenant.vendorId(), tenant.requireOutletId(), horizonDays, error.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private Map<LocalDate, DailyRow> loadDailyRows(TenantContext tenant, LocalDate from, LocalDate to) {
        Map<LocalDate, DailyRow> rows = new HashMap<>();
        String zone = businessTimezone.zoneForVendor(tenant.vendorId()).getId();
        jdbc.query("""
                WITH sale_days AS (
                    SELECT s.id,
                           COALESCE(s.business_date, DATE(s.local_sold_at),
                                    DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) AS business_date,
                           (s.total_price - COALESCE(line.excluded_gross, 0)) AS retail_gross,
                           COALESCE(line.units, 0) AS units,
                           CASE
                               WHEN COALESCE(line.total_line_count, 0) > 0
                                    AND COALESCE(line.retail_line_count, 0) = 0 THEN 0
                               WHEN s.source_system = 'shopfront'
                                    AND COALESCE(line.retail_line_count, 0) > 0
                                    AND COALESCE(line.missing_tax_count, 0) = 0
                                   THEN COALESCE(line.tax, 0)
                               ELSE (COALESCE(s.total_tax, 0) - COALESCE(line.excluded_tax, 0))
                           END AS tax_used,
                           CASE
                               WHEN COALESCE(line.total_line_count, 0) = 0 AND s.total_tax IS NULL THEN 1
                               WHEN COALESCE(line.retail_line_count, 0) > 0
                                    AND COALESCE(line.missing_tax_count, 0) > 0 THEN 1
                               ELSE 0
                           END AS tax_missing
                    FROM sale s
                    JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                    LEFT JOIN LATERAL (
                        SELECT COUNT(*) AS total_line_count,
                               COUNT(*) FILTER (WHERE ex.product_id IS NULL) AS retail_line_count,
                               COUNT(*) FILTER (WHERE ex.product_id IS NULL AND si.tax IS NULL) AS missing_tax_count,
                               SUM(si.tax) FILTER (WHERE ex.product_id IS NULL) AS tax,
                               COALESCE(SUM(si.quantity) FILTER (WHERE ex.product_id IS NULL), 0) AS units,
                               COALESCE(SUM(si.total_price) FILTER (WHERE ex.product_id IS NOT NULL), 0) AS excluded_gross,
                               COALESCE(SUM(si.tax) FILTER (WHERE ex.product_id IS NOT NULL), 0) AS excluded_tax
                        FROM sale_item si
                        LEFT JOIN ai_forecast_target_exclusion ex
                               ON ex.outlet_id = si.outlet_id AND ex.product_id = si.product_id
                        WHERE si.sale_id = s.id AND si.outlet_id = s.outlet_id
                    ) line ON TRUE
                    WHERE s.outlet_id = ?
                      AND (s.status = 'COMPLETED' OR s.status = 'INCOMPLETE')
                      AND COALESCE(s.business_date, DATE(s.local_sold_at),
                                   DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) BETWEEN ? AND ?
                )
                SELECT business_date,
                       COALESCE(SUM(retail_gross), 0)::double precision AS revenue,
                       COALESCE(SUM(tax_used), 0)::double precision AS tax,
                       COALESCE(SUM(units), 0)::double precision AS units,
                       COALESCE(SUM(tax_missing), 0) AS tax_missing_sales
                FROM sale_days
                GROUP BY business_date
                ORDER BY business_date
                """, (RowCallbackHandler) rs -> rows.put(rs.getDate("business_date").toLocalDate(), new DailyRow(
                        rs.getDouble("revenue"), rs.getDouble("tax"), rs.getDouble("units"),
                        rs.getLong("tax_missing_sales"))),
                zone, tenant.vendorId(), tenant.requireOutletId(), zone, from, to);
        return rows;
    }

    /**
     * VIC public holidays used as model features. An absent future row simply
     * means no holiday dummy for that date; the annual harmonic and weekday
     * terms still apply.
     */
    private Map<LocalDate, String> publicHolidayTypes(LocalDate from, LocalDate to) {
        Map<LocalDate, String> types = new HashMap<>();
        jdbc.query("""
                SELECT calendar_date, holiday_type
                FROM ai_forecast_public_holiday
                WHERE jurisdiction = 'VIC' AND calendar_date BETWEEN ? AND ?
                ORDER BY calendar_date
                """, (RowCallbackHandler) rs -> types.putIfAbsent(
                        rs.getDate("calendar_date").toLocalDate(), rs.getString("holiday_type")), from, to);
        return types;
    }

    private List<StoreSalesForecastDtos.CategoryContribution> categoryContributions(
            TenantContext tenant, LocalDate from, LocalDate to, double forecastNetRevenueP50) {
        String zone = businessTimezone.zoneForVendor(tenant.vendorId()).getId();
        List<CategoryRow> rows = new ArrayList<>();
        jdbc.query("""
                SELECT COALESCE(c.name, 'Uncategorised') AS category,
                       COALESCE(SUM(si.total_price - COALESCE(si.tax, 0)), 0)::double precision AS net_revenue
                FROM sale s
                JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                LEFT JOIN ai_forecast_target_exclusion ex
                       ON ex.outlet_id = si.outlet_id AND ex.product_id = si.product_id
                LEFT JOIN product p ON p.id = si.product_id AND p.outlet_id = s.outlet_id AND p.deleted_at IS NULL
                LEFT JOIN category c ON c.id = p.category_id AND c.outlet_id = s.outlet_id
                WHERE s.outlet_id = ?
                  AND (s.status = 'COMPLETED' OR s.status = 'INCOMPLETE')
                  AND ex.product_id IS NULL
                  AND (p.id IS NULL OR p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = s.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                  AND COALESCE(s.business_date, DATE(s.local_sold_at),
                               DATE(s.created_at AT TIME ZONE 'UTC' AT TIME ZONE ?)) BETWEEN ? AND ?
                GROUP BY COALESCE(c.name, 'Uncategorised')
                HAVING SUM(si.total_price - COALESCE(si.tax, 0)) > 0
                ORDER BY net_revenue DESC
                """, (RowCallbackHandler) rs -> rows.add(new CategoryRow(rs.getString("category"), rs.getDouble("net_revenue"))),
                tenant.vendorId(), tenant.requireOutletId(), zone, from, to);
        if (rows.isEmpty()) return List.of();
        double total = rows.stream().mapToDouble(CategoryRow::netRevenue).sum();
        if (!(total > 0d)) return List.of();
        List<StoreSalesForecastDtos.CategoryContribution> result = new ArrayList<>();
        double shownRevenue = 0d;
        for (int index = 0; index < Math.min(rows.size(), MAX_CATEGORY_ROWS); index++) {
            CategoryRow row = rows.get(index);
            double share = row.netRevenue() / total;
            result.add(new StoreSalesForecastDtos.CategoryContribution(row.category(), round4(share),
                    StoreSalesForecastEngine.round(row.netRevenue(), true),
                    StoreSalesForecastEngine.round(forecastNetRevenueP50 * share, true)));
            shownRevenue += row.netRevenue();
        }
        if (rows.size() > MAX_CATEGORY_ROWS && shownRevenue < total) {
            double share = (total - shownRevenue) / total;
            result.add(new StoreSalesForecastDtos.CategoryContribution("Other categories", round4(share),
                    StoreSalesForecastEngine.round(total - shownRevenue, true),
                    StoreSalesForecastEngine.round(forecastNetRevenueP50 * share, true)));
        }
        return result;
    }

    private Set<LocalDate> tradingClosures(TenantContext tenant, LocalDate from, LocalDate to) {
        Set<LocalDate> closures = new HashSet<>();
        jdbc.query("""
                SELECT c.calendar_date
                FROM ai_forecast_trading_closure c
                JOIN outlet o ON o.id = c.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                WHERE c.outlet_id = ? AND c.calendar_date BETWEEN ? AND ?
                """, (RowCallbackHandler) rs -> closures.add(rs.getDate("calendar_date").toLocalDate()),
                tenant.vendorId(), tenant.requireOutletId(), from, to);
        return closures;
    }

    private String loadSourceVersion(TenantContext tenant) {
        String source = jdbc.query("""
                SELECT MAX(s.updated_at)::text
                FROM sale s
                JOIN outlet o ON o.id = s.outlet_id AND o.vendor_id = ? AND o.deleted_at IS NULL
                WHERE s.outlet_id = ? AND (s.status = 'COMPLETED' OR s.status = 'INCOMPLETE')
                """, rs -> rs.next() ? rs.getString(1) : null, tenant.vendorId(), tenant.requireOutletId());
        return source == null || source.isBlank() ? "unknown" : "orithos-ledger-" + source;
    }

    void persistSnapshot(TenantContext tenant, StoreSalesForecastDtos.Response response, int historyDays) {
        try {
            String json = mapper.writeValueAsString(response);
            jdbc.update("""
                    INSERT INTO ai_forecast_snapshot
                      (id, vendor_id, outlet_id, forecast_type, model_name, model_version,
                       source_version, horizon_days, data_as_of, status, forecast_json)
                    VALUES (?, ?, ?, 'STORE_SALES', ?, ?, ?, ?, ?, 'COMPLETED', ?::jsonb)
                    """, UUID.randomUUID(), tenant.vendorId(), tenant.requireOutletId(),
                    response.model(), response.modelVersion() + "/" + response.horizonDays() + "d/" + historyDays + "d",
                    response.sourceVersion(), response.horizonDays(), Timestamp.from(Instant.now()), json);
        } catch (RuntimeException | JsonProcessingException error) {
            // The read-only outlook must remain usable when audit storage is unavailable.
            log.warn("Store sales forecast snapshot persistence failed vendorId={} outletId={} causeType={}",
                    tenant.vendorId(), tenant.requireOutletId(), error.getClass().getSimpleName());
        }
    }

    private static double netRevenue(DailyRow row) {
        return row == null ? 0d : StoreSalesForecastEngine.round(row.revenue() - row.tax(), true);
    }

    private static double round4(double value) {
        return Math.round(value * 10000d) / 10000d;
    }

    private static StoreSalesForecastDtos.MetricBacktest emptyMetric() {
        return new StoreSalesForecastDtos.MetricBacktest(null, null);
    }

    private static StoreSalesForecastDtos.Comparisons emptyComparisons(LocalDate start, LocalDate end) {
        StoreSalesForecastDtos.PeriodComparison none = new StoreSalesForecastDtos.PeriodComparison(
                false, null, null, null, null, null, null);
        return new StoreSalesForecastDtos.Comparisons(none, none);
    }

    private record DailyRow(double revenue, double tax, double units, long taxMissingSales) { }

    private record CategoryRow(String category, double netRevenue) { }

    /** Internal read model for explanation grounding; never returned raw to a model provider. */
    record ForecastBundle(
            StoreSalesForecastDtos.Response response,
            Map<LocalDate, StoreSalesForecastDtos.DailyHistory> completedHistory,
            Map<LocalDate, String> holidayTypes
    ) { }
}
