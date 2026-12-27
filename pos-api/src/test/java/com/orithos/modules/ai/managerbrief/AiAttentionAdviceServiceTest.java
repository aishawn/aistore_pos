package com.orithos.modules.ai.managerbrief;

import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiAttentionAdviceServiceTest {

    private static final TenantContext TENANT = new TenantContext(
            55L, 7L, 87L, List.of(87L), Set.of("perm:ai.manager.brief.read"));
    private static final LocalDate BUSINESS_DATE = LocalDate.of(2026, 12, 27);

    @Test
    void inventoryAdviceExplainsTheRealCoverageAndFreshnessEvidence() {
        AiManagerDailyBriefResponse brief = brief(inventoryCard());

        String english = AiAttentionAdviceService.compose(brief, inventoryCard(), false);

        assertTrue(english.contains("**REVIEW**"));
        assertTrue(english.contains("**99.83%**"));
        assertTrue(english.contains("10,858 of 10,876"));
        assertTrue(english.contains("leaving 18 without one"));
        assertTrue(english.contains("8 invalid snapshots"));
        assertTrue(english.contains("32 days of inventory history observed"));
        assertTrue(english.contains("updated within the last 26 hours"));
        assertTrue(english.contains("at least 85%"));
        assertTrue(english.contains("[Stock → Replenishment](/stock/replenishment)"));
        assertTrue(english.contains("replenishment drafts remain ineligible"));
        assertFalse(english.contains("Please provide the exact product name or barcode"));
        assertFalse(english.contains("100%"));

        String chinese = AiAttentionAdviceService.compose(brief, inventoryCard(), true);

        assertTrue(chinese.contains("**REVIEW**"));
        assertTrue(chinese.contains("99.83%"));
        assertTrue(chinese.contains("应有 10,876 个商品，已记录 10,858 个，18 个没有库存记录"));
        assertTrue(chinese.contains("8 个无效快照"));
        assertTrue(chinese.contains("26 小时"));
        assertTrue(chinese.contains("补货草稿"));
        assertFalse(chinese.contains("请提供准确的商品名称或条码"));
    }

    @Test
    void productAdviceUsesTheStoredUnitsInsteadOfGuessingFromTheQuestion() {
        AiManagerDailyBriefResponse.Card card = breadCard();
        AiManagerDailyBriefResponse brief = brief(card);

        String english = AiAttentionAdviceService.compose(brief, card, false);

        assertTrue(english.contains("“Abbott's Farmhouse Wholemeal Bread 750g”"));
        assertTrue(english.contains("**6 units recorded as sold in the last 30 days**"));
        assertTrue(english.contains("recorded on-hand quantity is **0**"));
        assertTrue(english.contains("[Stock → Replenishment](/stock/replenishment)"));
        assertTrue(english.contains("I have not changed stock or created an order."));
        assertFalse(english.contains("custom report is not supported"));
        assertFalse(english.contains("Compare sales on two explicit dates"));

        String chinese = AiAttentionAdviceService.compose(brief, card, true);

        assertTrue(chinese.contains("“Abbott's Farmhouse Wholemeal Bread 750g”"));
        assertTrue(chinese.contains("6 件销量"));
        assertTrue(chinese.contains("当前在手库存为 **0**"));
        assertTrue(chinese.contains("我没有修改库存或创建订单"));
    }

    @Test
    void adviceNeverInventsAPercentageWhenCoverageIsMissing() {
        AiManagerDailyBriefResponse.Card card = new AiManagerDailyBriefResponse.Card(
                "inventory-coverage", "INVENTORY_DATA_QUALITY", 0, "Inventory data needs review", "库存数据需要核对",
                "Inventory coverage or freshness is below the verified threshold.", "", null, null,
                Map.of("status", "UNAVAILABLE"), "/stock/replenishment", "Review inventory data", "", true);
        String text = AiAttentionAdviceService.compose(brief(card), card, false);

        assertTrue(text.contains("could not be verified"));
        assertTrue(text.contains("No usable inventory snapshot"));
        assertFalse(text.contains("99.83%"));
        assertFalse(text.contains("NaN"));
    }

    @Test
    void everyKnownCardTypeHasAnEvidenceBasedAnswerInBothLanguages() {
        List<String> types = List.of("INVENTORY_DATA_QUALITY", "NEGATIVE_STOCK", "RECENT_SALES_NO_STOCK",
                "SUPPLIER_DATA_MISSING", "COST_DATA_MISSING", "STORE_GROSS_PROFIT", "STORE_REVENUE_TREND",
                "COST_ABOVE_PRICE", "REFUND_ANOMALY", "EXPIRING_STOCK", "SOMETHING_NEW");
        for (String type : types) {
            AiManagerDailyBriefResponse.Card card = new AiManagerDailyBriefResponse.Card(
                    "card-" + type, type, 1, "Flagged item", "提醒项", "Something was flagged.", "",
                    132L, "Test product", Map.of(), null, "Review it", "", true);
            AiManagerDailyBriefResponse brief = brief(card);

            String english = AiAttentionAdviceService.compose(brief, card, false);
            String chinese = AiAttentionAdviceService.compose(brief, card, true);

            assertFalse(english.isBlank(), type);
            assertFalse(chinese.isBlank(), type);
            assertTrue(english.startsWith("**"), type);
            assertFalse(english.contains("custom report is not supported"), type);
        }
    }

    @Test
    void lookupUsesOnlyTheTenantScopedStoredBriefAndExactCardId() {
        AiManagerDailyBriefService briefs = mock(AiManagerDailyBriefService.class);
        AiAttentionAdviceService service = new AiAttentionAdviceService(briefs);
        AiManagerDailyBriefResponse brief = brief(inventoryCard());
        when(briefs.getOrRefresh(TENANT, false)).thenReturn(brief);

        Optional<AiAttentionAdviceService.Advice> found = service.lookup(TENANT, "  inventory-coverage  ");

        assertTrue(found.isPresent());
        assertEquals("INVENTORY_DATA_QUALITY", found.get().card().type());
        assertEquals("inventory-coverage", found.get().card().id());
        assertEquals(BUSINESS_DATE, found.get().brief().businessDate());
        assertTrue(service.lookup(TENANT, "someone-elses-card").isEmpty());

        verify(briefs, org.mockito.Mockito.times(2)).getOrRefresh(TENANT, false);
        assertTrue(service.lookup(TENANT, " ").isEmpty());
        assertTrue(service.lookup(null, "inventory-coverage").isEmpty());
        assertTrue(service.lookup(TENANT, "x".repeat(161)).isEmpty());
        verify(briefs, never()).getOrRefresh(null, false);
    }

    private static AiManagerDailyBriefResponse brief(AiManagerDailyBriefResponse.Card card) {
        return new AiManagerDailyBriefResponse(
                110L, BUSINESS_DATE, "Australia/Melbourne", Instant.parse("2026-12-26T13:00:44.532966Z"),
                new AiManagerDailyBriefResponse.DataQuality("REVIEW", 10876, 10858, 0.998344979771975, 32, 0, 8),
                1, "COMPLETED", "30 items need review.", "", List.of(card), Instant.parse("2026-12-27T00:00:00Z"));
    }

    private static AiManagerDailyBriefResponse.Card inventoryCard() {
        return new AiManagerDailyBriefResponse.Card(
                "inventory-coverage", "INVENTORY_DATA_QUALITY", 0,
                "Inventory data needs review", "库存数据需要核对",
                "Inventory coverage or freshness is below the verified threshold.", "",
                null, null,
                Map.of("status", "REVIEW", "expectedProducts", 10876, "capturedProducts", 10858,
                        "coverage", 0.998344979771975, "gapDays", 0),
                "/stock/replenishment", "Review inventory data", "检查库存数据", true);
    }

    private static AiManagerDailyBriefResponse.Card breadCard() {
        return new AiManagerDailyBriefResponse.Card(
                "product-132-recent_sales_no_stock", "RECENT_SALES_NO_STOCK", 2,
                "Recent sales, no stock", "近期有销量但无库存",
                "\"Abbott's Farmhouse Wholemeal Bread 750g\" has had 6 recent sales but currently has zero stock on hand.", "",
                132L, "Abbott's Farmhouse Wholemeal Bread 750g",
                Map.of("source", "ORITHOS_POS_STOCK_AND_COMPLETED_SALES", "onHand", 0.0, "recentSalesUnits", 6.0),
                "/stock/replenishment", "Review in POS", "在 POS 中核对", true);
    }
}
