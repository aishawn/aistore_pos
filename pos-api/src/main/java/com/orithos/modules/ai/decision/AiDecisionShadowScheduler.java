package com.orithos.modules.ai.decision;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.pricing.NativePriceSuggestionService;
import com.orithos.modules.ai.pricing.PriceReviewBrief;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.replenishment.ReplenishmentPlan;
import com.orithos.modules.ai.replenishment.ReplenishmentWorkspaceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Generates store-scoped shadow audit rows. It never invokes purchase or price write services. */
@Component
public class AiDecisionShadowScheduler {
    private static final Logger log = LoggerFactory.getLogger(AiDecisionShadowScheduler.class);
    private static final Set<String> SYSTEM_AUTHORITIES = Set.of(
            TenantContext.PERM_QUERY, TenantContext.PERM_COST);

    private final JdbcTemplate jdbc;
    private final BusinessTimezoneService timezones;
    private final ReplenishmentWorkspaceService replenishment;
    private final NativePriceSuggestionService pricing;
    private final AiDecisionRepository repository;
    private final boolean enabled;
    private final int minimumInventoryHistoryDays;
    private final double minimumLeadTimeCoverage;
    private final int minimumValidLeadTimeSamples;
    private final boolean costGstVerified;

    public AiDecisionShadowScheduler(JdbcTemplate jdbc, BusinessTimezoneService timezones,
                                     ReplenishmentWorkspaceService replenishment,
                                     NativePriceSuggestionService pricing, AiDecisionRepository repository,
                                     @Value("${AI_DECISION_SHADOW_ENABLED:true}") boolean enabled,
                                     @Value("${AI_SHADOW_MIN_INVENTORY_HISTORY_DAYS:180}") int minimumInventoryHistoryDays,
                                     @Value("${AI_SHADOW_MIN_LEAD_TIME_COVERAGE:0.8}") double minimumLeadTimeCoverage,
                                     @Value("${AI_SHADOW_MIN_VALID_LEAD_TIME_SAMPLES:10}") int minimumValidLeadTimeSamples,
                                     @Value("${AI_SHADOW_COST_GST_VERIFIED:false}") boolean costGstVerified) {
        this.jdbc = jdbc;
        this.timezones = timezones;
        this.replenishment = replenishment;
        this.pricing = pricing;
        this.repository = repository;
        this.enabled = enabled;
        this.minimumInventoryHistoryDays = Math.max(1, minimumInventoryHistoryDays);
        this.minimumLeadTimeCoverage = Math.max(0, Math.min(1, minimumLeadTimeCoverage));
        this.minimumValidLeadTimeSamples = Math.max(1, minimumValidLeadTimeSamples);
        this.costGstVerified = costGstVerified;
    }

    @Scheduled(cron = "${AI_DECISION_SHADOW_CRON:0 55 23 * * *}", zone = "Australia/Melbourne")
    public void generateDailyShadowSnapshots() {
        if (!enabled) return;
        List<Store> stores = jdbc.query("""
                SELECT DISTINCT o.id AS outlet_id, o.vendor_id
                FROM shopfront_store_mapping m
                JOIN outlet o ON m.outlet_id = o.id::text AND o.deleted_at IS NULL
                WHERE m.enabled = TRUE
                ORDER BY o.id
                """, (rs, rowNum) -> new Store(rs.getLong("vendor_id"), rs.getLong("outlet_id")));
        for (Store store : stores) {
            try {
                generateForStore(store);
            } catch (RuntimeException error) {
                log.warn("AI shadow snapshot failed outletId={} exceptionType={}",
                        store.outletId(), error.getClass().getSimpleName());
            }
        }
    }

    private void generateForStore(Store store) {
        var zone = timezones.zoneForVendor(store.vendorId());
        LocalDate businessDate = LocalDate.now(zone);
        TenantContext tenant = new TenantContext(store.vendorId(), 0L, store.outletId(),
                List.of(store.outletId()), SYSTEM_AUTHORITIES);
        Readiness readiness = readiness(store.outletId(), businessDate);
        generateReplenishment(tenant, businessDate, zone.getId(), readiness);
        generatePricing(tenant, businessDate, zone.getId(), readiness);
    }

