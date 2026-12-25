package com.orithos.modules.ai;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * High-density wording matrix for one-turn multi-question inputs.
 * The cases are grouped by what makes them hard, not by a particular report intent.
 */
class AssistantQuestionDecomposerExpandedTest {

    @Test
    void handlesSpokenChineseWithoutPunctuation() {
        assertSplit("昨天营业额多少客单价多少", "昨天营业额多少", "客单价多少");
        assertSplit("昨天销量怎么样营业额多少", "昨天销量怎么样", "营业额多少");
        assertSplit("昨天卖了多少件客单价多少", "昨天卖了多少件", "客单价多少");
        assertSplit("昨天销量整体如何卖的最好的是哪一个", "昨天销量整体如何", "卖的最好的是哪一个");
        assertSingle("昨天营业额多少毛利多少", "昨天营业额多少毛利多少");
        assertSplit("昨天营业额多少库存值多少钱", "昨天营业额多少", "库存值多少钱");
        assertSplit("昨天卖了多少件营业额多少库存值多少钱",
                "昨天卖了多少件", "营业额多少", "库存值多少钱");
        assertSplit("昨天营业额多少然后客单价多少库存值多少钱",
                "昨天营业额多少", "客单价多少", "库存值多少钱");
    }

    @Test
    void removesFillersPunctuationNoiseAndListMarkers() {
        assertSplit("那个昨天营业额多少客单价多少", "昨天营业额多少", "客单价多少");
        assertSplit("好的，昨天营业额多少？客单价多少？", "昨天营业额多少", "客单价多少");
        assertSplit("麻烦帮我查一下昨天营业额多少还有客单价多少", "昨天营业额多少", "客单价多少");
        assertSplit("昨天营业额多少？对了，客单价呢？", "昨天营业额多少", "客单价呢");
        assertSplit("1. 昨天营业额多少？2. 客单价多少？", "昨天营业额多少", "客单价多少");
        assertSplit("第一个问题：昨天营业额多少？第二个问题：客单价多少？",
                "昨天营业额多少", "客单价多少");
        assertSplit("- 昨天营业额多少？- 客单价多少？", "昨天营业额多少", "客单价多少");
        assertSplit("① 昨天营业额多少 ② 客单价多少", "昨天营业额多少", "客单价多少");
        assertSplit("第一，昨天营业额多少？第二，客单价多少？", "昨天营业额多少", "客单价多少");
        assertSplit("昨天营业额多少😊客单价多少", "昨天营业额多少", "客单价多少");
        assertSplit("昨天营业额多少？😊 客单价多少？", "昨天营业额多少", "客单价多少");
        assertSplit("昨天营业额多少...客单价多少？", "昨天营业额多少", "客单价多少");
        assertSplit("昨天营业额多少？？客单价多少！！", "昨天营业额多少", "客单价多少");
        assertSplit("昨天营业额多少，客单价多少。谢谢！", "昨天营业额多少", "客单价多少");
        assertSplit("昨天营业额多少呀客单价多少啊", "昨天营业额多少", "客单价多少");
        assertSplit("昨天销量整体如何来着卖得最好的是哪个", "昨天销量整体如何", "卖得最好的是哪个");
    }

