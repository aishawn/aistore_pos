package com.orithos.modules.ai.replenishment;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.forecast.ForecastDtos;
import com.orithos.modules.ai.forecast.ForecastService;
import com.orithos.modules.supplier.SupplierLeadTimeSource;
import com.orithos.modules.ai.report.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
public class ReplenishmentWorkspaceService {
    private static final Logger log = LoggerFactory.getLogger(ReplenishmentWorkspaceService.class);
    private static final int HISTORY_DAYS = 56;
    private static final int RECENT_PERIOD_DAYS = 28;
    private static final int QUERY_TIMEOUT_SECONDS = 30;
    private static final long INVENTORY_FRESH_MILLIS = Duration.ofHours(26).toMillis();
    private static final long FORECAST_CACHE_MILLIS = Duration.ofMinutes(10).toMillis();
    private static final String RULES_METHOD = "rules_v1_weighted_velocity";

    private final JdbcTemplate jdbc;
    private final boolean forecastEnabled;
    private final BusinessTimezoneService businessTimezone;
    private final ForecastService forecastService;
    private final ConcurrentHashMap<ForecastKey, CachedForecast> forecastCache = new ConcurrentHashMap<>();

    @Autowired
    public ReplenishmentWorkspaceService(
            JdbcTemplate jdbc,
            @Value("${AI_FORECAST_ENABLED:false}") String forecastFlag,
            BusinessTimezoneService businessTimezone,
            ForecastService forecastService) {
        this.jdbc = jdbc;
        this.forecastEnabled = "true".equalsIgnoreCase(forecastFlag == null ? "" : forecastFlag.trim());
        this.businessTimezone = businessTimezone;
        this.forecastService = forecastService;
    }

    public ReplenishmentWorkspaceService(JdbcTemplate jdbc, String forecastFlag,
                                         BusinessTimezoneService businessTimezone) {
        this(jdbc, forecastFlag, businessTimezone, null);
    }

    public ReplenishmentWorkspaceView plan(TenantContext tenant, int coverageDays, boolean exceptionOnly, boolean draftEnabled) {
        return plan(tenant, coverageDays, exceptionOnly, draftEnabled, false);
    }

    public ReplenishmentWorkspaceView plan(TenantContext tenant, int coverageDays, boolean exceptionOnly, boolean draftEnabled, boolean alcoholOnly) {
        return plan(tenant, coverageDays, exceptionOnly, draftEnabled, alcoholOnly, null);
    }

    public ReplenishmentWorkspaceView plan(TenantContext tenant, int coverageDays, boolean exceptionOnly,
                                           boolean draftEnabled, boolean alcoholOnly, Long detailProductId) {
        int cover = coverageDays > 0 ? Math.min(coverageDays, 180) : 21;
        Evaluation evaluation = evaluate(tenant, cover, alcoholOnly, detailProductId);
        List<ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct> products = new ArrayList<>();
        for (ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct line : evaluation.lines()) {
            if (exceptionOnly && !isException(line)) continue;
            if (!exceptionOnly && line.suggestedQuantity() <= 0
                    && !"REVIEW_DATA".equals(line.recommendationStatus())) {
                continue;
            }
            products.add(line);
        }

        String generatedAt = Instant.now().toString();
        ReplenishmentWorkspaceView.ForecastDetail detail =
                evaluation.detailLine() == null || forecastService == null
                        ? null
                        : forecastDetail(tenant, evaluation.detailLine(), evaluation.forecastPlan(),
                                cover, generatedAt);
        return new ReplenishmentWorkspaceView(
                evaluation.company(),
                HISTORY_DAYS,
                cover,
                cover,
                products,
                exceptionOnly,
                exceptionOnly ? products.size() : 0,
                false,
                new ReplenishmentWorkspaceView.SalesHistory(
                        evaluation.salesZone().getId(), true, "ORITHOS_COMPLETED_POS_SALES",
                        evaluation.salesToday().minusDays(HISTORY_DAYS - 1L),
                        evaluation.salesToday().plusDays(1), false,
                        "SIGNED_NET_UNITS"),
                evaluation.reviewRequired(),
                evaluation.reviewIssueCounts(),
                generatedAt,
                evaluation.inventoryMeta().history(),
                new ReplenishmentWorkspaceView.Forecast(
                        evaluation.forecastPlan().available(),
                        evaluation.forecastPlan().modelSelection(),
                        evaluation.forecastPlan().status(),
                        evaluation.forecastPlan().modelVersion()),
                new ReplenishmentWorkspaceView.PurchaseWorkflow(
                        draftEnabled && evaluation.inventoryMeta().draftEligible(),
                        draftEnabled && evaluation.inventoryMeta().draftEligible()
                                ? "DRAFT_RFQ" : "READ_ONLY_PREVIEW",
                        draftBlockReason(draftEnabled, evaluation.inventoryMeta())),
                new ReplenishmentWorkspaceView.CatalogueCoverage(
                        "COMPLETE", evaluation.rows().size(), evaluation.rows().size(),
                        forecastedProducts(evaluation.rows(), evaluation.forecastPlan())),
                detail,
                snapshot(evaluation, 3));
    }

    /**
     * Canonical store-wide replenishment snapshot: the exact numbers the purchase
     * workspace page displays for the same store, coverage window and scope.
     */
    public ReplenishmentPlan replenishmentSnapshot(TenantContext tenant) {
        return replenishmentSnapshot(tenant, 21, 3, false);
    }

    public ReplenishmentPlan replenishmentSnapshot(TenantContext tenant, int coverageDays,
                                                   int limit, boolean alcoholOnly) {
        int cover = coverageDays > 0 ? Math.min(coverageDays, 180) : 21;
        Evaluation evaluation = evaluate(tenant, cover, alcoholOnly, null);
        return snapshot(evaluation, limit);
    }

