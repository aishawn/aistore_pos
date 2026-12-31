package com.orithos.modules.ai.pricing;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.product.CompetitorReferenceService;
import com.orithos.modules.product.ShopfrontProductOfferService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Single server-side source of truth for margin-based price suggestions.
 *
 * <p>The page, assistant brief, decision preview and shadow snapshot all use
 * this query and {@link PriceSuggestionPolicy}; the browser no longer prices
 * products itself. Sales are net completed store-timezone units for the 28
 * business days ending today. Cost provenance is returned with every result.
 */
@Service
public class PriceSuggestionService {
    public static final double DEFAULT_MARGIN = 0.30;
    public static final double DEFAULT_MAX_RAISE_PCT = 0.20;
    public static final String ENGINE_VERSION = "margin-review-v6";
    public static final int MAX_LIMIT = 100;
    private static final Logger log = LoggerFactory.getLogger(PriceSuggestionService.class);

    private static final String SEARCH_CLAUSE = """
              AND (
                  p.name ILIKE ?
                  OR EXISTS (SELECT 1 FROM product_barcode pb WHERE pb.product_id = p.id AND pb.code ILIKE ?)
                  OR EXISTS (SELECT 1 FROM product_supplier ps WHERE ps.product_id = p.id AND ps.code ILIKE ?)
                  OR p.region ILIKE ?
                  OR p.vintage ILIKE ?
              )
            """;

    private static final String SUGGESTION_SQL = """
            WITH bounds AS (
                SELECT (CURRENT_TIMESTAMP AT TIME ZONE ?)::date AS today
            ), sold AS (
                SELECT si.product_id, SUM(si.quantity) AS units
                FROM sale s
                JOIN sale_item si ON si.sale_id = s.id AND si.outlet_id = s.outlet_id
                CROSS JOIN bounds b
                WHERE s.outlet_id = ? AND s.status = 'COMPLETED' AND s.refund_reason IS NULL
                  AND s.linked_sale_id IS NULL AND COALESCE(s.total_price, 0) >= 0
                  AND COALESCE(s.business_date, s.local_sold_at::date, s.created_at::date)
                      BETWEEN b.today - 27 AND b.today
                GROUP BY si.product_id
            )
            SELECT p.id, p.name, p.type, p.abv, p.volume_ml, p.vintage,
                   c.name AS category_name,
                   (SELECT pp.price FROM product_price pp
                    WHERE pp.product_id = p.id AND pp.outlet_id = p.outlet_id
                    ORDER BY pp.quantity, pp.id LIMIT 1) AS current_price,
                   (SELECT pp.quantity FROM product_price pp
                    WHERE pp.product_id = p.id AND pp.outlet_id = p.outlet_id
                    ORDER BY pp.quantity, pp.id LIMIT 1) AS current_tier_quantity,
                   CASE WHEN COALESCE(p.cost_percentage, 0) <> 0 THEN NULL
                        WHEN pc.landed_cost > 0 THEN pc.landed_cost
                        WHEN pc.average_cost > 0 THEN pc.average_cost
                        WHEN pc.cost > 0 THEN pc.cost
                        WHEN (p.shopfront_source_updated_at IS NULL OR p.case_cost IS NOT NULL) AND p.cost > 0 THEN p.cost
                        ELSE NULL END AS unit_cost,
                   CASE WHEN COALESCE(p.cost_percentage, 0) <> 0 THEN 'cost_percentage'
                        WHEN pc.landed_cost > 0 THEN 'product_cost.landed_cost'
                        WHEN pc.average_cost > 0 THEN 'product_cost.average_cost'
                        WHEN pc.cost > 0 THEN 'product_cost.cost'
                        WHEN (p.shopfront_source_updated_at IS NULL OR p.case_cost IS NOT NULL) AND p.cost > 0 THEN 'product.cost'
                        ELSE 'missing' END AS resolved_cost_source,
                   pc.cost_basis AS cost_basis,
                   pc.observed_at AS cost_observed_at,
                   pc.sample_units AS cost_sample_units,
                   tr.amount AS tax_percent,
                   COALESCE(inv.total_qty, 0) AS on_hand,
                   COALESCE(sold.units, 0) AS sold_units,
                   (SELECT pb.code FROM product_barcode pb
                    WHERE pb.product_id = p.id AND pb.code IS NOT NULL AND BTRIM(pb.code) <> ''
                    ORDER BY pb.id LIMIT 1) AS sku,
                   (SELECT MAX(ppc.changed_at)
                    FROM product_price_change ppc
                    WHERE ppc.product_id = p.id AND ppc.outlet_id = p.outlet_id
                      AND ppc.old_price IS NOT NULL) AS last_price_changed_at,
                   COALESCE(ppl.locked, FALSE) AS price_locked,
                   ppl.locked_until AS price_locked_until,
                   ppl.reason AS price_lock_reason
            FROM product p
            LEFT JOIN category c ON c.id = p.category_id AND c.outlet_id = p.outlet_id
            LEFT JOIN product_cost pc ON pc.product_id = p.id AND pc.outlet_id = p.outlet_id
            LEFT JOIN product_price_lock ppl ON ppl.product_id = p.id AND ppl.outlet_id = p.outlet_id
            LEFT JOIN tax_rate tr ON tr.id = p.tax_rate_id AND tr.outlet_id = p.outlet_id AND tr.deleted_at IS NULL
            LEFT JOIN (
                SELECT product_id, outlet_id, SUM(GREATEST(quantity, 0)) AS total_qty
                FROM product_inventory GROUP BY product_id, outlet_id
            ) inv ON inv.product_id = p.id AND inv.outlet_id = p.outlet_id
            LEFT JOIN sold ON sold.product_id = p.id
            WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE'
              AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                  SELECT 1 FROM product catalogue_scope
                  WHERE catalogue_scope.outlet_id = p.outlet_id
                    AND catalogue_scope.deleted_at IS NULL
                    AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
            """;