    private Readiness readiness(long outletId, LocalDate businessDate) {
        Integer snapshotDays = jdbc.queryForObject("""
                SELECT COUNT(*) FROM generate_series(?::date - (?::integer), ?::date - 1,
                                                     INTERVAL '1 day') expected(day)
                JOIN inventory_snapshot_capture capture
                  ON capture.outlet_id = ? AND capture.business_date = expected.day::date
                 AND capture.capture_status = 'COMPLETE'
                """, Integer.class, businessDate, minimumInventoryHistoryDays, businessDate, outletId);
        Map<String, Object> leadTimes = jdbc.queryForMap("""
                SELECT COUNT(receipt.id) FILTER (WHERE receipt.received_at IS NOT NULL) AS received_count,
                       COUNT(*) FILTER (WHERE receipt.id IS NOT NULL AND receipt.received_at IS NOT NULL
                                        AND order_row.sent_at IS NOT NULL
                                        AND receipt.received_at >= order_row.sent_at) AS valid_count
                FROM purchase_order order_row
                LEFT JOIN purchase_receipt receipt
                  ON receipt.order_id = order_row.id AND receipt.outlet_id = order_row.outlet_id
                WHERE order_row.outlet_id = ? AND order_row.type = 'ORDER'
                """, outletId);
        Map<String, Object> products = jdbc.queryForMap("""
                SELECT COUNT(*) AS active_count,
                       COUNT(*) FILTER (WHERE p.cost_percentage <> 0
                                        OR COALESCE(pc.landed_cost, pc.average_cost, pc.cost,
                                             CASE WHEN p.shopfront_source_updated_at IS NULL OR p.case_cost IS NOT NULL
                                                  THEN p.cost END) IS NULL
                                        OR COALESCE(pc.landed_cost, pc.average_cost, pc.cost,
                                             CASE WHEN p.shopfront_source_updated_at IS NULL OR p.case_cost IS NOT NULL
                                                  THEN p.cost END) <= 0
                                        OR p.tax_rate_id IS NULL OR p.cost_tax_rate_id IS NULL) AS cost_tax_issue_count
                FROM product p
                LEFT JOIN product_cost pc ON pc.product_id = p.id AND pc.outlet_id = p.outlet_id
                WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE'
                  AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                      SELECT 1 FROM product catalogue_scope
                      WHERE catalogue_scope.outlet_id = p.outlet_id
                        AND catalogue_scope.deleted_at IS NULL
                        AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
                """, outletId);
        int receivedCount = number(leadTimes.get("received_count"));
        int validLeadCount = number(leadTimes.get("valid_count"));
        int activeCount = number(products.get("active_count"));
        int costTaxIssueCount = number(products.get("cost_tax_issue_count"));
        double leadCoverage = receivedCount == 0 ? 0 : (double) validLeadCount / receivedCount;
        return new Readiness(snapshotDays == null ? 0 : snapshotDays, receivedCount, validLeadCount,
                leadCoverage, activeCount, costTaxIssueCount);
    }

    private void generateReplenishment(TenantContext tenant, LocalDate businessDate, String zone,
                                       Readiness readiness) {
        List<String> blockers = blockers(readiness, true);
        ReplenishmentPlan plan = replenishment.replenishmentSnapshot(tenant);
        if (!"VALID".equals(plan.dataQualityStatus())) blockers.add("NATIVE_PLAN_DATA_INCOMPLETE");
        Map<String, Object> quality = quality(readiness, blockers, zone);
        String status = blockers.isEmpty() ? "SHADOW" : "BLOCKED";
        Object decision = blockers.isEmpty()
                ? Map.of("mode", "SHADOW", "result", plan, "manualApprovalRequired", true)
                : Map.of("mode", "BLOCKED", "candidateCountSuppressed", true,
                        "reasonCodes", blockers, "manualApprovalRequired", true);
        Instant now = Instant.now();
        var id = repository.insertShadow(tenant, "REPLENISHMENT", plan.dataAsOf() == null ? now : plan.dataAsOf(),
                "shadow-replenishment-v1", status, businessDate, quality, decision);
        if (id != null) log.info("AI shadow snapshot created outletId={} type=REPLENISHMENT status={} businessDate={}",
                tenant.requireOutletId(), status, businessDate);
    }

