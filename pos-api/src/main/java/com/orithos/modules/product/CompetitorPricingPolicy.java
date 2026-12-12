package com.orithos.modules.product;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Market-aware price policy. It never writes a price; it only turns verified competitor
 * observations into a bounded recommendation that a human still has to approve.
 *
 * <p>Every comparison is made at the same pack tier as the store's own price tier. A
 * single-can shelf price is never compared with a competitor's per-can carton price.</p>
 */
public final class CompetitorPricingPolicy {
    private CompetitorPricingPolicy() {
    }

    public record SourcePrice(String sourceKey, double perLitre, int packSize) {
    }

    public record Config(double marginTarget, double minMargin, double dmWeight, double otherWeight,
                         int staleDays, double maxChangePct, double volumeTolerance, double gstFactor) {
        public static Config defaults() {
            return new Config(0.30, 0.15, 0.40, 0.20, 14, 0.10, 0.25, 1.10);
        }

        /**
         * Tail SKUs are refreshed less often than hot ones, so the freshness window has to
         * follow the same ladder. Otherwise a correct weekly tail sweep would be reported
         * as stale market data and every recommendation for those products would be HOLD.
         */
        public Config withStaleDays(int days) {
            return new Config(marginTarget, minMargin, dmWeight, otherWeight,
                    Math.max(1, days), maxChangePct, volumeTolerance, gstFactor);
        }
    }

    public record Decision(String status, String action, Double suggestedUnitPrice, double gapPct,
                           double referencePerLitre, double referenceUnitPrice, int sourceCount,
                           List<String> reasons) {
    }

