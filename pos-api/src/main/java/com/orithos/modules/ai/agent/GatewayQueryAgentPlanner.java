package com.orithos.modules.ai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.modules.ai.gateway.AiCompletion;
import com.orithos.modules.ai.gateway.AiGateway;
import com.orithos.modules.ai.gateway.AiTask;
import com.orithos.modules.ai.gateway.AiTenantContext;
import com.orithos.modules.ai.gateway.PromptVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Calls the configured model gateway to choose a registered capability.
 *
 * <p>The model returns JSON data only. It cannot call a report, SQL, UI
 * action or write tool; {@link QueryAgentService} and
 * {@link QueryAgentPlanValidator} decide whether its proposal is executable.
 * A provider error or malformed payload returns empty so the existing
 * assistant path remains available.</p>
 */
@Component
public class GatewayQueryAgentPlanner implements QueryAgentPlanner {
    private static final Logger log = LoggerFactory.getLogger(GatewayQueryAgentPlanner.class);
    static final PromptVersion PROMPT = new PromptVersion("query-agent-planner", "v1", "");
    private static final String PROMPT_HEADER = """
            你是 Orithos POS 的只读查询规划器。你只负责选择已注册的报表能力和填写参数，不负责直接回答数字。
            只输出一个 JSON 对象，不要 Markdown、代码块、解释或额外文字。

            可用能力（capability id、用途、允许字段、不能用于什么）：
            %s

            常见边界提示：
            - 库存资金占用、库存价值、占用现金/成本最多的库存 → report_stock_value（固定最多展示前 8 个；
              用户指定前 N 名数量时不要猜，按规则说明不支持自定义数量）。
            - 品类销售额排行、员工/供应商/品牌/客户排行、毛利排行、预测、原因分析等没有在上方注册 → unsupported。
            - “按销售额排前五的商品”如果没有说任何时间段 → clarify，missing=time。

            输出格式（字段必须全部出现，不需要的填 null）：
            {"decision":"query|clarify|unsupported|not_applicable","capability":null,"from":null,"to":null,
             "category":null,"query":null,"days":null,"limit":null,"missing":null}

            规则：
            1. 只有某个已注册能力可以精确回答最新问题时，decision 才能是 query。
               capability 必须是上面列出的 id；不要选择不同指标、不同主体或不同时间的相邻能力。
            2. 没有精确能力（例如客户购买排行、员工排行、供应商排行、品牌排行、毛利排行、未来预测、原因分析等）
               时，decision=unsupported。不要把不支持的问法硬套到商品销量/销售额排行。
            3. 信息不足或对象不明确时 decision=clarify；missing 只能是 time、product、category、general 之一。
               report_stock 缺少具体商品时必须 clarify，missing=product。
               销售、销量、客单、商品/品类排行等期间报表（report_dead_stock 已有默认 30 天除外）
               如果用户完全没有说明任何时间段，必须 clarify，missing=time，不要默认今天或昨天；
               用户说了今天/昨天/上周/本月等相对时间仍是 query，from/to 留 null 让系统解析。
            4. 不是只读数据分析问题（问候、操作教程、导航、写操作、页面操作等）时 decision=not_applicable。
            5. from/to 仅在用户明确说出日期时填 ISO 日期 YYYY-MM-DD；今天、昨天、上周、本月等相对时间
               不要自行换算，留 null，系统会按门店时区解析。
            6. category 只填用户明确说出的品类；query 只填单品名称或 SKU；days 只填滞销回溯天数；
               limit 只填用户明确要求的前 N 名数量（1 到 50）。不得编造字段。
            7. 不要输出数字答案、SQL、表名、路由或内部字段名。本轮只做结构化规划。

            """;
    private static final String LAST_STATE_NOTE =
            "上一轮已校验的报告上下文（只有最新问题明显是在追问时才可沿用；新问题不要继承）：%s\n\n";
    private static final java.util.Set<String> SAFE_LAST_SLOT_KEYS = java.util.Set.of(
            "from", "to", "days", "category", "query", "product_name", "limit", "product_id"
    );

    private final AiGateway aiGateway;
    private final CapabilityRegistry registry;
    private final ObjectMapper objectMapper;

    public GatewayQueryAgentPlanner(AiGateway aiGateway, CapabilityRegistry registry, ObjectMapper objectMapper) {
        this.aiGateway = aiGateway;
        this.registry = registry;
        this.objectMapper = objectMapper;
    }

    @Override
    public Optional<QueryAgentDecision> plan(String question, String lastIntent,
                                             Map<String, String> lastSlots, AiTenantContext tenant) {
        if (tenant == null || question == null || question.isBlank()) return Optional.empty();
        try {
            String input = prompt(question, lastIntent, lastSlots);
            AiCompletion<QueryAgentDecision> completion = aiGateway.complete(
                    tenant, AiTask.AGENT_PLAN, PROMPT, input, QueryAgentDecision.class);
            return Optional.ofNullable(completion.value());
        } catch (RuntimeException failure) {
            // No raw question or provider body in the log: both can contain
            // customer data. The existing bounded classifier remains the fallback.
            log.warn("Query agent planner unavailable type={}", failure.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    String prompt(String question, String lastIntent, Map<String, String> lastSlots) {
        StringBuilder input = new StringBuilder(PROMPT_HEADER.formatted(registry.promptManifest()));
        String safeState = safeLastState(lastIntent, lastSlots);
        if (!safeState.isBlank()) {
            input.append(LAST_STATE_NOTE.formatted(safeState));
        }
        input.append("最新问题：\n").append(question.trim());
        return input.toString();
    }

    private String safeLastState(String lastIntent, Map<String, String> lastSlots) {
        if (lastIntent == null || lastSlots == null || lastSlots.isEmpty()
                || registry.find(lastIntent).filter(CapabilityDefinition::agentExposed).isEmpty()) {
            return "";
        }
        Map<String, String> filtered = new LinkedHashMap<>();
        for (String key : SAFE_LAST_SLOT_KEYS) {
            String value = lastSlots.get(key);
            if (value != null && !value.isBlank()) filtered.put(key, value.trim());
        }
        if (filtered.isEmpty()) return "";
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("capability", lastIntent);
        state.put("slots", filtered);
        try {
            return objectMapper.writeValueAsString(state);
        } catch (JsonProcessingException ignored) {
            return "";
        }
    }
}
