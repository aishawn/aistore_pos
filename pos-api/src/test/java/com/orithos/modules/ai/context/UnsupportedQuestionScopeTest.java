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
                "Which product will sell best next week?"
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
}
