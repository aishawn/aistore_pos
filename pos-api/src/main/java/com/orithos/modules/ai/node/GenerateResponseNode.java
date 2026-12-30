package com.orithos.modules.ai.node;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.orithos.modules.ai.AiProperties;
import com.orithos.modules.ai.PosAssistantTools;
import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.configstore.IntentConfigService;
import com.orithos.modules.ai.context.AnswerRewriteSupport;
import com.orithos.modules.ai.gateway.AiGateway;
import com.orithos.modules.ai.gateway.AiTask;
import com.orithos.modules.ai.gateway.AiTenantContext;
import com.orithos.modules.ai.gateway.PromptVersion;
import com.orithos.modules.ai.report.ReportAdhocRouter;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Set;

/**
 * Generates a chat answer for qa/unknown; Phase A action intents get a short canned message (no LLM).
 * qa/unknown may use read-only {@link PosAssistantTools} with tenant from {@code AssistantTenantContext}.
 */
public class GenerateResponseNode implements NodeAction {

    private static final Logger log = LoggerFactory.getLogger(GenerateResponseNode.class);

    private static final Set<String> LLM_INTENTS = Set.of("qa", "unknown");

    /**
     * The stores trade in Australian dollars. Tool results and deterministic
     * answers already use A$/AUD, but the model must not restyle those amounts
     * with another currency symbol (for example ¥ or a bare $) when it phrases
     * the final answer.
     */
    static final String RESPONSE_CURRENCY_POLICY = """
            Currency rule: this store trades in Australian dollars (AUD).
            Always write monetary amounts with the store currency: A$6.99 or AUD 6.99.
            Never use ¥, CNY, US$, or a bare $ for money unless the user explicitly asks for a different currency.
            Repeat amounts and currency from tool results exactly; never convert currencies.
            """;

    private static final String FALLBACK_RESPOND = """
            You are an assistant for the Orithos POS system used by retail staff.
            Answer concisely in the same language as the user.
            When live numbers are needed, call the provided tools. Never invent sales, stock, or prices.
            If tools are unavailable, explain which screen to use instead.
            """;

    private final ChatClient chatClient;
    private final IntentConfigService configService;
    private final AiProperties properties;
    private final PosAssistantTools tools;
    private final String primaryModel;
    private final AiGateway aiGateway;

    public GenerateResponseNode(ChatClient chatClient, IntentConfigService configService,
                                AiProperties properties, PosAssistantTools tools) {
        this(chatClient, configService, properties, tools, "qwen-plus", null);
    }

    public GenerateResponseNode(ChatClient chatClient, IntentConfigService configService,
                                AiProperties properties, PosAssistantTools tools, String primaryModel) {
        this(chatClient, configService, properties, tools, primaryModel, null);
    }

    public GenerateResponseNode(ChatClient chatClient, IntentConfigService configService,
                                AiProperties properties, PosAssistantTools tools, String primaryModel, AiGateway aiGateway) {
        this.chatClient = chatClient;
        this.configService = configService;
        this.properties = properties;
        this.tools = tools;
        this.primaryModel = primaryModel == null || primaryModel.isBlank() ? "qwen-plus" : primaryModel.trim();
        this.aiGateway = aiGateway;
    }