    /**
     * @param quantity         store tier quantity (1 = single, 24 = case)
     * @param ourUnitPrice     GST-inclusive price per single unit at this tier
     * @param costPerUnit      GST-exclusive landed cost per single unit
     * @param volumeMl         bottle/can volume
     * @param sources          verified competitor prices for this product, same volume
     * @param latestObservedAt epoch seconds of the newest verified observation
     * @param now              epoch seconds
     * @param promotionActive  a native promotion currently applies to this product
     */
    public static Decision evaluate(double quantity, double ourUnitPrice, double costPerUnit, double volumeMl,
                                    List<SourcePrice> sources, long latestObservedAt, long now,
                                    boolean promotionActive, Config config) {
        List<String> reasons = new ArrayList<>();
        double gap = Double.NaN;
        double referencePerLitre = 0;
        double referenceUnit = 0;
        int sourceCount = sources == null ? 0 : sources.size();

        if (!(ourUnitPrice > 0) || !(volumeMl > 0)) {
            return new Decision("NO_DATA", "HOLD", null, gap, 0, 0, sourceCount, List.of("MISSING_PRICE_OR_VOLUME"));
        }
        if (sourceCount == 0) {
            return new Decision("NO_DATA", "HOLD", null, gap, 0, 0, 0, List.of("NO_COMPETITOR_DATA"));
        }

        double totalWeight = 0;
        double weighted = 0;
        for (SourcePrice source : sources) {
            if (source == null || !(source.perLitre() > 0)) continue;
            double weight = isDanMurphys(source.sourceKey()) ? config.dmWeight() : config.otherWeight();
            weighted += source.perLitre() * weight;
            totalWeight += weight;
        }
        if (totalWeight <= 0) {
            return new Decision("NO_DATA", "HOLD", null, gap, 0, 0, sourceCount, List.of("NO_COMPETITOR_DATA"));
        }
        referencePerLitre = weighted / totalWeight;
        referenceUnit = referencePerLitre * volumeMl / 1000d;
        gap = ourUnitPrice / referenceUnit - 1;

        if (sourceCount < 2) reasons.add("SINGLE_SOURCE");
        boolean stale = latestObservedAt <= 0
                || now - latestObservedAt > config.staleDays() * 86_400L
                || sourceCount < 2;
        if (stale) reasons.add("STALE_MARKET_DATA");

        double dmPerLitre = sources.stream()
                .filter(s -> s != null && isDanMurphys(s.sourceKey()))
                .mapToDouble(SourcePrice::perLitre)
                .min().orElse(0);
        if (dmPerLitre > 0 && costPerUnit > 0 && dmPerLitre * volumeMl / 1000d < costPerUnit * 1.08) {
            reasons.add("DM_BELOW_COST");
            return new Decision("REVIEW_PURCHASE", "HOLD", null, gap, referencePerLitre, referenceUnit,
                    sourceCount, reasons);
        }
        if (promotionActive) {
            reasons.add("PROMOTION_ACTIVE");
            return new Decision("PROMOTION_LOCK", "HOLD", null, gap, referencePerLitre, referenceUnit,
                    sourceCount, reasons);
        }
        if (stale) {
            return new Decision("STALE", "HOLD", null, gap, referencePerLitre, referenceUnit, sourceCount, reasons);
        }

        double gst = config.gstFactor() > 1 ? config.gstFactor() : 1;
        double floor = costPerUnit > 0 ? costPerUnit * (1 + config.minMargin()) * gst : 0;
        double marginPrice = costPerUnit > 0 ? costPerUnit / (1 - config.marginTarget()) * gst : 0;
        double maxStep = Math.min(config.maxChangePct(), 0.5);

        if (gap > 0.15 && marginPrice > 0 && ourUnitPrice > marginPrice) {
            reasons.add("ABOVE_MARKET_15PCT");
            double target = Math.max(refMax(referenceUnit * 1.05, floor), ourUnitPrice * (1 - maxStep));
            Double suggested = target < ourUnitPrice ? roundUpToFiveCents(target) : null;
            return new Decision("OK", suggested == null ? "HOLD" : "LOWER", suggested, gap,
                    referencePerLitre, referenceUnit, sourceCount, reasons);
        }
        if (gap < -0.15 && costPerUnit > 0) {
            reasons.add("BELOW_MARKET_15PCT");
            double currentMargin = (ourUnitPrice / gst - costPerUnit) / (ourUnitPrice / gst);
            if (currentMargin + 0.005 < config.marginTarget()) {
                reasons.add("LOW_MARGIN");
                double target = Math.min(marginPrice, referenceUnit * 0.95);
                target = Math.min(target, ourUnitPrice * (1 + maxStep));
                Double suggested = target > ourUnitPrice ? roundUpToFiveCents(target) : null;
                return new Decision("OK", suggested == null ? "HOLD" : "RAISE", suggested, gap,
                        referencePerLitre, referenceUnit, sourceCount, reasons);
            }
        }
        return new Decision("OK", "HOLD", null, gap, referencePerLitre, referenceUnit, sourceCount, reasons);
    }

    private static double refMax(double a, double b) {
        return Math.max(a, b);
    }

    /**
     * Dan Murphy's is seeded as {@code dan-murphys}; older callers and tests use
     * {@code danmurphys}. Normalise before applying the dedicated 0.40 weight.
     */
    public static boolean isDanMurphys(String sourceKey) {
        if (sourceKey == null) return false;
        StringBuilder normalized = new StringBuilder(sourceKey.length());
        for (char value : sourceKey.toLowerCase(Locale.ROOT).toCharArray()) {
            if (Character.isLetterOrDigit(value)) normalized.append(value);
        }
        return "danmurphys".equals(normalized.toString());
    }

    static double roundUpToFiveCents(double value) {
        return Math.ceil(value * 20d - 1e-9) / 20d;
    }

    public static Map<String, Object> toMap(Decision decision) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("status", decision.status());
        map.put("action", decision.action());
        map.put("suggestedUnitPrice", decision.suggestedUnitPrice());
        map.put("gapPct", Double.isNaN(decision.gapPct()) ? null : decision.gapPct());
        map.put("referencePerLitre", decision.referencePerLitre());
        map.put("referenceUnitPrice", decision.referenceUnitPrice());
        map.put("sourceCount", decision.sourceCount());
        map.put("reasons", decision.reasons());
        return map;
    }
}
