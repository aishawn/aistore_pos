package com.orithos.modules.ai.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.modules.ai.gateway.AiCompletion;
import com.orithos.modules.ai.gateway.AiGateway;
import com.orithos.modules.ai.gateway.AiGatewayPolicy;
import com.orithos.modules.ai.gateway.AiTask;
import com.orithos.modules.ai.gateway.AiTenantContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GatewayQueryAgentPlannerTest {
    private static final AiTenantContext TENANT = new AiTenantContext(55L, 87L, 1L, "test");

    @Test
    void promptCarriesCapabilityManifestAndOnlySafePreviousSlots() {
        ObjectMapper mapper = new ObjectMapper();
        CapabilityRegistry registry = new CapabilityRegistry();
        GatewayQueryAgentPlanner planner = new GatewayQueryAgentPlanner(mock(AiGateway.class), registry, mapper);

        String prompt = planner.prompt("昨天哪款啤酒卖得最好？", "report_top_product",
                Map.of("category", "啤酒", "limit", "5", "route", "/admin", "product_id", "123"));

        assertTrue(prompt.contains("report_sales："));
        assertTrue(prompt.contains("report_top_product_revenue："));
        assertTrue(prompt.contains("不是按售出件数排名"));
        assertTrue(prompt.contains("不能用于"));
        assertTrue(prompt.contains("最新问题：\n昨天哪款啤酒卖得最好？"));
        assertTrue(prompt.contains("\"capability\":\"report_top_product\""));
        assertTrue(prompt.contains("啤酒"));
        assertTrue(prompt.contains("\"limit\":\"5\""));
        assertFalse(prompt.contains("/admin"));
        assertTrue(prompt.length() < 5000, "prompt length=" + prompt.length());
        // The real gateway applies this validator to every prompt.
        assertNotNull(AiGatewayPolicy.validateInput(prompt, 12_000));
    }

    @Test
    void previousStateIsNotInjectedForNonCapabilityOrEmptyState() {
        GatewayQueryAgentPlanner planner =
                new GatewayQueryAgentPlanner(mock(AiGateway.class), new CapabilityRegistry(), new ObjectMapper());

        String prompt = planner.prompt("打开商品页面", "navigate", Map.of("route", "/products"));

        assertFalse(prompt.contains("上一轮已校验的报告上下文"));
        assertFalse(prompt.contains("/products"));
    }

    @Test
    void gatewayIsCalledWithAgentPlanTaskAndDecisionIsReturned() {
        AiGateway gateway = mock(AiGateway.class);
        GatewayQueryAgentPlanner planner =
                new GatewayQueryAgentPlanner(gateway, new CapabilityRegistry(), new ObjectMapper());
        QueryAgentDecision decision = new QueryAgentDecision(
                "query", "report_top_product", "2026-12-24", "2026-12-24",
                "啤酒", null, null, "5", null);
        when(gateway.<QueryAgentDecision>complete(
                eq(TENANT), eq(AiTask.AGENT_PLAN), eq(GatewayQueryAgentPlanner.PROMPT),
                anyString(), eq(QueryAgentDecision.class)))
                .thenReturn(new AiCompletion<>(decision, "test", "test-model", 10, 5, Duration.ZERO, false));

        Optional<QueryAgentDecision> result = planner.plan("昨天啤酒前五", "", Map.of(), TENANT);

        assertTrue(result.isPresent());
        assertEquals(decision, result.get());
        ArgumentCaptor<String> input = ArgumentCaptor.forClass(String.class);
        verify(gateway).complete(eq(TENANT), eq(AiTask.AGENT_PLAN), eq(GatewayQueryAgentPlanner.PROMPT),
                input.capture(), eq(QueryAgentDecision.class));
        assertTrue(input.getValue().contains("昨天啤酒前五"));
        assertTrue(input.getValue().contains("report_top_product_revenue"));
    }

    @Test
    void providerFailureReturnsEmptyForExistingPathInsteadOfThrowing() {
        AiGateway gateway = mock(AiGateway.class);
        when(gateway.<QueryAgentDecision>complete(
                eq(TENANT), eq(AiTask.AGENT_PLAN), eq(GatewayQueryAgentPlanner.PROMPT),
                anyString(), eq(QueryAgentDecision.class)))
                .thenThrow(new IllegalStateException("provider unavailable"));
        GatewayQueryAgentPlanner planner =
                new GatewayQueryAgentPlanner(gateway, new CapabilityRegistry(), new ObjectMapper());

        Optional<QueryAgentDecision> result = planner.plan("昨天销售额多少？", "", Map.of(), TENANT);

        assertTrue(result.isEmpty());
    }

    @Test
    void missingTenantNeverCallsTheGateway() {
        AiGateway gateway = mock(AiGateway.class);
        GatewayQueryAgentPlanner planner =
                new GatewayQueryAgentPlanner(gateway, new CapabilityRegistry(), new ObjectMapper());

        assertTrue(planner.plan("昨天销售额多少？", "", Map.of(), null).isEmpty());
        verify(gateway, never()).complete(any(), any(), any(), anyString(), eq(QueryAgentDecision.class));
    }
}