    private Evaluation evaluate(TenantContext tenant, int cover, boolean alcoholOnly, Long detailProductId) {
        long outletId = tenant.requireOutletId();
        String company = jdbc.queryForObject(
                "SELECT COALESCE(NULLIF(TRIM(o.name), ''), 'Orithos') FROM outlet o WHERE o.id = ?",
                String.class, outletId);

        var salesZone = businessTimezone.zoneForVendor(tenant.vendorId());
        var salesToday = LocalDate.now(salesZone);
        List<Row> rows = jdbc.query(connection -> {
            var statement = connection.prepareStatement(ReplenishmentSalesQuery.CTE
                    + ", " + OpenOrderStockQuery.CTE + """
                , barcode AS (
                    SELECT DISTINCT ON (product_id) product_id, code
                    FROM product_barcode
                    WHERE outlet_id = ?
                    ORDER BY product_id, id
                )
                SELECT p.id, p.name, COALESCE(b.code, '') AS sku, p.case_quantity,
                       pi.quantity AS on_hand,
                       COALESCE(open_orders.on_order, 0) AS on_order,
                       pi.updated_at AS inventory_updated_at,
                       COALESCE(s.sold_7d, 0) AS sold_7d,
                       COALESCE(s.recent_units, 0) AS recent_units,
                       COALESCE(s.previous_units, 0) AS previous_units,
                       s.sales_data_as_of AS sales_data_as_of,
                       CASE WHEN p.cost_percentage <> 0 THEN NULL ELSE
                           COALESCE(pc.landed_cost, pc.average_cost, pc.cost,
                               CASE WHEN p.shopfront_source_updated_at IS NULL OR p.case_cost IS NOT NULL
                                    THEN p.cost END)
                       END AS unit_cost,
                       (SELECT MIN(pp.price) FROM product_price pp
                        WHERE pp.product_id = p.id AND pp.outlet_id = p.outlet_id) AS unit_price,
                       chosen.id AS supplier_id, chosen.name AS supplier_name, chosen.lead_time_days,
                       chosen.lead_time_source,
                       links.link_count AS supplier_link_count,
                """ + ReplenishmentSalesQuery.SELECTED_MINIMUM_ORDER + """
                FROM product p
                LEFT JOIN product_inventory pi ON pi.product_id = p.id AND pi.outlet_id = p.outlet_id
                LEFT JOIN product_cost pc ON pc.product_id = p.id AND pc.outlet_id = p.outlet_id
                LEFT JOIN category c ON c.id = p.category_id AND c.outlet_id = p.outlet_id AND c.deleted_at IS NULL
                LEFT JOIN family f ON f.id = p.family_id AND f.outlet_id = p.outlet_id AND f.deleted_at IS NULL
                LEFT JOIN sales s ON s.product_id = p.id
                LEFT JOIN open_orders ON open_orders.product_id = p.id AND open_orders.outlet_id = p.outlet_id
                LEFT JOIN barcode b ON b.product_id = p.id
                """ + ReplenishmentSalesQuery.SUPPLIER_JOINS + """
                WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE'
                  AND p.track_inventory = 1
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                  AND """ + ReplenishmentSalesQuery.ALCOHOL_SCOPE_PREDICATE + """
                ORDER BY p.name, p.id
                """);
            statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
            statement.setObject(1, salesToday);
            statement.setString(2, salesZone.getId());
            statement.setLong(3, outletId);
            statement.setString(4, salesZone.getId());
            statement.setLong(5, outletId);
            statement.setLong(6, outletId);
            statement.setBoolean(7, alcoholOnly);
            return statement;
        }, (rs, rowNum) -> mapRow(rs));

        ForecastPlan forecastPlan = forecastPlan(tenant, cover, rows);
        InventoryMeta inventoryMeta = inventoryMeta(outletId, rows,
                businessTimezone.zoneForVendor(tenant.vendorId()).getId());
        List<ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct> lines = new ArrayList<>();
        Map<String, Integer> reviewIssueCounts = new HashMap<>();
        int reviewRequired = 0;
        ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct detailLine = null;

        for (Row row : rows) {
            ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct line = toProduct(row, cover, forecastPlan);
            if (line == null) continue;
            if (detailProductId != null && row.id() == detailProductId) detailLine = line;
            if ("REVIEW_DATA".equals(line.recommendationStatus())) {
                reviewRequired++;
                for (String issue : line.dataIssues()) {
                    reviewIssueCounts.merge(issue, 1, Integer::sum);
                }
            }
            lines.add(line);
        }

        lines.sort(Comparator
                .comparing(ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct::daysOfStock,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Comparator.comparingDouble(
                        ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct::unitsPerDay).reversed())
                .thenComparing(ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct::name)
                .thenComparingLong(ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct::id));

        Instant salesDataAsOf = rows.stream()
                .map(Row::salesDataAsOf)
                .filter(Objects::nonNull)
                .max(Instant::compareTo)
                .orElse(null);
        Instant inventoryDataAsOf = rows.stream()
                .map(Row::inventoryUpdatedAt)
                .filter(Objects::nonNull)
                .max(Instant::compareTo)
                .orElse(null);
        Instant dataAsOf = salesDataAsOf == null ? inventoryDataAsOf
                : inventoryDataAsOf == null ? salesDataAsOf
                : salesDataAsOf.isAfter(inventoryDataAsOf) ? salesDataAsOf : inventoryDataAsOf;
        return new Evaluation(company, outletId, cover, salesZone, salesToday, rows, forecastPlan,
                inventoryMeta, lines, reviewRequired, Map.copyOf(reviewIssueCounts), detailLine,
                salesDataAsOf, inventoryDataAsOf, dataAsOf);
    }

    private static ReplenishmentPlan snapshot(Evaluation evaluation, int limit) {
        List<ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct> orderReady = new ArrayList<>();
        double toOrderUnits = 0d;
        double demandShortfallUnits = 0d;
        double candidateOrderUnits = 0d;
        int urgentStockout = 0;
        for (ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct line : evaluation.lines()) {
            demandShortfallUnits += Math.max(0d, line.demandShortfallQuantity());
            candidateOrderUnits += Math.max(0d, line.candidateOrderQuantity());
            if ("READY".equals(line.recommendationStatus()) && line.suggestedQuantity() > 0) {
                orderReady.add(line);
                toOrderUnits += line.suggestedQuantity();
            }
            if ("HIGH".equals(line.risk())
                    || (line.onHand() <= 0 && line.soldUnits() > 0)) {
                urgentStockout++;
            }
        }
        Map<String, Integer> issueCounts = evaluation.reviewIssueCounts();
        int inventoryGap = issueCounts.getOrDefault("NEGATIVE_STOCK", 0);
        int supplierGap = issueCounts.getOrDefault("SUPPLIER_MISSING", 0)
                + issueCounts.getOrDefault("SUPPLIER_SELECTION_REQUIRED", 0);
        int costGap = issueCounts.getOrDefault("REVIEW_COST_PRICE", 0)
                + issueCounts.getOrDefault("REVIEW_SELLING_PRICE", 0)
                + issueCounts.getOrDefault("PRICE_BELOW_COST", 0);
        int recentDemandGap = issueCounts.getOrDefault("RECENT_DEMAND_GAP", 0);

        Instant salesDataAsOf = evaluation.salesDataAsOf();
        String dataQuality;
        if (salesDataAsOf == null) {
            dataQuality = "NO_DATA";
        } else if (evaluation.reviewRequired() > 0) {
            dataQuality = "DATA_INCOMPLETE";
        } else {
            dataQuality = "VALID";
        }
        List<String> dataGaps;
        if (salesDataAsOf == null) {
            dataGaps = List.of("sales history unavailable");
        } else {
            LinkedHashSet<String> gaps = new LinkedHashSet<>();
            for (ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct line : evaluation.lines()) {
                if (!"REVIEW_DATA".equals(line.recommendationStatus())) continue;
                String gap = gapFor(line);
                if (gaps.add(gap) && gaps.size() >= 20) break;
            }
            dataGaps = List.copyOf(gaps);
        }

        int topLimit = Math.max(0, limit);
        List<ReplenishmentSuggestion> top = new ArrayList<>();
        for (int index = 0; index < orderReady.size() && index < topLimit; index++) {
            ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct line = orderReady.get(index);
            top.add(new ReplenishmentSuggestion(
                    line.id(), line.name(), "Units", line.suggestedQuantity(),
                    line.daysOfStock(), line.unitsPerDay(), line.onHand(), line.forecastStock(),
                    line.leadTimeDays(), line.caseQuantity()));
        }
        return new ReplenishmentPlan(
                evaluation.cover(),
                orderReady.size(),
                top,
                dataQuality,
                dataGaps,
                evaluation.dataAsOf(),
                evaluation.reviewRequired(),
                inventoryGap,
                supplierGap,
                costGap,
                evaluation.salesToday().minusDays(HISTORY_DAYS - 1L),
                evaluation.salesToday(),
                evaluation.salesZone().getId(),
                evaluation.salesDataAsOf(),
                evaluation.inventoryDataAsOf(),
                toOrderUnits,
                urgentStockout,
                recentDemandGap,
                Map.copyOf(issueCounts),
                evaluation.inventoryMeta().history().status(),
                demandShortfallUnits,
                candidateOrderUnits);
    }

