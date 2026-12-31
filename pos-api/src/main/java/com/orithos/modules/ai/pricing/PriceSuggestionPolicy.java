package com.orithos.modules.ai.pricing;

import java.util.List;
import java.util.Locale;

/**
 * Single server-side margin-review policy shared by the price suggestion page,
 * the assistant brief and decision previews. The browser only renders the result.
 */
public final class PriceSuggestionPolicy {
    public static final String UNSALEABLE = "unsaleable";
    public static final String FIXED_PRICE = "fixed_price";
    public static final String REVIEW_STOCK = "review_stock";
    public static final String MISSING_COST = "missing_cost";
    public static final String REVIEW_TAX = "review_tax";
    public static final String REVIEW_COST = "review_cost";
    public static final String REVIEW_MARKET = "review_market";
    public static final String REVIEW_COOLDOWN = "review_cooldown";
    public static final String REVIEW_LOCKED = "review_locked";
    public static final String REVIEW_PROMOTION = "review_promotion";
    public static final String RAISE = "raise";
    public static final String LOWER = "lower";
    public static final String CLEARANCE = "clearance";
    public static final String OK = "ok";

    private PriceSuggestionPolicy() {
    }

    public record Input(String type, String categoryName, Double shelfPriceInclGst, Double cost,
                        Double taxPercent, double onHand, String costSource) {
    }

    public record Evaluation(String status, String reason, List<String> reasonCodes,
                             Double currentNetPrice, Double currentGst, Double currentMargin,
                             Double suggestedPrice, Double suggestedNetPrice, Double suggestedGst,
                             Double suggestedMargin) {
    }

    public static Evaluation evaluate(Input input, double marginTarget) {
        if (input == null || input.shelfPriceInclGst() == null || input.shelfPriceInclGst() <= 0) {
            return new Evaluation(UNSALEABLE, "No GST-inclusive shelf price is configured in Orithos.",
                    List.of("MISSING_SHELF_PRICE"), null, null, null, null, null, null, null);
        }
        if (fixedDenomination(input)) {
            return new Evaluation(FIXED_PRICE,
                    "This is a fixed-denomination or EPAY product. Confirm provider terms before changing its price; no margin-based price is suggested.",
                    List.of("FIXED_DENOMINATION"), null, null, null, null, null, null, null);
        }
        if (input.onHand() < 0) {
            return new Evaluation(REVIEW_STOCK,
                    "On-hand inventory is negative. Reconcile the stock record before reviewing a price suggestion.",
                    List.of("NEGATIVE_STOCK"), null, null, null, null, null, null, null);
        }
        if (input.cost() == null || input.cost() <= 0) {
            boolean costPercentage = "cost_percentage".equals(input.costSource());
            return new Evaluation(MISSING_COST,
                    costPercentage
                            ? "This product uses a cost-percentage rule rather than a unit cost. No margin-based price is suggested."
                            : "Standard cost is missing in Orithos. No price suggestion is shown.",
                    List.of(costPercentage ? "COST_PERCENTAGE_UNSUPPORTED" : "MISSING_COST"),
                    null, null, null, null, null, null, null);
        }
        if (input.taxPercent() == null || !Double.isFinite(input.taxPercent()) || input.taxPercent() < 0) {
            return new Evaluation(REVIEW_TAX,
                    "Product tax rate is missing or invalid in Orithos. Review tax before pricing.",
                    List.of("TAX_RATE_MISSING_OR_INVALID"), null, null, null, null, null, null, null);
        }

        List<SuggestionTax> taxes = List.of(new SuggestionTax(
                0, input.taxPercent(), "percent", true, false));
        PriceSuggestionMath.TaxTotals current = PriceSuggestionMath.computeSimpleTaxTotals(
                input.shelfPriceInclGst(), taxes);
        if (current == null) {
            return new Evaluation(REVIEW_TAX,
                    "Product tax configuration cannot be calculated safely. Review tax before pricing.",
                    List.of("TAX_CONFIGURATION_UNSUPPORTED"), null, null, null, null, null, null, null);
        }
        Double currentMargin = PriceSuggestionMath.netMargin(current.totalExcluded(), input.cost());
        if (currentMargin == null) {
            return new Evaluation(REVIEW_COST,
                    "Net shelf price and standard cost cannot be compared safely. Review cost and tax.",
                    List.of("MARGIN_UNCOMPUTABLE"), current.totalExcluded(), cents(current.totalIncluded() - current.totalExcluded()),
                    null, null, null, null, null);
        }
        double currentGst = cents(current.totalIncluded() - current.totalExcluded());
        if (!(currentMargin + 0.005 < marginTarget)) {
            return new Evaluation(OK,
                    String.format(Locale.ROOT, "Net margin %.1f%% meets or exceeds the %.0f%% target.",
                            currentMargin * 100, marginTarget * 100),
                    List.of("MARGIN_ON_TARGET"), current.totalExcluded(), currentGst, currentMargin,
                    null, current.totalExcluded(), currentGst, currentMargin);
        }

        Double suggestedShelf = PriceSuggestionMath.suggestedListPrice(
                input.cost(), marginTarget, taxes);
        if (suggestedShelf == null) {
            return new Evaluation(REVIEW_TAX,
                    "Product tax configuration cannot be calculated safely. Review tax before pricing.",
                    List.of("TAX_CONFIGURATION_UNSUPPORTED"), current.totalExcluded(), currentGst, currentMargin,
                    null, null, null, null);
        }
        if (suggestedShelf <= current.totalIncluded()) {
            return new Evaluation(REVIEW_COST,
                    "The target-margin price is not above the current shelf price. Review cost and tax.",
                    List.of("TARGET_PRICE_NOT_ABOVE_CURRENT"), current.totalExcluded(), currentGst, currentMargin,
                    null, null, null, null);
        }
        PriceSuggestionMath.TaxTotals suggested = PriceSuggestionMath.computeSimpleTaxTotals(suggestedShelf, taxes);
        if (suggested == null) {
            return new Evaluation(REVIEW_TAX,
                    "Suggested tax totals cannot be calculated safely. Review tax before pricing.",
                    List.of("TAX_CONFIGURATION_UNSUPPORTED"), current.totalExcluded(), currentGst, currentMargin,
                    null, null, null, null);
        }
        Double suggestedMargin = PriceSuggestionMath.netMargin(suggested.totalExcluded(), input.cost());
        if (suggestedMargin == null) {
            return new Evaluation(REVIEW_COST,
                    "Suggested net price and standard cost cannot be compared safely. Review cost and tax.",
                    List.of("SUGGESTED_MARGIN_UNCOMPUTABLE"), current.totalExcluded(), currentGst, currentMargin,
                    null, null, null, null);
        }
        return new Evaluation(RAISE,
                String.format(Locale.ROOT,
                        "Net margin %.1f%% is below the %.0f%% target on cost %.2f AUD.",
                        currentMargin * 100, marginTarget * 100, input.cost()),
                List.of("MARGIN_BELOW_TARGET"), current.totalExcluded(), currentGst, currentMargin,
                suggestedShelf, suggested.totalExcluded(), cents(suggestedShelf - suggested.totalExcluded()),
                suggestedMargin);
    }

    private static boolean fixedDenomination(Input input) {
        return "INTEGRATED".equalsIgnoreCase(input.type())
                || (input.categoryName() != null && "EPAY".equalsIgnoreCase(input.categoryName().trim()));
    }

    private static double cents(double value) {
        return Math.round(value * 100d) / 100d;
    }
}
