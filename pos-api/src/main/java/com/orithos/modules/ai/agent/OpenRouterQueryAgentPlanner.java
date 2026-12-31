package com.orithos.modules.ai.agent;

import com.orithos.modules.ai.answer.SystemKnowledge;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.modules.ai.gateway.AiTenantContext;
import com.orithos.modules.ai.routing.FastIntentProperties;
import com.orithos.modules.ai.routing.FastIntentRouter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Calls the same OpenRouter model configured for intent routing to choose a
 * registered capability. Keeping the planner on this routing channel means a
 * planner call does not consume the separate DashScope AI-gateway hourly token
 * reservation and both routers follow the operator's model configuration.
 *
 * <p>The model returns JSON data only. It cannot call a report, SQL, UI
 * action or write tool; {@link QueryAgentService} and
 * {@link QueryAgentPlanValidator} decide whether its proposal is executable.
 * A provider error or malformed payload returns empty so the existing
 * assistant path remains available.</p>
 */
@Component
public class OpenRouterQueryAgentPlanner implements QueryAgentPlanner {
    private static final Logger log = LoggerFactory.getLogger(OpenRouterQueryAgentPlanner.class);
    private static final int PLANNER_MAX_TOKENS = 400;
    private static final String SYSTEM_PROMPT =
            "You are a POS service. Return only JSON matching the schema. "
                    + "Only propose a read-only report capability plan or select a registered knowledge topic; "
                    + "never answer with numbers, SQL, tenant ids, API paths or credentials.";
    private static final String PROMPT_HEADER = """
            你是 Orithos POS 的只读查询规划器。你只负责选择已注册的报表能力或系统知识主题并填写参数，不负责直接回答数字。
            只输出一个 JSON 对象，不要 Markdown、代码块、解释或额外文字。

            可用能力（capability id、用途、允许字段、不能用于什么）：
            %s

            可用系统知识主题（最新问题涉及以下主题时 decision=answer，capability 填主题 id；答案文本由系统生成）：
            %s

            常见边界提示：
            - 库存资金占用、库存价值、占用现金/成本最多的库存 → report_stock_value（固定最多展示前 8 个；
              用户指定前 N 名数量时不要猜，按规则说明不支持自定义数量）。
            - 商品毛利额最高/最赚钱→report_top_product_profit；毛利率最高→report_top_product_margin；未说时间可 query（默认最近 7 完整营业日）。
            - 退款金额/笔数、折扣→report_sales_adjustments；支付方式金额/占比→report_payment_mix；缺时间须 clarify(time)。
            - 关班/交班现金对账、现金差异→report_register_closures；缺时间须 clarify(time)。
            - 库存健康、零库存/缺库存记录 SKU 数→report_inventory_health；不是补货建议或库存金额。
            - 要补/需要补多少种（类）商品、进货种类数→不是 report_stock_summary（那是正库存件数与负库存 SKU 数）；用 unsupported 或让用户改问补货建议（由工作流处理）。
            - 已收货采购订单成本/供应商采购金额→report_purchase_summary；缺时间 clarify(time)，未收/在途订单不属此能力。
            - 客户账面欠款总额/正余额账户数→report_customer_owing_summary；不是可收回应收或坏账。
            - 哪些商品缺成本/成本覆盖率→report_cost_coverage；仅当前商品字段，不是历史销售行缺成本审计。
            - 每天/哪一天销售额最高或最低→report_sales_by_day；缺时间 clarify(time)，不按小时或品类。
            - 品类销售额最高/品类营收排行→report_top_category_revenue；缺时间 clarify(time)，不是销量排行。
            - 员工/供应商/品牌/客户排行、预测、原因分析等没有在上方注册 → unsupported。
            - “按销售额排前五的商品”如果没有说任何时间段 → clarify，missing=time。

            输出格式（字段必须全部出现，不需要的填 null）：
            {"decision":"query|answer|clarify|unsupported|not_applicable","capability":null,"from":null,"to":null,
             "category":null,"query":null,"days":null,"limit":null,"missing":null}

            规则：
            1. 只有某个已注册能力可以精确回答最新问题时，decision 才能是 query。
               capability 必须是上面列出的 id；不要选择不同指标、不同主体或不同时间的相邻能力。
            2. 没有精确能力（例如客户购买排行、员工排行、供应商排行、品牌排行、未来预测、原因分析等）
               时，decision=unsupported。不要把不支持的问法硬套到商品销量/销售额排行。
            3. 信息不足或对象不明确时 decision=clarify；missing 只能是 time、product、category、general 之一。
               report_stock 缺少具体商品时必须 clarify，missing=product。
               销售、销量、客单、商品/品类排行等期间报表（report_dead_stock 已有默认 30 天、
               report_top_product_profit / report_top_product_margin 已有默认最近 7 个完整营业日除外）
               如果用户完全没有说明任何时间段，必须 clarify，missing=time，不要默认今天或昨天；
               用户说了今天/昨天/上周/本月等相对时间仍是 query，from/to 留 null 让系统解析。
               “最近/近期/recently/recent” 没有给出具体天数或日期（只有“最近 7 天”“近两周”这类才算明确）时是模糊时间：
               期间报表必须 clarify，missing=time，不要自行解析成今天、昨天或最近 7 天，也不要把 from/to 填成任何日期。
            4. 不是只读数据分析、也不是已登记系统知识主题的问题（问候、操作教程、导航、写操作、页面操作等）时
               decision=not_applicable。查询某个具体商品是什么/叫什么/哪个商品、某 SKU 编码或条码是什么商品、
               某商品的品类/价格/状态、或对比几个具体商品，属于实体查询，由主助手用商品查询工具回答；
               这些也不是报表分析，decision=not_applicable，不要用销量/销售额/库存/排行报表代替。
            5. from/to 仅在用户明确说出日期时填 ISO 日期 YYYY-MM-DD；今天、昨天、上周、本月等相对时间
               不要自行换算，留 null，系统会按门店时区解析。
            6. category 只填用户明确说出的品类；query 只填单品名称或 SKU；days 只填滞销回溯天数；
               limit 只填用户明确要求的前 N 名数量（1 到 50）。不得编造字段。
            7. 不要输出数字答案、SQL、表名、路由或内部字段名。本轮只做结构化规划。
            8. 追问继承：如果上下文中给出上一轮 capability 和 slots，且最新问题明显只改了一个条件
               （如“那只看啤酒呢”“啤酒呢”“那前十呢”“what was the top product”“how many transactions”），
               沿用上一轮的指标、时间、数量和未改动的过滤，只修改用户明确改变的部分；最终必须输出
               合并后的完整 slots。不要因为最新短语本身没写时间就 clarify。
               用户明确改了指标时才切换 capability（如“按销售额呢”从 report_top_product 切到 report_top_product_revenue）。
               如果上下文带有 pending_clarification=product 且最新只回复一个商品名或 SKU，把该名称填入 query，
               沿用上一轮 capability；如果 pending_clarification=time 且最新给出了时间，沿用上一轮的指标、
                过滤和 limit，只补时间。不要把这种一问一答拆成无关的新问题。
            9. 词义规则：
               - 商品排行里单独的 “sales” 不等于销售额指标；没有 revenue/value/销售额/金额/营收 等明确金额词时，
                 “sales highest product” 按销量排行 report_top_product，不选 report_top_product_revenue。
               - “How did we do yesterday?”、“How was trade yesterday?”、“昨晚营业额多少？” 是 report_sales，不是 clarify。
               - “How many transactions/orders/tickets?”（有期间上下文时）选 report_aov。
               - “bottles/cans/cases/packs/units/件/瓶/罐/盒”是计数单位，不是商品名称；
                 例如 “How many bottles of wine did we sell yesterday?” → report_qty，category=wine，query=null。
                - 单数第一名的说法（“最搶手”“最畅销”“卖得最好”“卖的最好”“卖得比较好”“卖的比较好”“卖得比较多”“最火”“最走量”“which product sold best”“best seller”）→
                 limit="1"；用户明确说“前五/前 10/top 5/five”才填该数字；未说数量且不是单数最好时 limit=null。
                - “库存值”“库存价值”“库存资金占用”“inventory value” → report_stock_value；
                  其中“前 N 个库存值”不代表支持自定义 N（该报表固定最多 8 个）。
            10. 系统知识题（例如数据保留多久、保存多久、历史覆盖到哪一年）若匹配上方知识主题，
                decision=answer，capability 填该主题 id；不要自己写答案、数字或凭记忆推断策略。
            11. 纯格式或表达方式的追问（例如“一句话说”“换成英文说”“把上面的结果做成表格”“不要报表”“说简单点”）
                在没有提出新的指标、时间或筛选条件时，不是新的报表查询：decision=not_applicable，
                不要 clarify，也不要返回 query；主助手会沿用上一轮答案改写成所需格式。

            """;
    private static final String LAST_STATE_NOTE =
            "上一轮已校验的报告上下文（只有最新问题明显是在追问时才可沿用；新问题不要继承）：%s\n\n";
    private static final java.util.Set<String> SAFE_LAST_SLOT_KEYS = java.util.Set.of(
            "from", "to", "days", "category", "query", "product_name", "limit", "product_id",
            "pending_clarification"
    );