    private static String gapFor(ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct line) {
        List<String> issues = line.dataIssues();
        if (issues.contains("NEGATIVE_STOCK")) {
            return line.name() + ": negative stock; stock reconciliation needed";
        }
        if (issues.contains("SUPPLIER_MISSING") || issues.contains("SUPPLIER_SELECTION_REQUIRED")) {
            return line.name() + ": supplier unavailable";
        }
        if (issues.contains("REVIEW_COST_PRICE")) {
            return line.name() + ": positive recorded purchase cost unavailable";
        }
        if (issues.contains("REVIEW_SELLING_PRICE")) {
            return line.name() + ": positive selling price unavailable";
        }
        if (issues.contains("PRICE_BELOW_COST")) {
            return line.name() + ": selling price below GST-exclusive landed cost";
        }
        if (issues.contains("RECENT_DEMAND_GAP")) {
            return line.name() + ": recent demand unavailable after earlier sales; confirm stockout or discontinued";
        }
        return line.name() + ": data review required";
    }

    /**
     * Builds the product-level forecast detail from the same ForecastPlan that
     * produced the list's suggested quantity. No second forecast is requested.
     */
    private ReplenishmentWorkspaceView.ForecastDetail forecastDetail(
            TenantContext tenant, ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct line,
            ForecastPlan plan, int cover, String generatedAt) {
        ForecastEstimate estimate = plan.estimates().get(line.id());
        boolean applied = plan.available() && estimate != null && estimate.usable();
        OrderMath math = calculateOrder(applied, estimate, line.unitsPerDay(), cover,
                line.leadTimeDays(), line.forecastStock());
        List<ReplenishmentWorkspaceView.ForecastSeriesPoint> seriesPoints = new ArrayList<>();
        if (applied && !estimate.points().isEmpty()) {
            List<ForecastDtos.Point> points = estimate.points();
            Set<LocalDate> closures = forecastService.tradingClosureDates(tenant,
                    points.getFirst().date(), points.getLast().date());
            for (ForecastDtos.Point point : points) {
                seriesPoints.add(new ReplenishmentWorkspaceView.ForecastSeriesPoint(
                        point.date(), point.p50(), point.p80(), point.p90(),
                        closures.contains(point.date())));
            }
        }

        ReplenishmentWorkspaceView.ForecastHistory history = null;
        int stockoutDaysLast28 = 0;
        int closedDaysLast28 = 0;
        ForecastDtos.History rawHistory = null;
        try {
            rawHistory = forecastService.history(tenant, line.id(), HISTORY_DAYS);
        } catch (RuntimeException error) {
            log.warn("replenishment forecast detail history unavailable vendorId={} outletId={} productId={} causeType={}",
                    tenant.vendorId(), tenant.requireOutletId(), line.id(), error.getClass().getSimpleName());
        }
        if (rawHistory != null) {
            List<ReplenishmentWorkspaceView.ForecastHistoryPoint> historyPoints = new ArrayList<>();
            LocalDate last28Start = rawHistory.endDate().minusDays(RECENT_PERIOD_DAYS - 1L);
            for (ForecastDtos.HistoryPoint point : rawHistory.points()) {
                historyPoints.add(new ReplenishmentWorkspaceView.ForecastHistoryPoint(
                        point.date(), point.units(), point.isComplete(), point.isStockout(), point.isClosed()));
                if (!point.date().isBefore(last28Start)) {
                    if (point.isStockout()) stockoutDaysLast28++;
                    if (point.isClosed()) closedDaysLast28++;
                }
            }
            history = new ReplenishmentWorkspaceView.ForecastHistory(
                    rawHistory.startDate(), rawHistory.endDate(), rawHistory.completeThrough(),
                    rawHistory.timezone(), rawHistory.stockoutDataQuality(), historyPoints);
        }

        double dailyDemand = round2(math.dailyDemand());
        Double caseQuantity = line.caseQuantity();
        String roundedBy = caseQuantity != null && caseQuantity > 1 ? "CASE" : "WHOLE_UNIT";
        LinkedHashSet<String> warningSet = new LinkedHashSet<>();
        if (line.leadTimeDays() == null) warningSet.add("LEAD_TIME_MISSING");
        if (line.leadTimeDays() != null
                && !SupplierLeadTimeSource.MANUAL.equals(line.leadTimeSource())) {
            warningSet.add("LEAD_TIME_UNCONFIRMED");
        }
        if (!plan.available()) warningSet.add("FORECAST_UNAVAILABLE");
        else if (!applied) warningSet.add("RULES_FALLBACK");
        if ("CENSORED_DEMAND".equals(line.forecastQuality())) warningSet.add("STOCKOUT_ADJUSTED");
        if ("LOW".equals(line.confidence())) warningSet.add("LOW_CONFIDENCE");

        return new ReplenishmentWorkspaceView.ForecastDetail(
                line.id(), generatedAt, plan.modelVersion(), plan.status(), history,
                new ReplenishmentWorkspaceView.ForecastSeries(
                        plan.horizonDays(), math.protectionDays(), applied, seriesPoints),
                new ReplenishmentWorkspaceView.ForecastBasis(
                        line.method(), line.confidence(), line.forecastQuality(), HISTORY_DAYS,
                        line.recentUnits(), line.previousUnits(), stockoutDaysLast28, closedDaysLast28,
                        line.selectionStatus(), line.selectionMetric()),
                new ReplenishmentWorkspaceView.ForecastCalculation(
                        dailyDemand, math.protectionDays(), math.centralDemandUnits(),
                        line.onHand(), line.onOrder(), line.suggestedQuantity(), caseQuantity, roundedBy,
                        math.reviewDays(), math.leadTimeDays(), math.leadTimeAssumed(),
                        math.safetyBufferUnits(), math.targetUnits(), math.availableUnits()),
                List.copyOf(warningSet));
    }