    private void generatePricing(TenantContext tenant, LocalDate businessDate, String zone,
                                 Readiness readiness) {
        List<String> blockers = blockers(readiness, false);
        NativePriceSuggestionService.DetailedReview detailed = pricing.detailedReview(tenant);
        PriceReviewBrief review = detailed == null ? null : detailed.brief();
        if (detailed == null) blockers.add("PRICING_SOURCE_UNAVAILABLE");
        else {
            if (review.matchedProducts() < readiness.activeProductCount()) blockers.add("PRICING_REVIEW_TRUNCATED");
            if (review.top().stream().anyMatch(item -> "missing_cost".equals(item.status()))) blockers.add("MISSING_COST");
            if (review.top().stream().anyMatch(item -> item.status().startsWith("review_"))) blockers.add("TAX_OR_COST_REVIEW_REQUIRED");
        }
        Map<String, Object> quality = quality(readiness, blockers, zone);
        String status = blockers.isEmpty() ? "SHADOW" : "BLOCKED";
        // Persist the same evaluated page as /api/ai/decisions/pricing/preview. A blocked
        // snapshot keeps candidateCountSuppressed and its blocker codes; the evidence page
        // is still recorded so an operator can inspect what the gate was evaluating.
        Map<String, Object> decision = new LinkedHashMap<>();
        decision.put("mode", status);
        decision.put("manualApprovalRequired", true);
        if (blockers.isEmpty()) {
            decision.put("result", review);
        } else {
            decision.put("candidateCountSuppressed", true);
            decision.put("reasonCodes", blockers);
        }
        if (detailed != null) {
            decision.put("review", detailed.page());
            decision.put("engine", Map.of("status", "NATIVE_LEDGER", "version", detailed.page().engineVersion()));
            decision.put("itemsEvaluated", detailed.page().items().size());
            decision.put("catalogTotal", detailed.page().total());
        }
        Instant now = detailed == null ? Instant.now() : Instant.parse(detailed.page().generatedAt());
        var id = repository.insertShadow(tenant, "PRICING", now, "shadow-pricing-v1", status,
                businessDate, quality, decision);
        if (id != null) log.info("AI shadow snapshot created outletId={} type=PRICING status={} businessDate={}",
                tenant.requireOutletId(), status, businessDate);
    }

    private List<String> blockers(Readiness readiness, boolean needsReplenishment) {
        List<String> reasons = new ArrayList<>();
        if (readiness.inventorySnapshotDays() < minimumInventoryHistoryDays) reasons.add("INSUFFICIENT_CONSECUTIVE_INVENTORY_HISTORY");
        if (readiness.validLeadTimeCount() < minimumValidLeadTimeSamples
                || readiness.receiptEventCount() == 0
                || readiness.leadTimeCoverage() < minimumLeadTimeCoverage) {
            reasons.add("LOW_PURCHASE_LEAD_TIME_COVERAGE");
        }
        if (readiness.costTaxIssueCount() > 0) reasons.add("COST_OR_TAX_FIELDS_MISSING");
        if (!costGstVerified) reasons.add("COST_GST_BASIS_NOT_BUSINESS_VERIFIED");
        if (needsReplenishment && readiness.activeProductCount() == 0) reasons.add("NO_ACTIVE_PRODUCTS");
        return reasons;
    }

    private Map<String, Object> quality(Readiness readiness, List<String> blockers, String zone) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", blockers.isEmpty() ? "READY_FOR_SHADOW_REVIEW" : "BLOCKED");
        result.put("reasonCodes", List.copyOf(blockers));
        result.put("inventorySnapshotDays", readiness.inventorySnapshotDays());
        result.put("minimumInventorySnapshotDays", minimumInventoryHistoryDays);
        result.put("actualPurchaseReceiptEvents", readiness.receiptEventCount());
        result.put("validSentToReceiptDurations", readiness.validLeadTimeCount());
        result.put("minimumValidLeadTimeSamples", minimumValidLeadTimeSamples);
        result.put("validLeadTimeCoverage", readiness.leadTimeCoverage());
        result.put("minimumLeadTimeCoverage", minimumLeadTimeCoverage);
        result.put("leadTimeCoverageDenominator", "purchase_receipt rows with received_at");
        result.put("activeProducts", readiness.activeProductCount());
        result.put("costOrTaxFieldIssues", readiness.costTaxIssueCount());
        result.put("costGstBasisBusinessVerified", costGstVerified);
        result.put("businessTimeZone", zone);
        result.put("sourceTimestampSemantics", "queried_at; source domains do not provide a unified transaction snapshot");
        result.put("queriedAt", Instant.now());
        return result;
    }

    private static int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private record Store(long vendorId, long outletId) { }
    private record Readiness(int inventorySnapshotDays, int receiptEventCount, int validLeadTimeCount,
                             double leadTimeCoverage, int activeProductCount, int costTaxIssueCount) { }
}
