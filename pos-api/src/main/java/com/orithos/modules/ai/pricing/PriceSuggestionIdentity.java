package com.orithos.modules.ai.pricing;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Deterministic identity for one server-computed suggestion.
 *
 * <p>The id changes when the engine version, scope, target margin, pricing
 * inputs, provenance or outcome change, and stays stable for a repeated read of
 * identical inputs. It lets interaction logs refer to the exact suggestion that
 * was shown without trusting client-supplied money fields.
 */
public final class PriceSuggestionIdentity {
    private PriceSuggestionIdentity() {
    }

    public static String inputsHash(long vendorId, long outletId, double marginTarget, PriceSuggestionView view) {
        String canonical = String.join("|",
                PriceSuggestionService.ENGINE_VERSION,
                Long.toString(vendorId),
                Long.toString(outletId),
                Long.toString(view.id()),
                decimal(marginTarget),
                decimal(view.currentPrice()),
                decimal(view.cost()),
                decimal(view.taxPercent()),
                decimal(view.onHand()),
                decimal(view.soldUnits()),
                String.valueOf(view.costSource()),
                String.valueOf(view.costBasis()),
                String.valueOf(view.costObservedAt()),
                String.valueOf(view.costSampleUnits()),
                String.valueOf(view.type()),
                String.valueOf(view.categoryName()),
                String.valueOf(view.status()),
                decimal(view.currentNetPrice()),
                decimal(view.suggestedPrice()),
                decimal(view.suggestedNetPrice()),
                decimal(view.currentMargin()),
                decimal(view.suggestedMargin()),
                decimal(view.marginCandidatePrice()),
                String.valueOf(view.marketStatus()),
                decimal(view.marketReferenceUnitPrice()),
                decimal(view.marketCandidateGapPct()),
                String.valueOf(view.marketSourceCount()),
                String.valueOf(view.cooldownUntil()));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    public static String suggestionId(String inputsHash) {
        return "pr-" + inputsHash;
    }

    private static String decimal(Double value) {
        if (value == null) return "";
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