    private static final String SUGGESTION_TAIL = """
            ORDER BY COALESCE(sold.units, 0) DESC, p.name, p.id
            LIMIT ? OFFSET ?
            """;

    private static final String COUNT_SQL = """
            SELECT COUNT(*) FROM product p
            WHERE p.outlet_id = ? AND p.deleted_at IS NULL AND p.status = 'ACTIVE'
              AND (p.shopfront_catalog_confirmed IS TRUE OR NOT EXISTS (
                  SELECT 1 FROM product catalogue_scope
                  WHERE catalogue_scope.outlet_id = p.outlet_id
                    AND catalogue_scope.deleted_at IS NULL
                    AND catalogue_scope.shopfront_catalog_confirmed IS TRUE))
            """;

    private final JdbcTemplate jdbc;
    private final BusinessTimezoneService businessTimezone;
    private final CompetitorReferenceService marketReference;
    private final PricingProperties properties;
    private final ShopfrontProductOfferService promotions;

    public PriceSuggestionService(JdbcTemplate jdbc, BusinessTimezoneService businessTimezone,
                                  CompetitorReferenceService marketReference, PricingProperties properties) {
        this(jdbc, businessTimezone, marketReference, properties, null);
    }

    @Autowired
    public PriceSuggestionService(JdbcTemplate jdbc, BusinessTimezoneService businessTimezone,
                                  CompetitorReferenceService marketReference, PricingProperties properties,
                                  ShopfrontProductOfferService promotions) {
        this.jdbc = jdbc;
        this.businessTimezone = businessTimezone;
        this.marketReference = marketReference;
        this.properties = properties == null ? new PricingProperties() : properties;
        this.promotions = promotions;
    }

    public PriceSuggestionPage page(TenantContext tenant, double marginTarget, int offset, int limit,
                                    String productSearch) {
        if (tenant == null) return null;
        Long outletId = tenant.requireOutletId();
        if (outletId == null) return null;
        return page(tenant.vendorId(), outletId, marginTarget, offset, limit, productSearch);
    }

    public PriceSuggestionPage page(long vendorId, long outletId, double marginTarget, int offset, int limit,
                                    String productSearch) {
        double margin = normalizeMargin(marginTarget);
        int size = Math.max(1, Math.min(limit, MAX_LIMIT));
        int safeOffset = Math.max(0, offset);
        String search = productSearch == null || productSearch.isBlank() ? null : productSearch.trim();
        String zoneId = businessTimezone.zoneForVendor(vendorId).getId();

        List<Object> arguments = new ArrayList<>();
        arguments.add(zoneId);
        arguments.add(outletId);
        arguments.add(outletId);
        String where = "";
        if (search != null) {
            String pattern = "%" + search + "%";
            for (int i = 0; i < 5; i++) arguments.add(pattern);
            where = SEARCH_CLAUSE;
        }
        arguments.add(size);
        arguments.add(safeOffset);

        List<SuggestionRow> rows = jdbc.query(SUGGESTION_SQL + where + SUGGESTION_TAIL,
                (rs, rowNum) -> mapRow(rs), arguments.toArray());
        long total;
        if (search == null) {
            Long value = jdbc.queryForObject(COUNT_SQL, Long.class, outletId);
            total = value == null ? 0L : value;
        } else {
            String pattern = "%" + search + "%";
            Long value = jdbc.queryForObject(COUNT_SQL + SEARCH_CLAUSE, Long.class,
                    outletId, pattern, pattern, pattern, pattern, pattern);
            total = value == null ? 0L : value;
        }
        List<PriceSuggestionView> items = evaluateRows(rows, margin, vendorId, outletId,
                properties.getMaxRaisePct(), null, strategyConfig());
        return new PriceSuggestionPage(margin, items, total, safeOffset / size + 1, size,
                Instant.now().toString(), ENGINE_VERSION);
    }

    /** First page used by the assistant/preview so every surface shares one calculation. */
    public List<PriceSuggestionView> firstPage(long vendorId, long outletId, double marginTarget, String search) {
        return page(vendorId, outletId, marginTarget, 0, 80, search).items();
    }