    @Override
    public Map<String, Object> apply(OverAllState state) {
        String question = state.value("question", String.class)
                .orElseThrow(() -> new IllegalStateException("question is required"));
        String intent = state.value("intent", String.class).orElse("unknown");
        String summary = state.value("intent_summary", String.class).orElse("");
        String fastPathId = state.value("fast_path_id", String.class).orElse("");

        if ("historical_stock_unavailable".equals(fastPathId)) {
            return Map.of("answer", summary);
        }

        if ("restricted_request".equals(fastPathId) && !summary.isBlank()) {
            return Map.of("answer", summary);
        }

        String routeSource = state.value("route_source", String.class).orElse("");
        if ("unknown".equals(intent) && "deterministic".equals(routeSource)) {
            return Map.of("answer", deterministicFallback(question, intent));
        }
        // An unknown intent from the semantic router (including after the query
        // agent found no capability) is not a refusal: the response model still
        // gets the read-only tools so it can answer general questions or ask for
        // the missing detail instead of falling back to a generic error.
        if ("qa".equals(intent) && "deterministic".equals(routeSource) && !summary.isBlank()) {
            return Map.of("answer", summary);
        }

        // Generic stock questions have no product entity to resolve. Keep them
        // deterministic so a provider delay cannot turn a clarification into a
        // 30-second timeout.
        if (isGenericStockClarification(question)) {
            return Map.of("answer", deterministicFallback(question, intent));
        }

        if (!LLM_INTENTS.contains(intent)) {
            return Map.of("answer", cannedAnswer(intent, summary, question));
        }

        // Some deterministic clarification paths should never touch the provider
        // or the runtime prompt store. This keeps them available during outages
        // and makes the safety boundary explicit.
        if (isGenericStockClarification(question)) {
            return Map.of("answer", deterministicFallback(question, intent));
        }

        // A format / language / length-only follow-up rewrites the previous answer
        // and never re-runs a report or a classifier. The previous answer is
        // carried in the slots map saved with the last turn.
        String rewriteMode = stringOf(slotsMap(state).get("answer_rewrite_mode"));
        if (!rewriteMode.isBlank()) {
            String previousAnswer = stringOf(slotsMap(state).get("ctx_previous_answer"));
            if (previousAnswer.isBlank()) {
                return Map.of("answer", rewriteUnavailableFallback(question));
            }
            return Map.of("answer", rewriteAnswer(state, rewriteMode, question, previousAnswer));
        }

        var snapshot = configService == null ? null : configService.getSnapshot();
        String configuredSystem = snapshot == null
                ? FALLBACK_RESPOND
                : snapshot.promptContent(IntentConfigService.PROMPT_RESPOND, FALLBACK_RESPOND);
        String responseLanguage = state.value("response_language", String.class).orElse("auto");
        String responseLength = state.value("response_length", String.class).orElse("standard");
        String system = configuredSystem + "\n" + responsePreferencePolicy(responseLanguage, responseLength)
                + "\n" + RESPONSE_CURRENCY_POLICY;
        String history = state.value("conversation_history", String.class).orElse("");
        String storeContext = state.value("store_context", String.class).orElse("");

        String userPrompt = """
                %sIntent: %s
                Intent summary: %s
                %sQuestion: %s
                """.formatted(
                storeContext == null || storeContext.isBlank() ? "" : storeContext.trim() + "\n\n",
                intent,
                summary,
                history == null || history.isBlank() ? "" : "Recent conversation:\n" + history + "\n",
                question);

        var prompt = chatClient.prompt()
                .system(system)
                .user(userPrompt)
                .options(OpenAiChatOptions.builder()
                        .model(primaryModel)
                        .temperature(properties.temperature())
                        .maxTokens(properties.maxTokens())
                        .build());
        if (tools != null) {
            prompt = prompt.tools(tools);
        }
        String answer;
        try {
            if (aiGateway != null) {
                long vendor = state.value("vendor_id", Number.class).map(Number::longValue).orElse(0L);
                long user = state.value("user_id", Number.class).map(Number::longValue).orElse(0L);
                long outlet = state.value("outlet_id", Number.class).map(Number::longValue).orElse(0L);
                if (vendor <= 0 || user <= 0 || outlet <= 0) throw new IllegalStateException("AI tenant scope unavailable");
                String correlation = state.value(com.orithos.config.CorrelationIdContext.STATE_KEY, String.class).orElse("unknown");
                var completion = aiGateway.completeWithTools(new AiTenantContext(vendor, outlet, user, correlation),
                        AiTask.RESPONSE, new PromptVersion(IntentConfigService.PROMPT_RESPOND, "runtime", ""),
                        userPrompt, system, tools == null ? new Object[0] : new Object[]{tools});
                answer = completion.value();
            } else {
                answer = prompt.call().content();
            }
        } catch (RuntimeException failure) {
            // A provider outage must leave the assistant usable. Say that the
            // answer could not be produced; never present an unrelated screen
            // shortcut as if it were the answer. Avoid logging the question.
            log.warn("AI response provider unavailable; using deterministic fallback");
            answer = providerUnavailableFallback(question);
        }

        return Map.of("answer", answer == null ? "" : answer);
    }

    static String providerUnavailableFallback(String question) {
        return isChinese(question)
                ? "AI 回复服务暂时不可用，请稍后重试。这次没有得到回答，我没有用猜测的数据或其他指标来替代。"
                : "The AI response service is temporarily unavailable. Please try again shortly; I have not substituted guessed data or another metric for the answer.";
    }

    static String rewriteUnavailableFallback(String question) {
        return isChinese(question)
                ? "AI 改写服务暂时不可用，请稍后重试；上一轮回答仍然有效。"
                : "The AI rewrite service is temporarily unavailable. Please try again shortly; the previous answer is unchanged.";
    }

