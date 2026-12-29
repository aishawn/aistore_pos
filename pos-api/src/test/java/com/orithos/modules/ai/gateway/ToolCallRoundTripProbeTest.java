package com.orithos.modules.ai.gateway;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Local diagnostic: replays the shape of the real gateway response for the RESPONSE tool path
 * against Spring AI's OpenAiChatModel/ChatClient to reproduce the IllegalStateException.
 */
class ToolCallRoundTripProbeTest {

    static final String PLAIN_RESPONSE = """
            {"id":"chatcmpl-test","object":"chat.completion","created":1798563754,"model":"qwen-plus","choices":[{"index":0,"message":{"role":"assistant","content":"昨天一共卖了 982.76 元，总共做了 112 笔买卖。"},"finish_reason":"stop","logprobs":null}],"usage":{"prompt_tokens":651,"total_tokens":675,"completion_tokens":24,"prompt_tokens_details":{"cached_tokens":512}}}
            """.trim();

    static final String TOOL_CALL_RESPONSE = """
            {"id":"chatcmpl-test","object":"chat.completion","created":1798563729,"model":"qwen-plus","choices":[{"index":0,"message":{"role":"assistant","content":"","tool_calls":[{"id":"call_d050bd7eacb748658ee7c1","type":"function","function":{"name":"lookupSales","arguments":"{\\"from\\": \\"yesterday\\", \\"to\\": \\"yesterday\\"}"},"index":0}]},"finish_reason":"tool_calls","logprobs":null}],"usage":{"prompt_tokens":284,"total_tokens":311,"completion_tokens":27,"prompt_tokens_details":{"cached_tokens":0}}}
            """.trim();

    static final String FINAL_RESPONSE = """
            {"id":"chatcmpl-test","object":"chat.completion","created":1798563730,"model":"qwen-plus","choices":[{"index":0,"message":{"role":"assistant","content":"昨天营业额 A$3,982.76，交易 112 笔。"},"finish_reason":"stop","logprobs":null}],"usage":{"prompt_tokens":700,"total_tokens":740,"completion_tokens":40,"prompt_tokens_details":{"cached_tokens":0}}}
            """.trim();

    public static class DemoTools {
        @Tool(description = "Get sales totals for a date range in the current store. Use for revenue / takings questions.")
        public String lookupSales(@ToolParam(description = "ISO date YYYY-MM-DD start, or today/yesterday") String from,
                                  @ToolParam(description = "ISO date YYYY-MM-DD end inclusive, or today/yesterday") String to) {
            return "revenue=3982.76 transactions=112";
        }

        @Tool(description = "Look up on-hand stock for a product name in the current store catalogue.")
        public String lookupStock(@ToolParam(description = "Product name fragment to search") String productName) {
            return "stock unavailable";
        }

        @Tool(description = "Average ticket and sale count for a date range in the current store.")
        public String lookupAverageTicket(@ToolParam(description = "ISO date YYYY-MM-DD start, or today/yesterday") String from,
                                          @ToolParam(description = "ISO date YYYY-MM-DD end inclusive, or today/yesterday") String to) {
            return "avgTicket=35.56 sales=112";
        }

        @Tool(description = "Count sellable products in the current store catalogue. Use for 'how many products' questions.")
        public String countProducts() {
            return "products=5084";
        }

        @Tool(description = "Search products by name in the current store catalogue. Read-only.")
        public String searchProducts(@ToolParam(description = "Product name fragment to search") String productName) {
            return "rows=none";
        }
    }

    private static ChatClient clientFor(int port, AtomicInteger calls, List<String> bodies, String first, String second) {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
            server.createContext("/", exchange -> {
                String req = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                bodies.add(req);
                int n = calls.incrementAndGet();
                byte[] bytes = (n == 1 ? first : second).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            OpenAiApi api = OpenAiApi.builder().baseUrl("http://127.0.0.1:" + port).apiKey("test-key").build();
            OpenAiChatModel model = OpenAiChatModel.builder().openAiApi(api)
                    .defaultOptions(OpenAiChatOptions.builder().model("qwen-plus").build()).build();
            return ChatClient.builder(model).build();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void plainAnswerWithToolsRegistered() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        List<String> bodies = new CopyOnWriteArrayList<>();
        int port = 18981;
        ChatClient client = clientFor(port, calls, bodies, PLAIN_RESPONSE, PLAIN_RESPONSE);
        try {
            var response = client.prompt().system("You are an assistant for the Orithos POS system used by retail staff. Respond in Simplified Chinese")
                    .user("Intent: qa\nIntent summary: user did not understand previous answer\nQuestion: 没听懂，说大白话")
                    .options(OpenAiChatOptions.builder().model("qwen-plus").temperature(0.1).maxTokens(1024).build())
                    .tools(new Object[]{new DemoTools()})
                    .call();
            System.out.println("PLAIN_CONTENT=" + response.content());
            java.nio.file.Files.writeString(java.nio.file.Path.of("../.local/ai-open-probe/req_plain.json"), bodies.get(0), StandardCharsets.UTF_8);
            System.out.println("REQUESTS=" + calls.get());
            for (String b : bodies) System.out.println("REQ=" + b.substring(0, Math.min(b.length(), 2000)));
        } catch (Throwable t) {
            System.out.println("PLAIN_FAILED=" + t);
            Throwable c = t;
            while (c != null) { System.out.println("  CAUSE=" + c.getClass().getName() + ": " + c.getMessage()); c = c.getCause(); }
            throw t;
        }
    }

    @Test
    void toolCallThenFinalAnswer() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        List<String> bodies = new CopyOnWriteArrayList<>();
        int port = 18982;
        ChatClient client = clientFor(port, calls, bodies, TOOL_CALL_RESPONSE, FINAL_RESPONSE);
        try {
            var response = client.prompt().system("You are an assistant for the Orithos POS system used by retail staff. Respond in Simplified Chinese")
                    .user("Intent: qa\nIntent summary: user asks about live sales\nQuestion: 昨天销量如何？")
                    .options(OpenAiChatOptions.builder().model("qwen-plus").temperature(0.1).maxTokens(1024).build())
                    .tools(new Object[]{new DemoTools()})
                    .call();
            System.out.println("ROUNDTRIP_CONTENT=" + response.content());
            java.nio.file.Files.writeString(java.nio.file.Path.of("../.local/ai-open-probe/req_toolcall.json"), bodies.get(0), StandardCharsets.UTF_8);
            java.nio.file.Files.writeString(java.nio.file.Path.of("../.local/ai-open-probe/req_toolfollowup.json"), bodies.get(1), StandardCharsets.UTF_8);
            System.out.println("REQUESTS=" + calls.get());
            for (String b : bodies) System.out.println("REQ=" + b.substring(0, Math.min(b.length(), 2500)));
        } catch (Throwable t) {
            System.out.println("ROUNDTRIP_FAILED=" + t);
            Throwable c = t;
            while (c != null) { System.out.println("  CAUSE=" + c.getClass().getName() + ": " + c.getMessage()); c = c.getCause(); }
            throw t;
        }
    }
}
