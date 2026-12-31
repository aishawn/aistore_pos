package com.orithos.modules.ai.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic, explainable second-generation pricing strategy.
 *
 * <p>Phase 1 scope: keep the existing margin-review raise path unchanged and
 * add controlled price reductions for slow-moving stock and clearance stock.
 * The engine never writes a price. It returns a proposal that must still pass
 * the API suggestion re-check and a human confirmation.
 *
 * <p>Safety invariants:
 * <ul>
 *   <li>A reduction is never proposed when the landed cost, tax rate, stock or
 *   demand input is missing/invalid.</li>
 *   <li>A reduction never goes below the configured minimum-margin floor and
 *   never exceeds the role's maximum single-step reduction.</li>
 *   <li>Controlled reductions need a fresh, verified local market reference;
 *   clearance reductions are allowed without one only for a role that opts in.</li>
 *   <li>Manual locks, active promotions, failed promotion lookups and the
 *   post-change cooldown suppress reductions exactly as they suppress raises.</li>
 * </ul>
 */
public final class PricingStrategyEngine {
    public static final String NONE = "none";
    public static final String LOWER = "lower";
    public static final String CLEARANCE = "clearance";

    public static final String TRAFFIC = "traffic";
    public static final String CORE = "core";
    public static final String PREMIUM = "premium";
    public static final String LONG_TAIL = "long_tail";
    public static final String CLEARANCE_ROLE = "clearance";

    private PricingStrategyEngine() {
    }

    /** Fresh verified market evidence for the product's current price tier. */
    public record Market(Double referencePrice, int sourceCount, String status) {
        public boolean verified() {
            return "OK".equals(status) && sourceCount >= 2 && referencePrice != null
                    && Double.isFinite(referencePrice) && referencePrice > 0;
        }
    }

    /** Per-role policy. A zero maxLowerPct falls back to the global config value. */
    public record RolePolicy(boolean controlledLower, boolean clearance, double maxLowerPct) {
        public RolePolicy {
            if (!Double.isFinite(maxLowerPct) || maxLowerPct < 0 || maxLowerPct >= 1) {
                throw new IllegalArgumentException("maxLowerPct must be between 0 and 1");
            }
        }
    }

    /**
     * Configuration is deployment-scoped (Spring properties) so a strategy can
     * be enabled per environment without a schema migration.
     *
     * <p>Map keys may be scoped as {@code role}, {@code vendor:role} or
     * {@code vendor:outlet:role}; category keys follow the same pattern ending in
     * the category name. The most specific matching key wins.
     */
    public record Config(double minimumMarginFloor, double maxLowerPct,
                         double slowMovingDailyUnits, double slowMovingStockCoverDays,
                         double clearanceStockCoverDays, int clearanceMaxSoldUnits,
                         double minimumPriceChange, double roundingStep, int salesWindowDays,
                         double trafficDailyUnits,
                         Map<String, String> categoryRoles,
                         Map<String, RolePolicy> roleStrategies) {
        public Config {
            if (!Double.isFinite(minimumMarginFloor) || minimumMarginFloor <= 0 || minimumMarginFloor >= 1) {
                throw new IllegalArgumentException("minimumMarginFloor must be between 0 and 1");
            }
            if (!Double.isFinite(maxLowerPct) || maxLowerPct < 0 || maxLowerPct >= 1) {
                throw new IllegalArgumentException("maxLowerPct must be in [0, 1)");
            }
            if (slowMovingDailyUnits < 0 || slowMovingStockCoverDays <= 0
                    || clearanceStockCoverDays <= 0 || clearanceMaxSoldUnits < 0
                    || minimumPriceChange < 0 || roundingStep < 0 || salesWindowDays <= 0
                    || trafficDailyUnits <= 0) {
                throw new IllegalArgumentException("invalid pricing strategy thresholds");
            }
            categoryRoles = normalized(categoryRoles);
            Map<String, RolePolicy> normalizedPolicies = new LinkedHashMap<>();
            if (roleStrategies != null) {
                for (Map.Entry<String, RolePolicy> entry : roleStrategies.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null) continue;
                    String key = normalize(entry.getKey());
                    if (!key.isEmpty()) normalizedPolicies.put(key, entry.getValue());
                }
            }
            roleStrategies = Map.copyOf(normalizedPolicies);
        }