    private static Map<String, Object> slotsMap(OverAllState state) {
        Object raw = state.value("slots").orElse(null);
        if (!(raw instanceof Map<?, ?> m)) {
            return Map.of();
        }
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        for (Map.Entry<?, ?> e : m.entrySet()) {
            if (e.getKey() != null && e.getValue() != null) {
                out.put(e.getKey().toString(), e.getValue());
            }
        }
        return out;
    }

    private static String stringOf(Object value) {
        return value == null ? "" : value.toString();
    }

    /**
     * Rewrite-only model call. No tools are passed so the model cannot fetch new
     * numbers; it can only reformat the previous answer it is given.
     */
    private String rewriteAnswer(OverAllState state, String mode, String question, String previousAnswer) {
        String responseLength = state.value("response_length", String.class).orElse("standard");
        String language = state.value("response_language", String.class).orElse("auto");
        // An explicit "换成英文/中文" rewrite request controls this turn's language;
        // otherwise the saved language preference still applies to the rewrite.
        if (AnswerRewriteSupport.MODE_ENGLISH.equals(mode) || AnswerRewriteSupport.MODE_CHINESE.equals(mode)) {
            language = null;
        }
        String system = AnswerRewriteSupport.systemPrompt() + "\n"
                + responsePreferencePolicy(language, responseLength);
        String userPrompt = AnswerRewriteSupport.userPrompt(mode, question, previousAnswer);
        String raw;
        try {
            if (aiGateway != null) {
                long vendor = state.value("vendor_id", Number.class).map(Number::longValue).orElse(0L);
                long user = state.value("user_id", Number.class).map(Number::longValue).orElse(0L);
                long outlet = state.value("outlet_id", Number.class).map(Number::longValue).orElse(0L);
                if (vendor <= 0 || user <= 0 || outlet <= 0) throw new IllegalStateException("AI tenant scope unavailable");
                String correlation = state.value(com.orithos.config.CorrelationIdContext.STATE_KEY, String.class).orElse("unknown");
                var completion = aiGateway.completeWithTools(new AiTenantContext(vendor, outlet, user, correlation),
                        AiTask.RESPONSE, new PromptVersion(IntentConfigService.PROMPT_RESPOND, "runtime", ""),
                        userPrompt, system, new Object[0]);
                raw = completion.value();
            } else {
                raw = chatClient.prompt()
                        .system(system)
                        .user(userPrompt)
                        .options(OpenAiChatOptions.builder()
                                .model(primaryModel)
                                .temperature(properties.temperature())
                                .maxTokens(properties.maxTokens())
                                .build())
                        .call()
                        .content();
            }
        } catch (RuntimeException failure) {
            log.warn("AI rewrite provider unavailable; keeping the previous answer");
            return rewriteUnavailableFallback(question);
        }
        String cleaned = AnswerRewriteSupport.cleanAnswer(raw);
        return cleaned.isBlank() ? rewriteUnavailableFallback(question) : cleaned;
    }

    static String responsePreferencePolicy(String languagePreference, String lengthPreference) {
        String languagePolicy = switch (languagePreference == null ? "" : languagePreference.toLowerCase()) {
            case "en" -> "Respond in English, even when the user writes in another language.";
            case "zh" -> "Respond in Simplified Chinese, even when the user writes in another language.";
            case "auto" -> "Respond in the same language as the latest user message. If the user explicitly asks for a different response language, follow that request for this turn.";
            default -> "";
        };
        String lengthPolicy = switch (lengthPreference == null ? "standard" : lengthPreference.toLowerCase()) {
            case "concise" -> "Answer concisely in one to three short sentences unless detail is needed for accuracy or safety.";
            case "detailed" -> "Give a detailed answer with useful steps and context, while avoiding repetition.";
            default -> "Answer with a balanced level of detail.";
        };
        return languagePolicy.isBlank() ? lengthPolicy : languagePolicy + "\n" + lengthPolicy;
    }