    /**
     * Queue-level funnel over every product matching the same search and store
     * scope as {@link #page}. Rows are evaluated in bounded batches so the
     * market and promotion lookups stay within a sane query size.
     */
    public PriceSuggestionMetricsReport metrics(long vendorId, long outletId, double marginTarget,
                                                String productSearch) {
        double margin = normalizeMargin(marginTarget);
        String search = productSearch == null || productSearch.isBlank() ? null : productSearch.trim();
        String zoneId = businessTimezone.zoneForVendor(vendorId).getId();
        List<Object> arguments = new ArrayList<>();
        arguments.add(zoneId);
        arguments.add(outletId);
        arguments.add(outletId);
        String where = "";
        if (search != null) {
            String pattern = "%" + search + "%";
            for (int i = 0; i < 5; i++) arguments.add(pattern);
            where = SEARCH_CLAUSE;
        }
        List<SuggestionRow> rows = jdbc.query(SUGGESTION_SQL + where + "  ORDER BY p.id\n",
                (rs, rowNum) -> mapRow(rs), arguments.toArray());
        List<PriceSuggestionView> views = new ArrayList<>(rows.size());
        Set<Long> verifiedMarketProductIds = new HashSet<>();
        // Parse the active-promotion snapshot once for the whole queue instead
        // of repeating the same lookup and JSON scan for every 200-row batch.
        PromotionSnapshot promotionSnapshot = loadPromotions(vendorId, outletId,
                rows.stream().map(SuggestionRow::id).toList());
        int batchSize = 200;
        for (int from = 0; from < rows.size(); from += batchSize) {
            int to = Math.min(rows.size(), from + batchSize);
            views.addAll(evaluateRows(rows.subList(from, to), margin, vendorId, outletId,
                    properties.getMaxRaisePct(), verifiedMarketProductIds, strategyConfig(), promotionSnapshot));
        }
        return PriceSuggestionMetricsReport.from(margin, views, verifiedMarketProductIds,
                Instant.now().toString(), ENGINE_VERSION);
    }

    /**
     * Re-evaluates one product through the same query and policy, used to verify
     * a client's suggestionId before an interaction or outcome is recorded.
     * Returns null when the product is not an active product of this outlet.
     */
    public PriceSuggestionView suggestionForProduct(long vendorId, long outletId, long productId, double marginTarget) {
        double margin = normalizeMargin(marginTarget);
        String zoneId = businessTimezone.zoneForVendor(vendorId).getId();
        List<Object> arguments = new ArrayList<>();
        arguments.add(zoneId);
        arguments.add(outletId);
        arguments.add(outletId);
        arguments.add(productId);
        arguments.add(1);
        arguments.add(0);
        List<SuggestionRow> rows = jdbc.query(SUGGESTION_SQL + "  AND p.id = ?\n" + SUGGESTION_TAIL,
                (rs, rowNum) -> mapRow(rs), arguments.toArray());
        List<PriceSuggestionView> items = evaluateRows(rows, margin, vendorId, outletId,
                properties.getMaxRaisePct(), null, strategyConfig());
        return items.isEmpty() ? null : items.getFirst();
    }

    public static double normalizeMargin(double marginTarget) {
        return marginTarget > 0 && marginTarget < 1 ? marginTarget : DEFAULT_MARGIN;
    }

    static PriceSuggestionView evaluate(SuggestionRow row, double marginTarget) {
        return evaluate(row, marginTarget, 0L, 0L, null, DEFAULT_MAX_RAISE_PCT);
    }

    static PriceSuggestionView evaluate(SuggestionRow row, double marginTarget, long vendorId, long outletId) {
        return evaluate(row, marginTarget, vendorId, outletId, null, DEFAULT_MAX_RAISE_PCT);
    }

    static PriceSuggestionView evaluate(SuggestionRow row, double marginTarget, long vendorId, long outletId,
                                        MarketContext market) {
        return evaluate(row, marginTarget, vendorId, outletId, market, DEFAULT_MAX_RAISE_PCT);
    }

    static PriceSuggestionView evaluate(SuggestionRow row, double marginTarget, long vendorId, long outletId,
                                        MarketContext market, double maxRaisePct) {
        return evaluate(row, marginTarget, vendorId, outletId, market, maxRaisePct, GuardContext.legacy());
    }

    static PriceSuggestionView evaluate(SuggestionRow row, double marginTarget, long vendorId, long outletId,
                                        MarketContext market, double maxRaisePct, GuardContext guard) {
        return evaluate(row, marginTarget, vendorId, outletId, market, maxRaisePct, guard, null);
    }

