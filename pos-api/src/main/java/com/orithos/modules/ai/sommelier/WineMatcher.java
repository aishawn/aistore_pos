package com.orithos.modules.ai.sommelier;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Hard-filter inventory then score taste / food / occasion. Picks Good / Better / Best.
 */
public final class WineMatcher {

    /** Labels used when a row only has a colour, not a bottle-specific profile. */
    private static final Set<String> GENERIC_VARIETALS = Set.of(
            "Red Wine", "White Wine", "Rosé", "Sparkling", "Champagne", "Fortified",
            "Orange Wine", "Skin Contact", "Port", "Sherry");

    /**
     * Single-serve and half bottles are legitimate products, but a customer who
     * asks for "a bottle of red" is not served by a 187 mL bottle as the top pick.
     * The score keeps them available without letting them win by being cheapest.
     */
    private static final java.util.regex.Pattern SMALL_FORMAT = java.util.regex.Pattern.compile(
            "\\b(\\d{3})\\s*ml\\b|\\b(\\d{1,2})\\s*cl\\b", java.util.regex.Pattern.CASE_INSENSITIVE);

    public record ScoredWine(
            WineCandidate wine,
            double match,
            double drynessMatch,
            double bodyMatch,
            double foodMatch,
            double tasteMatch,
            double businessFit,
            double confidence
    ) {}

    public record TierPick(ScoredWine goodValue, ScoredWine bestMatch, ScoredWine premium) {
        public List<ScoredWine> asList() {
            List<ScoredWine> out = new ArrayList<>();
            if (goodValue != null) out.add(goodValue);
            if (bestMatch != null && (goodValue == null
                    || !bestMatch.wine().productId().equals(goodValue.wine().productId()))) {
                out.add(bestMatch);
            }
            if (premium != null
                    && (goodValue == null || !premium.wine().productId().equals(goodValue.wine().productId()))
                    && (bestMatch == null || !premium.wine().productId().equals(bestMatch.wine().productId()))) {
                out.add(premium);
            }
            return out;
        }
    }

    public List<ScoredWine> match(List<WineCandidate> inventory, CustomerWineProfile profile) {
        List<WineCandidate> filtered = hardFilter(inventory, profile);
        List<ScoredWine> scored = new ArrayList<>(filtered.size());
        for (WineCandidate wine : filtered) {
            scored.add(score(wine, profile));
        }
        scored.sort(Comparator.comparingDouble(ScoredWine::match).reversed()
                .thenComparing(s -> s.wine().effectivePrice()));
        return scored;
    }

    /**
     * The same type / budget / ABV filters applied to bottles the store cannot
     * sell today. Used only to fill or replace picks, always labelled as out of
     * stock by the caller; it never promotes an unavailable bottle to a tier.
     */
    public List<ScoredWine> matchOutOfStock(List<WineCandidate> inventory, CustomerWineProfile profile) {
        List<ScoredWine> scored = new ArrayList<>();
        for (WineCandidate wine : hardFilter(inventory, profile, false)) {
            if (wine.inStock()) continue;
            scored.add(score(wine, profile));
        }
        scored.sort(Comparator.comparingDouble(ScoredWine::match).reversed()
                .thenComparing(s -> s.wine().effectivePrice()));
        return scored;
    }

    public TierPick pickThree(List<ScoredWine> scored) {
        if (scored == null || scored.isEmpty()) {
            return new TierPick(null, null, null);
        }
        List<ScoredWine> unique = distinctProducts(scored);
        if (unique.size() == 1) {
            return new TierPick(unique.get(0), null, null);
        }

        List<ScoredWine> byPrice = new ArrayList<>(unique);
        byPrice.sort(Comparator.comparing(s -> s.wine().effectivePrice()));

        // The highest-scoring wine is always the "Best Match" card. It is never
        // relabelled to make room for a price tier, because the card badge would
        // then contradict the score shown next to it.
        ScoredWine bestMatch = unique.get(0);

        if (unique.size() == 2) {
            ScoredWine cheaper = byPrice.get(0);
            ScoredWine dearer = byPrice.get(1);
            ScoredWine better = cheaper.match() >= dearer.match() ? cheaper : dearer;
            return new TierPick(cheaper, better, dearer);
        }

        Set<Long> bestOnly = Set.of(bestMatch.wine().productId());
        ScoredWine good = pickBestInPriceBand(byPrice, 0.0, 0.45, bestOnly);
        if (good == null) good = cheapestExcluding(byPrice, bestOnly);
        if (good == null) good = byPrice.get(0);

        Set<Long> taken = Set.of(good.wine().productId(), bestMatch.wine().productId());
        ScoredWine premium = pickBestInPriceBand(byPrice, 0.55, 1.01, taken);
        if (premium == null) premium = priciestExcluding(byPrice, taken);
        if (premium == null) premium = byPrice.get(byPrice.size() - 1);

        return new TierPick(good, bestMatch, premium);
    }