    @Test
    void recognizesAdditionalChineseQuestionConnectors() {
        assertSplit("昨天销量怎么样顺便看一下哪款啤酒最畅销", "昨天销量怎么样", "哪款啤酒最畅销");
        assertSplit("昨天生意如何然后再看看库存一共有多少件", "昨天生意如何", "库存一共有多少件");
        assertSplit("昨天营业额多少，另外库存现在有多少件？", "昨天营业额多少", "库存现在有多少件");
        assertSplit("请问一下昨天营业额是多少，然后那个客单价是多少", "昨天营业额是多少", "客单价是多少");
        assertSplit("昨天营业额是多少然后那个客单价是多少", "昨天营业额是多少", "客单价是多少");
        assertSplit("昨天营业额多少？另外，客单价呢？还有一个，库存值多少钱？",
                "昨天营业额多少", "客单价呢", "库存值多少钱");
        assertSplit("昨天销量前三是谁顺便看下今天营业额多少", "昨天销量前三是谁", "今天营业额多少");
        assertSplit("昨天营业额多少？另外库存现在有多少件", "昨天营业额多少", "库存现在有多少件");
        assertSplit("昨天营业额多少；客单价多少", "昨天营业额多少", "客单价多少");
        assertSplit("昨天营业额多少\n客单价多少", "昨天营业额多少", "客单价多少");
        assertSplit("昨天营业额多少 / 客单价多少", "昨天营业额多少", "客单价多少");
        assertSplit("昨天营业额多少/客单价多少/库存值多少钱",
                "昨天营业额多少", "客单价多少", "库存值多少钱");
        assertSplit("昨天营业额多少，客单价多少，库存值多少钱？",
                "昨天营业额多少", "客单价多少", "库存值多少钱");
        assertSplit("昨天卖了多少件、营业额多少、客单价多少？",
                "昨天卖了多少件", "营业额多少", "客单价多少");
        assertSplit("昨天和前天的营业额分别是多少以及昨天最畅销的是什么",
                "昨天的营业额是多少", "前天的营业额是多少", "昨天最畅销的是什么");
    }

    @Test
    void supportsTraditionalChineseSurfaceForms() {
        assertSplit("昨兒營業額多少？客單價多少？", "昨儿营业额多少", "客单价多少");
        assertSplit("昨天營業額多少？客單價多少？", "昨天营业额多少", "客单价多少");
        assertSplit("昨天銷量怎麼樣，另外哪款啤酒賣得最好？",
                "昨天销量怎么样", "哪款啤酒卖得最好");
        assertSplit("那個昨天營業額多少，客單價多少？", "昨天营业额多少", "客单价多少");
        assertSplit("昨天營業額多少還有客單價多少", "昨天营业额多少", "客单价多少");
        assertSplit("昨天銷量怎麼樣然後庫存還有多少件", "昨天销量怎么样", "库存还有多少件");
    }

    @Test
    void expandsTimeFramesIncludingListsAndColloquialForms() {
        assertSplit("昨天和前天的营业额各是多少", "昨天的营业额是多少", "前天的营业额是多少");
        assertSplit("昨天和前天分别卖了多少钱", "昨天卖了多少钱", "前天卖了多少钱");
        assertSplit("昨天、今天和前天客单价分别是多少",
                "昨天客单价是多少", "今天客单价是多少", "前天客单价是多少");
        assertSplit("昨天与前天以及大前天的营业额是多少",
                "昨天的营业额是多少", "前天的营业额是多少", "大前天的营业额是多少");
        assertSplit("昨天、前天和今天的销量分别是多少",
                "昨天的销量是多少", "前天的销量是多少", "今天的销量是多少");
        assertSplit("昨天和前天的客单价分别是多少",
                "昨天的客单价是多少", "前天的客单价是多少");
        assertSplit("昨天和前天的营业额分别是多少今天营业额多少",
                "昨天的营业额是多少", "前天的营业额是多少", "今天营业额多少");
        assertSplit("昨天和前天的营业额分别是多少，昨天最畅销的商品是什么，现在库存值多少钱？",
                "昨天的营业额是多少", "前天的营业额是多少", "昨天最畅销的商品是什么", "现在库存值多少钱");
        assertSplit("昨天和前天的营业额分别是多少今天营业额多少？",
                "昨天的营业额是多少", "前天的营业额是多少", "今天营业额多少");
        assertFalse(AssistantQuestionDecomposer.plan("昨天到今天营业额怎么样").compound());
    }

