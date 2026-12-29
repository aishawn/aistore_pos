package com.orithos.modules.ai.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.modules.ai.gateway.AiTenantContext;
import com.orithos.modules.ai.routing.FastIntentProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OpenRouterQueryAgentPlannerTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final AiTenantContext TENANT = new AiTenantContext(55L, 87L, 1L, "test");

    static FastIntentProperties properties(String baseUrl, String model) {
        FastIntentProperties properties = new FastIntentProperties();
        properties.setEnabled(true);
        properties.setApiKey("test-key");
        properties.setBaseUrl(baseUrl);
        properties.setModel(model);
        properties.setTimeoutMs(2500);
        return properties;
    }

    @Test
    void promptCarriesCapabilityManifestAndOnlySafePreviousSlots() {
        OpenRouterQueryAgentPlanner planner = new OpenRouterQueryAgentPlanner(
                properties("https://openrouter.ai/api", "qwen/qwen4-35b-a3b"),
                new CapabilityRegistry(), JSON);

        String prompt = planner.prompt("昨天哪款啤酒卖得最好？", "report_top_product",
                Map.of("category", "啤酒", "limit", "5", "route", "/admin", "product_id", "123"));

        assertTrue(prompt.contains("report_sales："));
        assertTrue(prompt.contains("report_top_product_revenue："));
        assertTrue(prompt.contains("不是按售出件数排名"));
        assertTrue(prompt.contains("最新问题：\n昨天哪款啤酒卖得最好？"));
        assertTrue(prompt.contains("\"capability\":\"report_top_product\""));
        assertTrue(prompt.contains("啤酒"));
        assertTrue(prompt.contains("\"limit\":\"5\""));
        assertTrue(prompt.contains("data_policy_sales_history"));
        assertTrue(prompt.contains("query|answer|clarify|unsupported|not_applicable"));
        assertFalse(prompt.contains("/admin"));
        // Registered capabilities now include profit, forecast/competitor
        // direct answers and the first P2 operating reports. Keep the
        // manifest bounded; a planner call must never grow with history.
        assertTrue(prompt.length() < 7200, "prompt length=" + prompt.length());
    }

    @Test
    void previousStateIsNotInjectedForNonCapabilityOrEmptyState() {
        OpenRouterQueryAgentPlanner planner = new OpenRouterQueryAgentPlanner(
                properties("https://openrouter.ai/api", "qwen/qwen4-35b-a3b"),
                new CapabilityRegistry(), JSON);

        String prompt = planner.prompt("打开商品页面", "navigate", Map.of("route", "/products"));

        assertFalse(prompt.contains("上一轮已校验的报告上下文"));
        assertFalse(prompt.contains("/products"));
    }

    @Test
    void capabilityOnlyContinuityStillCarriesTheTentativeCapabilityAfterAClarification() {
        OpenRouterQueryAgentPlanner planner = new OpenRouterQueryAgentPlanner(
                properties("https://openrouter.ai/api", "qwen/qwen4-35b-a3b"),
                new CapabilityRegistry(), JSON);

        String prompt = planner.prompt("Peroni", "report_stock", Map.of());

        assertTrue(prompt.contains("\"capability\":\"report_stock\""));
        assertFalse(prompt.contains("\"slots\""));
    }

    @Test
    void pendingClarificationAndValidatedLimitArePartOfTheResumeContext() {
        OpenRouterQueryAgentPlanner planner = new OpenRouterQueryAgentPlanner(
                properties("https://openrouter.ai/api", "qwen/qwen4-35b-a3b"),
                new CapabilityRegistry(), JSON);

        String prompt = planner.prompt("前天", "report_top_product_revenue",
                Map.of("limit", "5", "pending_clarification", "time"));

        assertTrue(prompt.contains("\"capability\":\"report_top_product_revenue\""));
        assertTrue(prompt.contains("\"limit\":\"5\""));
        assertTrue(prompt.contains("\"pending_clarification\":\"time\""));
    }

    @Test
    void serverDerivedDaysIsNotEchoedForCapabilitiesThatOnlyAcceptExplicitDates() {
        OpenRouterQueryAgentPlanner planner = new OpenRouterQueryAgentPlanner(
                properties("https://openrouter.ai/api", "qwen/qwen4-35b-a3b"),
                new CapabilityRegistry(), JSON);

        String ranking = planner.prompt("那 2026-12-23 呢？", "report_top_product_revenue",
                Map.of("from", "2026-12-24", "to", "2026-12-24", "days", "1", "limit", "5"));
        assertFalse(ranking.contains("\"days\":\"1\""));
        assertTrue(ranking.contains("\"from\":\"2026-12-24\""));
        assertTrue(ranking.contains("\"limit\":\"5\""));

        String deadStock = planner.prompt("那 60 天呢？", "report_dead_stock",
                Map.of("days", "30", "category", "啤酒"));
        assertTrue(deadStock.contains("\"days\":\"30\""));
    }

    @Test
    void sendsStrictStructuredRequestToConfiguredOpenRouterModelAndParsesPlan() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> title = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/chat/completions", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            title.set(exchange.getRequestHeaders().getFirst("X-Title"));
            path.set(exchange.getRequestURI().getPath());
            String content = "```json\n{\"decision\":\"query\",\"capability\":\"report_top_product\","
                    + "\"from\":\"2026-12-24\",\"to\":\"2026-12-24\",\"category\":\"啤酒\","
                    + "\"query\":null,\"days\":null,\"limit\":\"5\",\"missing\":null}\n```";
            byte[] response = JSON.writeValueAsBytes(Map.of("choices",
                    List.of(Map.of("message", Map.of("content", content)))));
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            FastIntentProperties properties = properties(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/api",
                    "qwen/qwen4-35b-a3b");
            OpenRouterQueryAgentPlanner planner =
                    new OpenRouterQueryAgentPlanner(properties, new CapabilityRegistry(), JSON);

            Optional<QueryAgentDecision> result = planner.plan("昨天啤酒前五", "", Map.of(), TENANT);

            assertTrue(result.isPresent());
            assertEquals("query", result.get().decision());
            assertEquals("report_top_product", result.get().capability());
            assertEquals("5", result.get().limit());
            assertEquals("/api/v1/chat/completions", path.get());
            assertEquals("Bearer test-key", authorization.get());
            assertEquals("Orithos POS Query Agent", title.get());
            JsonNode sent = JSON.readTree(requestBody.get());
            assertEquals("qwen/qwen4-35b-a3b", sent.path("model").asText());
            assertEquals(0, sent.path("temperature").asInt());
            assertEquals(false, sent.path("reasoning").path("enabled").asBoolean(true));
            assertEquals("json_schema", sent.path("response_format").path("type").asText());
            assertEquals(true, sent.path("response_format").path("json_schema").path("strict").asBoolean());
            JsonNode schema = sent.path("response_format").path("json_schema").path("schema");
            assertTrue(schema.path("required").toString().contains("\"decision\""));
            assertTrue(schema.path("required").toString().contains("\"missing\""));
            assertTrue(sent.path("messages").path(0).path("content").asText().contains("POS service"));
            assertTrue(sent.path("messages").path(1).path("content").asText().contains("昨天啤酒前五"));
            assertTrue(sent.path("messages").path(1).path("content").asText().contains("report_top_product_revenue"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void malformedOrHttpFailureReturnsEmptyWithoutExposingProviderText() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] response = "[]".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        HttpServer failure = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        failure.createContext("/api/v1/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] response = "{\"error\":{\"message\":\"private upstream detail\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(429, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        failure.start();
        try {
            OpenRouterQueryAgentPlanner malformed = new OpenRouterQueryAgentPlanner(
                    properties("http://127.0.0.1:" + server.getAddress().getPort() + "/api", "qwen/qwen4-35b-a3b"),
                    new CapabilityRegistry(), JSON);
            OpenRouterQueryAgentPlanner rejected = new OpenRouterQueryAgentPlanner(
                    properties("http://127.0.0.1:" + failure.getAddress().getPort() + "/api", "qwen/qwen4-35b-a3b"),
                    new CapabilityRegistry(), JSON);

            QueryAgentUnavailableException badPayload = assertThrows(QueryAgentUnavailableException.class,
                    () -> malformed.plan("昨天哪款啤酒卖得最好？", "", Map.of(), TENANT));
            assertEquals("INVALID_PAYLOAD", badPayload.reasonCode());
            QueryAgentUnavailableException httpFailure = assertThrows(QueryAgentUnavailableException.class,
                    () -> rejected.plan("昨天销售额多少？", "", Map.of(), TENANT));
            assertEquals("HTTP_429", httpFailure.reasonCode());
        } finally {
            server.stop(0);
            failure.stop(0);
        }
    }

    @Test
    void missingCredentialsOrTenantNeverSendsARequest() {
        FastIntentProperties disabled = properties("https://openrouter.ai/api", "qwen/qwen4-35b-a3b");
        disabled.setApiKey("");
        OpenRouterQueryAgentPlanner planner =
                new OpenRouterQueryAgentPlanner(disabled, new CapabilityRegistry(), JSON);

        assertFalse(planner.isConfigured());
        assertTrue(planner.plan("昨天销售额多少？", "", Map.of(), TENANT).isEmpty());
        assertTrue(planner.plan("昨天销售额多少？", "", Map.of(), null).isEmpty());
    }

    @Test
    void budgetRejectionPreventsAnyProviderRequest() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/chat/completions", exchange -> {
            calls.incrementAndGet();
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
        try {
            QueryAgentBudgetService budget = mock(QueryAgentBudgetService.class);
            when(budget.reserve(any(), anyInt())).thenReturn(-2);
            OpenRouterQueryAgentPlanner planner = new OpenRouterQueryAgentPlanner(
                    properties("http://127.0.0.1:" + server.getAddress().getPort() + "/api",
                            "qwen/qwen4-35b-a3b"),
                    new CapabilityRegistry(), JSON, budget);

            QueryAgentUnavailableException denied = assertThrows(QueryAgentUnavailableException.class,
                    () -> planner.plan("昨天销售额多少？", "", Map.of(), TENANT));

            assertEquals("DAILY_TOKEN_BUDGET", denied.reasonCode());
            assertEquals(0, calls.get(), "the provider must not be called after budget rejection");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void exhaustedPerCallTimeoutReturnedAsUnavailable() throws Exception {
        QueryAgentBudgetService budget = mock(QueryAgentBudgetService.class);
        when(budget.reserve(any(), anyInt())).thenReturn(1);
        OpenRouterQueryAgentPlanner planner = new OpenRouterQueryAgentPlanner(
                properties("https://openrouter.ai/api", "qwen/qwen4-35b-a3b"),
                new CapabilityRegistry(), JSON, budget);

        QueryAgentUnavailableException exhausted = assertThrows(QueryAgentUnavailableException.class,
                () -> planner.plan("昨天销售额多少？", "", Map.of(), TENANT, 99));

        assertEquals("TIME_BUDGET", exhausted.reasonCode());
        verifyNoInteractions(budget);
    }

    @Test
    void readsOnlyActualNonNegativeProviderCostWithoutGuessingFromPrices() throws Exception {
        assertEquals(0, new BigDecimal("0.000123456").compareTo(
                OpenRouterQueryAgentPlanner.reportedCostUsd(JSON.readTree("{\"cost\":0.000123456}"))));
        assertEquals(0, BigDecimal.ZERO.compareTo(
                OpenRouterQueryAgentPlanner.reportedCostUsd(JSON.readTree("{\"cost\":0}"))));
        assertNull(OpenRouterQueryAgentPlanner.reportedCostUsd(JSON.readTree("{}")));
        assertNull(OpenRouterQueryAgentPlanner.reportedCostUsd(JSON.readTree("{\"cost\":-0.1}")));
        assertNull(OpenRouterQueryAgentPlanner.reportedCostUsd(JSON.readTree("{\"cost\":\"0.1\"}")));
    }
}