    public List<ScoredWine> similar(List<WineCandidate> inventory, WineCandidate current, String direction) {
        CustomerWineProfile profile = profileFrom(current);
        List<ScoredWine> scored = new ArrayList<>();
        for (WineCandidate wine : inventory) {
            if (wine.productId().equals(current.productId())) continue;
            if (!wine.inStock()) continue;
            if (profile.hasTypeFilter() && wine.profile() != null
                    && wine.profile().wineType() != null
                    && !profile.wineType().equalsIgnoreCase(wine.profile().wineType())) {
                continue;
            }
            BigDecimal price = wine.effectivePrice();
            BigDecimal currentPrice = current.effectivePrice();
            if ("cheaper".equalsIgnoreCase(direction) && price.compareTo(currentPrice) >= 0) continue;
            if ("upgrade".equalsIgnoreCase(direction) && price.compareTo(currentPrice) <= 0) continue;
            scored.add(score(wine, profile));
        }
        scored.sort(Comparator.comparingDouble(ScoredWine::match).reversed());
        if (scored.size() > 5) {
            return List.copyOf(scored.subList(0, 5));
        }
        return List.copyOf(scored);
    }

    List<WineCandidate> hardFilter(List<WineCandidate> inventory, CustomerWineProfile profile) {
        return hardFilter(inventory, profile, true);
    }

    List<WineCandidate> hardFilter(List<WineCandidate> inventory, CustomerWineProfile profile, boolean requireStock) {
        List<WineCandidate> out = new ArrayList<>();
        for (WineCandidate wine : inventory) {
            if (wine == null || wine.productId() == null) continue;
            if (requireStock && !wine.inStock()) continue;
            BigDecimal sellablePrice = wine.effectivePrice();
            if (requireStock && (sellablePrice == null || sellablePrice.compareTo(BigDecimal.ZERO) <= 0)) {
                continue;
            }
            if (profile.hasTypeFilter()) {
                String type = wine.profile() != null ? wine.profile().wineType() : null;
                if (type == null || !compatibleType(profile.wineType(), type)) continue;
            }
            if (profile.hasBudget()) {
                BigDecimal price = wine.effectivePrice();
                BigDecimal min = profile.budgetMin();
                BigDecimal max = profile.budgetMax();
                if (min != null && price.compareTo(min) < 0) continue;
                if (max != null && price.compareTo(max) > 0) continue;
            }
            if (profile.abvMax() != null && !abvAllowed(wine, profile)) continue;
            out.add(wine);
        }
        return out;
    }

    /**
     * ABV gate shared by the local matcher and the optional knowledge service so
     * both paths drop the same products.
     */
    static boolean abvAllowed(WineCandidate wine, CustomerWineProfile profile) {
        if (profile.abvMax() == null) return true;
        Double abv = wine.abv();
        if (abv == null) {
            // Any ABV ceiling is answered only from recorded ABV; an unknown
            // bottle must not be presented as low-alcohol.
            return !profile.requiresKnownAbv();
        }
        return abv <= profile.abvMax();
    }