    static PriceSuggestionView evaluate(SuggestionRow row, double marginTarget, long vendorId, long outletId,
                                        MarketContext market, double maxRaisePct, GuardContext guard,
                                        PricingStrategyEngine.Config strategyConfig) {
        GuardContext safeGuard = guard == null ? GuardContext.legacy() : guard;
        PriceSuggestionPolicy.Evaluation evaluation = PriceSuggestionPolicy.evaluate(
                new PriceSuggestionPolicy.Input(row.type(), row.categoryName(), row.currentPrice(), row.cost(),
                        row.taxPercent(), row.onHand(), row.costSource()), marginTarget);
        boolean costsProvenance = "product_cost.landed_cost".equals(row.costSource());
        String vintage = row.vintage() == null || row.vintage().isBlank() ? null : row.vintage().trim();
        String status = evaluation.status();
        String reason = evaluation.reason();
        List<String> reasonCodes = evaluation.reasonCodes();
        Double suggestedPrice = evaluation.suggestedPrice();
        Double suggestedMargin = evaluation.suggestedMargin();
        Double suggestedNetPrice = evaluation.suggestedNetPrice();
        Double suggestedGst = evaluation.suggestedGst();
        Double marginCandidatePrice = null;
        String marketStatus = null;
        Double marketReferencePrice = null;
        Double marketCandidateGap = null;
        Integer marketSourceCount = null;
        String cooldownUntil = null;
        // An explicit store-scoped manual hold pauses automatic increases. The
        // target price stays visible as a review candidate; a person may still
        // edit the product price directly in the ledger.
        boolean lockActive = row.priceLocked()
                && (row.priceLockUntil() == null || safeGuard.now().isBefore(row.priceLockUntil()));
        if (PriceSuggestionPolicy.RAISE.equals(status) && suggestedPrice != null && lockActive) {
            status = PriceSuggestionPolicy.REVIEW_LOCKED;
            marginCandidatePrice = suggestedPrice;
            reasonCodes = withCode(reasonCodes, "MANUAL_PRICE_LOCK");
            String lockReason = row.priceLockReason() == null || row.priceLockReason().isBlank()
                    ? "No reason recorded" : row.priceLockReason().strip();
            String lockExpiry = row.priceLockUntil() == null
                    ? "until it is released" : "until " + row.priceLockUntil();
            reason = String.format(Locale.ROOT,
                    "%s A manual price lock is active %s (%s). Release the lock before applying an AI price "
                            + "suggestion; direct manual edits in the product ledger are not blocked.",
                    reason, lockExpiry, lockReason);
            suggestedPrice = null;
            suggestedMargin = null;
            suggestedNetPrice = null;
            suggestedGst = null;
        }
        // Cost evidence must be complete and fresh before a margin-based result
        // can be executable. The legacy fallback columns have no observation
        // provenance, so they remain visible for diagnostics but cannot raise a
        // price automatically.
        if (PriceSuggestionPolicy.RAISE.equals(status) || PriceSuggestionPolicy.OK.equals(status)) {
            CostEvidenceIssue costIssue = costEvidenceIssue(row, safeGuard);
            if (costIssue != null) {
                Double candidate = suggestedPrice;
                status = PriceSuggestionPolicy.REVIEW_COST;
                if (candidate != null) marginCandidatePrice = candidate;
                reasonCodes = withCode(reasonCodes, costIssue.code());
                reason = reason + " " + costIssue.message();
                suggestedPrice = null;
                suggestedMargin = null;
                suggestedNetPrice = null;
                suggestedGst = null;
            }
        }
        // A price that is part of a live promotion needs the promotion reviewed
        // before an automatic raise. Promotion lookup failures fail closed: we
        // cannot prove the price is safe to raise, so every raise waits for a
        // person instead of silently bypassing the promotion guard.
        if (PriceSuggestionPolicy.RAISE.equals(status) && suggestedPrice != null) {
            if (safeGuard.promotionLookupFailed()) {
                status = PriceSuggestionPolicy.REVIEW_PROMOTION;
                marginCandidatePrice = suggestedPrice;
                reasonCodes = withCode(reasonCodes, "PROMOTION_STATUS_UNAVAILABLE");
                reason = String.format(Locale.ROOT,
                        "%s The promotion status could not be verified, so automatic increases are paused. "
                                + "Check the Shopfront promotion snapshot before changing this price.",
                        reason);
                suggestedPrice = null;
                suggestedMargin = null;
                suggestedNetPrice = null;
                suggestedGst = null;
            } else if (safeGuard.activePromotions().containsKey(row.id())) {
                status = PriceSuggestionPolicy.REVIEW_PROMOTION;
                marginCandidatePrice = suggestedPrice;
                reasonCodes = withCode(reasonCodes, "PROMOTION_ACTIVE");
                reason = String.format(Locale.ROOT,
                        "%s The product is in an active promotion (%s). Review the promotion price before raising "
                                + "the shelf price.",
                        reason, safeGuard.activePromotions().get(row.id()));
                suggestedPrice = null;
                suggestedMargin = null;
                suggestedNetPrice = null;
                suggestedGst = null;
            }
        }
        // A recently changed default shelf price must settle before another
        // automatic raise is proposed. This is a review state, not a silent
        // suppression: the candidate price and cooldown deadline stay visible.
        if (PriceSuggestionPolicy.RAISE.equals(status) && suggestedPrice != null
                && row.lastPriceChangedAt() != null && safeGuard.cooldownDays() > 0) {
            Instant until = row.lastPriceChangedAt().plus(safeGuard.cooldownDays(), ChronoUnit.DAYS);
            if (safeGuard.now().isBefore(until)) {
                status = PriceSuggestionPolicy.REVIEW_COOLDOWN;
                marginCandidatePrice = suggestedPrice;
                cooldownUntil = until.toString();
                reasonCodes = withCode(reasonCodes, "PRICE_CHANGE_COOLDOWN");
                reason = String.format(Locale.ROOT,
                        "%s The default shelf price was last changed at %s; automatic increases are paused until %s "
                                + "(%d-day cooldown).",
                        reason, row.lastPriceChangedAt(), until, safeGuard.cooldownDays());
                suggestedPrice = null;
                suggestedMargin = null;
                suggestedNetPrice = null;
                suggestedGst = null;
            }
        }
        // A single review may not leap straight to a margin-target price far above
        // today's shelf price. Oversized steps stay in a review state with the
        // target price preserved for a person to inspect.
        if (PriceSuggestionPolicy.RAISE.equals(status) && suggestedPrice != null
                && row.currentPrice() != null && row.currentPrice() > 0) {
            double raisePct = suggestedPrice / row.currentPrice() - 1;
            if (raisePct > maxRaisePct + 1e-9) {
                status = PriceSuggestionPolicy.REVIEW_COST;
                marginCandidatePrice = suggestedPrice;
                List<String> codes = new ArrayList<>(reasonCodes);
                codes.add("RAISE_EXCEEDS_MAX_STEP");
                reasonCodes = List.copyOf(codes);
                reason = String.format(Locale.ROOT,
                        "%s A margin-target price of $%.2f would raise the shelf price by %.1f%%, above the %.0f%% "
                                + "single-review limit. Verify the cost and demand before changing the price.",
                        reason, suggestedPrice, raisePct * 100, maxRaisePct * 100);
                suggestedPrice = null;
                suggestedMargin = null;
                suggestedNetPrice = null;
                suggestedGst = null;
            }
        }
        // Market evidence is a guard, not an optional extra. If no fresh verified
        // reference exists for this product/tier, a raise cannot be applied
        // automatically; it is returned as a market review with an explicit code.
        if (PriceSuggestionPolicy.RAISE.equals(status) && suggestedPrice != null
                && (market == null || !"OK".equals(market.status())
                || market.sourceCount() < 2 || market.referenceUnitPrice() <= 0)) {
            status = PriceSuggestionPolicy.REVIEW_MARKET;
            marginCandidatePrice = suggestedPrice;
            String code;
            if (market == null) {
                code = "MARKET_REFERENCE_UNAVAILABLE";
            } else if ("STALE".equals(market.status())) {
                code = "MARKET_REFERENCE_STALE";
            } else if (market.sourceCount() < 2 || market.referenceUnitPrice() <= 0) {
                code = "MARKET_REFERENCE_INSUFFICIENT";
            } else {
                code = "MARKET_REFERENCE_UNVERIFIED";
            }
            marketStatus = market == null || market.status() == null ? "UNAVAILABLE" : market.status();
            marketReferencePrice = market != null && market.referenceUnitPrice() > 0
                    ? round4(market.referenceUnitPrice()) : null;
            marketSourceCount = market == null ? 0 : market.sourceCount();
            List<String> codes = new ArrayList<>(reasonCodes);
            codes.add(code);
            reasonCodes = List.copyOf(codes);
            reason = String.format(Locale.ROOT,
                    "%s A margin-target price of $%.2f needs a fresh verified local market reference before it "
                            + "can be applied (market data: %s, %d sources).",
                    reason, suggestedPrice, marketStatus, marketSourceCount);
            suggestedPrice = null;
            suggestedMargin = null;
            suggestedNetPrice = null;
            suggestedGst = null;
        } else if (PriceSuggestionPolicy.RAISE.equals(status) && market != null && "OK".equals(market.status())
                && market.sourceCount() >= 2 && market.referenceUnitPrice() > 0 && suggestedPrice != null) {
            double candidateGap = suggestedPrice / market.referenceUnitPrice() - 1;
            if (market.gapPct() > 0.15 || candidateGap > 0.15) {
                status = PriceSuggestionPolicy.REVIEW_MARKET;
                marginCandidatePrice = suggestedPrice;
                marketStatus = market.status();
                marketReferencePrice = round4(market.referenceUnitPrice());
                marketCandidateGap = round4(candidateGap);
                marketSourceCount = market.sourceCount();
                List<String> codes = new ArrayList<>(reasonCodes);
                codes.add("ABOVE_VERIFIED_MARKET");
                reasonCodes = List.copyOf(codes);
                reason = String.format(Locale.ROOT,
                        "%s A margin-target price of $%.2f would be %.1f%% above the verified local market reference "
                                + "of $%.2f (%d sources). Review the market position before raising the price.",
                        reason, suggestedPrice, candidateGap * 100, market.referenceUnitPrice(), market.sourceCount());
                suggestedPrice = null;
                suggestedMargin = null;
                suggestedNetPrice = null;
                suggestedGst = null;
            }
        }
        // Phase 1: if the margin path has no executable raise (the product is
        // already at/above target), an optional strategy may propose a bounded
        // lower or clearance. It never bypasses the cost-evidence check above
        // and remains advisory until a person applies it.
        if (PriceSuggestionPolicy.OK.equals(status) && suggestedPrice == null && strategyConfig != null) {
            boolean cooldownActive = row.lastPriceChangedAt() != null && safeGuard.cooldownDays() > 0
                    && safeGuard.now().isBefore(row.lastPriceChangedAt().plus(safeGuard.cooldownDays(), ChronoUnit.DAYS));
            PricingStrategyEngine.Decision strategy = PricingStrategyEngine.decide(
                    new PricingStrategyEngine.Input(vendorId, outletId, row.categoryName(), row.currentPrice(),
                            row.cost(), row.taxPercent(), row.onHand(), row.soldUnits(),
                            market == null ? null : new PricingStrategyEngine.Market(
                                    market.referenceUnitPrice(), market.sourceCount(), market.status()),
                            lockActive, safeGuard.activePromotions().containsKey(row.id()),
                            safeGuard.promotionLookupFailed(), cooldownActive),
                    strategyConfig);
            if (strategy.actionable()) {
                PriceSuggestionMath.TaxTotals reduced = PriceSuggestionMath.computeSimpleTaxTotals(
                        strategy.suggestedPrice(),
                        List.of(new SuggestionTax(0, row.taxPercent(), "percent", true, false)));
                if (reduced != null) {
                    status = strategy.status();
                    suggestedPrice = strategy.suggestedPrice();
                    suggestedMargin = strategy.suggestedMargin();
                    reason = strategy.reason();
                    reasonCodes = strategy.reasonCodes();
                    suggestedNetPrice = reduced.totalExcluded();
                    suggestedGst = roundCents(strategy.suggestedPrice() - reduced.totalExcluded());
                }
            }
        }
        PriceSuggestionView withoutIdentity = new PriceSuggestionView(
                row.id(), row.name(), row.sku() == null ? "" : row.sku(), row.abv(), row.volumeMl(), vintage,
                "units", row.soldUnits(), row.onHand(), row.cost(), row.currentPrice(), evaluation.currentMargin(),
                suggestedPrice, suggestedMargin, status, reason,
                reasonCodes, evaluation.currentNetPrice(), evaluation.currentGst(),
                suggestedNetPrice, suggestedGst, row.currentPrice(),
                suggestedPrice, row.costSource(),
                costsProvenance ? row.costBasis() : null,
                costsProvenance ? row.costObservedAt() : null,
                costsProvenance ? row.costSampleUnits() : null,
                row.taxPercent(), row.type(), row.categoryName(), null, null,
                marginCandidatePrice, marketStatus, marketReferencePrice, marketCandidateGap, marketSourceCount,
                cooldownUntil);
        String inputsHash = PriceSuggestionIdentity.inputsHash(vendorId, outletId, marginTarget, withoutIdentity);
        return new PriceSuggestionView(
                withoutIdentity.id(), withoutIdentity.name(), withoutIdentity.sku(), withoutIdentity.abv(),
                withoutIdentity.volumeMl(), withoutIdentity.vintage(), withoutIdentity.unit(),
                withoutIdentity.soldUnits(), withoutIdentity.onHand(), withoutIdentity.cost(),
                withoutIdentity.currentPrice(), withoutIdentity.currentMargin(), withoutIdentity.suggestedPrice(),
                withoutIdentity.suggestedMargin(), withoutIdentity.status(), withoutIdentity.reason(),
                withoutIdentity.reasonCodes(), withoutIdentity.currentNetPrice(), withoutIdentity.currentGst(),
                withoutIdentity.suggestedNetPrice(), withoutIdentity.suggestedGst(),
                withoutIdentity.currentListPrice(), withoutIdentity.suggestedListPrice(),
                withoutIdentity.costSource(), withoutIdentity.costBasis(), withoutIdentity.costObservedAt(),
                withoutIdentity.costSampleUnits(), withoutIdentity.taxPercent(), withoutIdentity.type(),
                withoutIdentity.categoryName(), PriceSuggestionIdentity.suggestionId(inputsHash), inputsHash,
                withoutIdentity.marginCandidatePrice(), withoutIdentity.marketStatus(),
                withoutIdentity.marketReferenceUnitPrice(), withoutIdentity.marketCandidateGapPct(),
                withoutIdentity.marketSourceCount(), withoutIdentity.cooldownUntil());
    }

