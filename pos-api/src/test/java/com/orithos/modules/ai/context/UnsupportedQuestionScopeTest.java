package com.orithos.modules.ai.context;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnsupportedQuestionScopeTest {

    @Test
    void futureForecastsAreNotAnsweredWithHistoricOrTodaysSales() {
        for (String question : new String[] {
                "预测明天哪个商品卖得最好？",
                "下周哪个商品会卖得最好？",
                "明天销售额会是多少？",
                "Can you forecast tomorrow's sales?",
                "Which product will sell best next week?",
                "帮我预测下个季度的利润",
                "Forecast next quarter's profit"
        }) {
            assertEquals(UnsupportedQuestionScope.Kind.FORECAST,
                    UnsupportedQuestionScope.classify(question), question);
        }
    }

    @Test
    void unsupportedBrandBottomAndMaxStockQuestionsAreKeptSeparate() {
        assertEquals(UnsupportedQuestionScope.Kind.BRAND_RANKING,
                UnsupportedQuestionScope.classify("昨天哪个品牌卖得最好？"));
        assertEquals(UnsupportedQuestionScope.Kind.BRAND_RANKING,
                UnsupportedQuestionScope.classify("Which brand sold the most?"));
        assertEquals(UnsupportedQuestionScope.Kind.BOTTOM_RANKING,
                UnsupportedQuestionScope.classify("昨天哪个商品卖得最差？"));
        assertEquals(UnsupportedQuestionScope.Kind.BOTTOM_RANKING,
                UnsupportedQuestionScope.classify("昨天哪个商品销量最低？"));
        assertEquals(UnsupportedQuestionScope.Kind.MAX_STOCK,
                UnsupportedQuestionScope.classify("哪个商品库存最多？"));
        assertEquals(UnsupportedQuestionScope.Kind.MAX_STOCK,
                UnsupportedQuestionScope.classify("Which product has the most stock?"));
    }

    @Test
    void supportedTopDeadStockAndStockoutRiskQueriesAreNotIntercepted() {
        for (String question : new String[] {
                "昨天哪个商品卖得最好？",
                "昨天销量最高的前三个商品是什么？",
                "昨天哪个商品销售额最高？",
                "连续30天没有销售的商品有哪些？",
                "未来7天哪些商品可能缺货？",
                "今天库存总额是多少？",
                "库存资金占用最高的五个商品是什么？",
                "Which products have the highest inventory value?",
                "How much cash is tied up in inventory?",
                "Which products sold best yesterday?",
                "Which products may stock out in the next 7 days?"
        }) {
            assertNull(UnsupportedQuestionScope.classify(question), question);
        }
        assertTrue(UnsupportedQuestionScope.message(UnsupportedQuestionScope.Kind.FORECAST, true).contains("不能预测"));
        assertTrue(UnsupportedQuestionScope.message(UnsupportedQuestionScope.Kind.BRAND_RANKING, false).contains("brand"));
    }

    @Test
    void categoryProfitNetProfitSupplierRankingAndHourlyBreakdownHaveSpecificBoundaries() {
        assertEquals(UnsupportedQuestionScope.Kind.CATEGORY_PROFIT,
                UnsupportedQuestionScope.classify("2026-12-24 哪个品类利润最高？"));
        assertEquals(UnsupportedQuestionScope.Kind.CATEGORY_PROFIT,
                UnsupportedQuestionScope.classify("Which category has the highest profit?"));
        assertEquals(UnsupportedQuestionScope.Kind.NET_PROFIT,
                UnsupportedQuestionScope.classify("2026-12-24 按净利润给商品排行"));
        assertEquals(UnsupportedQuestionScope.Kind.NET_PROFIT,
                UnsupportedQuestionScope.classify("Which products had the highest net profit?"));
        assertEquals(UnsupportedQuestionScope.Kind.SUPPLIER_RANKING,
                UnsupportedQuestionScope.classify("上周哪个供应商销售额最高？"));
        assertEquals(UnsupportedQuestionScope.Kind.SUPPLIER_RANKING,
                UnsupportedQuestionScope.classify("Which supplier had the highest sales?"));
        assertEquals(UnsupportedQuestionScope.Kind.HOURLY_BREAKDOWN,
                UnsupportedQuestionScope.classify("2026-12-24 每小时销售额是多少？"));
        assertEquals(UnsupportedQuestionScope.Kind.HOURLY_BREAKDOWN,
                UnsupportedQuestionScope.classify("Show hourly sales for 2026-12-24"));
    }

    @Test
    void categoryFilteredProductProfitAndSupplierPurchaseCostStaySupported() {
        for (String question : new String[] {
                "2026-12-24 啤酒里哪个商品毛利最高？",
                "2026-12-24 最赚钱的葡萄酒是哪款？",
                "上周毛利率最高的啤酒是哪款？",
                "Which wine earned us the most profit last week?",
                "上周按供应商汇总采购订单成本"
        }) {
            assertNull(UnsupportedQuestionScope.classify(question), question);
        }
    }

    @Test
    void numericStockThresholdFiltersAreRefusedInsteadOfReturningReplenishmentAdvice() {
        for (String question : new String[] {
                "库存低于10的有哪些？",
                "哪些商品库存少于5件？",
                "库存超过100的商品有哪些",
                "Which products have stock under 10?",
                "List products with less than 10 units in stock"
        }) {
            assertEquals(UnsupportedQuestionScope.Kind.STOCK_THRESHOLD_FILTER,
                    UnsupportedQuestionScope.classify(question), question);
        }
        assertTrue(UnsupportedQuestionScope.message(
                UnsupportedQuestionScope.Kind.STOCK_THRESHOLD_FILTER, true).contains("库存列表"));
        assertTrue(UnsupportedQuestionScope.message(
                UnsupportedQuestionScope.Kind.STOCK_THRESHOLD_FILTER, false).contains("Stock list"));
    }

    @Test
    void negatedReplenishmentWordingIsNotTurnedIntoReplenishmentAdvice() {
        for (String question : new String[] {
                "不要补货建议，只看库存不足的单品",
                "不要给我补货建议，只看库存不足的商品",
                "No replenishment advice, just low stock items"
        }) {
            assertEquals(UnsupportedQuestionScope.Kind.STOCK_THRESHOLD_FILTER,
                    UnsupportedQuestionScope.classify(question), question);
        }
        // A genuine replenishment question is unaffected.
        assertNull(UnsupportedQuestionScope.classify("哪些商品需要补货？"));
    }
}