    ScoredWine score(WineCandidate wine, CustomerWineProfile profile) {
        WineProfile p = wine.profile() != null ? wine.profile() : WineProfile.empty(null);
        double dryness = closeness(profile.dryness(), p.dryness());
        double body = closeness(profile.body(), p.body());
        double fruit = closeness(profile.fruitiness(), p.fruitiness());
        double oak = closeness(profile.oak(), p.oak());
        double tannin = closeness(profile.tannin(), p.tannin());
        double food = foodMatch(profile.food(), p.foodTags());
        double taste = averagePresent(fruit, oak, tannin);

        double weight = 0;
        double acc = 0;
        if (profile.dryness() != null) { acc += 0.22 * dryness; weight += 0.22; }
        if (profile.body() != null) { acc += 0.22 * body; weight += 0.22; }
        if (!profile.food().isEmpty()) { acc += 0.26 * food; weight += 0.26; }
        if (profile.fruitiness() != null) { acc += 0.10 * fruit; weight += 0.10; }
        if (profile.oak() != null) { acc += 0.08 * oak; weight += 0.08; }
        if (profile.tannin() != null) { acc += 0.10 * tannin; weight += 0.10; }
        boolean noTastePreference = profile.dryness() == null && profile.body() == null
                && profile.fruitiness() == null && profile.oak() == null && profile.tannin() == null
                && profile.food().isEmpty();
        if (noTastePreference) {
            // "Recommend a red" still means a typical dry table wine. Without this
            // prior every wine scored the same and the cheapest product won, which
            // put dessert styles and single serves at the top of a generic request.
            acc += 0.30 * closeness(0.78, p.dryness());
            acc += 0.14 * closeness(0.58, p.body());
            weight += 0.44;
        }
        double occasion = occasionBoost(profile.occasion(), wine, p);
        acc += 0.08 * occasion;
        weight += 0.08;
        double match = weight == 0 ? 0.72 : acc / weight;

        double stockPenalty = stockFactor(wine.stock(), wine.trackInventory());
        // A colour-only fallback and a name-inferred profile are weaker evidence
        // than a parsed varietal; a standard bottle is more useful than a 187 mL
        // single serve. Both are soft penalties so a specific small bottle can
        // still win when nothing else matches the request.
        match = clamp(match * stockPenalty * profileQuality(p) * formatFactor(wine.name()));

        double business = clamp(0.55 + 0.45 * stockFactor(wine.stock(), wine.trackInventory()));
        if (wine.onPromotion()) business = clamp(business + 0.08);
        double confidence = clamp((0.55 + 0.2 * (p.inferred() ? 0.7 : 1.0) + 0.25 * match)
                * profileQuality(p));
        return new ScoredWine(wine, match, dryness, body, food, taste, business, confidence);
    }

    static double profileQuality(WineProfile p) {
        if (p == null || p.wineType() == null) return 0.82;
        String varietal = p.varietal();
        if (varietal == null || varietal.isBlank() || GENERIC_VARIETALS.contains(varietal)) return 0.93;
        return 1.0;
    }

    static double formatFactor(String name) {
        if (name == null || name.isBlank()) return 1.0;
        var matcher = SMALL_FORMAT.matcher(name);
        if (!matcher.find()) return 1.0;
        double millilitres;
        try {
            millilitres = matcher.group(1) != null
                    ? Double.parseDouble(matcher.group(1))
                    : Double.parseDouble(matcher.group(2)) * 10.0;
        } catch (NumberFormatException ignored) {
            return 1.0;
        }
        if (millilitres <= 250) return 0.72;
        if (millilitres <= 375) return 0.88;
        if (millilitres <= 500) return 0.95;
        return 1.0;
    }

    private static CustomerWineProfile profileFrom(WineCandidate current) {
        WineProfile p = current.profile();
        if (p == null) {
            return new CustomerWineProfile("not_sure", null, null, null, null, null, null, null, List.of(), null);
        }
        return new CustomerWineProfile(
                p.wineType(),
                null,
                null,
                p.dryness(),
                p.body(),
                p.fruitiness(),
                p.oak(),
                p.tannin(),
                p.foodTags(),
                null
        );
    }

    static boolean compatibleType(String wanted, String actual) {
        if (wanted.equals(actual)) return true;
        if ("sparkling".equals(wanted) && "champagne".equals(actual)) return true;
        if ("champagne".equals(wanted) && "sparkling".equals(actual)) return false;
        return false;
    }

    static double closeness(Double wanted, Double actual) {
        if (wanted == null) return 1.0;
        if (actual == null) return 0.45;
        return clamp(1.0 - Math.abs(wanted - actual) / 0.9);
    }