    private List<PriceSuggestionView> evaluateRows(List<SuggestionRow> rows, double marginTarget,
                                                   long vendorId, long outletId, double maxRaisePct) {
        return evaluateRows(rows, marginTarget, vendorId, outletId, maxRaisePct, null);
    }

    private List<PriceSuggestionView> evaluateRows(List<SuggestionRow> rows, double marginTarget,
                                                   long vendorId, long outletId, double maxRaisePct,
                                                   Set<Long> verifiedMarketProductIds) {
        return evaluateRows(rows, marginTarget, vendorId, outletId, maxRaisePct,
                verifiedMarketProductIds, null);
    }

    private List<PriceSuggestionView> evaluateRows(List<SuggestionRow> rows, double marginTarget,
                                                   long vendorId, long outletId, double maxRaisePct,
                                                   Set<Long> verifiedMarketProductIds,
                                                   PricingStrategyEngine.Config strategyConfig) {
        return evaluateRows(rows, marginTarget, vendorId, outletId, maxRaisePct,
                verifiedMarketProductIds, strategyConfig, null);
    }

    private List<PriceSuggestionView> evaluateRows(List<SuggestionRow> rows, double marginTarget,
                                                   long vendorId, long outletId, double maxRaisePct,
                                                   Set<Long> verifiedMarketProductIds,
                                                   PricingStrategyEngine.Config strategyConfig,
                                                   PromotionSnapshot preloadedPromotions) {
        if (rows.isEmpty()) return List.of();
        List<Long> productIds = rows.stream().map(SuggestionRow::id).toList();
        PromotionSnapshot snapshot = preloadedPromotions != null
                ? preloadedPromotions
                : loadPromotions(vendorId, outletId, productIds);
        GuardContext guard = new GuardContext(Instant.now(), properties.getMaxCostAgeDays(),
                properties.getCooldownDays(), snapshot.activePromotions(), snapshot.lookupFailed());
        Map<Long, Map<Double, MarketContext>> markets = marketContexts(vendorId, outletId, productIds);
        List<PriceSuggestionView> views = new ArrayList<>(rows.size());
        for (SuggestionRow row : rows) {
            MarketContext market = markets.getOrDefault(row.id(), Map.of()).get(round4(row.tierQuantity()));
            if (verifiedMarketProductIds != null && market != null && "OK".equals(market.status())
                    && market.sourceCount() >= 2 && market.referenceUnitPrice() > 0) {
                verifiedMarketProductIds.add(row.id());
            }
            views.add(evaluate(row, marginTarget, vendorId, outletId,
                    market, maxRaisePct, guard, strategyConfig));
        }
        return views;
    }

