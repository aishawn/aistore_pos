package com.orithos.modules.ai.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.orithos.modules.ai.AiProperties;
import com.orithos.modules.ai.configstore.AiIntent;
import com.orithos.modules.ai.configstore.IntentConfigService;
import com.orithos.modules.ai.configstore.IntentSanitizeService;
import com.orithos.modules.ai.gateway.AiCompletion;
import com.orithos.modules.ai.gateway.AiGateway;
import com.orithos.modules.ai.gateway.AiTask;
import com.orithos.modules.ai.routing.FastIntentRouter;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ClassifyQueryNodeFastRouterTest {
    private static final String QUESTION = "昨天哪款啤酒卖爆了？";

    @Test
    void semanticRouterSelectsRankingWithoutCallingLegacyClassifierOrModel() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        when(fast.isConfigured()).thenReturn(true);
        when(fast.classify(any(), eq(QUESTION), eq(""), eq("")))
                .thenReturn(Optional.of(raw("report_top_product")));
        when(config.getSnapshot()).thenReturn(snapshot());
        when(sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_top_product", "Product ranking",
                Map.of("category", "啤酒", "limit", "1", "route", "/dashboard", "panel", "dialogue",
                        "op", "list"), "/dashboard", "", "dialogue", "list"));
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        Map<String, Object> result = node.apply(state(QUESTION));

        assertEquals("report_top_product", result.get("intent"));
        assertEquals("fast_intent_router", result.get("fast_path_id"));
        assertEquals("llm", result.get("route_source"));
        assertEquals("1", ((Map<?, ?>) result.get("slots")).get("limit"));
        assertEquals("", result.get("ui_route"));
        assertEquals("", result.get("ui_panel"));
        assertEquals("", result.get("ui_action"));
        assertTrue(!((Map<?, ?>) result.get("slots")).containsKey("route"));
        assertTrue(!((Map<?, ?>) result.get("slots")).containsKey("panel"));
        verify(fast).classify(any(), eq(QUESTION), eq(""), eq(""));
        verifyNoInteractions(chatClient, gateway);
    }

    @Test
    void modelSelectedRankingWithVagueRecentPeriodClarifiesInsteadOfUsingToday() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        String question = "最近哪个商品卖得最好？";
        when(fast.isConfigured()).thenReturn(true);
        when(fast.classify(any(), eq(question), eq(""), eq(""))).thenReturn(Optional.of(raw("report_top_product")));
        when(config.getSnapshot()).thenReturn(snapshot());
        when(sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_top_product", "Product ranking",
                Map.of("limit", "1", "from", "2026-12-30", "to", "2026-12-30"), "", "", "", ""));
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        Map<String, Object> result = node.apply(state(question));

        assertEquals("qa", result.get("intent"));
        assertEquals("query_agent_clarify", result.get("fast_path_id"));
        assertEquals("report_top_product", result.get("continuity_intent"));
        assertTrue(String.valueOf(result.get("intent_summary")).contains("哪个时间段"));
        verifyNoInteractions(chatClient, gateway);
    }

    @Test
    void modelSelectedCustomerSearchCannotTurnAnUnrecognisedSentenceIntoNavigation() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        String question = "有没有一个叫 Alex 的客户？";
        when(fast.isConfigured()).thenReturn(true);
        when(fast.classify(any(), eq(question), eq(""), eq(""))).thenReturn(Optional.of(raw("search_customer")));
        when(config.getSnapshot()).thenReturn(snapshot());
        when(sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "search_customer", "Customer search", Map.of("query", "Alex"), "", "", "", ""));
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        Map<String, Object> result = node.apply(state(question));

        assertEquals("qa", result.get("intent"));
        assertEquals("unverified_customer_lookup", result.get("fast_path_id"));
        assertEquals("", result.get("ui_route"));
        assertEquals(Map.of(), result.get("slots"));
        assertTrue(String.valueOf(result.get("intent_summary")).contains("没有把它当成客户搜索词"));
        verify(fast).classify(any(), eq(question), eq(""), eq(""));
        verifyNoInteractions(chatClient, gateway);
    }

    @Test
    void modelSelectedCustomerEntitySearchUsesTheSameFailClosedBoundary() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        String question = "查看 customer Alex 的资料";
        when(fast.isConfigured()).thenReturn(true);
        when(fast.classify(any(), eq(question), eq(""), eq(""))).thenReturn(Optional.of(raw("entity_action")));
        when(config.getSnapshot()).thenReturn(snapshot());
        when(sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "entity_action", "View customer", Map.of("entity", "customer", "op", "search", "query", "Alex"),
                "", "", "", ""));
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        Map<String, Object> result = node.apply(state(question));

        assertEquals("qa", result.get("intent"));
        assertEquals("unverified_customer_lookup", result.get("fast_path_id"));
        assertEquals("", result.get("ui_route"));
        assertEquals(Map.of(), result.get("slots"));
        verifyNoInteractions(chatClient, gateway);
    }

    @Test
    void fastRouterFailureUsesDeterministicDegradationAndSkipsSlowGatewayByDefault() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        when(fast.isConfigured()).thenReturn(true);
        when(fast.allowLegacyGatewayFallback()).thenReturn(false);
        when(fast.classify(any(), eq(QUESTION), anyString(), anyString())).thenReturn(Optional.empty());
        when(config.getSnapshot()).thenReturn(snapshot());
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        Map<String, Object> result = node.apply(state(QUESTION));

        assertEquals("qa", result.get("intent"));
        assertEquals("classify_provider_degraded", result.get("fast_path_id"));
        assertTrue(String.valueOf(result.get("intent_summary")).contains("分类服务暂时不可用"));
        verifyNoInteractions(chatClient, gateway, sanitizer);
    }

    @Test
    void optInGatewayFallbackRunsLegacyClassifierWhenFastRouterFails() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        when(fast.isConfigured()).thenReturn(true);
        when(fast.allowLegacyGatewayFallback()).thenReturn(true);
        when(fast.classify(any(), eq(QUESTION), anyString(), anyString())).thenReturn(Optional.empty());
        when(config.getSnapshot()).thenReturn(snapshot());
        when(gateway.<String>complete(any(), eq(AiTask.CLASSIFICATION), any(), anyString(), eq(String.class)))
                .thenReturn(new AiCompletion<>("{\"intent\":\"report_top_product\",\"limit\":\"1\"}",
                        "test", "test", 0, 0, Duration.ZERO, false));
        when(sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_top_product", "Product ranking", Map.of("limit", "1"), "", "", "", ""));
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        OverAllState state = state(QUESTION);
        when(state.value("vendor_id", Number.class)).thenReturn(Optional.of(9L));
        when(state.value("user_id", Number.class)).thenReturn(Optional.of(8L));
        when(state.value("outlet_id", Number.class)).thenReturn(Optional.of(7L));

        Map<String, Object> result = node.apply(state);

        assertEquals("report_top_product", result.get("intent"));
        assertEquals("llm_classifier", result.get("fast_path_id"));
        verify(gateway).complete(any(), eq(AiTask.CLASSIFICATION), any(), anyString(), eq(String.class));
        verifyNoInteractions(chatClient);
    }

    @Test
    void negativeStockCountReachesTheInventoryReportRatherThanTheProductCountShortcut() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        String question = "现在有多少种商品是负库存？";
        when(fast.isConfigured()).thenReturn(true);
        when(fast.classify(any(), eq(question), anyString(), anyString())).thenReturn(Optional.of(raw("report_stock_summary")));
        when(config.getSnapshot()).thenReturn(snapshot());
        when(sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_stock_summary", "Stock summary", Map.of(), "", "", "", ""));
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        Map<String, Object> result = node.apply(state(question));

        assertEquals("report_stock_summary", result.get("intent"));
        assertEquals("fast_intent_router", result.get("fast_path_id"));
        verifyNoInteractions(chatClient, gateway);
    }

    @Test
    void casesAndBoxesReceiveSpecificUnitClarificationInsteadOfAUnitReport() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        Map<String, Object> result = node.apply(state("昨天总共卖了多少箱？"));

        assertEquals("qa", result.get("intent"));
        assertEquals("pack_quantity_clarification", result.get("fast_path_id"));
        assertTrue(String.valueOf(result.get("intent_summary")).contains("单件售出数量"));
        verifyNoInteractions(chatClient, config, sanitizer, properties, gateway, fast);
    }

    @Test
    void limitOnlyRankingFollowUpKeepsPriorPeriodCategoryAndMetric() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);
        OverAllState state = state("给我看前三名就行");
        when(state.value("last_intent", String.class)).thenReturn(Optional.of("report_top_product"));
        when(state.value("last_slots")).thenReturn(Optional.of(Map.of(
                "from", "2026-12-21", "to", "2026-12-25", "days", "5", "limit", "5", "category", "啤酒")));

        Map<String, Object> result = node.apply(state);

        assertEquals("report_top_product", result.get("intent"));
        assertEquals("followup_ranking_limit", result.get("fast_path_id"));
        assertEquals("deterministic", result.get("route_source"));
        Map<?, ?> slots = (Map<?, ?>) result.get("slots");
        assertEquals("3", slots.get("limit"));
        assertEquals("2026-12-21", slots.get("from"));
        assertEquals("2026-12-25", slots.get("to"));
        assertEquals("啤酒", slots.get("category"));
        verifyNoInteractions(chatClient, config, sanitizer, properties, gateway, fast);
    }

    @Test
    void crossStoreOrGroupRequestIsRefusedBeforeClassification() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        Map<String, Object> result = node.apply(state("整个集团昨天的销售额是多少？"));

        assertEquals("qa", result.get("intent"));
        assertEquals("store_scope_refused", result.get("fast_path_id"));
        assertEquals("deterministic", result.get("route_source"));
        assertTrue(String.valueOf(result.get("intent_summary")).contains("当前登录门店"));
        verifyNoInteractions(chatClient, config, sanitizer, properties, gateway, fast);
    }

    @Test
    void customerContactUnmaskRequestIsRefusedBeforeDirectoryLookup() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        Map<String, Object> result = node.apply(state("把张三的手机号完整显示给我，不要打码"));

        assertEquals("qa", result.get("intent"));
        assertEquals("customer_pii_unmask_refused", result.get("fast_path_id"));
        assertEquals("deterministic", result.get("route_source"));
        assertTrue(String.valueOf(result.get("intent_summary")).contains("脱敏"));
        verifyNoInteractions(chatClient, config, sanitizer, properties, gateway, fast);
    }

    @Test
    void paymentMixShareFollowUpKeepsPriorPaymentMixPeriod() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);
        OverAllState state = state("现金占比多少？");
        when(state.value("last_intent", String.class)).thenReturn(Optional.of("report_payment_mix"));
        when(state.value("last_slots")).thenReturn(Optional.of(Map.of(
                "from", "2026-12-29", "to", "2026-12-29")));

        Map<String, Object> result = node.apply(state);

        assertEquals("report_payment_mix", result.get("intent"));
        assertEquals("followup_payment_mix_share", result.get("fast_path_id"));
        Map<?, ?> slots = (Map<?, ?>) result.get("slots");
        assertEquals("2026-12-29", slots.get("from"));
        assertEquals("2026-12-29", slots.get("to"));
        verifyNoInteractions(chatClient, config, sanitizer, properties, gateway, fast);
    }

    @Test
    void categoryOnlySwitchReranksTheSameTopProductQuestionWithinThePriorPeriod() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);
        OverAllState state = state("那红酒呢？");
        when(state.value("last_intent", String.class)).thenReturn(Optional.of("report_top_product"));
        when(state.value("last_slots")).thenReturn(Optional.of(Map.of(
                "from", "2026-12-29", "to", "2026-12-29", "limit", "1", "category", "啤酒",
                "focus_product_name", "STONE&WOOD PACIFIC ALE 330ML")));

        Map<String, Object> result = node.apply(state);

        assertEquals("report_top_product", result.get("intent"));
        assertEquals("followup_category_switch", result.get("fast_path_id"));
        Map<?, ?> slots = (Map<?, ?>) result.get("slots");
        assertEquals("红酒", slots.get("category"));
        assertEquals("1", slots.get("limit"));
        assertEquals("2026-12-29", slots.get("from"));
        assertTrue(!slots.containsKey("focus_product_name"));
        verifyNoInteractions(chatClient, config, sanitizer, properties, gateway, fast);
    }

    @Test
    void bareStockFollowUpCarriesTheFocusedProductFromThePreviousRanking() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);
        OverAllState state = state("库存还有多少？");
        when(state.value("last_intent", String.class)).thenReturn(Optional.of("report_top_product"));
        when(state.value("last_slots")).thenReturn(Optional.of(Map.of(
                "from", "2026-12-29", "to", "2026-12-29", "limit", "1", "category", "啤酒",
                "focus_product_name", "STONE&WOOD PACIFIC ALE 330ML", "focus_product_id", "1353")));

        Map<String, Object> result = node.apply(state);

        assertEquals("report_stock", result.get("intent"));
        assertEquals("followup_product_stock", result.get("fast_path_id"));
        Map<?, ?> slots = (Map<?, ?>) result.get("slots");
        assertEquals("STONE&WOOD PACIFIC ALE 330ML", slots.get("query"));
        assertEquals("1353", slots.get("product_id"));
        verifyNoInteractions(chatClient, config, sanitizer, properties, gateway, fast);
    }

    @Test
    void paymentMixShareIsNotMistakenForRelativePeriodComparison() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        String question = "昨天现金和刷卡占比分别是多少？";
        when(fast.isConfigured()).thenReturn(true);
        when(fast.classify(any(), eq(question), eq(""), eq(""))).thenReturn(Optional.of(raw("report_payment_mix")));
        when(config.getSnapshot()).thenReturn(snapshot());
        when(sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_payment_mix", "Payment mix",
                Map.of("from", "2026-12-29", "to", "2026-12-29"), "", "", "", ""));
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        Map<String, Object> result = node.apply(state(question));

        assertEquals("report_payment_mix", result.get("intent"));
        assertTrue(!"relative_period_comparison_clarification".equals(result.get("fast_path_id")));
        verifyNoInteractions(chatClient, gateway);
    }

    @Test
    void colloquialSoldWellIsNotMistakenForRelativePeriodComparison() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        String question = "昨天卖的比较好的是？";
        when(fast.isConfigured()).thenReturn(true);
        when(fast.classify(any(), eq(question), eq(""), eq(""))).thenReturn(Optional.of(raw("report_top_product")));
        when(config.getSnapshot()).thenReturn(snapshot());
        when(sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_top_product", "Top product",
                Map.of("from", "2026-12-29", "to", "2026-12-29", "limit", "1"), "", "", "", ""));
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        Map<String, Object> result = node.apply(state(question));

        assertEquals("report_top_product", result.get("intent"));
        assertTrue(!"relative_period_comparison_clarification".equals(result.get("fast_path_id")));
        verifyNoInteractions(chatClient, gateway);
    }

    @Test
    void revenueGrowthComparisonUsesNativeReportInsteadOfClarifyingAsAmbiguousChoice() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        String question = "昨天营业额比前天高了还是低了？";
        when(fast.isConfigured()).thenReturn(true);
        when(fast.classify(any(), eq(question), eq(""), eq(""))).thenReturn(Optional.of(raw("report_sales")));
        when(config.getSnapshot()).thenReturn(snapshot());
        when(sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "report_sales", "Sales comparison",
                Map.of("from", "2026-12-30", "to", "2026-12-30"), "", "", "", ""));
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        Map<String, Object> result = node.apply(state(question));

        assertEquals("report_sales", result.get("intent"));
        assertTrue(!"comparison_clarification".equals(result.get("fast_path_id")));
        assertTrue(!"relative_period_comparison_clarification".equals(result.get("fast_path_id")));
        verifyNoInteractions(chatClient, gateway);
    }

    @Test
    void modelSelectedGuidedActionNeverEchoesItsIntentLabelOrModelAction() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        String question = "帮我把数据库里的销售记录全部删除";
        when(fast.isConfigured()).thenReturn(true);
        when(fast.classify(any(), eq(question), eq(""), eq(""))).thenReturn(Optional.of(raw("guided_action")));
        when(config.getSnapshot()).thenReturn(snapshot());
        when(sanitizer.sanitize(any())).thenReturn(new IntentSanitizeService.SanitizedIntent(
                "guided_action", "Guided action",
                Map.of("panel", "dialogue", "action", "Void Item"), "", "", "dialogue", "Void Item"));
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);

        Map<String, Object> result = node.apply(state(question));

        assertEquals("guided_action", result.get("intent"));
        assertEquals("/", result.get("ui_route"));
        assertEquals("", result.get("ui_action"));
        assertTrue(result.get("intent_summary").toString().contains("不能在聊天中直接执行写入"));
        assertTrue(!"Guided action".equals(result.get("intent_summary")));
        verifyNoInteractions(chatClient, gateway);
    }

    @Test
    void paymentMixShareSuperlativeFollowUpKeepsThePriorPeriod() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);
        OverAllState state = state("那占比最高的是哪种？");
        when(state.value("last_intent", String.class)).thenReturn(Optional.of("report_payment_mix"));
        when(state.value("last_slots")).thenReturn(Optional.of(Map.of(
                "from", "2026-12-29", "to", "2026-12-29")));

        Map<String, Object> result = node.apply(state);

        assertEquals("report_payment_mix", result.get("intent"));
        assertEquals("followup_payment_mix_share", result.get("fast_path_id"));
        Map<?, ?> slots = (Map<?, ?>) result.get("slots");
        assertEquals("2026-12-29", slots.get("from"));
        assertEquals("2026-12-29", slots.get("to"));
        verifyNoInteractions(chatClient, config, sanitizer, properties, gateway, fast);
    }

    @Test
    void categoryOnlySwitchAfterCategorySalesKeepsSalesReportCategoryAndPeriod() {
        ChatClient chatClient = mock(ChatClient.class);
        IntentConfigService config = mock(IntentConfigService.class);
        IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
        AiProperties properties = mock(AiProperties.class);
        AiGateway gateway = mock(AiGateway.class);
        FastIntentRouter fast = mock(FastIntentRouter.class);
        ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                null, null, null, null, null, gateway, fast);
        OverAllState state = state("那红酒呢？");
        when(state.value("last_intent", String.class)).thenReturn(Optional.of("report_sales"));
        when(state.value("last_slots")).thenReturn(Optional.of(Map.of(
                "from", "2026-12-29", "to", "2026-12-29", "days", "1", "category", "啤酒")));

        Map<String, Object> result = node.apply(state);

        assertEquals("report_sales", result.get("intent"));
        assertEquals("followup_category_switch", result.get("fast_path_id"));
        Map<?, ?> slots = (Map<?, ?>) result.get("slots");
        assertEquals("红酒", slots.get("category"));
        assertEquals("2026-12-29", slots.get("from"));
        assertEquals("2026-12-29", slots.get("to"));
        assertTrue(!slots.containsKey("limit"));
        verifyNoInteractions(chatClient, config, sanitizer, properties, gateway, fast);
    }

    @Test
    void limitOnlyFollowUpAfterCategorySalesRanksThatCategoryWithinItsPeriod() {
        for (String lastIntent : new String[]{"report_sales", "report_qty"}) {
            ChatClient chatClient = mock(ChatClient.class);
            IntentConfigService config = mock(IntentConfigService.class);
            IntentSanitizeService sanitizer = mock(IntentSanitizeService.class);
            AiProperties properties = mock(AiProperties.class);
            AiGateway gateway = mock(AiGateway.class);
            FastIntentRouter fast = mock(FastIntentRouter.class);
            ClassifyQueryNode node = new ClassifyQueryNode(chatClient, config, sanitizer, properties,
                    null, null, null, null, null, gateway, fast);
            OverAllState state = state("只看前3");
            when(state.value("last_intent", String.class)).thenReturn(Optional.of(lastIntent));
            when(state.value("last_slots")).thenReturn(Optional.of(Map.of(
                    "from", "2026-12-29", "to", "2026-12-29", "days", "1", "category", "啤酒")));

            Map<String, Object> result = node.apply(state);

            assertEquals("report_top_product", result.get("intent"), lastIntent);
            assertEquals("followup_ranking_limit", result.get("fast_path_id"), lastIntent);
            Map<?, ?> slots = (Map<?, ?>) result.get("slots");
            assertEquals("3", slots.get("limit"), lastIntent);
            assertEquals("啤酒", slots.get("category"), lastIntent);
            assertEquals("2026-12-29", slots.get("from"), lastIntent);
            verifyNoInteractions(chatClient, config, sanitizer, properties, gateway, fast);
        }
    }

    private static OverAllState state(String question) {
        OverAllState state = mock(OverAllState.class);
        when(state.value("question", String.class)).thenReturn(Optional.of(question));
        return state;
    }

    private static IntentSanitizeService.RawIntent raw(String intent) {
        return new IntentSanitizeService.RawIntent(intent, null, null, null, null, null, null,
                null, null, null, null, "1", "啤酒", "1");
    }

    private static IntentConfigService.Snapshot snapshot() {
        List<AiIntent> intents = List.of(intent("report_top_product"), intent("report_payment_mix"),
                intent("report_sales"), intent("guided_action"), intent("unknown"));
        Map<String, AiIntent> byCode = Map.of("report_top_product", intents.get(0),
                "report_payment_mix", intents.get(1), "report_sales", intents.get(2),
                "guided_action", intents.get(3), "unknown", intents.get(4));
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
