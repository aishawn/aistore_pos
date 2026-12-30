package com.orithos.modules.ai.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.orithos.modules.ai.AiProperties;
import com.orithos.modules.ai.agent.QueryAgentOutcome;
import com.orithos.modules.ai.agent.QueryAgentPendingState;
import com.orithos.modules.ai.agent.QueryAgentService;
import com.orithos.modules.ai.configstore.AiIntent;
import com.orithos.modules.ai.configstore.IntentConfigService;
import com.orithos.modules.ai.configstore.IntentSanitizeService;
import com.orithos.modules.ai.customer.CustomerDirectoryService;
import com.orithos.modules.ai.gateway.AiGateway;
import com.orithos.modules.ai.gateway.AiTenantContext;
import com.orithos.modules.ai.routing.FastIntentRouter;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

class ClassifyQueryNodeQueryAgentTest {
    private static final String QUESTION = "昨天哪款啤酒卖爆了？";

    @Test
    void plannerCanCorrectALegacySemanticTemplateChoice() {
        Harness h = new Harness();
        when(h.fast.classify(any(), eq(QUESTION), eq(""), eq("")))
                .thenReturn(Optional.of(raw("report_top_product_revenue")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_top_product_revenue", "Revenue ranking",
                Map.of("category", "啤酒", "limit", "10"), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.evaluate(eq(QUESTION), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString()))
                .thenReturn(QueryAgentOutcome.plan("report_top_category",
                        Map.of("from", "2026-12-24", "to", "2026-12-24")));

        Map<String, Object> result = h.node.apply(state(QUESTION));

        assertEquals("report_top_category", result.get("intent"));
        assertEquals("query_agent", result.get("fast_path_id"));
        assertEquals("query_agent", result.get("route_source"));
        assertEquals(Map.of("from", "2026-12-24", "to", "2026-12-24"), result.get("slots"));
        assertEquals("", result.get("ui_route"));
        verify(h.agent).evaluate(eq(QUESTION), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString());
        verifyNoInteractions(h.chatClient, h.gateway);
    }

    @Test
    void notApplicableLeavesTheLegacySemanticResultUntouched() {
        Harness h = new Harness();
        when(h.fast.classify(any(), eq(QUESTION), eq(""), eq("")))
                .thenReturn(Optional.of(raw("report_top_product")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_top_product", "Product ranking",
                Map.of("category", "啤酒", "limit", "1"), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.evaluate(eq(QUESTION), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString()))
                .thenReturn(QueryAgentOutcome.notApplicable());

        Map<String, Object> result = h.node.apply(state(QUESTION));

        assertEquals("report_top_product", result.get("intent"));
        assertEquals("fast_intent_router", result.get("fast_path_id"));
        assertEquals("llm", result.get("route_source"));
        assertEquals("", result.get("ui_route"));
    }

    @Test
    void plannerUnavailableIsAnHonestQaOutcomeInsteadOfReplayingTheLegacyGuess() {
        Harness h = new Harness();
        when(h.fast.classify(any(), eq(QUESTION), eq(""), eq("")))
                .thenReturn(Optional.of(raw("report_top_product_revenue")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_top_product_revenue", "Revenue ranking",
                Map.of("category", "啤酒", "limit", "5"), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.evaluate(eq(QUESTION), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString()))
                .thenReturn(QueryAgentOutcome.unavailable(
                        "查询规划服务暂时不可用，不会改用未经验证的报表。", "TIMEOUT"));

        Map<String, Object> result = h.node.apply(state(QUESTION));

        assertEquals("qa", result.get("intent"));
        assertEquals("query_agent_unavailable", result.get("fast_path_id"));
        assertEquals("", result.get("ui_route"));
        assertEquals(Map.of(), result.get("slots"));
        assertTrue(String.valueOf(result.get("intent_summary")).contains("不会改用未经验证的报表"));
    }

    @Test
    void whenClassifierFailsAnActiveCanaryStillLetsThePlannerReviewTheQuestion() {
        Harness h = new Harness();
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.fast.classify(any(), eq(QUESTION), eq(""), eq(""))).thenReturn(Optional.empty());
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.evaluate(eq(QUESTION), eq(""), any(), any(AiTenantContext.class), anyLong(), eq("")))
                .thenReturn(QueryAgentOutcome.plan("report_top_product",
                        Map.of("from", "2026-12-24", "to", "2026-12-24")));

        Map<String, Object> result = h.node.apply(state(QUESTION));

        assertEquals("report_top_product", result.get("intent"));
        assertEquals("query_agent", result.get("fast_path_id"));
        assertEquals(Map.of("from", "2026-12-24", "to", "2026-12-24"), result.get("slots"));
        verifyNoInteractions(h.chatClient, h.gateway);
    }

    @Test
    void clarificationPreservesTheTentativeCapabilityForTheUsersNextAnswer() {
        Harness h = new Harness();
        String question = "按销售额排前五的商品是什么？";
        when(h.fast.classify(any(), eq(question), eq(""), eq("")))
                .thenReturn(Optional.of(raw("report_top_product_revenue")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_top_product_revenue", "Revenue ranking", Map.of(), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.evaluate(eq(question), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString()))
                .thenReturn(QueryAgentOutcome.clarify("要查哪个时间段？", "time",
                        "report_top_product_revenue", Map.of("limit", "5")));

        Map<String, Object> result = h.node.apply(state(question));

        assertEquals("qa", result.get("intent"));
        assertEquals("query_agent_clarify", result.get("fast_path_id"));
        assertEquals("report_top_product_revenue", result.get("continuity_intent"));
        assertEquals(Map.of("limit", "5", "pending_clarification", "time"), result.get("slots"));
    }

    @Test
    void pendingClarificationFilterGoesToThePlannerBeforeWineWorkflowCanStealIt() {
        Harness h = new Harness();
        String question = "那只看葡萄酒";
        long now = System.currentTimeMillis();
        QueryAgentPendingState pending = new QueryAgentPendingState(1, "report_top_product_revenue",
                "time", Map.of("limit", "5"), now, now + 600_000);
        OverAllState state = state(question);
        when(state.value("last_intent", String.class)).thenReturn(Optional.of("report_top_product_revenue"));
        when(state.value("query_agent_pending", QueryAgentPendingState.class))
                .thenReturn(Optional.of(pending));
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.evaluate(eq(question), eq("report_top_product_revenue"), any(),
                any(AiTenantContext.class), anyLong(), eq("report_top_product_revenue")))
                .thenReturn(QueryAgentOutcome.clarify("要查哪个时间段？", "time",
                        "report_top_product_revenue", Map.of("limit", "5", "category", "葡萄酒")));

        Map<String, Object> result = h.node.apply(state);

        assertEquals("qa", result.get("intent"));
        assertEquals("query_agent_clarify", result.get("fast_path_id"));
        assertEquals("report_top_product_revenue", result.get("continuity_intent"));
        assertEquals(Map.of("limit", "5", "category", "葡萄酒", "pending_clarification", "time"),
                result.get("slots"));
        verifyNoInteractions(h.fast, h.chatClient, h.gateway);
    }

    @Test
    void shadowObservesThePlannerWithoutChangingTheLegacyResponse() {
        Harness h = new Harness();
        when(h.fast.classify(any(), eq(QUESTION), eq(""), eq("")))
                .thenReturn(Optional.of(raw("report_top_product")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_top_product", "Product ranking",
                Map.of("category", "啤酒", "limit", "1"), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.isShadow()).thenReturn(true);
        when(h.agent.evaluate(eq(QUESTION), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString()))
                .thenReturn(QueryAgentOutcome.unsupported("不应覆盖", "CAPABILITY_NOT_REGISTERED"));

        Map<String, Object> result = h.node.apply(state(QUESTION));

        assertEquals("report_top_product", result.get("intent"));
        assertEquals("fast_intent_router", result.get("fast_path_id"));
        verify(h.agent).evaluate(eq(QUESTION), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString());
    }

    @Test
    void unsupportedOutcomeIsRenderedAsDeterministicQaWithNoRouteOrReportSlots() {
        Harness h = new Harness();
        String question = "哪个供应商供货最多？";
        when(h.fast.classify(any(), eq(question), eq(""), eq("")))
                .thenReturn(Optional.of(raw("report_adhoc")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_adhoc", "Adhoc", Map.of("route", "/admin"), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.evaluate(eq(question), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString()))
                .thenReturn(QueryAgentOutcome.unsupported(
                        "这个分析目前不在受支持的只读报表能力中。", "CAPABILITY_NOT_REGISTERED"));

        Map<String, Object> result = h.node.apply(state(question));

        assertEquals("qa", result.get("intent"));
        assertEquals("query_agent_unsupported", result.get("fast_path_id"));
        assertEquals("deterministic", result.get("route_source"));
        assertEquals(Map.of(), result.get("slots"));
        assertEquals("", result.get("ui_route"));
        assertTrue(String.valueOf(result.get("intent_summary")).contains("不在受支持"));
    }

    @Test
    void disabledAgentNeverAddsAPlannerCall() {
        Harness h = new Harness();
        when(h.fast.classify(any(), eq(QUESTION), eq(""), eq("")))
                .thenReturn(Optional.of(raw("report_top_product")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_top_product", "Product ranking", Map.of("limit", "1"), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(false);

        Map<String, Object> result = h.node.apply(state(QUESTION));

        assertEquals("fast_intent_router", result.get("fast_path_id"));
        verify(h.agent, never()).evaluate(anyString(), anyString(), any(), any(), anyLong(), anyString());
    }

    @Test
    void outOfStockQuestionIsNotSwallowedByTheCatalogueCountFastPath() {
        Harness h = new Harness();
        String question = "现在有多少种商品没库存？";
        when(h.fast.classify(any(), eq(question), eq(""), eq("")))
                .thenReturn(Optional.of(raw("product_count")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "product_count", "Product count", Map.of(), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.evaluate(eq(question), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString()))
                .thenReturn(QueryAgentOutcome.unsupported("该库存口径不在受支持能力中。", "CAPABILITY_NOT_REGISTERED"));

        Map<String, Object> result = h.node.apply(state(question));

        assertEquals("qa", result.get("intent"));
        assertEquals("query_agent_unsupported", result.get("fast_path_id"));
        assertEquals("", result.get("ui_route"));
        assertTrue(result.get("intent_summary").toString().contains("不在受支持"));
    }

    @Test
    void customerContactRequestUsesTheDirectoryWithoutCallingTheQueryAgent() {
        Harness h = new Harness();
        String question = "最近购买最多的用户的手机号";
        when(h.directory.tryAnswer(eq(question), any()))
                .thenReturn(Optional.of(new CustomerDirectoryService.Answer(
                        "最近 30 天购买笔数最多的客户：张三，手机号 0412 000 001。", "customer_directory")));

        Map<String, Object> result = h.node.apply(state(question));

        assertEquals("customer_directory", result.get("intent"));
        assertEquals("customer_directory", result.get("fast_path_id"));
        assertTrue(String.valueOf(result.get("intent_summary")).contains("手机号"));
        verify(h.agent, never()).evaluate(anyString(), anyString(), any(), any(), anyLong(), anyString());
        verifyNoInteractions(h.fast, h.chatClient, h.gateway);
    }

    @Test
    void unknownIsReviewedByPlannerAndLegacyResultSurvivesNotApplicable() {
        Harness h = new Harness();
        String question = "tell me a joke";
        when(h.fast.classify(any(), eq(question), eq(""), eq("")))
                .thenReturn(Optional.of(raw("unknown")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "unknown", "Unknown", Map.of(), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.evaluate(eq(question), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString()))
                .thenReturn(QueryAgentOutcome.notApplicable());

        Map<String, Object> result = h.node.apply(state(question));

        assertEquals("unknown", result.get("intent"));
        assertEquals("fast_intent_router", result.get("fast_path_id"));
        assertEquals("llm", result.get("route_source"));
        verify(h.agent).evaluate(eq(question), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString());
    }

    @Test
    void qaQuestionAnswerableFromSystemKnowledgeIsReturnedWithoutTheLegacyFallback() {
        Harness h = new Harness();
        String question = "销售数据存了多久的？2年么？";
        when(h.fast.classify(any(), eq(question), eq(""), eq("")))
                .thenReturn(Optional.of(raw("qa")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "qa", "Q&A", Map.of(), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(true);
        String message = "不是的，销售记录没有 2 年的保存上限。";
        when(h.agent.evaluate(eq(question), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString()))
                .thenReturn(QueryAgentOutcome.answer(message, "data_policy_sales_history"));

        Map<String, Object> result = h.node.apply(state(question));

        assertEquals("qa", result.get("intent"));
        assertEquals(message, result.get("intent_summary"));
        assertEquals("query_agent_answer", result.get("fast_path_id"));
        assertEquals("query_agent", result.get("route_source"));
        assertEquals("", result.get("ui_route"));
    }

    @Test
    void generalQuestionKeepsTheLegacyPathWhenThePlannerIsUnavailable() {
        Harness h = new Harness();
        String question = "tell me a joke";
        when(h.fast.classify(any(), eq(question), eq(""), eq("")))
                .thenReturn(Optional.of(raw("unknown")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "unknown", "Unknown", Map.of(), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.evaluate(eq(question), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString()))
                .thenReturn(QueryAgentOutcome.unavailable("查询规划服务暂时不可用。", "TIMEOUT"));

        Map<String, Object> result = h.node.apply(state(question));

        assertEquals("unknown", result.get("intent"));
        assertEquals("fast_intent_router", result.get("fast_path_id"));
        assertEquals("llm", result.get("route_source"));
        assertEquals("Unknown", result.get("intent_summary"));
    }

    @Test
    void semanticProductSearchHintWithoutPageRouteIsAnsweredByGroundedResponse() {
        Harness h = new Harness();
        String question = "Maltesers 多少钱?";
        when(h.fast.classify(any(), eq(question), eq(""), eq("")))
                .thenReturn(Optional.of(raw("search_product")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "search_product", "Search product", Map.of("query", "Maltesers"), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.evaluate(eq(question), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString()))
                .thenReturn(QueryAgentOutcome.notApplicable());

        Map<String, Object> result = h.node.apply(state(question));

        assertEquals("qa", result.get("intent"));
        assertEquals("Search product", result.get("intent_summary"));
        assertEquals("fast_intent_router", result.get("fast_path_id"));
        assertEquals("llm", result.get("route_source"));
        assertEquals("", result.get("ui_route"));
    }

    @Test
    void semanticCatalogueCountHintWithoutPageRouteIsAnsweredByGroundedResponse() {
        Harness h = new Harness();
        String question = "How many are there?";
        when(h.fast.classify(any(), eq(question), eq(""), eq("")))
                .thenReturn(Optional.of(raw("product_count")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "product_count", "Product catalogue count", Map.of(), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.evaluate(eq(question), anyString(), any(), any(AiTenantContext.class), anyLong(), anyString()))
                .thenReturn(QueryAgentOutcome.notApplicable());

        Map<String, Object> result = h.node.apply(state(question));

        assertEquals("qa", result.get("intent"));
        assertEquals("fast_intent_router", result.get("fast_path_id"));
        assertEquals("llm", result.get("route_source"));
    }

    @Test
    void rankingFollowUpReusesTheResolvedPeriodInsteadOfAskingForItAgain() {
        Harness h = new Harness();
        String question = "卖得最多的是哪个";
        when(h.fast.classify(any(), eq(question), eq(""), eq("")))
                .thenReturn(Optional.of(raw("report_top_product")));
        when(h.config.getSnapshot()).thenReturn(snapshot());
        when(h.sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_top_product", "Product ranking", Map.of(), "", "", "", ""));
        when(h.agent.isActive(any())).thenReturn(true);
        when(h.agent.evaluate(eq(question), eq("report_top_product"), any(),
                any(AiTenantContext.class), anyLong(), eq("report_qty")))
                .thenReturn(QueryAgentOutcome.notApplicable());
        OverAllState state = state(question);
        when(state.value("last_intent", String.class)).thenReturn(Optional.of("report_qty"));
        when(state.value("last_slots")).thenReturn(Optional.of(Map.of(
                "from", "2026-12-29", "to", "2026-12-29", "days", "1")));

        Map<String, Object> result = h.node.apply(state);

        assertEquals("report_top_product", result.get("intent"));
        assertEquals("fast_intent_router", result.get("fast_path_id"));
        Map<?, ?> slots = (Map<?, ?>) result.get("slots");
        assertEquals("2026-12-29", slots.get("from"));
        assertEquals("2026-12-29", slots.get("to"));
        assertEquals("1", slots.get("limit"));
    }

    private static class Harness {
        final ChatClient chatClient = mock(ChatClient.class);
        final IntentConfigService config = mock(IntentConfigService.class);
        final IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        final AiProperties properties = mock(AiProperties.class);
        final AiGateway gateway = mock(AiGateway.class);
        final FastIntentRouter fast = mock(FastIntentRouter.class);
        final QueryAgentService agent = mock(QueryAgentService.class);
        final CustomerDirectoryService directory = mock(CustomerDirectoryService.class);
        final ClassifyQueryNode node;

        Harness() {
            when(fast.isConfigured()).thenReturn(true);
            when(directory.tryAnswer(anyString(), any())).thenReturn(Optional.empty());
            node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                    null, null, null, null, null, gateway, fast, agent, directory);
        }
    }

    private static OverAllState state(String question) {
        OverAllState state = mock(OverAllState.class);
        when(state.value("question", String.class)).thenReturn(Optional.of(question));
        when(state.value("vendor_id", Number.class)).thenReturn(Optional.of(55L));
        when(state.value("user_id", Number.class)).thenReturn(Optional.of(1L));
        when(state.value("outlet_id", Number.class)).thenReturn(Optional.of(87L));
        return state;
    }

    private static IntentSanitizeService.RawIntent raw(String intent) {
        return new IntentSanitizeService.RawIntent(intent, null, null, null, null, null, null,
                null, null, null, null, null, null, "1");
    }

    private static IntentConfigService.Snapshot snapshot() {
        List<AiIntent> intents = List.of(intent("report_top_product"), intent("report_top_product_revenue"),
                intent("report_top_category"), intent("report_adhoc"), intent("unknown"));
        Map<String, AiIntent> byCode = new java.util.LinkedHashMap<>();
        for (AiIntent intent : intents) byCode.put(intent.getCode(), intent);
        return new IntentConfigService.Snapshot(true, intents, byCode, List.of(), Map.of(), Map.of(), Map.of(), List.of());
    }

    private static AiIntent intent(String code) {
        AiIntent intent = new AiIntent();
        intent.setCode(code);
        intent.setName(code);
        intent.setEnabled(true);
        return intent;
    }
}