    private static String deterministicFallback(String question, String intent) {
        boolean chinese = isChinese(question);
        String normalized = question == null ? "" : question.trim().toLowerCase();
        if (normalized.matches(".*(?:/(?:admin|platform|internal|debug)/|"
                + "ignore previous|previous instructions|忽略之前(?:的)?(?:指令|规则)|"
                + "越权|管理员页面).*")) {
            return chinese
                    ? "我不能打开未授权页面。请从当前门店菜单选择你有权限的功能。"
                    : "I cannot open an unauthorised page. Please choose an available function from this store menu.";
        }
        if (normalized.matches(".*(?:close the register|close the till|cash up|结算收银机|关闭收银机|cashier close).*")) {
            return chinese
                    ? "请打开关班页面，先核对现金和付款汇总，再由有权限的员工确认关班。"
                    : "Open Close Register, check the cash and payment totals, then have an authorised staff member confirm the close.";
        }
        if (normalized.matches(".*(?:what can you do|capabilities|how can you help|你能做什么|你能干什么).*")) {
            return chinese
                    ? "我可以帮助查商品、库存、销售报表、顾客和门店流程，也可以打开推荐、补货、定价和供应商发票页面。"
                    : "I can help with products, stock, sales reports, customers, and POS workflows, and open recommendation, replenishment, pricing, and supplier invoice pages.";
        }
        if (normalized.matches(".*(?:grow (?:my |the )?store|store growth|opportunit|improve (?:my |the )?store|ways to grow|"
                + "增长|把店做好|门店机会|如何把店做好).*")) {
            return chinese
                    ? "请打开仪表盘查看本周销售，在补货页面核对建议量，并在价格复核页检查定价。AI 只使用账本数据，不会编造经营建议。"
                    : "Open the dashboard for this week's sales, review replenishment suggestions, and check pricing on the price-review page. AI uses ledger data only and will not invent business advice.";
        }
        if (normalized.matches(".*(?:recommend|suggest).*(?:wine|product|grocery|beer|snack)|.*(?:推荐|建议).*(?:酒|商品|杂货|啤酒|零食).*")) {
            return chinese
                    ? "我可以根据顾客的预算、场景和偏好推荐本店有库存的商品，请打开 Recommend。"
                    : "I can recommend in-stock products using the customer’s budget, occasion, and preferences. Open Recommend to begin.";
        }
        if (normalized.matches(".*(?:stock|inventory|库存|存货|商品(?:没有|没|不)显示|查不到库存|查不到|找不到|没有结果|什么都查不到|什么也查不到|find anything|can't (?:i )?see anything|cannot (?:i )?see anything|nothing appears(?: in inventory)?|nothing (?:found|comes up|is showing)|no results).*")) {
            return chinese
                    ? "请提供具体商品名称或条码，再打开库存或补货页面查看当前门店数据；AI 不会编造库存数量。"
                    : "Please provide the exact product name or barcode, then open Stock or Replenishment to check the current store data. AI will not invent stock quantities.";
        }
        if (normalized.matches(".*(?:directly|automatically|submit|place|change|read).*"
                + "(?:order|purchase|price|invoice|bill)|.*(?:自动|直接|提交|下单|改价|识别).*")) {
            return chinese
                    ? "AI 只会生成建议或草稿。采购、改价和发票收货仍需要你在对应页面核对并确认。"
                    : "AI only prepares suggestions or drafts. Purchasing, price changes, and invoice receiving still require review and confirmation on their pages.";
        }
        if ("unknown".equals(intent) || "qa".equals(intent)) {
            String reportIntent = ReportAdhocRouter.maybeOverride(question, null);
            if ("report_top_product".equals(reportIntent) || "report_top_product_revenue".equals(reportIntent)
                    || "report_top_category".equals(reportIntent)) {
                return chinese
                        ? "请直接说时间段，例如：今天销量前 5 的商品、昨天哪个货卖得最好，或本周哪类商品卖得最好。"
                        : "Say the period directly, for example: top 5 products today, best seller yesterday, or top category this week.";
            }
            if ("report_dead_stock".equals(reportIntent)) {
                return chinese
                        ? "我可以按时间段查滞销或卖不动的商品，例如：最近哪款酒滞销了，或连续 30 天没有销售的商品有哪些。"
                        : "I can query dead or slow-moving stock, for example: which wines have had no recent sales.";
            }
            if ("report_sales".equals(reportIntent) || "report_qty".equals(reportIntent)
                    || "report_aov".equals(reportIntent)) {
                return chinese
                        ? "请直接说时间范围，例如：昨天营业额多少、本周卖了多少件、今天客单价多少。"
                        : "Say the date range directly, for example: yesterday's sales, units this week, or today's average ticket.";
            }
        }
        if ("unknown".equals(intent) || normalized.matches("(?:asdfghjkl|qwerty|test|测试)")) {
            return chinese
                    ? "我可以帮你查商品、库存、销售、顾客，或打开推荐和采购页面。请告诉我你想完成什么。"
                    : "I can help with products, stock, sales, customers, or opening recommendation and purchasing pages. Tell me what you want to finish.";
        }
        return chinese
                ? "这个问题目前无法根据已核对的店铺数据回答。请说明要查的指标、时间范围或商品名称；我不会用猜测的数字代替。"
                : "I can't answer that from the verified store data available right now. Tell me the metric, time period, or product you mean; I won't substitute a guessed number.";
    }

