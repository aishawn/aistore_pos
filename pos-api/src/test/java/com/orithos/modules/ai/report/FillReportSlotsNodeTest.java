package com.orithos.modules.ai.report;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.orithos.common.AustraliaTime;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FillReportSlotsNodeTest {

    @Test
    void rankingUsesFastRouterLimitHintUnlessTheQuestionStatesAnExplicitLimit() {
        AiReportQuotaService quotaService = mock(AiReportQuotaService.class);
        FillReportSlotsNode node = new FillReportSlotsNode(new ReportPeriodResolver(), quotaService);

        for (String[] sample : new String[][]{
                {"show me the leaders", "7", "7"},
                {"top 2 products", "9", "2"}
        }) {
            OverAllState state = mock(OverAllState.class);
            when(state.value(anyString())).thenReturn(Optional.empty());
            when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of("limit", sample[1])));
            when(state.value("question", String.class)).thenReturn(Optional.of(sample[0]));
            when(state.value("intent", String.class)).thenReturn(Optional.of("report_top_product"));

            Map<String, Object> result = node.apply(state);
            @SuppressWarnings("unchecked")
            Map<String, String> slots = (Map<String, String>) result.get("slots");

            assertEquals(sample[2], slots.get("limit"), sample[0]);
        }
    }

    @Test
    void countingUnitIsNeverAcceptedAsAQuantityReportCategory() {
        AiReportQuotaService quotaService = mock(AiReportQuotaService.class);
        FillReportSlotsNode node = new FillReportSlotsNode(new ReportPeriodResolver(), quotaService);
        for (String unit : new String[]{"件", "瓶", "units", "bottles"}) {
            OverAllState state = mock(OverAllState.class);
            when(state.value(anyString())).thenReturn(Optional.empty());
            when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of("category", unit)));
            when(state.value("question", String.class)).thenReturn(Optional.of("昨天卖了多少件？"));
            when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));
            Map<String, Object> result = node.apply(state);
            @SuppressWarnings("unchecked")
            Map<String, String> slots = (Map<String, String>) result.get("slots");
            assertFalse(slots.containsKey("category"), unit);
        }

        OverAllState beer = mock(OverAllState.class);
        when(beer.value(anyString())).thenReturn(Optional.empty());
        when(beer.value("slots")).thenReturn(Optional.<Object>of(Map.of("category", "啤酒")));
        when(beer.value("question", String.class)).thenReturn(Optional.of("昨天卖了多少瓶啤酒？"));
        when(beer.value("intent", String.class)).thenReturn(Optional.of("report_qty"));
        Map<String, Object> result = node.apply(beer);
        @SuppressWarnings("unchecked")
        Map<String, String> beerSlots = (Map<String, String>) result.get("slots");
        assertEquals("啤酒", beerSlots.get("category"));
    }

    @Test
    void rankingDropsVagueModelCategoryAndUsesConcreteWordsFromTheQuestion() {
        AiReportQuotaService quotaService = mock(AiReportQuotaService.class);
        FillReportSlotsNode node = new FillReportSlotsNode(new ReportPeriodResolver(), quotaService);

        OverAllState broad = mock(OverAllState.class);
        when(broad.value(anyString())).thenReturn(Optional.empty());
        when(broad.value("slots")).thenReturn(Optional.<Object>of(Map.of("category", "酒", "query", "酒")));
        when(broad.value("question", String.class)).thenReturn(Optional.of("昨天店里最畅销的酒是什么？"));
        when(broad.value("intent", String.class)).thenReturn(Optional.of("report_top_product"));
        Map<String, Object> broadResult = node.apply(broad);
        @SuppressWarnings("unchecked")
        Map<String, String> broadSlots = (Map<String, String>) broadResult.get("slots");

        assertEquals("1", broadSlots.get("limit"));
        assertFalse(broadSlots.containsKey("category"));

        OverAllState beer = mock(OverAllState.class);
        when(beer.value(anyString())).thenReturn(Optional.empty());
        when(beer.value("slots")).thenReturn(Optional.<Object>of(Map.of("category", "酒")));
        when(beer.value("question", String.class)).thenReturn(Optional.of("昨天哪款啤酒最受欢迎？"));
        when(beer.value("intent", String.class)).thenReturn(Optional.of("report_top_product"));
        Map<String, Object> beerResult = node.apply(beer);
        @SuppressWarnings("unchecked")
        Map<String, String> beerSlots = (Map<String, String>) beerResult.get("slots");

        assertEquals("啤酒", beerSlots.get("category"));
    }

    @Test
    void deadStockRecentlyDefaultsToThirtyDaysEvenWhenModelInventedAWindow() {
        AiReportQuotaService quotaService = mock(AiReportQuotaService.class);
        FillReportSlotsNode node = new FillReportSlotsNode(new ReportPeriodResolver(), quotaService);
        for (String[] sample : new String[][]{
                {"Which wines have been slow-moving recently?", "90", "30"},
                {"Which wines were slow-moving in the last 60 days?", "90", "60"}
        }) {
            OverAllState state = mock(OverAllState.class);
            when(state.value(anyString())).thenReturn(Optional.empty());
            when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of("days", sample[1])));
            when(state.value("question", String.class)).thenReturn(Optional.of(sample[0]));
            when(state.value("intent", String.class)).thenReturn(Optional.of("report_dead_stock"));
            Map<String, Object> result = node.apply(state);
            @SuppressWarnings("unchecked")
            Map<String, String> slots = (Map<String, String>) result.get("slots");
            assertEquals(sample[2], slots.get("days"), sample[0]);
        }
    }

    @Test
    void yesterdayFollowUpClearsPriorRangeLengthAndKeepsProductFilters() {
        ReportPeriodResolver resolver = new ReportPeriodResolver();
        AiReportQuotaService quotaService = mock(AiReportQuotaService.class);
        FillReportSlotsNode node = new FillReportSlotsNode(resolver, quotaService);
        OverAllState state = mock(OverAllState.class);
        LocalDate today = AustraliaTime.today();
        String yesterday = today.minusDays(1).toString();
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of("category", "wine", "query", "Shiraz")));
        when(state.value("last_slots")).thenReturn(Optional.<Object>of(Map.of(
                "category", "wine", "query", "Shiraz", "days", "7",
                "from", today.minusDays(7).toString(), "to", today.toString())));
        when(state.value("question", String.class)).thenReturn(Optional.of("and yesterday?"));
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("last_intent", String.class)).thenReturn(Optional.of("report_sales"));

        Map<String, Object> result = node.apply(state);
        @SuppressWarnings("unchecked")
        Map<String, String> slots = (Map<String, String>) result.get("slots");

        assertEquals(yesterday, slots.get("from"));
        assertEquals(yesterday, slots.get("to"));
        assertEquals("1", slots.get("days"));
        assertEquals("wine", slots.get("category"));
        assertEquals("Shiraz", slots.get("query"));
    }

    @Test
    void dayBeforeFollowUpUsesThePreviousReportsDateAsItsAnchor() {
        ReportPeriodResolver resolver = new ReportPeriodResolver();
        AiReportQuotaService quotaService = mock(AiReportQuotaService.class);
        FillReportSlotsNode node = new FillReportSlotsNode(resolver, quotaService);
        OverAllState state = mock(OverAllState.class);
        LocalDate today = AustraliaTime.today();
        String yesterday = today.minusDays(1).toString();
        String dayBefore = today.minusDays(2).toString();
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "category", "wine", "query", "Shiraz", "from", dayBefore, "to", dayBefore)));
        when(state.value("last_slots")).thenReturn(Optional.<Object>of(Map.of(
                "category", "wine", "query", "Shiraz", "days", "1",
                "from", yesterday, "to", yesterday)));
        when(state.value("question", String.class)).thenReturn(Optional.of("and the day before?"));
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("last_intent", String.class)).thenReturn(Optional.of("report_sales"));

        Map<String, Object> result = node.apply(state);
        @SuppressWarnings("unchecked")
        Map<String, String> slots = (Map<String, String>) result.get("slots");

        assertEquals(dayBefore, slots.get("from"));
        assertEquals(dayBefore, slots.get("to"));
        assertEquals("1", slots.get("days"));
    }

    @Test
    void twoDaysBeforeFollowUpUsesThePreviousReportsDateAsItsAnchor() {
        ReportPeriodResolver resolver = new ReportPeriodResolver();
        AiReportQuotaService quotaService = mock(AiReportQuotaService.class);
        FillReportSlotsNode node = new FillReportSlotsNode(resolver, quotaService);
        OverAllState state = mock(OverAllState.class);
        LocalDate today = AustraliaTime.today();
        String expected = today.minusDays(3).toString();
        String yesterday = today.minusDays(1).toString();
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of("category", "wine", "query", "Shiraz")));
        when(state.value("last_slots")).thenReturn(Optional.<Object>of(Map.of(
                "category", "wine", "query", "Shiraz", "days", "1",
                "from", yesterday, "to", yesterday)));
        when(state.value("question", String.class)).thenReturn(Optional.of("那再往前两天呢"));
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("last_intent", String.class)).thenReturn(Optional.of("report_sales"));

        Map<String, Object> result = node.apply(state);
        @SuppressWarnings("unchecked")
        Map<String, String> slots = (Map<String, String>) result.get("slots");

        assertEquals(expected, slots.get("from"));
        assertEquals(expected, slots.get("to"));
        assertEquals("1", slots.get("days"));
        assertEquals("wine", slots.get("category"));
        assertEquals("Shiraz", slots.get("query"));
    }

    @Test
    void currentWeekUsesResolvedDateSpanInsteadOfModelDays() {
        ReportPeriodResolver resolver = new ReportPeriodResolver();
        AiReportQuotaService quotaService = mock(AiReportQuotaService.class);
        FillReportSlotsNode node = new FillReportSlotsNode(resolver, quotaService);
        OverAllState state = mock(OverAllState.class);
        LocalDate today = AustraliaTime.today();
        LocalDate monday = today.with(java.time.DayOfWeek.MONDAY);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of("days", "30")));
        when(state.value("question", String.class)).thenReturn(Optional.of("本周哪类商品卖得最好"));
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_top_category"));
        when(state.value("last_intent", String.class)).thenReturn(Optional.empty());

        Map<String, Object> result = node.apply(state);
        @SuppressWarnings("unchecked")
        Map<String, String> slots = (Map<String, String>) result.get("slots");
        int expectedDays = (int) (today.toEpochDay() - monday.toEpochDay() + 1);

        assertEquals(monday.toString(), slots.get("from"));
        assertEquals(today.toString(), slots.get("to"));
        assertEquals(String.valueOf(expectedDays), slots.get("days"));
    }

    @Test
    void namedProductQuantityKeepsTheStoreWideTemplateFromDroppingTheProductFilter() {
        FillReportSlotsNode node = new FillReportSlotsNode(
                new ReportPeriodResolver(), mock(AiReportQuotaService.class));
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "query", "Peroni", "category", "啤酒")));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天卖了多少件Peroni？"));
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));

        Map<String, Object> result = node.apply(state);
        @SuppressWarnings("unchecked")
        Map<String, String> slots = (Map<String, String>) result.get("slots");

        assertEquals("Peroni", slots.get("product_name"));
        assertFalse(slots.containsKey("category"));
        assertFalse(slots.containsKey("product_id"));
    }

    @Test
    void contextualProductQuantityKeepsTheResolvedExactProductId() {
        FillReportSlotsNode node = new FillReportSlotsNode(
                new ReportPeriodResolver(), mock(AiReportQuotaService.class));
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "product_id", "1396", "product_name", "PERONI NASTRO AZZURRO BTL330ML",
                "focus_product_id", "1396", "focus_product_name", "PERONI NASTRO AZZURRO BTL330ML")));
        when(state.value("question", String.class)).thenReturn(Optional.of("这个商品昨天卖了多少件？"));
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));

        Map<String, Object> result = node.apply(state);
        @SuppressWarnings("unchecked")
        Map<String, String> slots = (Map<String, String>) result.get("slots");

        assertEquals("1396", slots.get("product_id"));
        assertEquals("PERONI NASTRO AZZURRO BTL330ML", slots.get("product_name"));
        assertFalse(slots.containsKey("category"));
    }

    @Test
    void genericBeerQuantityRemainsACategoryFilterAndIsNotTreatedAsOneProductName() {
        FillReportSlotsNode node = new FillReportSlotsNode(
                new ReportPeriodResolver(), mock(AiReportQuotaService.class));
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "category", "啤酒", "query", "啤酒")));
        when(state.value("question", String.class)).thenReturn(Optional.of("昨天卖了多少瓶啤酒？"));
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));

        Map<String, Object> result = node.apply(state);
        @SuppressWarnings("unchecked")
        Map<String, String> slots = (Map<String, String>) result.get("slots");

        assertEquals("啤酒", slots.get("category"));
        assertFalse(slots.containsKey("product_name"));
        assertFalse(slots.containsKey("product_id"));
    }

    @Test
    void singleProductRevenueFollowUpUsesTheSameConcreteScopeWithoutAModelGuessedCategory() {
        FillReportSlotsNode node = new FillReportSlotsNode(
                new ReportPeriodResolver(), mock(AiReportQuotaService.class));
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "query", "Peroni", "category", "啤酒", "limit", "1")));
        when(state.value("question", String.class)).thenReturn(Optional.of("这个商品昨天销售额多少？"));
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_top_product_revenue"));

        Map<String, Object> result = node.apply(state);
        @SuppressWarnings("unchecked")
        Map<String, String> slots = (Map<String, String>) result.get("slots");

        assertEquals("Peroni", slots.get("product_name"));
        assertFalse(slots.containsKey("category"));
    }

    @Test
    void explicitGenericWineCategoryOverridesANarrowerModelSlotForQuantity() {
        FillReportSlotsNode node = new FillReportSlotsNode(
                new ReportPeriodResolver(), mock(AiReportQuotaService.class));
        OverAllState state = mock(OverAllState.class);
        when(state.value(anyString())).thenReturn(Optional.empty());
        when(state.value("slots")).thenReturn(Optional.<Object>of(Map.of(
                "from", "2026-12-24", "to", "2026-12-24", "category", "红酒")));
        when(state.value("question", String.class)).thenReturn(Optional.of("2026-12-24 葡萄酒卖了多少件？"));
        when(state.value("intent", String.class)).thenReturn(Optional.of("report_qty"));

        Map<String, Object> result = node.apply(state);
        @SuppressWarnings("unchecked")
        Map<String, String> slots = (Map<String, String>) result.get("slots");

        assertEquals("葡萄酒", slots.get("category"));
    }

    @Test
    void categoryRevenueQuestionKeepsTheCashierCategoryOnTheSalesReport() {
        FillReportSlotsNode node = new FillReportSlotsNode(
                new ReportPeriodResolver(), mock(AiReportQuotaService.class));

        OverAllState beer = mock(OverAllState.class);
        when(beer.value(anyString())).thenReturn(Optional.empty());
        when(beer.value("slots")).thenReturn(Optional.<Object>of(Map.of()));
        when(beer.value("question", String.class)).thenReturn(Optional.of("昨天啤酒营业额是多少？"));
        when(beer.value("intent", String.class)).thenReturn(Optional.of("report_sales"));

        Map<String, Object> result = node.apply(beer);
        @SuppressWarnings("unchecked")
        Map<String, String> slots = (Map<String, String>) result.get("slots");

        assertEquals("啤酒", slots.get("category"));

        OverAllState storewide = mock(OverAllState.class);
        when(storewide.value(anyString())).thenReturn(Optional.empty());
        when(storewide.value("slots")).thenReturn(Optional.<Object>of(Map.of()));
        when(storewide.value("question", String.class)).thenReturn(Optional.of("昨天营业额是多少？"));
        when(storewide.value("intent", String.class)).thenReturn(Optional.of("report_sales"));

        Map<String, Object> storewideResult = node.apply(storewide);
        @SuppressWarnings("unchecked")
        Map<String, String> storewideSlots = (Map<String, String>) storewideResult.get("slots");

        assertFalse(storewideSlots.containsKey("category"));
    }
}