    static double foodMatch(List<String> wanted, List<String> have) {
        if (wanted == null || wanted.isEmpty()) return 1.0;
        if (have == null || have.isEmpty()) return 0.45;
        Set<String> haveSet = new HashSet<>();
        for (String h : have) {
            String c = WineLexicon.canonicalFoodOne(h);
            if (c != null) haveSet.add(c);
        }
        int hits = 0;
        for (String w : wanted) {
            String c = WineLexicon.canonicalFoodOne(w);
            if (c != null && haveSet.contains(c)) hits++;
        }
        if (hits == 0) return 0.38;
        return clamp(0.72 + 0.28 * ((double) hits / wanted.size()));
    }

    static double occasionBoost(String occasion, WineCandidate wine, WineProfile profile) {
        if (occasion == null || occasion.isBlank()) return 0.8;
        String o = occasion.toLowerCase(Locale.ROOT);
        String type = profile.wineType() == null ? "" : profile.wineType();
        double price = wine.effectivePrice().doubleValue();
        return switch (o) {
            case "gift", "special", "special occasion" -> {
                double v = type.equals("champagne") || type.equals("sparkling") ? 1.0 : 0.72;
                if (price >= 25) v += 0.08;
                yield clamp(v);
            }
            case "party" -> clamp(type.equals("sparkling") || type.equals("rose") ? 1.0 : 0.75);
            case "bbq" -> foodMatch(List.of("bbq", "steak"), profile.foodTags());
            case "date", "date night" -> clamp((profile.body() != null && profile.body() >= 0.6) ? 0.9 : 0.78);
            case "relaxing", "relaxing at home" -> clamp((profile.tannin() == null || profile.tannin() <= 0.55) ? 0.92 : 0.7);
            default -> 0.82;
        };
    }

    static double stockFactor(double stock, boolean track) {
        if (!track) return 1.0;
        if (stock <= 0) return 0.0;
        if (stock <= 2) return 0.90;
        if (stock <= 5) return 0.96;
        return 1.0;
    }

    private static ScoredWine pickBestInPriceBand(List<ScoredWine> byPrice, double fromFrac, double toFrac,
                                                 Set<Long> exclude) {
        if (byPrice.isEmpty()) return null;
        int n = byPrice.size();
        int from = Math.min(n - 1, Math.max(0, (int) Math.floor(fromFrac * n)));
        int to = Math.min(n, Math.max(from + 1, (int) Math.ceil(toFrac * n)));
        ScoredWine best = null;
        for (int i = from; i < to; i++) {
            ScoredWine s = byPrice.get(i);
            if (exclude.contains(s.wine().productId())) continue;
            if (best == null || s.match() > best.match()) best = s;
        }
        return best;
    }

    private static ScoredWine cheapestExcluding(List<ScoredWine> byPrice, Set<Long> exclude) {
        for (ScoredWine s : byPrice) {
            if (!exclude.contains(s.wine().productId())) return s;
        }
        return null;
    }

    private static ScoredWine priciestExcluding(List<ScoredWine> byPrice, Set<Long> exclude) {
        for (int i = byPrice.size() - 1; i >= 0; i--) {
            ScoredWine s = byPrice.get(i);
            if (!exclude.contains(s.wine().productId())) return s;
        }
        return null;
    }

    private static List<ScoredWine> distinctProducts(List<ScoredWine> scored) {
        List<ScoredWine> out = new ArrayList<>();
        Set<Long> seenIds = new HashSet<>();
        Set<String> seenNames = new HashSet<>();
        for (ScoredWine s : scored) {
            String key = normalizeName(s.wine().name());
            if (seenIds.add(s.wine().productId()) && (key.isEmpty() || seenNames.add(key))) out.add(s);
        }
        return out;
    }

    /** Duplicate catalogue rows share a display name but not a product id. */
    static String normalizeName(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static double averagePresent(double... values) {
        double sum = 0;
        for (double v : values) sum += v;
        return values.length == 0 ? 1.0 : sum / values.length;
    }

    static double clamp(double v) {
        if (v < 0) return 0;
        if (v > 1) return 1;
        return v;
    }

    public static int pct(double v) {
        return (int) Math.round(clamp(v) * 100);
    }
}
