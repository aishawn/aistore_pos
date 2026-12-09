package com.orithos.modules.ai.sommelier;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WineLexiconTest {

    @Test
    void shirazIsFullBodiedDryRed() {
        WineProfile p = WineLexicon.infer("Penfolds Bin 28 Kalimna Shiraz 2022", "Wine", "Wine", null);
        assertEquals("red", p.wineType());
        assertEquals("Shiraz", p.varietal());
        assertEquals("2022", p.vintage());
        assertTrue(p.dryness() > 0.7);
        assertTrue(p.body() > 0.8);
        assertTrue(p.foodTags().contains("steak"));
    }

    @Test
    void sauvignonBlancIsCrispWhite() {
        WineProfile p = WineLexicon.infer("Cloudy Bay Sauvignon Blanc", "White Wine", "Wine", null);
        assertEquals("white", p.wineType());
        assertTrue(p.body() < 0.5);
        assertTrue(p.foodTags().contains("fish") || p.foodTags().contains("seafood"));
    }

    @Test
    void explicitRoseStyleWinsOverPinotNoirVarietal() {
        WineProfile p = WineLexicon.infer("Babich Marlborough Pinot Noir Rose 750ml", "Wine", "Wine", null);
        assertEquals("rose", p.wineType());
        assertEquals("rose", WineLexicon.infer("Pinot Noir Rosé 750ml", "Wine", "Wine", null).wineType());
        assertEquals("red", WineLexicon.infer("Rosemount Shiraz 750ml", "Wine", "Wine", null).wineType());
    }

    @Test
    void beerNameIsNotWine() {
        assertFalse(WineLexicon.looksLikeWine("Carlton Draught Btl 375ml", "Beer Local", "Beer"));
        assertTrue(WineLexicon.looksLikeWine("155 PINOT NOIR 750ML", "Beer Local", null));
    }

    @Test
    void regionInferenceTreatsStateAbbreviationsAsWholeTokens() {
        WineProfile brandMatch = WineLexicon.infer("LA BOSSA SHIRAZ 750ML", "Wine", "Wine", null);
        WineProfile stateMatch = WineLexicon.infer("Shiraz SA 750ml", "Wine", "Wine", null);

        assertNull(brandMatch.region());
        assertEquals("Australia", stateMatch.region());
    }

    @Test
    void chineseBbqCanonicalises() {
        assertEquals("bbq", WineLexicon.canonicalFoodOne("Chinese BBQ"));
        assertEquals(List.of("bbq"), WineLexicon.canonicalFood(List.of("Chinese BBQ")));
    }

    @Test
    void expandedVarietalsAreRecognised() {
        assertEquals("Grüner Veltliner", WineLexicon.infer("Grüner Veltliner 2023", "Wine", "Wine", null).varietal());
        assertEquals("Nebbiolo", WineLexicon.infer("Barolo Nebbiolo 2019", "Wine", "Wine", null).varietal());
        assertEquals("Semillon", WineLexicon.infer("Hunter Valley Semillon", "Wine", "Wine", null).varietal());
        assertEquals("Albariño", WineLexicon.infer("Albarino 750ml", "Wine", "Wine", null).varietal());
        assertEquals("white", WineLexicon.infer("Vermentino 750ml", "Wine", "Wine", null).wineType());
    }

    @Test
    void blendsUseTheirOwnProfileInsteadOfASingleVarietal() {
        assertEquals("Grenache Shiraz Mourvèdre",
                WineLexicon.infer("GSM 2022", "Wine", "Wine", null).varietal());
        assertEquals("Cabernet Merlot",
                WineLexicon.infer("Cabernet Merlot 750ml", "Wine", "Wine", null).varietal());
        assertEquals("Semillon Sauvignon Blanc",
                WineLexicon.infer("Semillon Sauvignon Blanc 2023", "Wine", "Wine", null).varietal());
    }

    @Test
    void brandWordsAreNotMistakenForVarietalsOrTypes() {
        WineProfile rosemount = WineLexicon.infer("Rosemount Estate 750ml", "Wine", "Wine", null);
        assertNotEquals("Rosé", rosemount.varietal());
        assertNotEquals("rose", rosemount.wineType());

        WineProfile porter = WineLexicon.infer("Porter's Ale 375ml", "Beer", "Beer", null);
        assertNotEquals("Port", porter.varietal());
        assertFalse(WineLexicon.looksLikeWine("Porter's Ale 375ml", "Beer", "Beer"));
    }

    @Test
    void accentedVarietalNamesFoldToAscii() {
        assertEquals("rose", WineLexicon.infer("Rosé 2023", "Wine", "Wine", null).wineType());
        assertEquals("white", WineLexicon.infer("Grüner Veltliner 750ml", "Wine", "Wine", null).wineType());
        assertEquals("Mourvèdre", WineLexicon.infer("Mourvèdre 2021", "Wine", "Wine", null).varietal());
    }

    @Test
    void chineseDishesCanonicaliseToMatcherTags() {
        assertEquals("steak", WineLexicon.canonicalFoodOne("牛排"));
        assertEquals("lamb", WineLexicon.canonicalFoodOne("羊排"));
        assertEquals("seafood", WineLexicon.canonicalFoodOne("生蚝"));
        assertEquals("spicy", WineLexicon.canonicalFoodOne("火锅"));
        assertEquals("dessert", WineLexicon.canonicalFoodOne("甜点"));
        assertEquals("asian", WineLexicon.canonicalFoodOne("中餐"));
        assertNull(WineLexicon.canonicalFoodOne(""));
    }

    @Test
    void abbreviatedPosNamesStillResolveToVarietals() {
        // Real SKR catalogue names: without expansion these all fall back to a
        // generic per-type profile.
        assertEquals("Shiraz", WineLexicon.infer("ST HALLETT BLK CLAY SHZ 750ML", "WINE", "WINE", null).varietal());
        assertEquals("Chardonnay", WineLexicon.infer("HARDYS VR CHARDONNAY 1L", "WINE", "WINE", null).varietal());
        assertEquals("Chardonnay", WineLexicon.infer("W/BLASS RED LBL CHARD 750ML", "WINE", "WINE", null).varietal());
        assertEquals("Cabernet Sauvignon",
                WineLexicon.infer("19 CRIMES CAB SAUV 750ML", "WINE", "WINE", null).varietal());
        assertEquals("Semillon Sauvignon Blanc",
                WineLexicon.infer("DE BORTOLI S/HIL SSB 750ML", "WINE", "WINE", null).varietal());
        assertEquals("Pinot Grigio",
                WineLexicon.infer("RED HILL EST P/GRIGIO 750ML", "WINE", "WINE", null).varietal());
        assertEquals("sparkling", WineLexicon.infer("19 CRIMES SNOOP GOLD SPK 750ML", "WINE", "WINE", null).wineType());
    }

    @Test
    void expansionDoesNotRewriteNormalWords() {
        assertEquals("", WineLexicon.normalize("  "));
        // "P" and "S" alone, without an abbreviation partner, must stay untouched.
        assertEquals("p s 750ml", WineLexicon.normalize("P & S 750ml"));
        assertEquals("la bossa shiraz 750ml", WineLexicon.normalize("LA BOSSA SHIRAZ 750ML"));
    }

    @Test
    void abbreviatedShirazResolvesAndUnknownBottlesDoNotInventRedTaste() {
        assertEquals("Shiraz",
                WineLexicon.infer("RED HILL HEATHCOTE SHIRZ 750ML", "WINE", "WINE", null).varietal());

        // The catalogue spells the Brown Brothers sweet red "TARRANGO" (two Rs).
        WineProfile tarango = WineLexicon.infer("BROWN BROS TARRANGO 750ML", "WINE", "WINE", null);
        assertEquals("red", tarango.wineType());
        assertEquals("Tarango", tarango.varietal());
        assertEquals(0.25, tarango.dryness());
        assertTrue(tarango.foodTags().contains("dessert"));

        WineProfile unknown = WineLexicon.infer("BROWN BROS MYSTERY 750ML", "WINE", "WINE", null);
        assertNull(unknown.wineType());
        assertNull(unknown.dryness());
        assertTrue(unknown.foodTags().isEmpty());

        WineProfile colourOnly = WineLexicon.infer("MYSTERY RED 750ML", "WINE", "WINE", null);
        assertEquals("red", colourOnly.wineType());
        assertEquals("Red Wine", colourOnly.varietal());
        assertNull(colourOnly.dryness());
        assertTrue(colourOnly.foodTags().isEmpty());
    }

    @Test
    void varietalStylePriorFeedsQuestionParsing() {        WineProfile shiraz = WineLexicon.varietalProfile("Do you have a Shiraz?");
        assertNotNull(shiraz);
        assertEquals("Shiraz", shiraz.varietal());
        assertTrue(shiraz.inferred());
        assertNull(WineLexicon.varietalProfile("Do you have any wine?"));
    }
}
