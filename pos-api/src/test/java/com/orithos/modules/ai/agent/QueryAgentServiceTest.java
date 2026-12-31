package com.orithos.modules.ai.agent;

import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.gateway.AiTenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class QueryAgentServiceTest {
    private final QueryAgentProperties properties = new QueryAgentProperties();
    private final QueryAgentPlanner planner = mock(QueryAgentPlanner.class);
    private final QueryAgentPlanValidator validator =
            new QueryAgentPlanValidator(new CapabilityRegistry());
    private final QueryAgentService service = new QueryAgentService(properties, planner, validator);
    private final AiTenantContext tenant = new AiTenantContext(55L, 87L, 1L, "test");

    @BeforeEach
    void bindAutoLanguage() {
        AssistantResponseLanguage.bind("auto");
        properties.setEnabled(true);
        properties.setShadow(false);
        properties.setVendorIds(Set.of());
        properties.setOutletIds(Set.of());
        when(planner.isConfigured()).thenReturn(true);
    }

    @AfterEach
    void clearLanguage() {
        AssistantResponseLanguage.clear();
    }

    @Test
    void disabledAgentNeverCallsThePlanner() {
        properties.setEnabled(false);

        QueryAgentOutcome outcome = service.evaluate("昨天哪款啤酒卖得最好？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.NOT_APPLICABLE, outcome.status());
        verifyNoInteractions(planner);
    }

    @Test
    void validProposalBecomesAWhitelistedReportPlan() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "report_top_product", "2026-12-24", "2026-12-24",
                        "啤酒", null, null, "5", null)));

        QueryAgentOutcome outcome = service.evaluate("昨天前五的啤酒是什么？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.PLAN, outcome.status());
        assertEquals("report_top_product", outcome.intent());
        assertEquals(Map.of("from", "2026-12-24", "to", "2026-12-24",
                "category", "啤酒", "limit", "5"), outcome.slots());
        assertTrue(outcome.message().isBlank());
    }

    @Test
    void modelUnsupportedAndValidatorUnsupportedBothStayNumericFree() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong()))
                .thenReturn(Optional.of(new QueryAgentDecision(
                        "unsupported", null, null, null, null, null, null, null, null)));

        QueryAgentOutcome unsupported = service.evaluate("哪个员工卖得最多？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.UNSUPPORTED, unsupported.status());
        assertEquals("CAPABILITY_NOT_REGISTERED", unsupported.reasonCode());
        assertTrue(unsupported.message().contains("不会改用其他指标"));
        assertTrue(unsupported.message().contains("采购建议"));
        assertTrue(unsupported.message().contains("怎么估算"));
        assertTrue(unsupported.slots().isEmpty());

        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong()))
                .thenReturn(Optional.of(new QueryAgentDecision(
                        "query", "report_aov", "2026-12-24", "2026-12-24",
                        "啤酒", null, null, null, null)));
        QueryAgentOutcome droppedFilter = service.evaluate("啤酒的平均客单价", "", Map.of(), tenant);
        assertEquals(QueryAgentOutcome.Status.UNSUPPORTED, droppedFilter.status());
        assertEquals("FILTER_NOT_SUPPORTED", droppedFilter.reasonCode());
        assertTrue(droppedFilter.message().contains("不会去掉条件"));
    }

    @Test
    void missingProductOrAmbiguousDateBecomesLocalizedClarification() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "report_stock", null, null,
                        null, null, null, null, null)));
        QueryAgentOutcome product = service.evaluate("库存还有多少？", "", Map.of(), tenant);
        assertEquals(QueryAgentOutcome.Status.CLARIFY, product.status());
        assertEquals("product", product.reasonCode());
        assertEquals("report_stock", product.intent());
        assertTrue(product.message().contains("商品名称"));

        QueryAgentOutcome english = service.evaluate("How much stock is left?", "", Map.of(), tenant);
        assertTrue(english.message().contains("product name"));

        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("clarify", "report_stock", null, null,
                        null, null, null, null, "time")));
        QueryAgentOutcome time = service.evaluate("查一下销售", "", Map.of(), tenant);
        assertEquals("time", time.reasonCode());
        assertEquals("report_stock", time.intent(), "continuity keeps only a registered tentative capability");
        assertTrue(time.message().contains("时间段"));
    }

    @Test
    void explicitNotApplicableLeavesOldPathButPlannerFailureFailsClosed() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("not_applicable", null, null, null,
                        null, null, null, null, null)));
        assertEquals(QueryAgentOutcome.Status.NOT_APPLICABLE,
                service.evaluate("打开库存页面", "", Map.of(), tenant).status());

        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong()))
                .thenThrow(new IllegalStateException("provider down"));
        QueryAgentOutcome failed = service.evaluate("今天销售额多少？", "", Map.of(), tenant);
        assertEquals(QueryAgentOutcome.Status.UNAVAILABLE, failed.status());
        assertEquals("PLANNER_FAILED", failed.reasonCode());
        assertTrue(failed.message().contains("不会改用未经验证"));
        assertTrue(failed.slots().isEmpty());
    }

    @Test
    void missingPeriodIsClarifiedEvenWhenTheModelProposesAReport() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "report_top_product_revenue",
                        null, null, null, null, null, "5", null)));

        QueryAgentOutcome outcome = service.evaluate("按销售额排前五的商品是什么？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.CLARIFY, outcome.status());
        assertEquals("time", outcome.reasonCode());
        assertEquals("report_top_product_revenue", outcome.intent());
        assertTrue(outcome.message().contains("时间段"));
        assertEquals(Map.of("limit", "5"), outcome.slots(),
                "the validated limit survives a clarification so '前天' does not widen ten rows");

        QueryAgentOutcome explicit = service.evaluate("昨天按销售额排前五的商品是什么？", "", Map.of(), tenant);
        assertEquals(QueryAgentOutcome.Status.PLAN, explicit.status());
        assertEquals("report_top_product_revenue", explicit.intent());
    }

    @Test
    void directClarifyStillRemembersTheLimitExplicitlyStatedInTheOriginalQuestion() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("clarify", "report_top_product_revenue",
                        null, null, null, null, null, null, "time")));

        QueryAgentOutcome outcome = service.evaluate(
                "按销售额排前五的商品是什么？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.CLARIFY, outcome.status());
        assertEquals("report_top_product_revenue", outcome.intent());
        assertEquals("5", outcome.slots().get("limit"));
    }

    @Test
    void directClarifyWithoutCapabilityFallsBackToTheLegacyCandidateBeingReviewed() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("clarify", null,
                        null, null, null, null, null, null, "time")));

        QueryAgentOutcome outcome = service.evaluate(
                "按销售额排前五的商品是什么？", "", Map.of(), tenant, System.nanoTime(),
                "report_top_product_revenue");

        assertEquals(QueryAgentOutcome.Status.CLARIFY, outcome.status());
        assertEquals("report_top_product_revenue", outcome.intent(),
                "a model may omit capability on clarify; the legacy candidate is only a continuity hint");
        assertEquals("5", outcome.slots().get("limit"));
    }

    @Test
    void unitWordInQuantityQueryIsNotTreatedAsAProductName() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "report_qty", "2026-12-24", "2026-12-24",
                        null, "bottles", null, null, null)));

        QueryAgentOutcome outcome = service.evaluate(
                "How many bottles of wine did we sell yesterday?", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.PLAN, outcome.status());
        assertEquals("report_qty", outcome.intent());
        assertEquals("", outcome.slots().getOrDefault("query", ""));
        assertTrue(outcome.slots().getOrDefault("category", "").toLowerCase().contains("wine"),
                outcome.slots().toString());
    }

    @Test
    void modelCannotSmuggleAnUnregisteredCapabilityThroughTheDecision() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "customer.phone", null, null,
                        null, null, null, null, null)));

        QueryAgentOutcome outcome = service.evaluate("用户手机号", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.UNSUPPORTED, outcome.status());
        assertEquals("CAPABILITY_NOT_REGISTERED", outcome.reasonCode());
        verify(planner).plan(anyString(), any(), any(), eq(tenant), anyLong());
        assertFalse(outcome.slots().containsKey("query"));
    }

    @Test
    void zeroStockCountCannotBeRelabelledAsTheNegativeStockSummary() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "report_stock_summary", null, null,
                        null, null, null, null, null)));

        QueryAgentOutcome outOfStock = service.evaluate("现在有多少种商品没库存？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.UNSUPPORTED, outOfStock.status());
        assertEquals("UNSUPPORTED_METRIC", outOfStock.reasonCode());
        assertTrue(outOfStock.message().contains("不会改用其他指标"));
        assertTrue(outOfStock.slots().isEmpty());

        QueryAgentOutcome negative = service.evaluate("有多少商品库存为负数？", "", Map.of(), tenant);
        assertEquals(QueryAgentOutcome.Status.PLAN, negative.status());
        assertEquals("report_stock_summary", negative.intent());
    }

    @Test
    void restockSkuCountCannotBeRelabelledAsStockSummary() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "report_stock_summary", null, null,
                        null, null, null, null, null)));

        QueryAgentOutcome restock = service.evaluate("最近需要补多少种类商品的货？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.UNSUPPORTED, restock.status());
        assertEquals("MISROUTED_RESTOCK_COUNT", restock.reasonCode());
        assertTrue(restock.message().contains("补货建议"));
    }

    @Test
    void explicitStockValueLimitIsRejectedInsteadOfSilentlyShowingTheFixedTopEight() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "report_stock_value", null, null,
                        null, null, null, null, null)));

        QueryAgentOutcome limited = service.evaluate("库存资金占用前五的商品是哪几个？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.UNSUPPORTED, limited.status());
        assertEquals("LIMIT_NOT_SUPPORTED", limited.reasonCode());
        assertTrue(limited.message().contains("固定展示前 8"));
        assertTrue(limited.slots().isEmpty());
        verify(planner, never()).plan(anyString(), any(), any(), any(), anyLong());

        QueryAgentOutcome fixed = service.evaluate("库存资金占用最高的商品有哪些？", "", Map.of(), tenant);
        assertEquals(QueryAgentOutcome.Status.PLAN, fixed.status());
        assertEquals("report_stock_value", fixed.intent());
    }

    @Test
    void stockQuantityRankingIsNotAnsweredWithTheStorewideStockSummary() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "report_stock_summary", null, null,
                        null, null, null, null, null)));

        QueryAgentOutcome ranking = service.evaluate(
                "现在库存数量最多的 10 个商品是什么？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.UNSUPPORTED, ranking.status());
        assertEquals("UNSUPPORTED_STOCK_RANKING", ranking.reasonCode());
        assertTrue(ranking.message().contains("库存排行"));
        assertTrue(ranking.slots().isEmpty());

        QueryAgentOutcome summary = service.evaluate("现在库存一共有多少件？", "", Map.of(), tenant);
        assertEquals(QueryAgentOutcome.Status.PLAN, summary.status());
        assertEquals("report_stock_summary", summary.intent());
    }

    @Test
    void deadStockUsesItsDocumentedDefaultInsteadOfAskingForAPeriod() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("clarify", "report_dead_stock", null, null,
                        null, null, null, null, "time")));

        QueryAgentOutcome outcome = service.evaluate("店里有哪些压了很久卖不动的货？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.PLAN, outcome.status());
        assertEquals("report_dead_stock", outcome.intent());
        assertTrue(outcome.slots().isEmpty(), "the report resolver supplies its documented 30-day default");
    }

    @Test
    void modelClarificationForTimeIsIgnoredWhenTheQuestionAlreadyNamesThePeriod() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("clarify", "report_aov", null, null,
                        null, null, null, null, "time")));

        QueryAgentOutcome outcome = service.evaluate("前天一共开了多少张单？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.PLAN, outcome.status());
        assertEquals("report_aov", outcome.intent());
        assertTrue(outcome.slots().isEmpty());
    }

    @Test
    void colloquialProductProfitRankingUsesTheRegisteredProfitCapability() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "report_top_product_profit", "2026-12-24", "2026-12-24",
                        null, null, null, "1", null)));

        QueryAgentOutcome outcome = service.evaluate("2026-12-24 哪款商品赚的钱最多？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.PLAN, outcome.status());
        assertEquals("report_top_product_profit", outcome.intent());
        verify(planner).plan(anyString(), any(), any(), eq(tenant), anyLong());
    }

    @Test
    void singularTopQuestionIsNotWidenedToTenByAModelLimitHint() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "report_top_product", "2026-12-24", "2026-12-24",
                        null, null, null, "10", null)));

        QueryAgentOutcome outcome = service.evaluate("what was the top product", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.PLAN, outcome.status());
        assertEquals("report_top_product", outcome.intent());
        assertEquals("1", outcome.slots().get("limit"));

        QueryAgentOutcome colloquial = service.evaluate(
                "2026-12-24 哪款啤酒卖得最火？", "", Map.of(), tenant);
        assertEquals(QueryAgentOutcome.Status.PLAN, colloquial.status());
        assertEquals("1", colloquial.slots().get("limit"));
    }

    @Test
    void allowlistScopesTheAgentBeforeAnyPlannerCall() {
        properties.setVendorIds(Set.of(55L));
        properties.setOutletIds(Set.of(87L));
        AiTenantContext otherOutlet = new AiTenantContext(55L, 88L, 1L, "test");
        AiTenantContext otherVendor = new AiTenantContext(56L, 87L, 1L, "test");

        assertEquals(QueryAgentOutcome.Status.NOT_APPLICABLE,
                service.evaluate("昨天销售额多少？", "", Map.of(), otherOutlet).status());
        assertEquals(QueryAgentOutcome.Status.NOT_APPLICABLE,
                service.evaluate("昨天销售额多少？", "", Map.of(), otherVendor).status());
        assertTrue(service.isActive(tenant));
        verifyNoInteractions(planner);
    }

    @Test
    void enabledButUnconfiguredPlannerFailsClosedInsteadOfUsingLegacyGuess() {
        when(planner.isConfigured()).thenReturn(false);

        QueryAgentOutcome outcome = service.evaluate("昨天销售额多少？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.UNAVAILABLE, outcome.status());
        assertEquals("PLANNER_NOT_CONFIGURED", outcome.reasonCode());
        assertTrue(outcome.message().contains("不会改用未经验证"));
        verify(planner, never()).plan(anyString(), any(), any(), any(), anyLong());
    }

    @Test
    void exhaustedRequestBudgetSkipsThePlanner() {
        long started = System.nanoTime() - 60_000_000_000L;

        QueryAgentOutcome outcome = service.evaluate(
                "昨天销售额多少？", "", Map.of(), tenant, started);

        assertEquals(QueryAgentOutcome.Status.UNAVAILABLE, outcome.status());
        assertEquals("TIME_BUDGET", outcome.reasonCode());
        verify(planner, never()).plan(anyString(), any(), any(), any(), anyLong());
    }

    @Test
    void retentionQuestionIsAnsweredFromSourceBackedKnowledgeWithoutThePlanner() {
        QueryAgentOutcome outcome = service.evaluate("销售数据存了多久的？2年么？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.ANSWER, outcome.status());
        assertEquals("data_policy_sales_history", outcome.reasonCode());
        assertTrue(outcome.message().contains("没有 2 年的保存上限"));
        assertTrue(outcome.message().contains("2010-01-01"));
        assertTrue(outcome.message().contains("90 天"));
        assertFalse(outcome.message().contains("暂时不可用"));
        verify(planner, never()).plan(anyString(), any(), any(), any(), anyLong());
    }

    @Test
    void plannerMaySelectARegisteredKnowledgeTopicButCannotAnswerByItself() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("answer", "data_policy_sales_history", null, null,
                        null, null, null, null, null)));

        QueryAgentOutcome outcome = service.evaluate("What does sales90d mean?", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.ANSWER, outcome.status());
        assertEquals("data_policy_sales_history", outcome.reasonCode());
        assertTrue(outcome.message().startsWith("No."));
        assertTrue(outcome.message().contains("2010-01-01"));
        verify(planner).plan(anyString(), any(), any(), eq(tenant), anyLong());

        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("answer", "invented_topic", null, null,
                        null, null, null, null, null)));
        QueryAgentOutcome unknown = service.evaluate("Tell me about the manager's favourite colour", "", Map.of(), tenant);
        assertEquals(QueryAgentOutcome.Status.NOT_APPLICABLE, unknown.status());
        assertTrue(unknown.message().isBlank());
    }

    @Test
    void vagueRecentPeriodIsClarifiedEvenWhenThePlannerSilentlyChoosesToday() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "report_top_product",
                        "2026-12-30", "2026-12-30", null, null, null, "1", null)));

        QueryAgentOutcome outcome = service.evaluate("最近销量最好的商品是什么？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.CLARIFY, outcome.status());
        assertEquals("time", outcome.reasonCode());
        assertEquals("report_top_product", outcome.intent());
        assertTrue(outcome.message().contains("时间段"));
        assertEquals("1", outcome.slots().get("limit"),
                "the singular limit survives the clarification so the follow-up stays focused");

        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "report_top_product",
                        "2026-12-23", "2026-12-29", null, null, null, "1", null)));
        QueryAgentOutcome explicit = service.evaluate("最近 7 天销量最好的商品是什么？", "", Map.of(), tenant);
        assertEquals(QueryAgentOutcome.Status.PLAN, explicit.status());
        assertEquals("report_top_product", explicit.intent());
        assertEquals(Map.of("from", "2026-12-23", "to", "2026-12-29", "limit", "1"), explicit.slots());
    }

    @Test
    void modelAskingForTimeIsNotOverriddenWhenTheQuestionOnlySaysRecently() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("clarify", "report_top_product",
                        "2026-12-30", "2026-12-30", null, null, null, "1", "time")));

        QueryAgentOutcome outcome = service.evaluate("最近销量最好的商品是什么？", "", Map.of(), tenant);

        assertEquals(QueryAgentOutcome.Status.CLARIFY, outcome.status());
        assertEquals("time", outcome.reasonCode());
        assertTrue(outcome.message().contains("时间段"),
                "'最近' alone is not a period and the clarification must survive");
    }

    @Test
    void clarifyWithoutCapabilityKeepsTheRankingQuestionAsContinuity() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("clarify", null,
                        null, null, null, null, null, null, "time")));

        QueryAgentOutcome outcome = service.evaluate("最近销量最好的商品", "report_sales",
                Map.of("from", "2026-12-29", "to", "2026-12-29"), tenant);

        assertEquals(QueryAgentOutcome.Status.CLARIFY, outcome.status());
        assertEquals("time", outcome.reasonCode());
        assertEquals("report_top_product", outcome.intent(),
                "continuity must follow the question asked, not the previous sales report");
        assertTrue(outcome.message().contains("时间段"));
    }

    @Test
    void rankingFollowUpWithoutItsOwnPeriodInheritsThePreviousResolvedPeriod() {
        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("clarify", null,
                        null, null, null, null, null, null, "time")));
        Map<String, String> previous = Map.of("from", "2026-12-29", "to", "2026-12-29");

        QueryAgentOutcome clarified = service.evaluate("那销量最好的商品是哪个", "report_sales",
                previous, tenant);

        assertEquals(QueryAgentOutcome.Status.PLAN, clarified.status());
        assertEquals("report_top_product", clarified.intent());
        assertEquals("2026-12-29", clarified.slots().get("from"));
        assertEquals("2026-12-29", clarified.slots().get("to"));

        when(planner.plan(anyString(), any(), any(), eq(tenant), anyLong())).thenReturn(Optional.of(
                new QueryAgentDecision("query", "report_top_product",
                        null, null, null, null, null, "5", null)));
        QueryAgentOutcome planned = service.evaluate("那销量最好的商品是哪个", "report_sales",
                previous, tenant);

        assertEquals(QueryAgentOutcome.Status.PLAN, planned.status());
        assertEquals("report_top_product", planned.intent());
        assertEquals("2026-12-29", planned.slots().get("from"));
        assertEquals("2026-12-29", planned.slots().get("to"));

        QueryAgentOutcome noPeriod = service.evaluate("那销量最好的商品是哪个", "report_sales",
                Map.of(), tenant);
        assertEquals(QueryAgentOutcome.Status.CLARIFY, noPeriod.status(),
                "without a prior resolved period the ranking still asks for one");
        assertEquals("report_top_product", noPeriod.intent());
    }

    @Test
    void rankingFollowUpWordingIsDetectedAsSingularWithoutAPeriod() {
        assertTrue(QueryAgentService.isTopRankingIntent("report_top_product"));
        assertTrue(QueryAgentService.isSingularTopQuestion("卖得最多的是哪个"));
        assertTrue(QueryAgentService.isSingularTopQuestion("那销量最好的商品是哪个"));
        assertTrue(QueryAgentService.isSingularTopQuestion("最好卖的是啥"));
        assertTrue(QueryAgentService.isSingularTopQuestion("哪个商品卖得最好"));
        assertTrue(QueryAgentService.isSingularTopQuestion("Which product sold the most?"));
        assertTrue(QueryAgentService.isSingularTopQuestion("昨天卖的最好的是？"));
        assertTrue(QueryAgentService.isSingularTopQuestion("昨天卖得最多的是？"));
        assertTrue(QueryAgentService.isSingularTopQuestion("昨天卖的比较好的是？"));
        assertTrue(QueryAgentService.isSingularTopQuestion("昨天卖得比较好的商品是哪个？"));
        assertFalse(QueryAgentService.isSingularTopQuestion("卖得最多的是哪些"));
    }
}
