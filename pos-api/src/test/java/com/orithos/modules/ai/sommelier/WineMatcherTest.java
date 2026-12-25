package com.orithos.modules.ai.sommelier;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WineMatcherTest {

    private final WineMatcher matcher = new WineMatcher();

    @Test
    void hardFilterDropsZeroPricedInStockWines() {
        WineCandidate freeWine = wine(90, "Priced at zero", "red", "0.00", 6);
        WineCandidate priced = wine(91, "Priced Shiraz", "red", "18.00", 4);
        CustomerWineProfile profile = new CustomerWineProfile(
                "red", new BigDecimal("10"), new BigDecimal("30"),
                0.5, 0.5, null, null, null, List.of(), "dinner");
        List<WineMatcher.ScoredWine> matches = matcher.match(List.of(freeWine, priced), profile);
        assertEquals(List.of(91L), matches.stream().map(s -> s.wine().productId()).toList());
    }

    @Test
    void hardFilterDropsOutOfStockAndWrongType() {
        WineCandidate oos = wine(1, "OOS Shiraz", "red", "18.00", 0);
        WineCandidate white = wine(2, "House Chardonnay", "white", "18.00", 6);
        WineCandidate red = wine(3, "House Shiraz", "red", "19.00", 8);
        CustomerWineProfile profile = new CustomerWineProfile(
                "red", new BigDecimal("15"), new BigDecimal("25"),
                0.85, 0.9, null, null, null, List.of("steak"), "dinner");
        List<WineCandidate> kept = matcher.hardFilter(List.of(oos, white, red), profile);
        assertEquals(1, kept.size());
        assertEquals(3L, kept.get(0).productId());
    }

    @Test
    void pickThreeSpreadsPriceTiers() {
        List<WineCandidate> inventory = List.of(
                wine(10, "Value Shiraz", "red", "15.00", 12),
                wine(11, "Core Shiraz", "red", "20.00", 9),
                wine(12, "Reserve Shiraz", "red", "25.00", 5),
                wine(13, "Cheap leftover", "red", "15.50", 2)
        );
        CustomerWineProfile profile = new CustomerWineProfile(
                "red", new BigDecimal("15"), new BigDecimal("25"),
                0.85, 0.9, null, null, 0.7, List.of("steak"), "dinner");
        List<WineMatcher.ScoredWine> scored = matcher.match(inventory, profile);
        WineMatcher.TierPick pick = matcher.pickThree(scored);
        assertEquals(3, pick.asList().size());
        assertTrue(pick.goodValue().wine().effectivePrice().compareTo(pick.premium().wine().effectivePrice()) <= 0);
        assertEquals(3, pick.asList().stream().map(s -> s.wine().productId()).distinct().count());
    }

    @Test
    void matchDoesNotExceedAnExplicitBudgetToFillThreeRecommendations() {
        List<WineCandidate> inventory = List.of(
                wine(40, "Within budget Shiraz", "red", "14.99", 8),
                wine(41, "Over budget Shiraz one", "red", "15.99", 8),
                wine(42, "Over budget Shiraz two", "red", "17.99", 8)
        );
        CustomerWineProfile profile = new CustomerWineProfile(
                "red", BigDecimal.ZERO, new BigDecimal("15.00"),
                0.5, 0.5, null, null, null, List.of("steak"), "dinner");

        List<WineMatcher.ScoredWine> matches = matcher.match(inventory, profile);

        assertEquals(List.of(40L), matches.stream().map(s -> s.wine().productId()).toList());
        assertEquals(1, matcher.pickThree(matches).asList().size());
    }

    @Test
    void matchDoesNotGoBelowAnExplicitMinimumBudgetToFillThreeRecommendations() {
        List<WineCandidate> inventory = List.of(
                wine(50, "Below budget Shiraz", "red", "13.00", 8),
                wine(51, "Within budget Shiraz one", "red", "18.00", 8),
                wine(52, "Within budget Shiraz two", "red", "19.00", 8)
        );
        CustomerWineProfile profile = new CustomerWineProfile(
                "red", new BigDecimal("15.00"), new BigDecimal("20.00"),
                0.5, 0.5, null, null, null, List.of("steak"), "dinner");

        List<WineMatcher.ScoredWine> matches = matcher.match(inventory, profile);

        assertEquals(List.of(51L, 52L), matches.stream().map(s -> s.wine().productId()).toList());
        assertEquals(2, matcher.pickThree(matches).asList().size());
    }

    @Test
    void similarCheaperStaysSameStyleAndLowerPrice() {
        WineCandidate current = wine(20, "Bin 28 Shiraz", "red", "29.99", 8);
        List<WineCandidate> inventory = List.of(
                current,
                wine(21, "House Shiraz", "red", "22.99", 10),
                wine(22, "Pricey Cab", "red", "39.00", 4),
                wine(23, "Sauv Blanc", "white", "18.00", 6)
        );
        List<WineMatcher.ScoredWine> cheaper = matcher.similar(inventory, current, "cheaper");
        assertEquals(1, cheaper.size());
        assertEquals(21L, cheaper.get(0).wine().productId());
    }

    @Test
    void steakFoodBeatsMismatch() {
        WineCandidate steakWine = wine(30, "Steak Shiraz", "red", "20.00", 8);
        WineCandidate fishWine = new WineCandidate(
                31L, "Pinot", null, null, "Wine", "Wine", null,
                new BigDecimal("20.00"), new BigDecimal("20.00"), false,
                new BigDecimal("8"), true, BigDecimal.ONE,
                WineLexicon.infer("Pinot Noir", "Wine", "Wine", null));
        CustomerWineProfile profile = new CustomerWineProfile(
                "red", new BigDecimal("15"), new BigDecimal("25"),
                0.85, 0.9, null, null, null, List.of("steak"), "dinner");
        double steak = matcher.score(steakWine, profile).foodMatch();
        double fish = matcher.score(fishWine, profile).foodMatch();
        assertTrue(steak > fish);
    }

    @Test
    void missingRequestedTasteDataIsNeutralInsteadOfAPerfectMatch() {
        assertEquals(0.45, WineMatcher.closeness(0.8, null));
        assertEquals(1.0, WineMatcher.closeness(null, null));

        WineCandidate unknownTaste = new WineCandidate(
                60L, "Unknown style", null, null, "Wine", "Wine", null,
                new BigDecimal("18.00"), new BigDecimal("18.00"), false,
                new BigDecimal("5"), true, BigDecimal.ONE, null);
        CustomerWineProfile profile = new CustomerWineProfile(
                "not_sure", null, null, 0.8, null, null, null, null, List.of(), null);

        assertTrue(matcher.score(wine(61, "Dry Shiraz", "red", "18.00", 5), profile).match()
                > matcher.score(unknownTaste, profile).match());
    }

    @Test
    void bestMatchCardKeepsTheHighestScoringWine() {
        WineCandidate cabernet = named(80, "Cabernet Sauvignon", "18.00", 9);
        WineCandidate merlot = named(81, "Merlot", "25.00", 9);
        WineCandidate shiraz = named(82, "Shiraz", "40.00", 9);
        CustomerWineProfile cabernetProfile = new CustomerWineProfile(
                "red", null, null, 0.90, 0.88, 0.55, 0.70, 0.80, List.of(), "dinner");

        List<WineMatcher.ScoredWine> scored = matcher.match(List.of(cabernet, merlot, shiraz), cabernetProfile);
        WineMatcher.TierPick pick = matcher.pickThree(scored);

        assertEquals(80L, scored.get(0).wine().productId());
        assertEquals(80L, pick.bestMatch().wine().productId(),
                "Best Match must be the top-scoring wine, not a price-tier reshuffle");
        assertEquals(3, pick.asList().size());
        assertTrue(pick.goodValue().wine().effectivePrice().compareTo(pick.premium().wine().effectivePrice()) <= 0);
    }

    @Test
    void abvCeilingsRequireRecordedStrengthForEveryLimit() {
        WineCandidate strong = withAbv(wine(90, "Strong Shiraz", "red", "20.00", 8), 14.5);
        WineCandidate light = withAbv(wine(91, "Light Shiraz", "red", "20.00", 8), 8.0);
        WineCandidate unknown = wine(92, "Unknown Shiraz", "red", "20.00", 8);

        CustomerWineProfile lowAlcohol = new CustomerWineProfile(
                "red", null, null, null, null, null, null, null, List.of(), null, 9.0);
        assertEquals(List.of(91L), matcher.hardFilter(List.of(strong, light, unknown), lowAlcohol).stream()
                .map(WineCandidate::productId).toList());

        CustomerWineProfile noAlcohol = new CustomerWineProfile(
                "red", null, null, null, null, null, null, null, List.of(), null, 0.5);
        assertTrue(matcher.hardFilter(List.of(strong, light, unknown), noAlcohol).isEmpty());
        assertTrue(matcher.hardFilter(List.of(unknown), noAlcohol).isEmpty(),
                "0% claims must not be made from products without recorded ABV");
    }

    @Test
    void smallFormatDoesNotWinABottleRequestOnlyBecauseItIsCheapest() {
        WineCandidate piccolo = named(70, "Yellowtail Cab Sauvignon 187ML", "4.99", 30);
        WineCandidate bottle = named(71, "Yellowtail Cab Sauvignon 750ML", "12.99", 30);
        CustomerWineProfile profile = new CustomerWineProfile(
                "red", null, null, null, null, null, null, null, List.of(), null);

        List<WineMatcher.ScoredWine> scored = matcher.match(List.of(piccolo, bottle), profile);

        assertEquals(71L, scored.get(0).wine().productId());
        assertEquals(1.0, WineMatcher.formatFactor("Yellowtail Cab Sauvignon 750ML"));
        assertEquals(0.72, WineMatcher.formatFactor("Yellowtail Cab Sauvignon 187ML"));
        assertEquals(0.88, WineMatcher.formatFactor("Half Bottle Shiraz 375ML"));
        assertEquals(1.0, WineMatcher.formatFactor("Cask Shiraz 4L"));
    }

    @Test
    void genericColourFallbackRanksBelowAParsedVarietal() {
        WineCandidate generic = new WineCandidate(
                72L, "Mystery Red 750ML", null, null, "Wine", "Wine", null,
                new BigDecimal("4.99"), new BigDecimal("4.99"), false,
                new BigDecimal("40"), true, BigDecimal.ONE,
                WineLexicon.infer("Mystery Red 750ML", "Wine", "Wine", null));
        WineCandidate parsed = named(73, "Heathcote Shiraz 750ML", "8.99", 40);
        CustomerWineProfile profile = new CustomerWineProfile(
                "red", null, null, null, null, null, null, null, List.of(), null);

        List<WineMatcher.ScoredWine> scored = matcher.match(List.of(generic, parsed), profile);

        assertEquals("Red Wine", generic.profile().varietal());
        assertEquals(73L, scored.get(0).wine().productId());
    }

    @Test
    void duplicateCatalogueNamesDoNotFillTwoRecommendationSlots() {
        WineCandidate cheap = named(74, "Brown Bros Tarrango 750ML", "4.99", 30);
        WineCandidate dear = named(75, "Brown Bros Tarrango 750ML", "19.99", 30);
        WineCandidate other = named(76, "Heathcote Shiraz 750ML", "21.99", 30);
        CustomerWineProfile profile = new CustomerWineProfile(
                "red", null, null, null, null, null, null, null, List.of(), null);

        List<WineMatcher.ScoredWine> scored = matcher.match(List.of(cheap, dear, other), profile);

        assertEquals(2, matcher.pickThree(scored).asList().size());
    }

    private static WineCandidate withAbv(WineCandidate wine, double abv) {
        return new WineCandidate(wine.productId(), wine.name(), wine.description(), wine.image(),
                wine.categoryName(), wine.familyName(), wine.brandName(), wine.listPrice(), wine.sellPrice(),
                wine.onPromotion(), wine.stockQuantity(), wine.trackInventory(), wine.caseQuantity(),
                wine.profile(), wine.gtin(), abv);
    }

    private static WineCandidate named(long id, String name, String price, int stock) {
        WineProfile profile = WineLexicon.infer(name, "Wine", "Wine", null);
        BigDecimal p = new BigDecimal(price);
        return new WineCandidate(id, name, null, null, "Wine", "Wine", null,
                p, p, false, new BigDecimal(stock), true, BigDecimal.ONE, profile);
    }

    private static WineCandidate wine(long id, String name, String type, String price, int stock) {
        WineProfile profile = switch (type) {
            case "white" -> WineLexicon.infer(name.contains("Chard") ? "Chardonnay" : "Sauvignon Blanc", "Wine", "Wine", null);
            default -> WineLexicon.infer("Shiraz " + name, "Wine", "Wine", null);
        };
        BigDecimal p = new BigDecimal(price);
        return new WineCandidate(id, name, null, null, "Wine", "Wine", null,
                p, p, false, new BigDecimal(stock), true, BigDecimal.ONE, profile);
    }
}