    private static boolean isException(ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct product) {
        return product.suggestedQuantity() > 0
                || "REVIEW_DATA".equals(product.recommendationStatus())
                || (product.soldUnits() > 0 && product.onHand() <= 0);
    }

    private ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct toProduct(
            Row row, int cover, ForecastPlan forecastPlan) {
        Double onHand = row.onHand();
        if (onHand == null) return null;

        double recentPerDay = row.recentUnits() / (double) RECENT_PERIOD_DAYS;
        double previousPerDay = row.previousUnits() / (double) RECENT_PERIOD_DAYS;
        boolean recentDemandGap = row.recentUnits() <= 0 && row.previousUnits() > 0;
        double rulesDemand = recentDemandGap ? 0d : recentPerDay > 0 && previousPerDay > 0
                ? recentPerDay * 0.7 + previousPerDay * 0.3
                : Math.max(recentPerDay, previousPerDay);
        ForecastEstimate estimate = forecastPlan.estimates().get(row.id());
        boolean useForecast = forecastPlan.available() && estimate != null && estimate.usable();
        String method = useForecast ? forecastModel(estimate, forecastPlan) : RULES_METHOD;
        double available = onHand + row.onOrder();
        double forecastStock = available;
        Integer leadTimeDays = effectiveLeadTime(row);
        OrderMath math = calculateOrder(useForecast, estimate, rulesDemand, cover,
                leadTimeDays, available);
        double demand = math.dailyDemand();
        boolean wouldOrder = demand > 0 && math.shortfallUnits() > 0;
        boolean structuralOrder = wouldOrder && onHand >= 0 && !recentDemandGap;
        double demandShortfallQuantity = structuralOrder ? math.shortfallUnits() : 0d;
        double candidateQuantity = structuralOrder
                ? ReplenishmentDecisionEngine.shortfallOrderQuantity(
                        math.shortfallUnits(), row.caseQuantity(), row.minimumOrder())
                : 0d;

        List<String> dataIssues = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        String status = "READY";
        String reason;
        String shortReason;
        if (onHand < 0) {
            dataIssues.add("NEGATIVE_STOCK");
            dataIssues.add("INVENTORY_RECORD_REPAIR");
        }
        if (recentDemandGap) dataIssues.add("RECENT_DEMAND_GAP");
        boolean needsCommercialData = structuralOrder;
        boolean coverageOnlyTarget = structuralOrder && leadTimeDays == null;
        if (needsCommercialData) {
            if (row.supplierId() == null) {
                dataIssues.add(row.supplierLinkCount() > 1 ? "SUPPLIER_SELECTION_REQUIRED" : "SUPPLIER_MISSING");
            }
            if (row.unitCost() == null || row.unitCost() <= 0) dataIssues.add("REVIEW_COST_PRICE");
            if (row.unitPrice() == null || row.unitPrice() <= 0) {
                dataIssues.add("REVIEW_SELLING_PRICE");
            } else if (priceBelowCost(row.unitPrice(), row.unitCost())) {
                dataIssues.add("PRICE_BELOW_COST");
            }
        }
        List<String> blockers = dataIssues.stream().filter(ReplenishmentWorkspaceService::isOrderBlocker).toList();
        if (needsCommercialData && leadTimeDays == null) warnings.add("LEAD_TIME_MISSING");
        if (needsCommercialData && row.leadTimeDays() != null
                && !SupplierLeadTimeSource.MANUAL.equals(row.leadTimeSource())) {
            warnings.add("LEAD_TIME_UNCONFIRMED");
        }
        double quantity;

        if (onHand < 0) {
            status = "REVIEW_DATA";
            quantity = 0;
            reason = "Negative on-hand stock. Reconcile the stock count, sales and receipts before drafting a replenishment order.";
            shortReason = "Order paused: negative on-hand stock must be reconciled.";
        } else if (recentDemandGap) {
            status = "REVIEW_DATA";
            quantity = 0;
            reason = "Sales were zero in the most recent 28 days after earlier demand. Confirm whether the item was out of stock or discontinued before ordering.";
            shortReason = "Order paused: confirm whether the item was out of stock or discontinued.";
        } else if (!wouldOrder) {
            status = "NO_DEMAND";
            quantity = 0;
            reason = demand > 0
                    ? String.format(Locale.ROOT,
                            "Stock covers the %.2f-unit protection target over %d days.",
                            math.targetUnits(), math.protectionDays())
                    : "No verifiable demand in the sales window.";
            shortReason = demand > 0
                    ? String.format(Locale.ROOT,
                            "No order: %.2f units available cover the %.2f-unit target for %d protection days.",
                            math.availableUnits(), math.targetUnits(), math.protectionDays())
                    : "No order: no verifiable demand in the sales window.";
        } else if (!blockers.isEmpty()) {
            status = "REVIEW_DATA";
            quantity = 0;
            String blockerSummary = blockers.stream()
                    .map(ReplenishmentWorkspaceService::blockerText)
                    .collect(Collectors.joining("; "));
            reason = "Review required before ordering: " + blockerSummary + ".";
            shortReason = "Order paused: " + blockerSummary + ".";
        } else {
            quantity = candidateQuantity;
            reason = buildReason(math, onHand, row.onOrder(), quantity, useForecast, estimate);
            shortReason = buildShortReason(math, quantity, useForecast);
        }
        List<String> reasonParts = explanationParts(math, row, onHand, useForecast, estimate,
                candidateQuantity, status, blockers);

        String trend = trend(row.recentUnits(), row.previousUnits());
        Double trendPercent = trendPercent(row.recentUnits(), row.previousUnits());
        String risk = risk(demand, onHand, row.sold7d());
        String attentionLevel = attentionLevel(dataIssues, onHand, row.sold7d());
        String forecastQuality = estimate != null
                ? estimate.quality()
                : forecastPlan.available() ? "INSUFFICIENT_HISTORY" : null;
        String forecastConfidence = estimate != null ? estimate.confidence() : null;

        return new ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct(
                row.id(),
                row.name(),
                row.sku(),
                "Units",
                row.sold7d(),
                row.recentUnits(),
                row.previousUnits(),
                demand,
                trendPercent,
                trend,
                onHand,
                forecastStock,
                demand > 0 ? Math.max(0d, onHand) / demand : null,
                status,
                List.copyOf(dataIssues),
                quantity,
                reason,
                reasonParts,
                method,
                row.unitCost(),
                row.unitPrice(),
                risk,
                attentionLevel,
                List.copyOf(dataIssues), row.supplierId(), row.supplierName(),
                row.caseQuantity() > 0 ? row.caseQuantity() : null, row.onOrder(), leadTimeDays,
                row.leadTimeSource(),
                forecastQuality,
                forecastConfidence,
                estimate == null ? null : estimate.selectionStatus(),
                estimate == null ? null : estimate.selectionMetric(),
                forecastConfidence,
                shortReason,
                List.copyOf(warnings),
                demandShortfallQuantity,
                candidateQuantity,
                coverageOnlyTarget);
    }

