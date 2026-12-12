package com.orithos.modules.product;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CompetitorNameKeysTest {
    @Test
    void expandsTillAbbreviationsIntoASearchableBrand() {
        assertEquals("VICTORIA BITTER", CompetitorNameKeys.queryName("VB 375ML CAN"));
        assertEquals("VICTORIA BITTER", CompetitorNameKeys.familyKey("VB 375ML CAN"));
        assertEquals("VICTORIA BITTER", CompetitorNameKeys.familyKey("VIC BITTER STUBBIES"));
    }

    @Test
    void stripsVolumeAndPackagingSoOneSearchCoversEveryTier() {
        // Single can, six pack and carton of the same line must share one family key.
        assertEquals(CompetitorNameKeys.familyKey("CARLTON DRY 375ML CAN"),
                CompetitorNameKeys.familyKey("CARLTON DRY 375ML CANS 24PK"));
        assertEquals("GREAT NORTHERN", CompetitorNameKeys.familyKey("GRT NTH 330ML BOTTLE"));
    }

    @Test
    void keepsNumbersThatIdentifyTheProduct() {
        // BIN 389 is the wine's identity; only the trailing volume is noise.
        assertEquals("PENFOLDS BIN 389", CompetitorNameKeys.queryName("PENFOLDS BIN 389 750ML"));
        assertEquals("PENFOLDS BIN", CompetitorNameKeys.familyKey("PENFOLDS BIN 389 750ML"));
        assertEquals("SUNTORY 196", CompetitorNameKeys.familyKey("SUNTORY -196 500ML CAN"));
    }

    @Test
    void dropsPromoNoiseAndPosSuffixes() {
        assertEquals("JIM BEAM WHITE", CompetitorNameKeys.queryName("NCO JIM BEAM WHITE 700ML FP 5%"));
        assertEquals("CORONA EXTRA", CompetitorNameKeys.familyKey("CORONA MEXICAN 355ML BOTTLE"));
        assertEquals("STONE AND WOOD", CompetitorNameKeys.familyKey("STONE & WOOD PACIFIC ALE 330ML"));
    }

    @Test
    void prefixNeverExceedsTheAvailableTokens() {
        assertEquals("JIM BEAM", CompetitorNameKeys.prefix("JIM BEAM", 3));
        assertEquals("JIM", CompetitorNameKeys.prefix("JIM BEAM", 1));
        assertEquals("", CompetitorNameKeys.prefix("", 2));
        assertEquals("", CompetitorNameKeys.familyKey(null));
    }
}
