package com.orithos.modules.ai;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssistantQuestionDecomposerTest {

    @Test
    void splitsTheSpokenSalesSummaryAndBestSellerExample() {
        var plan = AssistantQuestionDecomposer.plan("嗯昨天销量整体如何，卖的最好的是哪一个");

        assertTrue(plan.compound());
        assertEquals(List.of("昨天销量整体如何", "卖的最好的是哪一个"), plan.questions());
    }

    @Test
    void keepsNaturalRestockAdviceInTheSalesRankingCompoundQuestion() {
        var plan = AssistantQuestionDecomposer.plan(
                "昨天整体的销量如何？ 卖的最好是哪些？明天要进货进哪些？");

        assertTrue(plan.compound());
        assertEquals(List.of("昨天整体的销量如何", "卖的最好是哪些", "明天要进货进哪些"),
                plan.questions());
    }

    @Test
    void splitsQuestionMarkedReportsWithoutLosingClauses() {
        var plan = AssistantQuestionDecomposer.plan("昨天营业额多少？客单价多少？");

        assertEquals(List.of("昨天营业额多少", "客单价多少"), plan.questions());
    }

    @Test
    void splitsCommaSeparatedMetricsIntoAllQuestions() {
        var plan = AssistantQuestionDecomposer.plan("昨天卖了多少件，营业额多少，客单价多少？");

        assertEquals(List.of("昨天卖了多少件", "营业额多少", "客单价多少"), plan.questions());
    }

    @Test
    void treatsAdditiveConnectorAsABoundary() {
        var plan = AssistantQuestionDecomposer.plan("昨天整体销量怎么样，另外哪款啤酒卖得最好？");

        assertEquals(List.of("昨天整体销量怎么样", "哪款啤酒卖得最好"), plan.questions());
    }

    @Test
    void expandsSharedTimeFrameAndKeepsFollowingQuestion() {
        var plan = AssistantQuestionDecomposer.plan(
                "昨天和前天的营业额分别是多少？昨天卖得最好的商品是什么？");

        assertEquals(List.of("昨天的营业额是多少", "前天的营业额是多少", "昨天卖得最好的商品是什么"),
                plan.questions());
    }

    @Test
    void expandsSharedMetricFrameOnlyAcrossDifferentReportFamilies() {
        var plan = AssistantQuestionDecomposer.plan("昨天营业额和客单价分别是多少？");

        assertEquals(List.of("昨天营业额是多少", "昨天客单价是多少"), plan.questions());
    }

    @Test
    void doesNotSplitMetricsAlreadyReturnedByOneSalesReport() {
        var plan = AssistantQuestionDecomposer.plan("昨天营业额和毛利分别是多少？");

        assertFalse(plan.compound());
        assertEquals(List.of("昨天营业额和毛利是多少"), plan.questions());
    }

    @Test
    void supportsEnglishSentenceAndConnectorBoundaries() {
        assertEquals(List.of("How did sales go yesterday", "what was the best-selling product"),
                AssistantQuestionDecomposer.plan("How did sales go yesterday, and what was the best-selling product?")
                        .questions());
        assertEquals(List.of("What was yesterday's revenue", "What was the average order value"),
                AssistantQuestionDecomposer.plan("What was yesterday's revenue? What was the average order value?")
                        .questions());
    }

    @Test
    void doesNotSplitAtAConjunctionThatJoinsAnAvailabilityCondition() {
        for (String question : List.of(
                "哪些啤酒最近 60 天一瓶都没卖出去，但还有库存？",
                "哪些啤酒最近60天没卖出去但是还有库存？",
                "哪些啤酒最近 60 天一瓶都没卖出去，但还有库存")) {
            var plan = AssistantQuestionDecomposer.plan(question);
            assertFalse(plan.compound(), question);
            assertEquals(question.replaceAll("[?？]+$", ""), plan.questions().getFirst(), question);
        }
    }

    @Test
    void expandsEnglishSharedTimeFrameAndNormalizesRelativeSecondDay() {
        var plan = AssistantQuestionDecomposer.plan("How much did we make yesterday and the day before?");

        assertEquals(List.of("How much did we make yesterday", "How much did we make the day before yesterday"),
                plan.questions());
    }

    @Test
    void keepsComparisonsAndCategoryRankingComparisonsOnTheSinglePath() {
        for (String question : List.of(
                "昨天销量和营业额哪个更高？",
                "昨天红酒和啤酒哪个卖得更好？",
                "Compare yesterday sales with the day before yesterday.",
                "昨天和大前天营业额对比",
                "昨天和前天销量对比",
                "本周和上周营业额对比",
                "上周和上上周营业额对比")) {
            var plan = AssistantQuestionDecomposer.plan(question);
            assertFalse(plan.compound(), question);
        }
    }

    @Test
    void doesNotTreatProductListsAsSeparateQuestions() {
        for (String question : List.of(
                "昨天销量前五的商品有啤酒、红酒和白酒吗？",
                "昨天哪些啤酒、红酒卖得最好？")) {
            assertFalse(AssistantQuestionDecomposer.plan(question).compound(), question);
        }
    }

    @Test
    void rejectsMixedActionAndNonAnalyticalMessages() {
        assertFalse(AssistantQuestionDecomposer.plan("昨天销量如何，顺便帮我找一下Amstel").compound());
        assertFalse(AssistantQuestionDecomposer.plan("昨天销量怎么样，今天天气怎么样？").compound());
    }

    @Test
    void acceptsContextDependentFollowUpsInsideOneMessage() {
        assertEquals(List.of("昨天销量前五有哪些", "那只看啤酒呢"),
                AssistantQuestionDecomposer.plan("昨天销量前五有哪些？那只看啤酒呢？").questions());
        assertEquals(List.of("昨天营业额多少", "那前天呢"),
                AssistantQuestionDecomposer.plan("昨天营业额多少？那前天呢？").questions());
        assertEquals(List.of("昨天销量前五有哪些", "给我看前三名就行"),
                AssistantQuestionDecomposer.plan("昨天销量前五有哪些？给我看前三名就行").questions());
    }

    @Test
    void splitsBuyerHeadcountAfterTheSameTurnWinnerAndOnlyAcceptsReadOnlyCountFollowUps() {
        var plan = AssistantQuestionDecomposer.plan("昨天卖的最好的商品是？又多少人买了这个商品？");

        assertEquals(List.of("昨天卖的最好的商品是", "多少人买了这个商品"), plan.questions());
        assertTrue(PosAssistantGraphService.supportsDecomposedBuyerHeadcountFollowUp(plan));

        var contactFollowUp = AssistantQuestionDecomposer.plan(
                "昨天卖的最好的商品是？又有哪些客户买了这个商品，给我他们的电话？");
        assertFalse(PosAssistantGraphService.supportsDecomposedBuyerHeadcountFollowUp(contactFollowUp));
    }

    @Test
    void caresAboutMinimumNeededQuestionsMoreThanRawMetricCount() {
        var plan = AssistantQuestionDecomposer.plan("昨天销量、营业额和客单价分别是多少？");

        assertEquals(List.of("昨天销量是多少", "昨天营业额是多少", "昨天客单价是多少"), plan.questions());
    }

    @Test
    void capsRunawayRequestsAndMarksTheTruncation() {
        var plan = AssistantQuestionDecomposer.plan(
                "昨天营业额多少？客单价多少？卖了多少件？最畅销的商品是什么？库存值多少钱？");

        assertTrue(plan.truncated());
        assertEquals(AssistantQuestionDecomposer.MAX_QUESTIONS, plan.questions().size());
    }

    @Test
    void inheritsOnlyAnUnspecifiedResolvedPeriod() {
        assertEquals("2026-12-24 卖得最好的是哪一个",
                AssistantQuestionDecomposer.inheritPeriod("卖得最好的是哪一个", "2026-12-24", "2026-12-24"));
        assertEquals("On 2026-12-24, what was the average order value",
                AssistantQuestionDecomposer.inheritPeriod(
                        "what was the average order value", "2026-12-24", "2026-12-24"));
        assertEquals("从2026-12-15到2026-12-21 营业额分别是多少",
                AssistantQuestionDecomposer.inheritPeriod("营业额分别是多少", "2026-12-15", "2026-12-21"));
        assertEquals("今天营业额多少",
                AssistantQuestionDecomposer.inheritPeriod("今天营业额多少", "2026-12-24", "2026-12-24"));
        assertEquals("现在库存一共有多少件",
                AssistantQuestionDecomposer.inheritPeriod("现在库存一共有多少件", "2026-12-24", "2026-12-24"));
        assertEquals("那只看啤酒呢",
                AssistantQuestionDecomposer.inheritPeriod("那只看啤酒呢", "2026-12-24", "2026-12-24"));
        assertEquals("给我看前三名就行",
                AssistantQuestionDecomposer.inheritPeriod("给我看前三名就行", "2026-12-24", "2026-12-24"));
    }

    @Test
    void monthWordingInALaterClauseIsNotOverwrittenByThePreviousClausePeriod() {
        for (String clause : List.of(
                "12月客单价多少", "十二月份营业额多少", "去年12月销售额", "这一个月销量",
                "上个月客单价", "上上个月营业额", "过去一个月卖了多少件",
                "December revenue", "last December sales", "past two months revenue")) {
            assertEquals(clause, AssistantQuestionDecomposer.inheritPeriod(
                    clause, "2026-12-01", "2026-12-25"), clause);
        }
        assertEquals("2026-12-25 客单价多少", AssistantQuestionDecomposer.inheritPeriod(
                "客单价多少", "2026-12-25", "2026-12-25"));
    }

    @Test
    void singleProductFollowUpKeepsItsDeicticProductReference() {
        for (String question : List.of(
                "这个商品昨天卖了多少件？",
                "这个产品昨天卖了多少件？",
                "这个货昨天卖了多少件？",
                "这个酒昨天的销售额是多少？"
        )) {
            var plan = AssistantQuestionDecomposer.plan(question);
            assertFalse(plan.compound(), question);
            assertEquals(question.replaceAll("[?？]+$", ""), plan.questions().getFirst(), question);
        }
        assertEquals("昨天销量整体如何", AssistantQuestionDecomposer.plan("这个昨天销量整体如何").questions().getFirst());
    }
}
