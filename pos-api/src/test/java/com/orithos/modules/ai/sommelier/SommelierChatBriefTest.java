package com.orithos.modules.ai.sommelier;

import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.sommelier.dto.RecommendCard;
import com.orithos.modules.ai.sommelier.dto.RecommendResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SommelierChatBriefTest {

    @Test
    void briefIsReadableWithCleanNamesPricesAndNewlines() {
        SommelierService service = mock(SommelierService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(service.recommend(any(), any())).thenReturn(new RecommendResponse(
                null,
                List.of(
                        card("Great Value",
                                "[R2-11eee66f71b39c7abc790636865404] R2 TEST | PIZZINI SANGIOVESE SHIRAZ 750M",
                                "19.9909"),
                        card("Best Match",
                                "[R2-11eee66f71b3841aa14c0636865404] R2 TEST | RARE PENNY SHIRAZ",
                                "13.6273")),
                null));

        String text = new SommelierChatBrief(service).brief("Recommend a red wine under $30", tenant);

        assertTrue(text.contains("Here are wine picks (red) under A$30.00; out-of-stock items are marked:"));
        assertTrue(text.contains("\n• Great Value — PIZZINI SANGIOVESE SHIRAZ 750M — A$19.99 (AUD, GST included)"));
        assertTrue(text.contains("\n• Best Match — RARE PENNY SHIRAZ — A$13.63 (AUD, GST included)"));
        assertTrue(text.contains("\n\nOpen the full result to see every pick with stock and price."));
        assertFalse(text.contains("R2 TEST"));
        assertFalse(text.contains("[R2-"));
        assertFalse(text.contains("19.9909"));
    }

    @Test
    void briefFormatsChineseWinePicksAndPreservesNamesAndPrices() {
        SommelierService service = mock(SommelierService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(service.recommend(any(), any())).thenReturn(new RecommendResponse(
                null, List.of(card("Best Match", "R2 TEST | RARE PENNY SHIRAZ", "13.6273")), null));

        String text = new SommelierChatBrief(service).brief("推荐一款 30 元以内的红酒", tenant);

        assertTrue(text.contains("为你推荐以下酒款（红葡萄酒），预算不超过 A$30.00（缺货商品已标注）："));
        assertTrue(text.contains("\n• 优选 — RARE PENNY SHIRAZ — A$13.63（澳元，含 GST）"));
        assertTrue(text.contains("打开完整结果查看全部酒款。"));
        assertFalse(text.contains("R2 TEST"));
    }

    @Test
    void briefMakesPromotionEndDateUncertaintyExplicit() {
        SommelierService service = mock(SommelierService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(service.recommend(any(), any())).thenReturn(new RecommendResponse(
                null, List.of(card("Great Value", "Local Shiraz", "18.00", true, null)), null));

        String text = new SommelierChatBrief(service).brief("Recommend a red wine", tenant);

        assertTrue(text.contains("A$18.00 (AUD, GST included)"));
        assertTrue(text.contains("promotion end date unverified"));
    }

    @Test
    void briefReportsWhenShopfrontListsNoPromotionEndDate() {
        SommelierService service = mock(SommelierService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(service.recommend(any(), any())).thenReturn(new RecommendResponse(
                null, List.of(card("Great Value", "Local Shiraz", "18.00", true, null, "NO_END_DATE")), null));

        String text = new SommelierChatBrief(service).brief("推荐一款红酒", tenant);

        assertTrue(text.contains("Shopfront 未列出促销截止日期"));
        assertFalse(text.contains("促销截止日期未核实"));
    }

    @Test
    void chineseWineStylesAreDetectedInsideNaturalPhrases() {
        var redWithSteak = SommelierChatBrief.fromQuestion("红酒配牛排");
        var whiteWithSeafood = SommelierChatBrief.fromQuestion("想喝白葡萄酒配海鲜");
        var sparkling = SommelierChatBrief.fromQuestion("推荐起泡酒");

        assertEquals("red", redWithSteak.wineType());
        assertEquals("steak dinner", redWithSteak.occasion());
        assertEquals("white", whiteWithSeafood.wineType());
        assertEquals("sparkling", sparkling.wineType());
    }

    @Test
    void australianBudgetAndMealReachTheWineMatcher() {
        var white = SommelierChatBrief.fromQuestion("Recommend a white wine under A$30 for prawns and fish");
        assertEquals(new BigDecimal("30"), white.budgetMax());
        assertEquals("white", white.wineType());
        assertEquals(List.of("seafood", "fish"), white.food());
        var barbecue = SommelierChatBrief.fromQuestion("推荐 35 澳元以内、配烤羊肉和烧烤的红酒");
        assertEquals(new BigDecimal("35"), barbecue.budgetMax());
        assertEquals(List.of("lamb", "bbq"), barbecue.food());
    }

    @Test
    void sweetnessPreferencesAreParsedAndShownInTheBrief() {
        var chineseDry = SommelierChatBrief.fromQuestion("推荐一款不太甜、预算50澳元以内的现货酒");
        var englishDry = SommelierChatBrief.fromQuestion("Recommend a wine that is not too sweet under $50");
        var sweet = SommelierChatBrief.fromQuestion("推荐一款偏甜的酒");
        var neutral = SommelierChatBrief.fromQuestion("推荐一款葡萄酒");

        assertEquals(0.8, chineseDry.dryness());
        assertEquals(0.8, englishDry.dryness());
        assertEquals(0.25, sweet.dryness());
        assertEquals(null, neutral.dryness());

        SommelierService service = mock(SommelierService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        RecommendCard inferred = card("Best Match", "Local Riesling", "18.00", false, null, "UNVERIFIED", true);
        when(service.recommend(any(), any())).thenReturn(new RecommendResponse(null, List.of(inferred), null));
        String answer = new SommelierChatBrief(service).brief(
                "推荐一款不太甜、预算50澳元以内的现货酒", tenant);

        assertTrue(answer.contains("口味偏好：少甜/偏干"));
        assertTrue(answer.contains("干甜度资料为推断值"));
    }

    @Test
    void unavailableCatalogueIsExplicitAndDoesNotInventRecommendations() {
        SommelierService service = mock(SommelierService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(service.recommend(any(), any())).thenThrow(new IllegalStateException("catalogue unavailable"));

        String unavailable = new SommelierChatBrief(service).brief("Recommend a red wine", tenant);
        String missingTenant = new SommelierChatBrief(service).brief("Recommend a red wine", null);

        assertTrue(unavailable.toLowerCase().contains("unavailable"));
        assertTrue(unavailable.contains("retry"));
        assertTrue(missingTenant.toLowerCase().contains("unavailable"));
        verify(service, times(1)).recommend(any(), any());
    }

    @Test
    void chineseServiceFailureIsUnavailableInChinese() {
        SommelierService service = mock(SommelierService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(service.recommend(any(), any())).thenThrow(new IllegalStateException("catalogue unavailable"));

        String text = new SommelierChatBrief(service).brief("推荐一款红酒", tenant);

        assertTrue(text.contains("暂不可用"));
        assertTrue(text.contains("重试"));
    }

    @Test
    void ambiguousChineseSpiritQuestionAsksInsteadOfRecommending() {
        SommelierService service = mock(SommelierService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));

        String chinese = new SommelierChatBrief(service).brief("有白酒吗", tenant);
        assertTrue(chinese.contains("白葡萄酒"));
        assertTrue(chinese.contains("白酒"));

        String english = new SommelierChatBrief(service).brief("Do you sell baijiu?", tenant);
        assertTrue(english.contains("only covers wine"));

        verify(service, times(0)).recommend(any(), any());
    }

    @Test
    void cardCarriesTheParsedRequestIntoTheWorkspaceResult() {
        SommelierService service = mock(SommelierService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        when(service.recommend(any(), any())).thenReturn(new RecommendResponse(
                null, List.of(card("Best Match", "Local Shiraz", "18.00")), null));

        SommelierChatBrief.Brief result = new SommelierChatBrief(service).result(
                "Recommend a red wine under $30", tenant);

        assertEquals("ready", result.card().status());
        assertEquals("sommelier", result.card().type());
        assertEquals("/recommend?kind=wine&type=red&max=30", result.card().cta().route());
        assertFalse(result.card().items().isEmpty());
        assertEquals(1L, result.card().items().getFirst().get("productId"));
    }

    @Test
    void marksOutOfStockPicksInsteadOfSellingThem() {
        SommelierService service = mock(SommelierService.class);
        TenantContext tenant = new TenantContext(1L, 1L, 1L, List.of(1L), Set.of("ROLE_ADMIN"));
        RecommendCard zeroStock = new RecommendCard(
                7L, "Sold Out Shiraz", "out_of_stock", "Out of stock",
                new BigDecimal("22.00"), new BigDecimal("22.00"), false, BigDecimal.ZERO, null,
                70, 50, 50, 50, 50, 70, "red", null, null, null, List.of(), List.of(), List.of(),
                null, null, null, false, null, "UNVERIFIED");
        when(service.recommend(any(), any())).thenReturn(new RecommendResponse(null, List.of(zeroStock), null));

        String english = new SommelierChatBrief(service).brief("Recommend a red wine", tenant);
        String chinese = new SommelierChatBrief(service).brief("推荐一款红酒", tenant);

        assertTrue(english.contains("Sold Out Shiraz"));
        assertTrue(english.contains("(out of stock)"));
        assertTrue(chinese.contains("缺货"));
    }

    private static RecommendCard card(String badge, String name, String price) {
        return card(badge, name, price, false, null);
    }

    private static RecommendCard card(String badge, String name, String price,
                                      boolean onPromotion, String promotionEndsAt) {
        return card(badge, name, price, onPromotion, promotionEndsAt, "UNVERIFIED");
    }

    private static RecommendCard card(String badge, String name, String price,
                                      boolean onPromotion, String promotionEndsAt, String endDateStatus) {
        return card(badge, name, price, onPromotion, promotionEndsAt, endDateStatus, false);
    }

    private static RecommendCard card(String badge, String name, String price,
                                      boolean onPromotion, String promotionEndsAt, String endDateStatus,
                                      boolean profileInferred) {
        return new RecommendCard(
                1L, name, "good", badge, new BigDecimal(price), new BigDecimal(price),
                onPromotion, BigDecimal.ONE, null, 80, 50, 50, 50, 50, 80,
                "red", null, null, null, List.of(), List.of(), List.of(), null, null, null, profileInferred,
                promotionEndsAt, endDateStatus);
    }
}
