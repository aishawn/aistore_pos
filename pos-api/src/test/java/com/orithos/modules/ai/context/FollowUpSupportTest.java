package com.orithos.modules.ai.context;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FollowUpSupportTest {

    @Test
    void detectsRelativeFollowUps() {
        assertTrue(FollowUpSupport.isRelativeFollowUp("那昨天呢"));
        assertTrue(FollowUpSupport.isRelativeFollowUp("and yesterday?"));
        assertTrue(FollowUpSupport.isRelativeFollowUp("and the day before?"));
        assertTrue(FollowUpSupport.isRelativeFollowUp("and two days before that?"));
        assertTrue(FollowUpSupport.isRelativeFollowUp("那再往前两天呢"));
        assertTrue(FollowUpSupport.isRelativeFollowUp("那前一天呢"));
        assertTrue(FollowUpSupport.isRelativeFollowUp("昨天"));
        assertTrue(FollowUpSupport.isRelativeFollowUp("前天多少"));
        assertTrue(FollowUpSupport.isRelativeFollowUp("今天的呢"));
        assertTrue(FollowUpSupport.isRelativeFollowUp("今天怎么样"));
        assertTrue(FollowUpSupport.isRelativeFollowUp("昨天多少"));
        assertFalse(FollowUpSupport.isRelativeFollowUp("今天销售额"));
        assertFalse(FollowUpSupport.isRelativeFollowUp("compare yesterday with today"));
    }

    @Test
    void recognizesLimitOnlyRankingRefinementsWithoutTreatingNewQuestionsAsFollowUps() {
        for (String question : new String[]{
                "给我看前三名就行", "只要前3名", "只看前三", "前三名", "top 3 only"
        }) {
            assertTrue(FollowUpSupport.isLimitOnlyFollowUp(question), question);
        }
        for (String question : new String[]{
                "昨天前三名商品", "前三名销售额", "啤酒卖得怎么样？", "asdfgh"
        }) {
            assertFalse(FollowUpSupport.isLimitOnlyFollowUp(question), question);
        }
    }

    @Test
    void recognizesWeekdaySameDayCategoryAndStockFollowUps() {
        assertTrue(FollowUpSupport.isWeekdayFollowUp("那上周二呢？"));
        assertTrue(FollowUpSupport.isWeekdayFollowUp("What about last Monday?"));
        assertTrue(FollowUpSupport.isSameDayLastWeekFollowUp("上周同一天呢？"));
        assertTrue(FollowUpSupport.isCategorySwitchFollowUp("那红酒呢"));
        assertTrue(FollowUpSupport.isBareProductStockFollowUp("库存还剩多少？"));
        assertTrue(FollowUpSupport.isBareProductStockFollowUp("库存还有多少？"));
    }

    @Test
    void resolvesWeekdayAndSameDayLastWeekAgainstThePriorReportDate() {
        Map<String, String> previous = Map.of("query", "Shiraz",
                "from", "2026-12-29", "to", "2026-12-29");

        Map<String, String> lastTuesday = FollowUpSupport.mergeFollowUpSlots(
                "那上周二呢？", "report_sales", Map.of(), previous);
        assertEquals("2026-12-22", lastTuesday.get("from"));
        assertEquals("2026-12-22", lastTuesday.get("to"));
        assertEquals("Shiraz", lastTuesday.get("query"));

        Map<String, String> lastMonday = FollowUpSupport.mergeFollowUpSlots(
                "What about last Monday?", "report_sales", Map.of(), previous);
        assertEquals("2026-12-28", lastMonday.get("from"));
        assertEquals("2026-12-28", lastMonday.get("to"));

        Map<String, String> sameDay = FollowUpSupport.mergeFollowUpSlots(
                "上周同一天呢？", "report_sales", Map.of(), Map.of("from", "2026-12-30", "to", "2026-12-30"));
        assertEquals("2026-12-23", sameDay.get("from"));
        assertEquals("2026-12-23", sameDay.get("to"));
    }

    @Test
    void recognizesDatedSalesQuestionsAboutThePreviouslyMentionedItem() {
        assertTrue(FollowUpSupport.isContextualSalesFollowUp("这个商品昨天卖了多少？"));
        assertTrue(FollowUpSupport.isContextualSalesFollowUp("How many did this item sell yesterday?"));
        assertFalse(FollowUpSupport.isContextualSalesFollowUp("这个商品昨天库存多少？"));
        assertFalse(FollowUpSupport.isContextualSalesFollowUp("昨天卖了多少？"));
    }

    @Test
    void carriesOnlyProductFiltersFromThePriorStockTurn() {
        Map<String, String> previous = Map.of(
                "query", "Amstel 5% Dutch Pale Lager 500mL", "category", "beer", "from", "2026-12-03");

        Map<String, String> inherited = FollowUpSupport.contextualSalesSlots(
                "这个商品昨天卖了多少？", "report_stock", previous);

        assertEquals(Map.of("query", "Amstel 5% Dutch Pale Lager 500mL", "category", "beer"), inherited);
        assertEquals(Map.of(), FollowUpSupport.contextualSalesSlots(
                "这个商品昨天卖了多少？", "report_stock", Map.of("category", "beer")));
        assertEquals(Map.of(), FollowUpSupport.contextualSalesSlots(
                "这个商品昨天卖了多少？", "report_sales", previous));
    }

    @Test
    void recognizesOnlyExplicitHistoricalStockRefusalsInHistory() {
        assertTrue(FollowUpSupport.hasHistoricalStockUnavailableContext(
                "Assistant: Stock reports show a live snapshot; historical stock is unavailable."));
        assertTrue(FollowUpSupport.hasHistoricalStockUnavailableContext(
                "助手：历史库存查询暂不可用；当前库存报表是实时快照。"));
        assertFalse(FollowUpSupport.hasHistoricalStockUnavailableContext(
                "Assistant: Sales reports are available for yesterday."));
    }

    @Test
    void mergesMissingCategoryFromPreviousSlots() {
        Map<String, String> merged = FollowUpSupport.mergeMissingSlots(
                Map.of("from", "2026-10-21"),
                Map.of("category", "beer", "days", "7"));
        assertEquals("2026-10-21", merged.get("from"));
        assertEquals("beer", merged.get("category"));
        assertEquals("7", merged.get("days"));
    }

    @Test
    void currentFollowUpSlotsOverridePreviousValuesAndOnlyKnownSlotsCarryForward() {
        Map<String, String> merged = FollowUpSupport.mergeMissingSlots(
                Map.of("query", "lager", "category", "drinks"),
                Map.of("query", "wine", "category", "wine", "days", "30", "from", "2026-10-01"));

        assertEquals("lager", merged.get("query"));
        assertEquals("drinks", merged.get("category"));
        assertEquals("30", merged.get("days"));
        assertFalse(merged.containsKey("from"));
    }

    @Test
    void relativeReportFollowUpsInheritMissingSlotsButIndependentQuestionsDoNot() {
        Map<String, String> previous = Map.of("query", "Shiraz", "category", "wine", "days", "7");

        Map<String, String> followUp = FollowUpSupport.mergeFollowUpSlots(
                "那昨天呢", "report_sales", Map.of("from", "2026-10-22"), previous);
        Map<String, String> independent = FollowUpSupport.mergeFollowUpSlots(
                "Which prices should I review?", "report_sales", Map.of(), previous);
        Map<String, String> previousAdhoc = FollowUpSupport.mergeFollowUpSlots(
                "and yesterday?", "report_adhoc", Map.of(), previous);

        assertEquals(Map.of("from", "2026-10-22", "query", "Shiraz", "category", "wine"),
                followUp);
        assertFalse(followUp.containsKey("days"));
        assertEquals(Map.of(), independent);
        assertEquals(Map.of(), previousAdhoc);
    }

    @Test
    void recognizesTerseMetricOnlyRefinementsWithoutDatingThem() {
        for (String question : new String[]{
                "And the average ticket?", "What was average order value?", "What about AOV?",
                "那客单价呢", "平均客单价是多少", "营业额呢", "销量呢",
                "What about revenue?", "And units sold?", "那毛利呢"}) {
            assertTrue(FollowUpSupport.isMetricOnlyFollowUp(question), question);
            assertFalse(FollowUpSupport.isRelativeFollowUp(question), question);
        }
        assertEquals("report_aov", FollowUpSupport.metricOnlyIntent("And the average ticket?"));
        assertEquals("report_aov", FollowUpSupport.metricOnlyIntent("那客单价呢"));
        assertEquals("report_sales", FollowUpSupport.metricOnlyIntent("What about revenue?"));
        assertEquals("report_qty", FollowUpSupport.metricOnlyIntent("And units sold?"));
        for (String question : new String[]{
                "yesterday's average ticket", "What was the average ticket yesterday?",
                "Show today's sales", "average ticket by category", "revenue by beer",
                "客单价昨天是多少", "销售额最高的商品是什么", "Why are sales down?"}) {
            assertFalse(FollowUpSupport.isMetricOnlyFollowUp(question), question);
        }
    }

    @Test
    void terseMetricFollowUpUsesPriorResolvedDatesInsteadOfModelInventedToday() {
        Map<String, String> previous = Map.of("query", "Shiraz", "category", "wine", "limit", "3",
                "days", "1", "from", "2026-12-24", "to", "2026-12-24");
        Map<String, String> merged = FollowUpSupport.mergeFollowUpSlots(
                "And the average ticket?", "report_sales",
                Map.of("from", "2026-12-25", "to", "2026-12-25", "days", "1"), previous);

        assertEquals("2026-12-24", merged.get("from"));
        assertEquals("2026-12-24", merged.get("to"));
        assertEquals("1", merged.get("days"));
        assertFalse(merged.containsKey("category"));
        assertFalse(merged.containsKey("query"));
        assertFalse(merged.containsKey("limit"));

        Map<String, String> noReportContext = FollowUpSupport.mergeFollowUpSlots(
                "And the average ticket?", "navigate", Map.of("from", "2026-12-25"), previous);
        assertEquals(Map.of("from", "2026-12-25"), noReportContext);
    }

    @Test
    void metricFollowUpKeepsProductScopeOnlyForSalesAndQuantity() {
        Map<String, String> previous = Map.of("category", "啤酒", "product_name", "Peroni 330mL",
                "product_id", "5084", "days", "1", "from", "2026-12-30", "to", "2026-12-30");

        Map<String, String> units = FollowUpSupport.mergeFollowUpSlots("那销量呢", "report_sales", Map.of(), previous);
        assertEquals("啤酒", units.get("category"));
        assertEquals("Peroni 330mL", units.get("product_name"));
        assertEquals("5084", units.get("product_id"));
        assertEquals("2026-12-30", units.get("from"));

        Map<String, String> revenue = FollowUpSupport.mergeFollowUpSlots("那营业额呢", "report_qty", Map.of(), previous);
        assertEquals("啤酒", revenue.get("category"));
        assertEquals("Peroni 330mL", revenue.get("product_name"));

        Map<String, String> aov = FollowUpSupport.mergeFollowUpSlots("那客单价呢", "report_sales", Map.of(), previous);
        assertFalse(aov.containsKey("category"));
        assertFalse(aov.containsKey("product_name"));

        Map<String, String> rankingMetric = FollowUpSupport.mergeFollowUpSlots(
                "那销量呢", "report_top_product", Map.of(), previous);
        assertFalse(rankingMetric.containsKey("category"));
        assertFalse(rankingMetric.containsKey("product_name"));

        Map<String, String> profit = FollowUpSupport.mergeFollowUpSlots("那毛利呢", "report_sales", Map.of(), previous);
        assertEquals("啤酒", profit.get("category"));
    }

    @Test
    void previousDayFollowUpMovesBackFromThePriorReportDateWithoutKeepingItsRangeLength() {
        Map<String, String> merged = FollowUpSupport.mergeFollowUpSlots(
                "and the day before?", "report_sales", Map.of(),
                Map.of("query", "Shiraz", "category", "wine", "days", "7",
                        "from", "2026-10-20", "to", "2026-10-26"));

        assertEquals("2026-10-19", merged.get("from"));
        assertEquals("2026-10-19", merged.get("to"));
        assertEquals("Shiraz", merged.get("query"));
        assertEquals("wine", merged.get("category"));
        assertFalse(merged.containsKey("days"));
    }

    @Test
    void twoDaysBeforeFollowUpMovesBackFromThePriorReportDateAndKeepsFilters() {
        Map<String, String> previous = Map.of("query", "Shiraz", "category", "wine",
                "days", "1", "from", "2026-10-20", "to", "2026-10-20");

        for (String question : new String[] {"and two days before that?", "那再往前两天呢"}) {
            Map<String, String> merged = FollowUpSupport.mergeFollowUpSlots(
                    question, "report_sales", Map.of(), previous);

            assertEquals("2026-10-18", merged.get("from"), question);
            assertEquals("2026-10-18", merged.get("to"), question);
            assertEquals("Shiraz", merged.get("query"), question);
            assertEquals("wine", merged.get("category"), question);
            assertFalse(merged.containsKey("days"), question);
        }
    }

    @Test
    void normalizesKnownSurfaces() {
        assertEquals("sell", FollowUpSupport.normalizeSurface("Sell"));
        assertEquals("products", FollowUpSupport.normalizeSurface("products"));
        assertEquals("", FollowUpSupport.normalizeSurface(" "));
    }

    @Test
    void recognisesConcreteProductReferencesAndTheirSalesMetric() {
        assertEquals("report_qty", FollowUpSupport.productReferenceIntent("这个商品昨天卖了多少件？"));
        assertEquals("report_top_product_revenue", FollowUpSupport.productReferenceIntent("这个商品昨天卖了多少钱？"));
        assertEquals("report_top_product_revenue", FollowUpSupport.productReferenceIntent("那它的销售额呢？"));
        assertEquals("report_qty", FollowUpSupport.productReferenceIntent("How many units did this product sell yesterday?"));
        assertEquals("report_stock", FollowUpSupport.productReferenceIntent("它还有多少库存？"));
        assertEquals("report_stock", FollowUpSupport.productReferenceIntent("它还剩多少？"));
        assertEquals("report_stock", FollowUpSupport.productReferenceIntent("How much stock does it have?"));
        assertEquals("report_stock", FollowUpSupport.productReferenceIntent("What is its stock level?"));
        Map<String, String> englishStockFollowUp = FollowUpSupport.productReferenceSlots(
                "How much stock does it have?", "qa",
                Map.of("focus_product_id", "1330", "focus_product_name", "MARS MALTESERS PCH 140GM"));
        assertEquals("MARS MALTESERS PCH 140GM", englishStockFollowUp.get("product_name"));
        assertEquals("1330", englishStockFollowUp.get("product_id"));
        assertNull(FollowUpSupport.productReferenceIntent("有多少人买这个商品昨天？"));
        assertNull(FollowUpSupport.productReferenceIntent("昨天哪个商品卖得最好？"));
    }

    @Test
    void productReferenceCarriesTrustedIdentityAndPriorPeriodOnlyWhenNoNewDateIsNamed() {
        Map<String, String> previous = Map.of(
                "focus_product_id", "1396",
                "focus_product_name", "PERONI NASTRO AZZURRO BTL330ML",
                "category", "啤酒", "limit", "1", "days", "1",
                "from", "2026-12-24", "to", "2026-12-24");

        Map<String, String> dated = FollowUpSupport.productReferenceSlots(
                "这个商品昨天卖了多少件？", "report_top_product", previous);
        assertEquals("1396", dated.get("product_id"));
        assertEquals("PERONI NASTRO AZZURRO BTL330ML", dated.get("product_name"));
        assertFalse(dated.containsKey("category"));
        assertFalse(dated.containsKey("from"));

        Map<String, String> terse = FollowUpSupport.productReferenceSlots(
                "那它的销售额呢？", "report_top_product", previous);
        assertEquals("2026-12-24", terse.get("from"));
        assertEquals("2026-12-24", terse.get("to"));
        assertEquals("1", terse.get("days"));
        assertEquals("1396", terse.get("product_id"));

        assertTrue(FollowUpSupport.productReferenceSlots(
                "这个商品卖了多少件？", "navigate", Map.of()).isEmpty());
    }

    @Test
    void weekdayAndSameDayFollowUpsRewriteOnlyThePeriod() {
        Map<String, String> previous = Map.of(
                "from", "2026-12-29", "to", "2026-12-29", "days", "1",
                "category", "啤酒", "limit", "1");
        assertTrue(FollowUpSupport.isWeekdayFollowUp("上周二呢？"));
        assertTrue(FollowUpSupport.isRelativeFollowUp("上周二呢？"));
        Map<String, String> lastTuesday = FollowUpSupport.mergeFollowUpSlots(
                "上周二呢？", "report_sales", Map.of(), previous);
        assertEquals("2026-12-22", lastTuesday.get("from"));
        assertEquals("2026-12-22", lastTuesday.get("to"));
        assertFalse(lastTuesday.containsKey("days"));
        assertEquals("啤酒", lastTuesday.get("category"));

        assertTrue(FollowUpSupport.isSameDayLastWeekFollowUp("上周同一天呢？"));
        assertTrue(FollowUpSupport.isRelativeFollowUp("上周同一天呢？"));
        Map<String, String> sameDay = FollowUpSupport.mergeFollowUpSlots(
                "上周同一天呢？", "report_sales", Map.of(), previous);
        assertEquals("2026-12-22", sameDay.get("from"));
        assertEquals("2026-12-22", sameDay.get("to"));
        assertFalse(sameDay.containsKey("days"));
    }

    @Test
    void categorySwitchAndBareStockFollowUpsAreRecognised() {
        assertTrue(FollowUpSupport.isCategorySwitchFollowUp("那红酒呢？"));
        assertTrue(FollowUpSupport.isCategorySwitchFollowUp("What about wine?"));
        assertFalse(FollowUpSupport.isCategorySwitchFollowUp("那红酒昨天卖了多少？"));

        assertTrue(FollowUpSupport.isBareProductStockFollowUp("库存还有多少？"));
        assertEquals("STONE&WOOD PACIFIC ALE 330ML",
                FollowUpSupport.bareProductStockSlots("report_top_product", Map.of(
                        "focus_product_name", "STONE&WOOD PACIFIC ALE 330ML",
                        "focus_product_id", "1353")).get("query"));
    }

    @Test
    void paymentMixShareFollowUpOnlyAppliesWithoutANewPeriod() {
        assertTrue(FollowUpSupport.isPaymentMixShareFollowUp("现金占比多少？"));
        assertTrue(FollowUpSupport.isPaymentMixShareFollowUp("刷卡多还是现金多？"));
        assertFalse(FollowUpSupport.isPaymentMixShareFollowUp("按支付方式拆分"));
        assertFalse(FollowUpSupport.isPaymentMixShareFollowUp("昨天哪种支付方式最多"));
        assertFalse(FollowUpSupport.isPaymentMixShareFollowUp("昨天刷卡占多少"));
        assertFalse(FollowUpSupport.isPaymentMixShareFollowUp("这周现金占比多少"));
    }

    @Test
    void forecastHorizonFollowUpRequiresForecastClarificationContext() {
        assertTrue(FollowUpSupport.isForecastHorizonFollowUp("那未来7天呢？"));
        assertTrue(FollowUpSupport.isForecastHorizonFollowUp("未来 7 天"));
        assertTrue(FollowUpSupport.isForecastHorizonFollowUp("what about next 7 days?"));
        assertTrue(FollowUpSupport.isForecastHorizonFollowUp("tomorrow"));
        assertFalse(FollowUpSupport.isForecastHorizonFollowUp("昨天卖的最好的是？"));
        assertFalse(FollowUpSupport.isForecastHorizonFollowUp("那昨天呢？"));
        assertFalse(FollowUpSupport.isForecastHorizonFollowUp("今天卖了多少？"));

        assertTrue(FollowUpSupport.hasForecastClarificationContext(
                "User: 明年销量预测\nAssistant: 可以预测门店级的未来净销售额和净销量；请说明时间范围，例如“明天销量预测”。目前门店预测支持 1–28 天。"));
        assertTrue(FollowUpSupport.hasForecastClarificationContext(
                "Assistant: I can forecast store-level net sales and net units. The store outlook supports 1–28 days."));
        assertFalse(FollowUpSupport.hasForecastClarificationContext(
                "User: 昨天营业额\nAssistant: 昨天营业额是 100 元。"));
    }
}