    private PromotionSnapshot loadPromotions(long vendorId, long outletId, List<Long> productIds) {
        if (promotions == null || productIds.isEmpty()) return new PromotionSnapshot(Map.of(), false);
        try {
            Map<Long, String> found = promotions.activePromotions(vendorId, outletId, productIds,
                    Duration.ofHours(properties.getPromotionSnapshotMaxAgeHours()));
            return new PromotionSnapshot(found == null ? Map.of() : found, false);
        } catch (RuntimeException unavailable) {
            log.warn("Promotion lookup failed for vendor {} outlet {}; raises will require promotion review",
                    vendorId, outletId, unavailable);
            return new PromotionSnapshot(Map.of(), true);
        }
    }

    /**
     * Reads the single-unit market reference the existing competitor policy already
     * exposes. If the lookup is unavailable the result has no market context, and
     * the guard turns any would-be raise into an explicit market review.
     */
    private Map<Long, Map<Double, MarketContext>> marketContexts(long vendorId, long outletId, List<Long> productIds) {
        if (marketReference == null || productIds.isEmpty()) return Map.of();
        List<Map<String, Object>> references;
        try {
            references = marketReference.forProducts(vendorId, outletId, productIds);
        } catch (RuntimeException unavailable) {
            log.warn("Market reference lookup failed for vendor {} outlet {}; raises will require market review",
                    vendorId, outletId, unavailable);
            return Map.of();
        }
        if (references == null) return Map.of();
        Map<Long, Map<Double, MarketContext>> result = new HashMap<>();
        for (Map<String, Object> reference : references) {
            if (reference == null || !(reference.get("productId") instanceof Number productId)
                    || !(reference.get("tiers") instanceof List<?> tiers)) continue;
            for (Object raw : tiers) {
                if (!(raw instanceof Map<?, ?> tier)
                        || !(tier.get("quantity") instanceof Number quantity)) continue;
                if (tier.get("referenceUnitPrice") instanceof Number referenceUnit
                        && tier.get("gapPct") instanceof Number gap
                        && tier.get("sourceCount") instanceof Number sourceCount) {
                    Object status = tier.get("status");
                    result.computeIfAbsent(productId.longValue(), key -> new HashMap<>())
                            .put(round4(quantity.doubleValue()), new MarketContext(
                                    referenceUnit.doubleValue(), gap.doubleValue(), sourceCount.intValue(),
                                    status == null ? null : String.valueOf(status)));
                }
            }
        }
        return result;
    }

