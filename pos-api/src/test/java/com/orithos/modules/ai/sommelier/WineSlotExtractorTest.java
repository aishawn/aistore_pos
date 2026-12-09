package com.orithos.modules.ai.sommelier;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the common ways staff and customers ask for wine, one group per
 * question category. Extraction is deterministic: no LLM, no provider cost.
 */
class WineSlotExtractorTest {

    @Test
    void pairingQuestionsCarryFoodAndSteakDinner() {
        var steak = WineSlotExtractor.extract("红酒配牛排");
        assertEquals("red", steak.wineType());
        assertEquals(List.of("steak"), steak.food());
        assertEquals("steak dinner", steak.occasion());

        var seafood = WineSlotExtractor.extract("想喝白葡萄酒配海鲜");
        assertEquals("white", seafood.wineType());
        assertEquals(List.of("seafood"), seafood.food());

        var dishes = WineSlotExtractor.extract("配羊排、火锅和甜点的酒");
        assertEquals(List.of("lamb", "spicy", "dessert"), dishes.food());
    }

    @Test
    void budgetCapsAndRangesAreParsed() {
        assertEquals(new BigDecimal("30"), WineSlotExtractor.extract("Recommend a red wine under $30").budgetMax());
        assertEquals(new BigDecimal("50"), WineSlotExtractor.extract("预算50澳元以内").budgetMax());
        assertEquals(new BigDecimal("25"), WineSlotExtractor.extract("Something light under 25 dollars").budgetMax());

        var chineseRange = WineSlotExtractor.extract("预算$20到$40的红酒");
        assertEquals(new BigDecimal("20"), chineseRange.budgetMin());
        assertEquals(new BigDecimal("40"), chineseRange.budgetMax());

        var englishRange = WineSlotExtractor.extract("between $25 and $45");
        assertEquals(new BigDecimal("25"), englishRange.budgetMin());
        assertEquals(new BigDecimal("45"), englishRange.budgetMax());
    }

    @Test
    void tasteWordsMapToDimensions() {
        assertEquals(0.3, WineSlotExtractor.extract("Something light under 25 dollars").body());
        assertEquals(0.85, WineSlotExtractor.extract("配羊排的红酒，酒体要饱满").body());

        var lowOak = WineSlotExtractor.extract("适合亚洲菜、不要太重橡木味的酒");
        assertEquals(0.2, lowOak.oak());
        assertEquals(List.of("asian"), lowOak.food());

        var lowTannin = WineSlotExtractor.extract("找一款低单宁、果香明显的红酒");
        assertEquals(0.2, lowTannin.tannin());
        assertEquals(0.8, lowTannin.fruitiness());

        assertEquals(0.25, WineSlotExtractor.extract("需要一瓶甜一点的酒").dryness());
        assertEquals(0.8, WineSlotExtractor.extract("推荐一款不要太甜的酒").dryness());
    }

    @Test
    void varietalMentionsBringTheirStylePrior() {
        var shiraz = WineSlotExtractor.extract("推荐一款 Shiraz");
        assertEquals("red", shiraz.wineType());
        assertTrue(shiraz.dryness() > 0.8);
        assertTrue(shiraz.body() > 0.8);

        var gruner = WineSlotExtractor.extract("推荐 grüner veltliner");
        assertEquals("white", gruner.wineType());
        assertTrue(gruner.body() < 0.5);

        assertNull(WineSlotExtractor.extract("推荐一款葡萄酒").body());
    }

    @Test
    void wineTypeWordsAreRecognised() {
        assertEquals("sparkling", WineSlotExtractor.extract("推荐起泡酒").wineType());
        assertEquals("sparkling", WineSlotExtractor.extract("最好有气泡的那款").wineType());
        assertEquals("rose", WineSlotExtractor.extract("A dry rosé for a summer lunch").wineType());
        assertEquals("fortified", WineSlotExtractor.extract("有什么波特酒").wineType());
        assertNull(WineSlotExtractor.extract("推荐一款葡萄酒").wineType());
    }

    @Test
    void occasionsAndGiftingAreDetected() {
        var gift = WineSlotExtractor.extract("给朋友送礼，预算$50到$100，最好有气泡");
        assertEquals("gift", gift.occasion());
        assertEquals(new BigDecimal("50"), gift.budgetMin());
        assertEquals(new BigDecimal("100"), gift.budgetMax());
        assertEquals("sparkling", gift.wineType());

        assertEquals("party", WineSlotExtractor.extract("聚会用，想要容易入口的起泡酒").occasion());
        assertEquals("special occasion", WineSlotExtractor.extract("A premium bottle for a special dinner").occasion());
        assertEquals("date night", WineSlotExtractor.extract("约会喝点什么好").occasion());
    }

    @Test
    void neutralAndEmptyQuestionsStayUnconstrained() {
        var neutral = WineSlotExtractor.extract("推荐一款葡萄酒");
        assertNull(neutral.wineType());
        assertNull(neutral.budgetMax());
        assertNull(neutral.dryness());
        assertNull(neutral.body());
        assertNull(neutral.occasion());
        assertTrue(neutral.food().isEmpty());

        var empty = WineSlotExtractor.extract("");
        assertNotNull(empty);
        assertTrue(empty.food().isEmpty());
        assertNull(empty.wineType());
        assertNull(WineSlotExtractor.extract(null).budgetMax());
    }
}