    @Test
    void expandsOnlyCrossFamilyMetricFramesAndKeepsSalesProfitTogether() {
        assertSplit("昨天营业额和客单价各是多少", "昨天营业额是多少", "昨天客单价是多少");
        assertSplit("昨天营业额以及客单价分别是多少", "昨天营业额是多少", "昨天客单价是多少");
        assertSplit("昨天营业额、客单价还有平均每单多少钱",
                "昨天营业额多少钱", "昨天客单价多少钱");
        assertSplit("昨天销量和销售额分别是多少", "昨天销量是多少", "昨天销售额是多少");
        assertSplit("昨天营业额同客单价分别是多少", "昨天营业额是多少", "昨天客单价是多少");
        assertSplit("昨天销量、营业额、客单价、库存值分别是多少",
                "昨天销量是多少", "昨天营业额是多少", "昨天客单价是多少", "昨天库存值是多少");
        assertSplit("昨天卖了多少件，营业额和客单价分别是多少",
                "昨天卖了多少件", "营业额是多少", "客单价是多少");
        assertSingle("昨天营业额和利润各是多少", "昨天营业额和利润是多少");
        assertSingle("昨天营业额多少毛利多少", "昨天营业额多少毛利多少");
    }

    @Test
    void recognizesTicketCountAndStockValueMetrics() {
        assertSplit("昨天收入多少，客单价多少，一共多少单",
                "昨天收入多少", "客单价多少", "一共多少单");
        assertSplit("昨天几单，营业额多少", "昨天几单", "营业额多少");
        assertSplit("昨天成交多少笔，流水多少", "昨天成交多少笔", "流水多少");
        assertSplit("昨天营业额多少，客单价多少，库存值多少钱？",
                "昨天营业额多少", "客单价多少", "库存值多少钱");
        assertSplit("昨天营业额多少，客单价多少，库存值多少钱？",
                "昨天营业额多少", "客单价多少", "库存值多少钱");
    }

    @Test
    void acceptsBareAndShortContextFollowUpsInOneTurn() {
        assertSplit("昨天营业额多少？前天呢？", "昨天营业额多少", "前天呢");
        assertSplit("昨天营业额多少，前天多少？", "昨天营业额多少", "前天多少");
        assertSplit("昨天营业额多少，今天呢？", "昨天营业额多少", "今天呢");
        assertSplit("昨天营业额多少，今天的呢？", "昨天营业额多少", "今天的呢");
        assertSplit("昨天销量前五有哪些，那前三名呢？", "昨天销量前五有哪些", "那前三名呢");
        assertSplit("昨天销量前五有哪些，啤酒呢？", "昨天销量前五有哪些", "啤酒呢");
        assertSplit("昨天销量前五有哪些，只看啤酒的？", "昨天销量前五有哪些", "只看啤酒的");
        assertSplit("昨天哪个品类卖得最好，销售额最高的商品是什么，卖了多少件",
                "昨天哪个品类卖得最好", "销售额最高的商品是什么", "卖了多少件");
    }

    @Test
    void expandsEnglishConjunctionsAndEllipticalNounQuestions() {
        assertSplit("How did sales go yesterday and what was the best-selling product",
                "How did sales go yesterday", "what was the best-selling product");
        assertSplit("Could you tell me yesterday's revenue and also the average order value?",
                "yesterday's revenue", "the average order value");
        assertSplit("Yesterday's revenue, plus the average order value?",
                "Yesterday's revenue", "the average order value");
        assertSplit("Tell me yesterday's sales and the best seller.",
                "yesterday's sales", "the best seller");
        assertSplit("What was yesterday's revenue and the best-selling product?",
                "What was yesterday's revenue", "the best-selling product");
        assertSplit("How much did we make yesterday, plus how many units did we sell?",
                "How much did we make yesterday", "how many units did we sell");
        assertSplit("How much did we make yesterday—and how many transactions?",
                "How much did we make yesterday", "how many transactions");
        assertSplit("What was yesterday's revenue? And the average order value?",
                "What was yesterday's revenue", "the average order value");
        assertSplit("How was sales yesterday? And today?", "How was sales yesterday", "today");
        assertSplit("What was yesterday's revenue? What about today?", "What was yesterday's revenue", "today");
        assertSplit("Today's revenue? And yesterday's average ticket?", "Today's revenue", "yesterday's average ticket");
    }