    private static String buildReason(OrderMath math, double onHand, double onOrder,
                                      double quantity, boolean useForecast, ForecastEstimate estimate) {
        if (useForecast) {
            String reason = String.format(Locale.ROOT,
                    "AI forecast %.2f units/day: P50 demand over %d protection days = %.2f units; "
                            + "plus %.2f P80 buffer = %.2f target stock − forecast stock %.2f "
                            + "(on hand %.1f + on order %.1f) → suggested %s units.",
                    math.dailyDemand(), math.protectionDays(), math.centralDemandUnits(),
                    math.safetyBufferUnits(), math.targetUnits(), math.availableUnits(),
                    onHand, onOrder, quantityLabel(quantity));
            if ("CENSORED_DEMAND".equals(estimate.quality())) {
                return reason + " Historical stockout days were treated as censored demand.";
            }
            return reason;
        }
        return String.format(Locale.ROOT,
                "Weighted demand %.2f units/day × %d protection days = %.2f target stock "
                        + "(no P80 buffer) − forecast stock %.2f (on hand %.1f + on order %.1f) "
                        + "→ suggested %s units.",
                math.dailyDemand(), math.protectionDays(), math.targetUnits(), math.availableUnits(),
                onHand, onOrder, quantityLabel(quantity));
    }

    private static String buildShortReason(OrderMath math, double quantity, boolean useForecast) {
        String target = useForecast ? "P80 target" : "target (no P80 buffer)";
        String reason = String.format(Locale.ROOT,
                "%s: order %s units — %.2f units/day over %d protection days gives a "
                        + "%.2f-unit %s; %.2f available.",
                useForecast ? "AI-guided" : "Rules-based", quantityLabel(quantity),
                math.dailyDemand(), math.protectionDays(), math.targetUnits(), target,
                math.availableUnits());
        if (math.leadTimeAssumed()) {
            reason += " Lead time not recorded; coverage only.";
        }
        return reason;
    }

    private static List<String> explanationParts(OrderMath math, Row row, double onHand,
                                                 boolean useForecast, ForecastEstimate estimate,
                                                 double candidateQuantity, String status,
                                                 List<String> blockers) {
        List<String> parts = new ArrayList<>();
        if (useForecast) {
            String quality = estimate.quality() == null ? "unknown quality" : estimate.quality();
            String confidence = estimate.confidence() == null ? "unknown" : estimate.confidence();
            parts.add(String.format(Locale.ROOT,
                    "Method: AI forecast (%s, %s confidence)%s",
                    quality, confidence, "CENSORED_DEMAND".equals(quality)
                            ? "; flagged stockout days were treated as censored demand." : "."));
            parts.add(String.format(Locale.ROOT,
                    "Demand: central P50 forecast %.2f units/day × %d protection days = %.2f units.",
                    math.dailyDemand(), math.protectionDays(), math.centralDemandUnits()));
            parts.add(math.safetyBufferUnits() > 0
                    ? String.format(Locale.ROOT,
                            "P80 buffer: +%.2f units (upper forecast above P50 over the protection period).",
                            math.safetyBufferUnits())
                    : "P80 buffer: 0.00 units; P80 did not exceed P50 in the available forecast horizon.");
        } else {
            parts.add("Method: rules-based weighted recent demand; no usable AI forecast was applied.");
            parts.add(String.format(Locale.ROOT,
                    "Demand: rules estimate %.2f units/day × %d protection days = %.2f units.",
                    math.dailyDemand(), math.protectionDays(), math.centralDemandUnits()));
            parts.add("P80 buffer: 0.00 units; rules fallback has no forecast uncertainty range.");
        }
        parts.add(math.leadTimeAssumed()
                ? String.format(Locale.ROOT,
                        "Target stock: %.2f units = %.2f central + %.2f buffer, using the %d-day review coverage; "
                                + "lead time is not recorded, so no lead days are added.",
                        math.targetUnits(), math.centralDemandUnits(), math.safetyBufferUnits(),
                        math.reviewDays())
                : String.format(Locale.ROOT,
                        "Target stock: %.2f units = %.2f central + %.2f buffer, for %d review days + %d recorded lead days.",
                        math.targetUnits(), math.centralDemandUnits(), math.safetyBufferUnits(),
                        math.reviewDays(), math.leadTimeDays()));
        parts.add(String.format(Locale.ROOT,
                "Available stock: %.2f units (on hand %.2f + on order %.2f).",
                math.availableUnits(), onHand, row.onOrder()));
        if (math.dailyDemand() <= 0) {
            parts.add("Order: none; no verifiable demand.");
        } else if (math.shortfallUnits() <= 0) {
            parts.add("Order: none; available stock covers the target.");
        } else {
            double casePack = row.caseQuantity() > 0 ? row.caseQuantity() : 1d;
            String caseLabel = row.caseQuantity() > 0
                    ? quantityLabel(casePack) + " units" : "not recorded (whole units)";
            parts.add(String.format(Locale.ROOT,
                    "Order: %.2f units shortfall; minimum order %.2f; case pack %s; rounding gives %s units.",
                    math.shortfallUnits(), Math.max(1d, row.minimumOrder()), caseLabel,
                    quantityLabel(candidateQuantity)));
        }
        if ("REVIEW_DATA".equals(status)) {
            if (blockers.isEmpty()) {
                parts.add("Order paused pending data review; the list quantity is held at 0.");
            } else {
                parts.add("Order paused pending data review: "
                        + blockers.stream().map(ReplenishmentWorkspaceService::blockerText)
                        .collect(Collectors.joining("; "))
                        + ". The list quantity is held at 0.");
            }
        }
        return List.copyOf(parts);
    }