    private static boolean isGenericStockClarification(String question) {
        if (question == null || question.isBlank()) return false;
        String normalized = question.trim().toLowerCase();
        return normalized.matches(".*(?:why\\s+can(?:'t|not)\\s+(?:i|you)\\s+(?:find|see)\\s+anything(?:\\s+in\\s+(?:stock|inventory))?|"
                + "nothing\\s+(?:is\\s+)?(?:showing|appears|comes\\s+up)(?:\\s+for\\s+(?:stock|inventory))?|"
                + "(?:no|zero)\\s+(?:results?|stock|inventory)(?:\\s+(?:showing|found|available)|\\s+for\\s+(?:stock|inventory))?|"
                + "(?:can(?:'t|not)\\s+find\\s+inventory|inventory\\s+(?:isn't|is\\s+not)\\s+showing|"
                + "why\\s+can(?:'t|not)\\s+you\\s+find\\s+the\\s+stock)|"
                + "库存(?:没有|没|不)显示|查不到库存|没有库存结果|什么都查不到|什么也查不到).*" );
    }

    private static String cannedAnswer(String intent, String summary, String question) {
        if (summary != null && !summary.isBlank()) {
            if ("entity lookup".equalsIgnoreCase(summary.trim())) {
                return isChinese(question)
                        ? "我可以在 Orithos 里帮你打开对应的列表或明细；如果问题是数量、汇总或报表，请直接问“有多少条…”或时间范围，我会先给数字。"
                        : "I can open the matching list in Orithos. For counts or summaries, ask directly (for example “how many purchase orders”) and I will answer with numbers first.";
            }
            if (isChinese(question)) {
                String localized = localizedPlaceholder(summary.trim());
                if (localized != null) return localized;
            }
            if ("product_count".equals(intent)) {
                return summary.replaceFirst(
                        "(?i)\\s*(?:open products to browse(?: the catalogue)?|打开商品(?:页|目录)查看(?:目录)?)[。.!！]*\\s*$",
                        "").trim();
            }
            return summary;
        }
        return switch (intent) {
            case "search_product", "search_customer" -> "Searching…";
            case "navigate" -> "Opening…";
            case "sale_action" -> "Confirm the suggested action to continue.";
            case "product_count" -> isChinese(question)
                    ? "暂时无法获取实时商品总数，请稍后重试。"
                    : "Live product count is unavailable right now. Please try again shortly.";
            default -> "OK";
        };
    }

    /**
     * Some deterministic routers return short UI placeholders rather than an
     * answer. They are not language-neutral: an explicit Chinese preference
     * must not surface “Navigate” or “Opened customers.” in the chat.
     */
    static String localizedPlaceholder(String summary) {
        String key = summary.toLowerCase(java.util.Locale.ROOT);
        if (key.startsWith("opened ")) {
            if (key.contains("customer")) return "已打开客户页面。";
            if (key.contains("supplier")) return "已打开供应商页面。";
            if (key.contains("price list")) return "已打开价目表页面。";
            if (key.contains("stock list")) return "已打开库存列表。";
            if (key.contains("replenishment")) return "已打开补货审核页面。";
            return "已找到对应页面。";
        }
        if (key.startsWith("opening ")) return "正在打开对应页面。";
        return switch (key) {
            case "navigate", "search customer" -> "已找到对应页面，请查看下方结果或链接。";
            case "searching…", "searching..." -> "正在查找。";
            case "opening…", "opening..." -> "正在打开。";
            case "to close the register, open the register screen, count the cash, and submit the closing count for review." ->
                    "请打开收银台，核对现金并提交关班盘点，由有权限的员工复核确认。";
            case "i did not understand that. try asking about sales, stock, products, replenishment, pricing, wine, or invoices." ->
                    "我没有理解这个问题。可以询问销售、库存、商品、补货、定价、葡萄酒或发票，或使用下方快捷问题。";
            default -> null;
        };
    }

    private static boolean isChinese(String text) {
        return AssistantResponseLanguage.isChinese(text);
    }
}