    private static double round4(double value) {
        return Math.round(value * 10_000d) / 10_000d;
    }

    private static double roundCents(double value) {
        return Math.round(value * 100d) / 100d;
    }

    private PricingStrategyEngine.Config strategyConfig() {
        return properties.isStrategyEnabled() ? properties.strategyConfig() : null;
    }

    private static List<String> withCode(List<String> codes, String code) {
        if (codes.contains(code)) return codes;
        List<String> result = new ArrayList<>(codes);
        result.add(code);
        return List.copyOf(result);
    }

    private static CostEvidenceIssue costEvidenceIssue(SuggestionRow row, GuardContext guard) {
        if (!"product_cost.landed_cost".equals(row.costSource())) {
            return new CostEvidenceIssue("COST_SOURCE_UNVERIFIED",
                    "The selected cost source has no verified landed-cost provenance. Review the cost source before changing this price.");
        }
        String basis = row.costBasis();
        // AS_RECORDED is the canonical basis ProductCostLedger writes for
        // purchase-derived landed cost; EXCLUDES_GST is a known valid basis.
        // Any other basis (for example INCLUDES_GST or an unknown value) is
        // unsafe to feed directly into a margin calculation.
        if (basis == null || basis.isBlank()
                || (!"AS_RECORDED".equals(basis) && !"EXCLUDES_GST".equals(basis))) {
            return new CostEvidenceIssue("COST_BASIS_UNVERIFIED",
                    "The landed cost has no verified tax basis. Correct the cost basis before changing this price.");
        }
        if (row.costObservedAt() == null || row.costObservedAt().isBlank()) {
            return new CostEvidenceIssue("COST_OBSERVED_AT_MISSING",
                    "The landed cost has no observation time. Verify recent supplier cost before changing this price.");
        }
        Instant observedAt;
        try {
            observedAt = Instant.parse(row.costObservedAt());
        } catch (RuntimeException invalid) {
            return new CostEvidenceIssue("COST_OBSERVED_AT_INVALID",
                    "The landed cost observation time is invalid. Verify recent supplier cost before changing this price.");
        }
        if (observedAt.isAfter(guard.now().plus(1, ChronoUnit.DAYS))) {
            return new CostEvidenceIssue("COST_OBSERVED_AT_INVALID",
                    "The landed cost observation time is in the future. Verify the supplier cost before changing this price.");
        }
        if (guard.maxCostAgeDays() > 0
                && observedAt.isBefore(guard.now().minus(guard.maxCostAgeDays(), ChronoUnit.DAYS))) {
            return new CostEvidenceIssue("COST_STALE",
                    "The landed cost evidence is older than " + guard.maxCostAgeDays()
                            + " days. Verify current supplier cost before changing this price.");
        }
        if (row.costSampleUnits() == null || row.costSampleUnits() <= 0) {
            return new CostEvidenceIssue("COST_PROVENANCE_INCOMPLETE",
                    "The landed cost has no positive sample quantity. Review the cost evidence before changing this price.");
        }
        return null;
    }

