package com.orithos.modules.ai.routing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.modules.ai.configstore.AiIntent;
import com.orithos.modules.ai.configstore.IntentConfigService;
import com.orithos.modules.ai.configstore.IntentSanitizeService.RawIntent;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FastIntentRouterTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void sendsStrictStructuredRequestAndParsesTypedIntent() throws Exception {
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
            String content = "{\"intent\":\"report_top_product\",\"query\":null,\"from\":null,\"to\":null,"
                    + "\"days\":\"1\",\"category\":\"啤酒\",\"limit\":\"5\",\"route\":null,\"view\":null,"
                    + "\"panel\":null,\"action\":null,\"entity\":null,\"op\":null}";
            byte[] response = JSON.writeValueAsBytes(Map.of("choices",
                    List.of(Map.of("message", Map.of("content", content)))));
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            FastIntentProperties properties = new FastIntentProperties();
            properties.setApiKey("test-key");
            properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/api");
            properties.setModel("test/fast-model");
            FastIntentRouter router = new FastIntentRouter(properties, JSON);

            Optional<RawIntent> predicted = router.classify(snapshot(),
                    "昨天哪款啤酒最受欢迎？", "", "Store: Demo");

            assertTrue(predicted.isPresent());
            assertEquals("report_top_product", predicted.get().intent());
            assertEquals("啤酒", predicted.get().category());
            assertEquals("5", predicted.get().limit());
            assertEquals("1", predicted.get().days());
            assertEquals("/api/v1/chat/completions", path.get());
            assertEquals("Bearer test-key", authorization.get());
            assertEquals("Orithos POS Intent Router", title.get());
            JsonNode sent = JSON.readTree(requestBody.get());
            assertEquals("test/fast-model", sent.path("model").asText());
            assertEquals(0, sent.path("temperature").asInt());
            assertEquals(false, sent.path("reasoning").path("enabled").asBoolean(true));
            assertEquals("json_schema", sent.path("response_format").path("type").asText());
            assertEquals(true, sent.path("response_format").path("json_schema").path("strict").asBoolean());
            JsonNode schema = sent.path("response_format").path("json_schema").path("schema");
            assertEquals(List.of("report_top_product", "report_sales", "unknown", "qa"),
                    JSON.convertValue(schema.path("properties").path("intent").path("enum"), List.class));
            assertTrue(schema.path("required").toString().contains("\"limit\""));
            assertTrue(sent.path("messages").path(1).path("content").asText()
                    .contains("昨天哪款啤酒最受欢迎？"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void returnsEmptyForMalformedModelOutputAndIsNeverThrowing() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] response = JSON.writeValueAsBytes(Map.of("choices",
                    List.of(Map.of("message", Map.of("content", "[]")))));
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            FastIntentProperties properties = new FastIntentProperties();
            properties.setApiKey("test-key");
            properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            FastIntentRouter router = new FastIntentRouter(properties, JSON);

            assertTrue(router.classify(snapshot(), "asdfgh", "", "").isEmpty());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void httpFailureReturnsEmptyAndDoesNotExposeProviderText() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] response = "{\"error\":{\"message\":\"private upstream detail\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(429, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            FastIntentProperties properties = new FastIntentProperties();
            properties.setApiKey("test-key");
            properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            FastIntentRouter router = new FastIntentRouter(properties, JSON);

            assertTrue(router.classify(snapshot(), "昨天哪款啤酒最受欢迎？", "", "").isEmpty());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void requiresCredentialAndAcceptsDeployedOpenRouterUrlShapes() {
        FastIntentProperties properties = new FastIntentProperties();
        assertFalse(new FastIntentRouter(properties, JSON).isConfigured());

        properties.setApiKey("test-key");
        assertTrue(new FastIntentRouter(properties, JSON).isConfigured());
        assertEquals(URI.create("https://openrouter.ai/api/v1/chat/completions"),
                FastIntentRouter.completionsUri("https://openrouter.ai/api"));
        assertEquals(URI.create("https://openrouter.ai/api/v1/chat/completions"),
                FastIntentRouter.completionsUri("https://openrouter.ai/api/v1/"));
        assertEquals(URI.create("https://openrouter.ai/api/v1/chat/completions"),
                FastIntentRouter.completionsUri("https://openrouter.ai"));
        assertEquals(URI.create("https://openrouter.ai/api/v1/chat/completions"),
                FastIntentRouter.completionsUri("https://openrouter.ai/api/v1/chat/completions"));
        assertNull(FastIntentRouter.completionsUri("http://openrouter.ai/api"));
        assertNull(FastIntentRouter.completionsUri("https://user:pass@openrouter.ai/api"));
    }

    @Test
    void promptMentionsSemanticRankingSynonymsAndSlotRules() {
        String prompt = FastIntentRouter.systemPrompt(snapshot());
        assertTrue(prompt.contains("最受欢迎"));
        assertTrue(prompt.contains("销量冠军"));
        assertTrue(prompt.contains("number words"));
        assertTrue(prompt.contains("how do I import products"));
        assertTrue(prompt.contains("Do not"));
    }

    private static IntentConfigService.Snapshot snapshot() {
        List<AiIntent> intents = List.of(intent("report_top_product"), intent("report_sales"), intent("unknown"), intent("qa"));
        Map<String, AiIntent> byCode = new LinkedHashMap<>();
        intents.forEach(intent -> byCode.put(intent.getCode(), intent));
        Map<String, Map<String, String>> enums = new LinkedHashMap<>();
        enums.put("route", new LinkedHashMap<>(Map.of("/stock/replenishment", "/stock/replenishment")));
        return new IntentConfigService.Snapshot(true, intents, byCode, List.of(), Map.of(), enums, Map.of(), List.of());
    }

    private static AiIntent intent(String code) {
        AiIntent intent = new AiIntent();
        intent.setCode(code);
        intent.setName(code);
        intent.setEnabled(true);
        return intent;
    }
}