    private final FastIntentProperties properties;
    private final CapabilityRegistry registry;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final QueryAgentBudgetService budget;
    private final QueryAgentMetricsService metrics;

    @Autowired
    public OpenRouterQueryAgentPlanner(FastIntentProperties properties,
                                       CapabilityRegistry registry,
                                       ObjectMapper objectMapper,
                                       QueryAgentBudgetService budget,
                                       QueryAgentMetricsService metrics) {
        this.properties = properties;
        this.registry = registry;
        this.objectMapper = objectMapper;
        this.budget = budget;
        this.metrics = metrics;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.min(1500, properties.getTimeoutMs())))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public OpenRouterQueryAgentPlanner(FastIntentProperties properties,
                                       CapabilityRegistry registry,
                                       ObjectMapper objectMapper,
                                       QueryAgentBudgetService budget) {
        this(properties, registry, objectMapper, budget, null);
    }

    OpenRouterQueryAgentPlanner(FastIntentProperties properties,
                                CapabilityRegistry registry,
                                ObjectMapper objectMapper) {
        this.properties = properties;
        this.registry = registry;
        this.objectMapper = objectMapper;
        this.budget = null;
        this.metrics = null;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.min(1500, properties.getTimeoutMs())))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public boolean isConfigured() {
        return properties.isEnabled()
                && properties.getApiKey() != null && !properties.getApiKey().isBlank()
                && properties.getModel() != null && !properties.getModel().isBlank()
                && FastIntentRouter.completionsUri(properties.getBaseUrl()) != null;
    }

    @Override
    public Optional<QueryAgentDecision> plan(String question, String lastIntent,
                                             Map<String, String> lastSlots, AiTenantContext tenant) {
        return plan(question, lastIntent, lastSlots, tenant, -1);
    }

    @Override
    public Optional<QueryAgentDecision> plan(String question, String lastIntent,
                                             Map<String, String> lastSlots, AiTenantContext tenant,
                                             long timeoutMs) {
        if (tenant == null || question == null || question.isBlank() || !isConfigured()) {
            return Optional.empty();
        }
        URI uri = FastIntentRouter.completionsUri(properties.getBaseUrl());
        if (uri == null) return Optional.empty();
        int callTimeoutMs = timeoutMs > 0
                ? (int) Math.min(properties.getTimeoutMs(), timeoutMs)
                : properties.getTimeoutMs();
        if (callTimeoutMs < 100) {
            throw new QueryAgentUnavailableException("TIME_BUDGET");
        }
        long startedNanos = System.nanoTime();
        String input;
        try {
            input = prompt(question, lastIntent, lastSlots);
            if (input.length() > 12_000) {
                log.warn("Query agent planner skipped reason=inputTooLong");
                return Optional.empty();
            }
            reserveBudget(tenant, input);
            String requestJson = objectMapper.writeValueAsString(requestBody(input));
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMillis(callTimeoutMs))
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("X-Title", "Orithos POS Query Agent")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("Query agent planner failed failureType=httpStatus status={}", response.statusCode());
                throw new QueryAgentUnavailableException("HTTP_" + response.statusCode());
            }
            Optional<QueryAgentDecision> decision = parse(response.body());
            if (decision.isEmpty()) {
                log.warn("Query agent planner failed failureType=invalidPayload");
                throw new QueryAgentUnavailableException("INVALID_PAYLOAD");
            }
            JsonNode usage = objectMapper.readTree(response.body()).path("usage");
            int promptTokens = usage.path("prompt_tokens").asInt(-1);
            int completionTokens = usage.path("completion_tokens").asInt(-1);
            BigDecimal costUsd = reportedCostUsd(usage);
            long latencyMs = elapsedMs(startedNanos);
            log.info("Query agent planner outcome=ok latencyMs={} promptTokens={} completionTokens={} providerCostUsd={} vendorId={} outletId={}",
                    latencyMs, promptTokens, completionTokens, costUsd, tenant.vendorId(), tenant.outletId());
            if (metrics != null) {
                metrics.recordPlannerUsage(tenant, promptTokens, completionTokens, latencyMs, costUsd);
            }
            return decision;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            log.warn("Query agent planner interrupted");
            throw new QueryAgentUnavailableException("INTERRUPTED");
        } catch (QueryAgentUnavailableException unavailable) {
            log.warn("Query agent planner unavailable reason={} latencyMs={} vendorId={} outletId={}",
                    unavailable.reasonCode(), elapsedMs(startedNanos), tenant.vendorId(), tenant.outletId());
            throw unavailable;
        } catch (java.net.http.HttpTimeoutException timeout) {
            log.warn("Query agent planner unavailable reason=TIMEOUT timeoutMs={} vendorId={} outletId={}",
                    callTimeoutMs, tenant.vendorId(), tenant.outletId());
            throw new QueryAgentUnavailableException("TIMEOUT");
        } catch (Exception failure) {
            // No raw question/provider body in logs: both can contain customer data.
            log.warn("Query agent planner unavailable reason=PROVIDER_ERROR type={} vendorId={} outletId={}",
                    failure.getClass().getSimpleName(), tenant.vendorId(), tenant.outletId());
            throw new QueryAgentUnavailableException("PROVIDER_ERROR");
        }
    }

    private void reserveBudget(AiTenantContext tenant, String input) {
        if (budget == null) return;
        int estimated = QueryAgentBudgetService.estimateTokens(input, PLANNER_MAX_TOKENS);
        int reserved;
        try {
            reserved = budget.reserve(tenant, estimated);
        } catch (RuntimeException unavailable) {
            throw new QueryAgentUnavailableException("BUDGET_UNAVAILABLE");
        }
        if (reserved == -1) throw new QueryAgentUnavailableException("RATE_LIMITED");
        if (reserved == -2) throw new QueryAgentUnavailableException("DAILY_TOKEN_BUDGET");
        if (reserved != 1) throw new QueryAgentUnavailableException("BUDGET_UNAVAILABLE");
    }

    private static long elapsedMs(long startedNanos) {
        return Math.max(0, (System.nanoTime() - startedNanos) / 1_000_000);
    }

    Map<String, Object> requestBody(String input) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.getModel());
        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", SYSTEM_PROMPT));
        messages.add(Map.of("role", "user", "content", input));
        body.put("messages", messages);
        body.put("temperature", 0);
        body.put("max_tokens", PLANNER_MAX_TOKENS);
        body.put("stream", false);
        body.put("reasoning", Map.of("enabled", false));
        body.put("response_format", Map.of(
                "type", "json_schema",
                "json_schema", Map.of(
                        "name", "query_agent_plan",
                        "strict", true,
                        "schema", schema())));
        return body;
    }

    static Map<String, Object> schema() {
        Map<String, Object> propertiesByField = new LinkedHashMap<>();
        for (String field : List.of("decision", "capability", "from", "to",
                "category", "query", "days", "limit", "missing")) {
            propertiesByField.put(field, Map.of("type", List.of("string", "null")));
        }
        return Map.of(
                "type", "object",
                "additionalProperties", false,
                "properties", propertiesByField,
                "required", List.copyOf(propertiesByField.keySet()));
    }

    Optional<QueryAgentDecision> parse(String responseBody) {
        try {
            JsonNode message = objectMapper.readTree(responseBody)
                    .path("choices").path(0).path("message");
            JsonNode contentNode = message.path("content");
            String content = contentNode.isTextual() ? contentNode.asText() : textParts(contentNode);
            if (content == null || content.isBlank()) return Optional.empty();
            String trimmed = content.trim();
            if (trimmed.startsWith("```") && trimmed.endsWith("```")) {
                int newline = trimmed.indexOf('\n');
                trimmed = newline >= 0 ? trimmed.substring(newline + 1, trimmed.length() - 3).trim() : "";
            }
            int start = trimmed.indexOf('{');
            int end = trimmed.lastIndexOf('}');
            if (start < 0 || end <= start) return Optional.empty();
            JsonNode fields = objectMapper.readTree(trimmed.substring(start, end + 1));
            if (!fields.isObject()) return Optional.empty();
            return Optional.ofNullable(objectMapper.treeToValue(fields, QueryAgentDecision.class));
        } catch (Exception malformed) {
            return Optional.empty();
        }
    }

    /**
     * OpenRouter includes the actual charge for this generation in usage.cost.
     * Missing or malformed values stay unknown; they never become a guessed USD
     * amount from hard-coded model prices.
     */
    static BigDecimal reportedCostUsd(JsonNode usage) {
        JsonNode value = usage == null ? null : usage.get("cost");
        if (value == null || !value.isNumber()) return null;
        BigDecimal cost = value.decimalValue();
        return cost.signum() < 0 ? null : cost;
    }

    private static String textParts(JsonNode contentNode) {
        if (!contentNode.isArray()) return "";
        StringBuilder out = new StringBuilder();
        for (JsonNode part : contentNode) {
            if (part.hasNonNull("text")) out.append(part.get("text").asText());
        }
        return out.toString();
    }

    String prompt(String question, String lastIntent, Map<String, String> lastSlots) {
        StringBuilder input = new StringBuilder(PROMPT_HEADER.formatted(
                registry.promptManifest(), SystemKnowledge.promptManifest()));
        String safeState = safeLastState(lastIntent, lastSlots);
        if (!safeState.isBlank()) {
            input.append(LAST_STATE_NOTE.formatted(safeState));
        }
        input.append("最新问题：\n").append(question.trim());
        return input.toString();
    }

    private String safeLastState(String lastIntent, Map<String, String> lastSlots) {
        if (lastIntent == null
                || registry.find(lastIntent).filter(CapabilityDefinition::agentExposed).isEmpty()) {
            return "";
        }
        Map<String, String> filtered = new LinkedHashMap<>();
        if (lastSlots != null) {
            CapabilityDefinition lastCapability = registry.find(lastIntent).orElse(null);
            boolean acceptsDays = lastCapability != null && lastCapability.allowedSlots().contains("days");
            for (String key : SAFE_LAST_SLOT_KEYS) {
                // FillReportSlots always derives a days count for the report
                // state. It is not a planner input for capabilities that only
                // accept explicit from/to; echoing it made the next follow-up
                // fail FILTER_NOT_SUPPORTED. Dead-stock keeps its explicit days.
                if ("days".equals(key) && !acceptsDays) continue;
                String value = lastSlots.get(key);
                if (value != null && !value.isBlank()) filtered.put(key, value.trim());
            }
        }
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("capability", lastIntent);
        if (!filtered.isEmpty()) state.put("slots", filtered);
        try {
            return objectMapper.writeValueAsString(state);
        } catch (JsonProcessingException ignored) {
            return "";
        }
    }
}