    private static boolean isOrderBlocker(String issue) {
        return switch (issue) {
            case "SUPPLIER_MISSING", "SUPPLIER_SELECTION_REQUIRED", "REVIEW_COST_PRICE",
                 "REVIEW_SELLING_PRICE", "PRICE_BELOW_COST" -> true;
            default -> false;
        };
    }

    private static String blockerText(String issue) {
        return switch (issue) {
            case "SUPPLIER_SELECTION_REQUIRED" -> "Choose a primary supplier before drafting an order";
            case "SUPPLIER_MISSING" -> "Link a supplier before drafting an order";
            case "REVIEW_COST_PRICE" -> "Record a positive landed cost before drafting an order";
            case "REVIEW_SELLING_PRICE" -> "Record a positive selling price before drafting an order";
            case "PRICE_BELOW_COST" -> "Review the selling price: it is below the GST-exclusive landed cost";
            default -> "Resolve " + issue;
        };
    }

    private static boolean priceBelowCost(Double unitPrice, Double unitCost) {
        if (unitPrice == null || unitCost == null || unitPrice <= 0d || unitCost <= 0d) return false;
        return unitPrice / 1.1d + 1e-9 < unitCost;
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static OrderMath calculateOrder(boolean useForecast, ForecastEstimate estimate,
                                            double fallbackDemand, int cover, Integer leadTimeDays,
                                            double available) {
        int reviewDays = Math.max(0, cover);
        int leadDays = ReplenishmentDecisionEngine.plannedLeadTime(leadTimeDays);
        int protectionDays = reviewDays + leadDays;
        double dailyDemand = useForecast ? forecastDailyDemand(estimate, protectionDays) : fallbackDemand;
        double dailyBuffer = useForecast ? forecastDailyBuffer(estimate, protectionDays) : 0d;
        double central = round2(dailyDemand * protectionDays);
        double safety = round2(dailyBuffer * protectionDays);
        double target = round2(central + safety);
        double availableUnits = round2(available);
        double shortfall = Math.max(0d, round2(target - availableUnits));
        return new OrderMath(reviewDays, leadDays, leadTimeDays == null, protectionDays,
                dailyDemand, central, safety, target, availableUnits, shortfall);
    }

    private static double forecastDailyBuffer(ForecastEstimate estimate, int protectionDays) {
        List<ForecastDtos.Point> points = estimate.points();
        int days = Math.min(Math.max(1, protectionDays), points.size());
        double total = 0d;
        int observed = 0;
        for (int index = 0; index < days; index++) {
            ForecastDtos.Point point = points.get(index);
            if (!Double.isFinite(point.p50()) || point.p50() < 0d) continue;
            observed++;
            if (Double.isFinite(point.p80()) && point.p80() > point.p50()) {
                total += point.p80() - point.p50();
            }
        }
        return observed == 0 ? 0d : total / observed;
    }

    private record OrderMath(
            int reviewDays,
            int leadTimeDays,
            boolean leadTimeAssumed,
            int protectionDays,
            double dailyDemand,
            double centralDemandUnits,
            double safetyBufferUnits,
            double targetUnits,
            double availableUnits,
            double shortfallUnits) { }

    private static String quantityLabel(double quantity) {
        return quantity == Math.floor(quantity)
                ? String.format(Locale.ROOT, "%.0f", quantity)
                : String.valueOf(quantity);
    }

    private ForecastPlan forecastPlan(TenantContext tenant, int cover, List<Row> rows) {
        if (!forecastEnabled || forecastService == null || rows.isEmpty()) return ForecastPlan.unavailable();
        int maxProtectionDays = cover;
        for (Row row : rows) {
            maxProtectionDays = Math.max(maxProtectionDays,
                    ReplenishmentDecisionEngine.protectionDays(cover, row.leadTimeDays()));
        }
        int horizon = Math.min(90, Math.max(28, maxProtectionDays));
        try {
            ForecastDtos.Response response = forecastCached(tenant, horizon);
            if (response == null || response.items() == null || response.items().isEmpty()) {
                return ForecastPlan.unavailable(response == null ? null : response.modelVersion());
            }
            Map<Long, ForecastEstimate> estimates = new HashMap<>();
            int usable = 0;
            for (ForecastDtos.Item item : response.items()) {
                if (item == null || item.forecast() == null || item.forecast().isEmpty()) continue;
                List<ForecastDtos.Point> points = item.forecast().stream().filter(Objects::nonNull).toList();
                if (points.isEmpty()) continue;
                ForecastEstimate estimate = new ForecastEstimate(points, item.dataQuality(), item.confidence(),
                        item.model(), item.selectionStatus(), item.selectionMetric());
                estimates.put(item.productId(), estimate);
                if (estimate.usable()) usable++;
            }
            if (usable == 0) {
                return new ForecastPlan(false, "UNAVAILABLE", RULES_METHOD, response.modelVersion(),
                        estimates, horizon);
            }
            return new ForecastPlan(true, "AVAILABLE", response.model(), response.modelVersion(),
                    estimates, horizon);
        } catch (RuntimeException error) {
            log.warn("AI replenishment forecast unavailable vendorId={} outletId={} causeType={}",
                    tenant.vendorId(), tenant.requireOutletId(), error.getClass().getSimpleName());
            return ForecastPlan.unavailable();
        }
    }

    private ForecastDtos.Response forecastCached(TenantContext tenant, int horizon) {
        long now = System.currentTimeMillis();
        ForecastKey key = new ForecastKey(tenant.vendorId(), tenant.requireOutletId(), horizon);
        CachedForecast cached = forecastCache.get(key);
        if (cached != null && cached.expiresAtMillis() > now) return cached.response();
        forecastCache.entrySet().removeIf(entry -> entry.getValue().expiresAtMillis() <= now);
        ForecastDtos.Response response = forecastService.forecast(tenant, horizon);
        forecastCache.put(key, new CachedForecast(response, now + FORECAST_CACHE_MILLIS));
        return response;
    }

    private static double forecastDailyDemand(ForecastEstimate estimate, int effectiveCoverage) {
        List<ForecastDtos.Point> points = estimate.points();
        int days = Math.min(Math.max(1, effectiveCoverage), points.size());
        double total = 0d;
        int observed = 0;
        for (int index = 0; index < days; index++) {
            ForecastDtos.Point point = points.get(index);
            if (!Double.isFinite(point.p50()) || point.p50() < 0d) continue;
            total += point.p50();
            observed++;
        }
        return observed == 0 ? 0d : total / observed;
    }

    private static String forecastModel(ForecastEstimate estimate, ForecastPlan plan) {
        if (estimate.model() != null && !estimate.model().isBlank()) return estimate.model();
        if (plan.modelSelection() != null && !plan.modelSelection().isBlank()) return plan.modelSelection();
        return RULES_METHOD;
    }

    private static int forecastedProducts(List<Row> rows, ForecastPlan plan) {
        if (!plan.available()) return 0;
        int forecasted = 0;
        for (Row row : rows) {
            ForecastEstimate estimate = plan.estimates().get(row.id());
            if (estimate != null && estimate.usable()) forecasted++;
        }
        return forecasted;
    }

    private static String trend(double recent, double previous) {
        if (recent <= 0 && previous <= 0) return null;
        if (previous <= 0 && recent > 0) return "new";
        double change = (recent - previous) / Math.max(previous, 1d);
        if (change > 0.1) return "up";
        if (change < -0.1) return "down";
        return "steady";
    }

    private static Double trendPercent(double recent, double previous) {
        if (previous <= 0) return recent > 0 ? 100d : null;
        return (recent - previous) / previous * 100d;
    }

    private static String risk(double demand, double onHand, double sold7d) {
        if (sold7d > 0 && onHand <= 0) return "HIGH";
        if (demand > 0 && onHand / demand < 7) return "MEDIUM";
        if (demand > 0) return "LOW";
        return "UNKNOWN";
    }

    private static String attentionLevel(List<String> issues, double onHand, double sold7d) {
        if (!issues.isEmpty()) return "REVIEW";
        if (sold7d > 0 && onHand <= 0) return "HIGH";
        if (sold7d > 0) return "MEDIUM";
        return "LOW";
    }

    private InventoryMeta inventoryMeta(long outletId, List<Row> rows, String timezone) {
        int expected = rows.size();
        int captured = (int) rows.stream().filter(r -> r.onHand() != null).count();
        int negative = (int) rows.stream().filter(r -> r.onHand() != null && r.onHand() < 0).count();
        Instant latest = rows.stream()
                .map(Row::inventoryUpdatedAt)
                .filter(Objects::nonNull)
                .max(Instant::compareTo)
                .orElse(null);
        long now = System.currentTimeMillis();
        boolean everyRecordFresh = rows.stream().allMatch(row -> isFreshInventoryRecord(row, now));
        int staleOrUnverified = (int) rows.stream()
                .filter(row -> row.onHand() != null && !isFreshInventoryRecord(row, now))
                .count();

        String status = "UNAVAILABLE";
        double coverage = expected == 0 ? 0 : captured / (double) expected;
        if (expected > 0) {
            if (everyRecordFresh && coverage >= 0.85) status = "FRESH";
            else if (coverage >= 0.5) status = "REVIEW";
            else status = "STALE";
        }

        Map<String, Integer> missing = new HashMap<>();
        if (negative > 0) missing.put("availableQty", negative);
        if (staleOrUnverified > 0) missing.put("staleInventory", staleOrUnverified);
        int allOutletAnomalies = allOutletInventoryAnomalies(outletId);
        if (allOutletAnomalies > 0) missing.put("outletInventoryAnomalies", allOutletAnomalies);
        SnapshotHistory snapshots = snapshotHistory(outletId, timezone);

        ReplenishmentWorkspaceView.InventoryHistory history = new ReplenishmentWorkspaceView.InventoryHistory(
                status,
                latest == null ? null : latest.toString(),
                timezone,
                expected,
                captured,
                expected == 0 ? 0d : captured / (double) expected,
                snapshots.observedDays(),
                snapshots.gapDays(),
                snapshots.invalidSnapshots(),
                missing.isEmpty() ? Map.of() : Map.copyOf(missing),
                snapshots.firstBusinessDate(),
                snapshots.latestBusinessDate());
        boolean snapshotsReady = snapshots.observedDays() >= RECENT_PERIOD_DAYS
                && snapshots.gapDays() == 0 && snapshots.invalidSnapshots() == 0;
        boolean draftEligible = allOutletAnomalies == 0 && negative == 0
                && captured == expected && everyRecordFresh && snapshotsReady;
        return new InventoryMeta(history, draftEligible);
    }

    private int allOutletInventoryAnomalies(long outletId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM (
                  SELECT pi.product_id FROM product_inventory pi
                  JOIN product p ON p.id=pi.product_id
                  WHERE pi.outlet_id=? AND p.outlet_id<>?
                  UNION
                  SELECT pi.product_id FROM product_inventory pi
                  WHERE pi.outlet_id=? AND NOT EXISTS (
                    SELECT 1 FROM shopfront_product_mapping m
                    WHERE m.store_key=(SELECT store_key FROM shopfront_store_mapping
                                       WHERE outlet_id=CAST(? AS TEXT) AND enabled=TRUE ORDER BY store_key LIMIT 1)
                      AND m.pos_product_id=pi.product_id AND m.status='MAPPED')
                    AND NOT EXISTS (
                      SELECT 1 FROM connector_product_link l
                      JOIN connector_source cs ON cs.id=l.source_id
                      WHERE l.product_id=pi.product_id AND cs.outlet_id=pi.outlet_id
                        AND cs.status IN ('ACTIVE','PAUSED'))
                  UNION
                  SELECT p.id FROM product p
                  LEFT JOIN product_inventory pi ON pi.product_id=p.id AND pi.outlet_id=?
                  WHERE p.outlet_id=? AND p.deleted_at IS NULL AND p.status='ACTIVE'
                    AND COALESCE(p.track_inventory,0)<>0 AND pi.product_id IS NULL
                    AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                        SELECT 1 FROM product catalogue_scope
                        WHERE catalogue_scope.outlet_id = p.outlet_id
                          AND catalogue_scope.deleted_at IS NULL
                          AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                ) anomalies
                """, Integer.class, outletId, outletId, outletId, outletId, outletId, outletId);
        return count == null ? Integer.MAX_VALUE : Math.max(0, count);
    }

    private static String draftBlockReason(boolean enabled, InventoryMeta inventory) {
        if (!enabled) return "Draft RFQ creation is disabled in this environment.";
        Map<String, Integer> missing = inventory.history().missingFields();
        if (missing.containsKey("outletInventoryAnomalies")) {
            return "Resolve " + missing.get("outletInventoryAnomalies")
                    + " outlet inventory mapping/coverage anomalies before creating a draft.";
        }
        if (missing.containsKey("availableQty")) {
            return "Reconcile negative stock (" + missing.get("availableQty")
                    + " record(s)) before creating a replenishment draft.";
        }
        if (missing.containsKey("staleInventory")
                || !"FRESH".equals(inventory.history().status())) {
            String stale = missing.containsKey("staleInventory")
                    ? missing.get("staleInventory") + " stale or unverified record(s); " : "";
            return "Refresh " + stale + "current inventory records before creating a replenishment draft (status "
                    + inventory.history().status() + ").";
        }
        if (inventory.history().observedDays() < RECENT_PERIOD_DAYS) {
            return "Collect 28 consecutive complete daily inventory snapshots before creating a draft; "
                    + inventory.history().observedDays() + "/" + RECENT_PERIOD_DAYS
                    + " observed so far (latest " + inventory.history().latestBusinessDate() + ").";
        }
        if (inventory.history().gapDays() > 0 || inventory.history().invalidSnapshots() > 0) {
            return "Resolve " + inventory.history().gapDays() + " missing snapshot day(s) and "
                    + inventory.history().invalidSnapshots()
                    + " invalid snapshot(s) before creating a replenishment draft.";
        }
        return null;
    }

    private SnapshotHistory snapshotHistory(long outletId, String timezone) {
        ZoneId zone = ZoneId.of(timezone);
        LocalDate today = LocalDate.now(zone);
        LocalDate from = today.minusDays(HISTORY_DAYS - 1L);
        List<Map<String, Object>> captures = jdbc.queryForList("""
                SELECT business_date, expected_products, capture_status
                FROM inventory_snapshot_capture
                WHERE outlet_id = ? AND business_date BETWEEN ? AND ?
                ORDER BY business_date
                """, outletId, from, today);
        List<LocalDate> observed = captures.stream()
                .filter(row -> numberValue(row.get("expected_products")) > 0)
                .map(row -> localDateValue(row.get("business_date")))
                .filter(Objects::nonNull)
                .toList();
        LocalDate first = observed.isEmpty() ? null : observed.getFirst();
        LocalDate latest = observed.isEmpty() ? null : observed.getLast();
        LocalDate expectedThrough = LocalTime.now(zone).isBefore(LocalTime.of(23, 45))
                ? today.minusDays(1) : today;
        int gaps = missingSnapshotDays(first, observed.size(), expectedThrough);
        int invalid = (int) captures.stream()
                .filter(row -> numberValue(row.get("expected_products")) > 0)
                .filter(row -> !"COMPLETE".equalsIgnoreCase(String.valueOf(row.get("capture_status"))))
                .count();
        return new SnapshotHistory(observed.size(), gaps, invalid, first, latest);
    }

    static int missingSnapshotDays(LocalDate firstObserved, int observedDays, LocalDate expectedThrough) {
        if (firstObserved == null || expectedThrough.isBefore(firstObserved)) return 0;
        long expectedDays = expectedThrough.toEpochDay() - firstObserved.toEpochDay() + 1;
        return (int) Math.max(0, expectedDays - observedDays);
    }

    private static int numberValue(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private static LocalDate localDateValue(Object value) {
        if (value instanceof LocalDate date) return date;
        if (value instanceof java.sql.Date date) return date.toLocalDate();
        return null;
    }

    private static boolean isFreshInventoryRecord(Row row, long now) {
        if (row.onHand() == null || row.inventoryUpdatedAt() == null) return false;
        long age = now - row.inventoryUpdatedAt().toEpochMilli();
        return age >= 0 && age <= INVENTORY_FRESH_MILLIS;
    }

    private static Row mapRow(ResultSet rs) throws java.sql.SQLException {
        return new Row(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("sku"),
                rs.getDouble("case_quantity"),
                asDouble(rs.getObject("on_hand")),
                rs.getDouble("on_order"),
                timestampInstant(rs.getTimestamp("inventory_updated_at")),
                rs.getDouble("sold_7d"),
                rs.getDouble("recent_units"),
                rs.getDouble("previous_units"),
                timestampInstant(rs.getTimestamp("sales_data_as_of")),
                asDouble(rs.getObject("unit_cost")),
                asDouble(rs.getObject("unit_price")),
                rs.getObject("supplier_id", Long.class), rs.getString("supplier_name"),
                rs.getLong("supplier_link_count"),
                rs.getDouble("minimum_order"), rs.getObject("lead_time_days", Integer.class),
                rs.getString("lead_time_source"));
    }

    /** Only a manually confirmed lead time is used; estimates and unlabelled legacy values are not. */
    private static Integer effectiveLeadTime(Row row) {
        return SupplierLeadTimeSource.MANUAL.equals(row.leadTimeSource()) ? row.leadTimeDays() : null;
    }

    private static Double asDouble(Object value) {
        if (value == null) return null;
        if (value instanceof Number number) return number.doubleValue();
        return null;
    }

    private static Instant timestampInstant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private record Row(long id, String name, String sku, double caseQuantity, Double onHand, double onOrder,
                       Instant inventoryUpdatedAt, double sold7d, double recentUnits, double previousUnits,
                       Instant salesDataAsOf,
                       Double unitCost, Double unitPrice, Long supplierId, String supplierName,
                       long supplierLinkCount, double minimumOrder, Integer leadTimeDays,
                       String leadTimeSource) { }

    private record Evaluation(
            String company, long outletId, int cover, ZoneId salesZone, LocalDate salesToday, List<Row> rows,
            ForecastPlan forecastPlan, InventoryMeta inventoryMeta,
            List<ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct> lines,
            int reviewRequired, Map<String, Integer> reviewIssueCounts,
            ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct detailLine,
            Instant salesDataAsOf, Instant inventoryDataAsOf, Instant dataAsOf) { }

    private record InventoryMeta(ReplenishmentWorkspaceView.InventoryHistory history, boolean draftEligible) { }
    private record SnapshotHistory(int observedDays, int gapDays, int invalidSnapshots,
                                   LocalDate firstBusinessDate, LocalDate latestBusinessDate) { }
    private record ForecastKey(long vendorId, long outletId, int horizonDays) { }
    private record CachedForecast(ForecastDtos.Response response, long expiresAtMillis) { }
    private record ForecastEstimate(List<ForecastDtos.Point> points, String quality, String confidence,
                                    String model, String selectionStatus, String selectionMetric) {
        boolean usable() {
            return "VALID".equals(quality) || "CENSORED_DEMAND".equals(quality);
        }
    }
    private record ForecastPlan(boolean available, String status, String modelSelection, String modelVersion,
                                Map<Long, ForecastEstimate> estimates, int horizonDays) {
        static ForecastPlan unavailable() {
            return new ForecastPlan(false, "UNAVAILABLE", RULES_METHOD, null, Map.of(), 0);
        }
        static ForecastPlan unavailable(String modelVersion) {
            return new ForecastPlan(false, "UNAVAILABLE", RULES_METHOD, modelVersion, Map.of(), 0);
        }
    }
}