        public RolePolicy policyFor(long vendorId, long outletId, String role) {
            String normalizedRole = normalize(role);
            RolePolicy policy = roleStrategies.get(vendorId + ":" + outletId + ":" + normalizedRole);
            if (policy == null) policy = roleStrategies.get(vendorId + ":" + normalizedRole);
            if (policy == null) policy = roleStrategies.get(normalizedRole);
            return policy;
        }

        public String mappedRole(long vendorId, long outletId, String categoryName) {
            if (categoryName == null || categoryName.isBlank()) return null;
            String category = normalize(categoryName);
            String mapped = categoryRoles.get(vendorId + ":" + outletId + ":" + category);
            if (mapped == null) mapped = categoryRoles.get(vendorId + ":" + category);
            if (mapped == null) mapped = categoryRoles.get(category);
            return mapped;
        }

        private static Map<String, String> normalized(Map<String, String> source) {
            if (source == null || source.isEmpty()) return Map.of();
            Map<String, String> result = new LinkedHashMap<>();
            for (Map.Entry<String, String> entry : source.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                String key = normalize(entry.getKey());
                String value = normalize(entry.getValue());
                if (!key.isEmpty() && !value.isEmpty()) result.put(key, value);
            }
            return Map.copyOf(result);
        }
    }

    /** All inputs are server-derived; no client-editable price or margin is trusted. */
    public record Input(long vendorId, long outletId, String categoryName, double currentPrice,
                        Double cost, Double taxPercent, double onHand, double soldUnits,
                        Market market, boolean priceLocked, boolean promotionActive,
                        boolean promotionLookupFailed, boolean cooldownActive) {
    }

    public record Decision(String status, Double suggestedPrice, Double suggestedMargin, String role,
                           String reason, List<String> reasonCodes, List<String> evidence) {
        static Decision none() {
            return new Decision(NONE, null, null, null, "", List.of(), List.of());
        }

        public boolean actionable() {
            return (LOWER.equals(status) || CLEARANCE.equals(status)) && suggestedPrice != null;
        }
    }

    public static Decision decide(Input input, Config config) {
        if (input == null || config == null) return Decision.none();
        if (!Double.isFinite(input.currentPrice()) || input.currentPrice() <= 0
                || input.cost() == null || !Double.isFinite(input.cost()) || input.cost() <= 0
                || input.taxPercent() == null || !Double.isFinite(input.taxPercent()) || input.taxPercent() < 0
                || !Double.isFinite(input.onHand()) || input.onHand() < 0
                || !Double.isFinite(input.soldUnits()) || input.soldUnits() < 0) {
            return Decision.none();
        }
        double avgDaily = input.soldUnits() / config.salesWindowDays();
        double coverDays = avgDaily <= 0
                ? (input.onHand() > 0 ? Double.POSITIVE_INFINITY : 0)
                : input.onHand() / avgDaily;
        String role = classifyRole(input, config, avgDaily, coverDays);
        RolePolicy policy = config.policyFor(input.vendorId(), input.outletId(), role);
        if (policy == null || (!policy.controlledLower() && !policy.clearance())) {
            return Decision.none();
        }
        // Manual locks, promotions and cooldowns protect the current price in
        // both directions. Promotion lookup failure fails closed.
        if (input.priceLocked() || input.promotionActive() || input.promotionLookupFailed()
                || input.cooldownActive() || input.onHand() <= 0) {
            return Decision.none();
        }

        boolean clearanceCandidate = policy.clearance()
                && (CLEARANCE_ROLE.equals(role)
                || (coverDays >= config.clearanceStockCoverDays()
                && input.soldUnits() <= config.clearanceMaxSoldUnits()));
        boolean slowMoving = avgDaily < config.slowMovingDailyUnits()
                && coverDays >= config.slowMovingStockCoverDays();
        if (!clearanceCandidate && !slowMoving) return Decision.none();
        if (!clearanceCandidate && !policy.controlledLower()) return Decision.none();

        double taxRate = input.taxPercent() / 100d;
        double floorIncl = input.cost() / (1 - config.minimumMarginFloor()) * (1 + taxRate);
        if (!Double.isFinite(floorIncl) || floorIncl <= 0) return Decision.none();
        if (floorIncl >= input.currentPrice() - config.minimumPriceChange()) {
            return Decision.none();
        }
        double maxDrop = policy.maxLowerPct() > 0 ? policy.maxLowerPct() : config.maxLowerPct();
        double stepCap = input.currentPrice() * (1 - maxDrop);

        String status;
        double target;
        String reason;
        List<String> codes = new ArrayList<>();
        if (clearanceCandidate) {
            status = CLEARANCE;
            target = Math.max(floorIncl, Math.min(input.currentPrice(), stepCap));
            codes.add("STRATEGY_CLEARANCE");
            codes.add("DEAD_OR_EXCESS_STOCK");
            reason = String.format(Locale.ROOT,
                    "Clearance candidate (%s): %.1f units on hand, %.2f average daily units over %d days "
                            + "(%.0f days of cover). A price of $%.2f stays above the %.0f%% minimum-margin floor.",
                    role, input.onHand(), avgDaily, config.salesWindowDays(), coverDays,
                    roundCents(target), config.minimumMarginFloor() * 100);
        } else {
            if (!policy.controlledLower() || input.market() == null || !input.market().verified()) {
                return Decision.none();
            }
            double marketPrice = input.market().referencePrice();
            if (marketPrice >= input.currentPrice() - config.minimumPriceChange()) {
                return Decision.none();
            }
            status = LOWER;
            target = Math.max(floorIncl, Math.max(stepCap, marketPrice));
            codes.add("STRATEGY_SLOW_MOVING");
            codes.add("MARKET_REFERENCE_LOWER");
            reason = String.format(Locale.ROOT,
                    "Controlled lower (%s): the price is %.1f%% above the verified local market reference "
                            + "of $%.2f (%d sources) and stock is slow-moving (%.2f average daily units, "
                            + "%.0f days of cover). A price of $%.2f stays above the %.0f%% minimum-margin floor.",
                    role, (input.currentPrice() / marketPrice - 1) * 100, marketPrice,
                    input.market().sourceCount(), avgDaily, coverDays, roundCents(target),
                    config.minimumMarginFloor() * 100);
        }

        double rounded = roundDown(target, config.roundingStep());
        if (rounded + 1e-9 < floorIncl) {
            rounded = roundUp(floorIncl, config.roundingStep());
        }
        if (rounded + 1e-9 < floorIncl || rounded >= input.currentPrice() - 1e-9
                || input.currentPrice() - rounded < config.minimumPriceChange() - 1e-9) {
            return Decision.none();
        }
        double net = rounded / (1 + taxRate);
        Double margin = PriceSuggestionMath.netMargin(net, input.cost());
        if (margin == null || margin + 1e-9 < config.minimumMarginFloor()) {
            return Decision.none();
        }
        List<String> evidence = List.of(
                "role=" + role,
                String.format(Locale.ROOT, "avgDailyUnits=%.3f", avgDaily),
                String.format(Locale.ROOT, "stockCoverDays=%.1f", coverDays),
                String.format(Locale.ROOT, "minMarginFloor=%.3f", config.minimumMarginFloor()),
                String.format(Locale.ROOT, "maxLowerPct=%.3f", maxDrop),
                input.market() == null || input.market().referencePrice() == null
                        ? "marketReference=none"
                        : String.format(Locale.ROOT, "marketReference=%.2f", input.market().referencePrice()));
        return new Decision(status, roundCents(rounded), margin, role, reason,
                List.copyOf(codes), evidence);
    }

    private static String classifyRole(Input input, Config config, double avgDaily, double coverDays) {
        String mapped = config.mappedRole(input.vendorId(), input.outletId(), input.categoryName());
        if (mapped != null && config.policyFor(input.vendorId(), input.outletId(), mapped) != null) {
            return mapped;
        }
        if (avgDaily < config.slowMovingDailyUnits() && coverDays >= config.clearanceStockCoverDays()) {
            return CLEARANCE_ROLE;
        }
        if (avgDaily < config.slowMovingDailyUnits()) return LONG_TAIL;
        if (avgDaily >= config.trafficDailyUnits()) return TRAFFIC;
        return CORE;
    }

    private static double roundDown(double value, double step) {
        if (step <= 0) return roundCents(value);
        return BigDecimal.valueOf(Math.floor(value / step + 1e-9) * step)
                .setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static double roundUp(double value, double step) {
        if (step <= 0) return roundCents(value);
        return BigDecimal.valueOf(Math.ceil(value / step - 1e-9) * step)
                .setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static double roundCents(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