    private static SuggestionRow mapRow(ResultSet rs) throws SQLException {
        Timestamp observedAt = rs.getTimestamp("cost_observed_at");
        Timestamp lastPriceChangedAt = rs.getTimestamp("last_price_changed_at");
        Timestamp priceLockedUntil = rs.getTimestamp("price_locked_until");
        String vintage = rs.getString("vintage");
        return new SuggestionRow(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("type"),
                rs.getString("category_name"),
                rs.getString("sku"),
                number(rs.getObject("abv")),
                rs.getObject("volume_ml") instanceof Number value ? value.intValue() : null,
                vintage == null || vintage.isBlank() ? null : vintage.trim(),
                number(rs.getObject("current_price")),
                number(rs.getObject("unit_cost")),
                rs.getString("resolved_cost_source"),
                rs.getString("cost_basis"),
                observedAt == null ? null : observedAt.toInstant().toString(),
                number(rs.getObject("cost_sample_units")),
                number(rs.getObject("tax_percent")),
                number(rs.getObject("on_hand")) == null ? 0d : number(rs.getObject("on_hand")),
                number(rs.getObject("sold_units")) == null ? 0d : number(rs.getObject("sold_units")),
                number(rs.getObject("current_tier_quantity")) == null
                        ? 1d : number(rs.getObject("current_tier_quantity")),
                lastPriceChangedAt == null ? null : lastPriceChangedAt.toInstant(),
                rs.getBoolean("price_locked"),
                priceLockedUntil == null ? null : priceLockedUntil.toInstant(),
                rs.getString("price_lock_reason")
        );
    }

    private static Double number(Object value) {
        return value instanceof Number number ? number.doubleValue() : null;
    }

    record SuggestionRow(long id, String name, String type, String categoryName, String sku,
                          Double abv, Integer volumeMl, String vintage, Double currentPrice,
                          Double cost, String costSource, String costBasis, String costObservedAt,
                          Double costSampleUnits, Double taxPercent, double onHand, double soldUnits,
                          double tierQuantity, Instant lastPriceChangedAt,
                          boolean priceLocked, Instant priceLockUntil, String priceLockReason) {
        SuggestionRow(long id, String name, String type, String categoryName, String sku,
                      Double abv, Integer volumeMl, String vintage, Double currentPrice,
                      Double cost, String costSource, String costBasis, String costObservedAt,
                      Double costSampleUnits, Double taxPercent, double onHand, double soldUnits,
                      double tierQuantity, Instant lastPriceChangedAt) {
            this(id, name, type, categoryName, sku, abv, volumeMl, vintage, currentPrice, cost,
                    costSource, costBasis, costObservedAt, costSampleUnits, taxPercent, onHand,
                    soldUnits, tierQuantity, lastPriceChangedAt, false, null, null);
        }

        SuggestionRow(long id, String name, String type, String categoryName, String sku,
                      Double abv, Integer volumeMl, String vintage, Double currentPrice,
                      Double cost, String costSource, String costBasis, String costObservedAt,
                      Double costSampleUnits, Double taxPercent, double onHand, double soldUnits,
                      double tierQuantity) {
            this(id, name, type, categoryName, sku, abv, volumeMl, vintage, currentPrice, cost,
                    costSource, costBasis, costObservedAt, costSampleUnits, taxPercent, onHand,
                    soldUnits, tierQuantity, null);
        }
    }

    record MarketContext(double referenceUnitPrice, double gapPct, int sourceCount, String status) {
    }

    private record PromotionSnapshot(Map<Long, String> activePromotions, boolean lookupFailed) {
        private PromotionSnapshot {
            activePromotions = activePromotions == null ? Map.of() : Map.copyOf(activePromotions);
        }
    }

    /**
     * Runtime inputs for guard checks. The legacy factory keeps direct policy
     * unit tests deterministic; production always supplies the configured
     * freshness and cooldown windows with the current clock.
     */
    public record GuardContext(Instant now, int maxCostAgeDays, int cooldownDays,
                               Map<Long, String> activePromotions, boolean promotionLookupFailed) {
        public GuardContext {
            if (now == null) now = Instant.now();
            activePromotions = activePromotions == null ? Map.of() : Map.copyOf(activePromotions);
        }

        public GuardContext(Instant now, int maxCostAgeDays, int cooldownDays) {
            this(now, maxCostAgeDays, cooldownDays, Map.of(), false);
        }

        static GuardContext legacy() {
            return new GuardContext(Instant.now(), 365000, 0);
        }
    }

    private record CostEvidenceIssue(String code, String message) {
    }
}
