package com.orithos.modules.ai;

import com.orithos.modules.ai.context.CustomerQuestionScope;
import com.orithos.modules.ai.context.StoreContextPack;
import com.orithos.modules.ai.report.ReportAdhocRouter;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssistantGroundedQuestionPlannerTest {

    @Test
    void buyerHeadcountAnswersTheSupportedRankingPartFirst() {
        String original = "昨天有多少人买了销量最高的商品?";

        assertEquals(CustomerQuestionScope.Kind.BUYER_HEADCOUNT,
                CustomerQuestionScope.classify(original));
        AssistantQuestionDecomposer.Plan plan =
                AssistantGroundedQuestionPlanner.plan(original, null);

        assertNotNull(plan);
        assertEquals(2, plan.questions().size());
        assertEquals("昨天销量最高的商品", plan.questions().get(0));
        assertEquals(original, plan.questions().get(1));
        assertEquals("report_top_product",
                ReportAdhocRouter.maybeOverride(plan.questions().get(0), null));
    }

    @Test
    void buyerHeadcountKeepsExplicitTimeInTheRankingQuestion() {
        String original = "昨天销量最高的商品有多少人买？";

        AssistantQuestionDecomposer.Plan plan =
                AssistantGroundedQuestionPlanner.plan(original, null);

        assertNotNull(plan);
        assertEquals("昨天销量最高的商品", plan.questions().get(0));
        assertEquals(original, plan.questions().get(1));
    }

    @Test
    void punctuationSeparatedBuyerQuestionStillAnswersTheSupportedRankingFirst() {
        String original = "昨天卖得最好的商品是，有多少人买了这个商品？";

        AssistantQuestionDecomposer.Plan plan =
                AssistantGroundedQuestionPlanner.plan(original, null);

        assertNotNull(plan);
        assertEquals(List.of("昨天卖得最好的商品是", "有多少人买了这个商品？"), plan.questions());
        assertEquals("report_top_product",
                ReportAdhocRouter.maybeOverride(plan.questions().get(0), null));
    }

    @Test
    void buyerHeadcountOnlyInheritsAValidatedPreviousReportPeriod() {
        StoreContextPack previous = pack("2026-12-01", "2026-12-01");

        AssistantQuestionDecomposer.Plan plan =
                AssistantGroundedQuestionPlanner.plan("有多少人买了销量最高的商品?", previous);

        assertNotNull(plan);
        assertEquals("2026-12-01 销量最高的商品", plan.questions().get(0));
        assertEquals("report_top_product",
                ReportAdhocRouter.maybeOverride(plan.questions().get(0), null));
    }

    @Test
    void buyerHeadcountWithoutTimeOrValidatedPeriodIsNotGuessed() {
        assertNull(AssistantGroundedQuestionPlanner.plan(
                "有多少人买了销量最高的商品?", null));
        assertNull(AssistantGroundedQuestionPlanner.plan(
                "有多少人买了销量最高的商品?", pack("2026-12-01", null)));
    }

    @Test
    void buyerHeadcountDoesNotTurnUnsupportedRankingsIntoNumberAnswers() {
        assertNull(AssistantGroundedQuestionPlanner.plan(
                "有多少人买了销量最高的品类？", null));
        assertNull(AssistantGroundedQuestionPlanner.plan(
                "有多少人买了销量最高的前五个商品？", null));
        assertNull(AssistantGroundedQuestionPlanner.plan(
                "上周哪些客户购买最多？", null));
    }

    @Test
    void revenueGroundedAdviceAnswersSourcedDailyRevenueBeforeAdvice() {
        String original = "根据最近一周的营业额情况，给我一些采购的建议";

        AssistantQuestionDecomposer.Plan plan =
                AssistantGroundedQuestionPlanner.plan(original, null);

        assertNotNull(plan);
        assertEquals(List.of("最近一周每天的营业额是多少？", original), plan.questions());
        assertEquals("report_sales_by_day",
                ReportAdhocRouter.maybeOverride(plan.questions().get(0), null));
        WorkflowRouteRouter.Override advice = WorkflowRouteRouter.maybeOverride(original);
        assertNotNull(advice);
        assertEquals("navigate", advice.intent());
        assertEquals("/stock/replenishment", advice.route());
    }

    @Test
    void englishRevenueGroundedAdviceUsesTheSameSourcedFirstStep() {
        String original = "Give me purchasing advice based on last week's revenue";

        AssistantQuestionDecomposer.Plan plan =
                AssistantGroundedQuestionPlanner.plan(original, null);

        assertNotNull(plan);
        assertEquals(List.of("What was the daily revenue for last week?", original),
                plan.questions());
        assertEquals("report_sales_by_day",
                ReportAdhocRouter.maybeOverride(plan.questions().get(0), null));
    }

    @Test
    void revenueGroundedAdviceDoesNotGuessAPeriodOrComparePeriods() {
        assertNull(AssistantGroundedQuestionPlanner.plan(
                "根据营业额情况，给我一些采购的建议", null));
        assertNull(AssistantGroundedQuestionPlanner.plan(
                "根据最近一周和上周的营业额对比，给我一些采购的建议", null));
    }

    @Test
    void revenueGroundedAdviceDoesNotOverrideHistoryRequests() {
        assertNull(AssistantGroundedQuestionPlanner.plan(
                "根据最近一周的营业额情况，给我一些采购的建议，并显示上周采购记录", null));
        assertNull(AssistantGroundedQuestionPlanner.plan(
                "上周采购建议带来了多少营业额", null));
    }

    @Test
    void ambiguousRevenueAdviceAsksOneGroupedQuestionInsteadOfTwoSeparateRefusals() {
        String ambiguous = "根据这几天的营业额情况，给我一些采购的建议";

        assertTrue(AssistantGroundedQuestionPlanner.needsRevenueAdviceClarification(ambiguous));
        String message = AssistantGroundedQuestionPlanner.revenueAdviceClarification(ambiguous);
        assertNotNull(message);
        assertTrue(message.contains("每日营业额"));
        assertTrue(message.contains("补货建议"));
        assertTrue(message.contains("不会直接换算成进货量"));
        assertTrue(message.contains("不会替你猜日期"));

        assertFalse(AssistantGroundedQuestionPlanner.needsRevenueAdviceClarification(
                "根据最近一周的营业额情况，给我一些采购的建议"));
        assertNull(AssistantGroundedQuestionPlanner.revenueAdviceClarification(
                "根据最近一周的营业额情况，给我一些采购的建议"));
    }

    @Test
    void ambiguousRevenueAdviceHasTheSameSingleChoiceBoundaryInEnglish() {
        String ambiguous = "Based on recent revenue, give me purchasing advice";

        assertTrue(AssistantGroundedQuestionPlanner.needsRevenueAdviceClarification(ambiguous));
        String message = AssistantGroundedQuestionPlanner.revenueAdviceClarification(ambiguous);
        assertNotNull(message);
        assertTrue(message.contains("daily revenue"));
        assertTrue(message.contains("replenishment suggestions"));
        assertTrue(message.contains("Revenue is not converted directly"));
        assertTrue(message.contains("will not guess the period"));
    }

    private static StoreContextPack pack(String from, String to) {
        Map<String, String> slots = new java.util.LinkedHashMap<>();
        if (from != null) {
            slots.put("report_period_from", from);
        }
        if (to != null) {
            slots.put("report_period_to", to);
        }
        return new StoreContextPack(1L, 1L, "Test Store", "test",
                "Australia/Melbourne", true, false, "report_top_product",
                slots, List.of(), "chat");
    }
}