    @Test
    void expandsEnglishTimeAndMetricFramesWithoutCrossProduct() {
        assertSplit("What was yesterday revenue and average order value?",
                "What was yesterday revenue", "What was yesterday average order value");
        assertSplit("yesterday revenue and aov?", "yesterday revenue", "yesterday aov");
        assertSplit("Could you tell me yesterday's sales and today's revenue?",
                "yesterday's sales", "today's revenue");
        assertSplit("Yesterday's revenue and today's revenue, please.",
                "Yesterday's revenue", "today's revenue");
        assertSplit("How much did we take yesterday and the day before yesterday?",
                "How much did we take yesterday", "How much did we take the day before yesterday");
        assertSplit("Yesterday's top three products and today's revenue?",
                "Yesterday's top three products", "today's revenue");
        assertSplit("How did sales go yesterday, what was the top product, and how many transactions?",
                "How did sales go yesterday", "what was the top product", "how many transactions");
        assertSplit("How many units did we sell yesterday and what was the average order value?",
                "How many units did we sell yesterday", "what was the average order value");
        assertFalse(AssistantQuestionDecomposer.plan(
                "What were revenue and AOV for yesterday and today respectively?").compound());
    }

    @Test
    void keepsChoiceAndDifferenceComparisonsOnTheGuardPath() {
        for (String question : List.of(
                "昨天销量和营业额哪个高？",
                "昨天和今天营业额哪个高？",
                "昨天销量比前天多了多少？",
                "昨天营业额和今天营业额相比怎么样？",
                "昨天和前天的营业额哪个高？",
                "昨天销量和利润哪个高？",
                "昨天啤酒和红酒哪个卖得更好？",
                "Which product had higher sales yesterday?",
                "Did wine outsell beer yesterday?",
                "Was revenue higher yesterday than the day before?")) {
            assertFalse(AssistantQuestionDecomposer.plan(question).compound(), question);
        }
    }

    @Test
    void doesNotTreatListsOrSameReportMetricsAsSeparateQuestions() {
        for (String question : List.of(
                "昨天营业额和毛利分别是多少",
                "昨天营业额、毛利和交易笔数分别是多少",
                "昨天销量前五的商品有啤酒、红酒和白酒吗",
                "昨天哪些啤酒、红酒卖得最好",
                "昨天到今天营业额怎么样",
                "昨天和今天相比营业额怎么样")) {
            assertFalse(AssistantQuestionDecomposer.plan(question).compound(), question);
        }
    }

    @Test
    void inheritedDateNeverTurnsLiveStockIntoAHistoricalStockRequest() {
        assertEquals("库存还有多少件",
                AssistantQuestionDecomposer.inheritPeriod("库存还有多少件", "2026-12-24", "2026-12-24"));
        assertEquals("库存值多少钱",
                AssistantQuestionDecomposer.inheritPeriod("库存值多少钱", "2026-12-24", "2026-12-24"));
        assertEquals("库存一共有多少件",
                AssistantQuestionDecomposer.inheritPeriod("库存一共有多少件", "2026-12-24", "2026-12-24"));
        assertEquals("2026-12-24 营业额多少",
                AssistantQuestionDecomposer.inheritPeriod("营业额多少", "2026-12-24", "2026-12-24"));
    }

    private static void assertSplit(String input, String... expected) {
        var plan = AssistantQuestionDecomposer.plan(input);
        assertEquals(List.of(expected), plan.questions(), input);
        assertTrue(plan.compound(), input);
    }

    private static void assertSingle(String input, String expected) {
        var plan = AssistantQuestionDecomposer.plan(input);
        assertEquals(List.of(expected), plan.questions(), input);
        assertFalse(plan.compound(), input);
    }
}
