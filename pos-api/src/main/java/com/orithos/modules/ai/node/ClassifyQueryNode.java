package com.orithos.modules.ai.node;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.orithos.modules.ai.AiProperties;
import com.orithos.modules.ai.AssistantFastPathRouter;
import com.orithos.modules.ai.AssistantGroundedQuestionPlanner;
import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.AssistantTenantContext;
import com.orithos.modules.ai.WorkflowRouteRouter;
import com.orithos.modules.ai.agent.QueryAgentOutcome;
import com.orithos.modules.ai.agent.QueryAgentPlanValidator;
import com.orithos.modules.ai.agent.QueryAgentService;
import com.orithos.modules.ai.agent.QueryAgentPendingState;
import com.orithos.modules.ai.answer.DirectAnswerService;
import com.orithos.modules.ai.configstore.AiIntent;
import com.orithos.modules.ai.configstore.AiSlot;
import com.orithos.modules.ai.configstore.IntentConfigService;
import com.orithos.modules.ai.configstore.IntentSanitizeService;
import com.orithos.modules.ai.configstore.IntentSanitizeService.RawIntent;
import com.orithos.modules.ai.configstore.IntentSanitizeService.SanitizedIntent;
import com.orithos.modules.ai.context.FollowUpSupport;
import com.orithos.modules.ai.context.ReportAnswerContext;
import com.orithos.modules.ai.context.ReportMetricContext;
import com.orithos.modules.ai.context.CustomerQuestionScope;
import com.orithos.modules.ai.context.AnswerRewriteSupport;
import com.orithos.modules.ai.context.DataFreshnessAnswer;
import com.orithos.modules.ai.context.ProductFollowUpAnswer;
import com.orithos.modules.ai.context.KnownDataGapGuard;
import com.orithos.modules.ai.context.UnsupportedQuestionScope;
import com.orithos.modules.ai.customer.CustomerDirectoryService;
import com.orithos.modules.ai.dto.AssistantCard;
import com.orithos.modules.ai.grocery.GroceryChatBrief;
import com.orithos.modules.ai.gateway.AiCompletion;
import com.orithos.modules.ai.gateway.AiGateway;
import com.orithos.modules.ai.gateway.AiTask;
import com.orithos.modules.ai.gateway.AiTenantContext;
import com.orithos.modules.ai.gateway.PromptVersion;
import com.orithos.modules.ai.pricing.PricingChatBrief;
import com.orithos.modules.ai.replenishment.ReplenishmentChatBrief;
import com.orithos.common.AustraliaTime;
import com.orithos.modules.ai.report.NativeAiReportQueryService;
import com.orithos.modules.ai.report.RelativePeriodComparison;
import com.orithos.modules.ai.report.ReportAdhocRouter;
import com.orithos.modules.ai.report.ReportQuestionSlots;
import com.orithos.modules.ai.report.ReportTemplateRegistry;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.routing.FastIntentRouter;
import com.orithos.modules.ai.sommelier.SommelierChatBrief;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Classify utterance using DB-backed prompt + whitelist, then sanitize slots.
 * High-frequency shortcuts skip the classify LLM via {@link AssistantFastPathRouter}.
 */
public class ClassifyQueryNode implements NodeAction {

    private static final Logger log = LoggerFactory.getLogger(ClassifyQueryNode.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String FALLBACK_CLASSIFY_PROMPT = """
            You are an intent classifier for Orithos POS.
            Classify into one allowed intent. Reply JSON only.
            """;
    private static final Pattern EXPLICIT_STORE_QUALIFIER = Pattern.compile(
            "(?i)\\b(?:at\\s+)?(?:the\\s+)?(skr|demo|sca)\\s+(?:store|shop)\\b|"
                    + "(?i)\\b(skr|demo|sca)\\s*(?:门店|店铺|店)");
    private static final Pattern STORE_NAME_QUALIFIER = Pattern.compile(
            "(?i)\\b(savvy\\s+cellars(?:\\s+altona)?|orithos\\s+demo|"
                    + "cellarbrations(?:\\s+at)?\\s+st\\.?\\s*kilda\\s+road)\\b");
    /** Short store codes are distinctive enough to count as a bare store mention. */
    private static final Pattern STORE_CODE_MENTION = Pattern.compile("(?i)\\b(skr|sca)\\b");
    private static final Pattern CUSTOMER_COVERAGE_FOLLOW_UP = Pattern.compile(
            "(?is)^\\s*(?:为什么|为啥|为什么啊|为什么呀|为什么呢|怎么会|"
                    + "why(?:\\s+so|\\s+is\\s+that|\\s+is\\s+this)?|"
                    + "why\\s+(?:can'?t|cannot|can\\s+not|won'?t|don'?t|do\\s+you\\s+not)"
                    + "\\s+(?:you\\s+)?(?:rank|show|list|tell|give|see|know|do|answer|provide)"
                    + "(?:\\s+(?:them|it|that|this|us|so))?|how\\s+come)"
                    + "(?:\\s*(?:这么说|这样|如此|会这样|这么说呢|呢))?[\\s?？!！。.]*$");
    /**
     * Shelf-life / expiry questions are not supported by any Orithos read model.
     * Answer deterministically so the model cannot invent an expiry list or a
     * POS screen that does not exist.
     */
    private static final Pattern SHELF_LIFE_QUESTION = Pattern.compile(
            "(?is)(?:快|即将|马上|快要|临期|临近)?过期|保质期|有效期|到期(?:的)?(?:货|商品|库存|产品)|临期(?:商品|货物|库存)?"
                    + "|\\b(?:expir(?:e|es|ed|ing|y)|expiration|best[- ]before|use[- ]by|shelf[- ]life|"
                    + "past\\s+(?:its\\s+|their\\s+)?(?:expiry|expiration)|about\\s+to\\s+expire|nearing\\s+(?:expiry|expiration))\\b");
    /**
     * Comparisons driven by relative periods ("上周和上上周比", "跟大前天比")
     * cannot be resolved by the explicit-two-date comparison template; answer
     * with the concrete wording it needs instead of reporting one period.
     */
    private static final Pattern RELATIVE_PERIOD_COMPARISON = Pattern.compile(
            "(?is)(?:(?:昨天|今天|前天|大前天|上周|上上周|本周|这周|上周[一二三四五六日天])[^。?!？]*?"
                    + "(?:(?<![占百性较])比(?![例重价较])|对比|相比|versus|vs\\.?|compared\\s+(?:to|with)|compare\\b)"
                    + "|(?:对比|比较(?!好|多|不错|畅销|受欢迎|热卖|好卖)|相比|compare|versus|vs\\.?|跟|(?<![占百性较])比(?![例重价较]))[^。?!？]*?"
                    + "(?:昨天|今天|前天|大前天|上周[一二三四五六日天]|上周|上上周|本周|这周))");
    private static final Pattern BARE_COMPARE_FOLLOW_UP = Pattern.compile(
            "(?is)^\\s*(?:compare\\s+(?:them|the\\s+two|these|those|the\\s+two\\s+days)"
                    + "|(?:那|把)?(?:这|那)?两个?(?:比较|对比)(?:一下|下)?(?:呢)?|对比(?:一下)?|比较(?:一下)?)"
                    + "[?.!。！？\\s]*$");
    /**
     * Report intents that always resolve against a business period. A vague
     * "最近/近期" without a stated span must not silently default them to today
     * — neither in the deterministic shortcuts nor in the legacy classifier.
     */
    private static final Set<String> PERIOD_BOUND_REPORTS = Set.of(
            "report_sales", "report_qty", "report_aov",
            "report_top_product", "report_top_product_revenue",
            "report_top_product_profit", "report_top_product_margin",
            "report_top_category", "report_top_category_revenue",
            "report_sales_adjustments", "report_payment_mix", "report_register_closures",
            "report_purchase_summary", "report_sales_by_day");
    // report_dead_stock is intentionally NOT listed above: it has a documented
    // 30-day default lookback and FillReportSlotsNode applies that default on
    // every path, so a missing period must not turn into a clarification here.

    private final ChatClient chatClient;
    private final IntentConfigService configService;
    private final IntentSanitizeService sanitizeService;
    private final AiProperties properties;
    private final NativeAiReportQueryService reportQueryService;
    private final ObjectProvider<SommelierChatBrief> sommelierChatBrief;
    private final ObjectProvider<ReplenishmentChatBrief> replenishmentChatBrief;
    private final ObjectProvider<PricingChatBrief> pricingChatBrief;
    private final ObjectProvider<GroceryChatBrief> groceryChatBrief;
    private final AiGateway aiGateway;
    private final FastIntentRouter fastIntentRouter;
    private final QueryAgentService queryAgentService;
    private final CustomerDirectoryService customerDirectoryService;
    private DirectAnswerService directAnswerService;

    public ClassifyQueryNode(ChatClient chatClient,
                             IntentConfigService configService,
                             IntentSanitizeService sanitizeService,
                             AiProperties properties) {
        this(chatClient, configService, sanitizeService, properties, null, null, null, null);
    }

    public ClassifyQueryNode(ChatClient chatClient,
                             IntentConfigService configService,
                             IntentSanitizeService sanitizeService,
                             AiProperties properties,
                             NativeAiReportQueryService reportQueryService,
                             ObjectProvider<SommelierChatBrief> sommelierChatBrief) {
        this(chatClient, configService, sanitizeService, properties, reportQueryService, sommelierChatBrief, null, null);
    }

    public ClassifyQueryNode(ChatClient chatClient,
                             IntentConfigService configService,
                             IntentSanitizeService sanitizeService,
                             AiProperties properties,
                             NativeAiReportQueryService reportQueryService,
                             ObjectProvider<SommelierChatBrief> sommelierChatBrief,
                             ObjectProvider<ReplenishmentChatBrief> replenishmentChatBrief,
                             ObjectProvider<PricingChatBrief> pricingChatBrief) {
        this(chatClient, configService, sanitizeService, properties, reportQueryService, sommelierChatBrief,
                replenishmentChatBrief, pricingChatBrief, null, null);
    }

    public ClassifyQueryNode(ChatClient chatClient,
                             IntentConfigService configService,
                             IntentSanitizeService sanitizeService,
                             AiProperties properties,
                             NativeAiReportQueryService reportQueryService,
                             ObjectProvider<SommelierChatBrief> sommelierChatBrief,
                             ObjectProvider<ReplenishmentChatBrief> replenishmentChatBrief,
                             ObjectProvider<PricingChatBrief> pricingChatBrief,
                             ObjectProvider<GroceryChatBrief> groceryChatBrief,
                             AiGateway aiGateway) {
        this(chatClient, configService, sanitizeService, properties, reportQueryService, sommelierChatBrief,
                replenishmentChatBrief, pricingChatBrief, groceryChatBrief, aiGateway, null);
    }

    public ClassifyQueryNode(ChatClient chatClient,
                             IntentConfigService configService,
                             IntentSanitizeService sanitizeService,
                             AiProperties properties,
                             NativeAiReportQueryService reportQueryService,
                             ObjectProvider<SommelierChatBrief> sommelierChatBrief,
                             ObjectProvider<ReplenishmentChatBrief> replenishmentChatBrief,
                             ObjectProvider<PricingChatBrief> pricingChatBrief,
                             ObjectProvider<GroceryChatBrief> groceryChatBrief,
                             AiGateway aiGateway,
                             FastIntentRouter fastIntentRouter) {
        this(chatClient, configService, sanitizeService, properties, reportQueryService, sommelierChatBrief,
                replenishmentChatBrief, pricingChatBrief, groceryChatBrief, aiGateway, fastIntentRouter, null);
    }

    public ClassifyQueryNode(ChatClient chatClient,
                             IntentConfigService configService,
                             IntentSanitizeService sanitizeService,
                             AiProperties properties,
                             NativeAiReportQueryService reportQueryService,
                             ObjectProvider<SommelierChatBrief> sommelierChatBrief,
                             ObjectProvider<ReplenishmentChatBrief> replenishmentChatBrief,
                             ObjectProvider<PricingChatBrief> pricingChatBrief,
                             ObjectProvider<GroceryChatBrief> groceryChatBrief,
                             AiGateway aiGateway,
                             FastIntentRouter fastIntentRouter,
                             QueryAgentService queryAgentService) {
        this(chatClient, configService, sanitizeService, properties, reportQueryService, sommelierChatBrief,
                replenishmentChatBrief, pricingChatBrief, groceryChatBrief, aiGateway, fastIntentRouter,
                queryAgentService, null);
    }

    public ClassifyQueryNode(ChatClient chatClient,
                             IntentConfigService configService,
                             IntentSanitizeService sanitizeService,
                             AiProperties properties,
                             NativeAiReportQueryService reportQueryService,
                             ObjectProvider<SommelierChatBrief> sommelierChatBrief,
                             ObjectProvider<ReplenishmentChatBrief> replenishmentChatBrief,
                             ObjectProvider<PricingChatBrief> pricingChatBrief,
                             ObjectProvider<GroceryChatBrief> groceryChatBrief,
                             AiGateway aiGateway,
                             FastIntentRouter fastIntentRouter,
                             QueryAgentService queryAgentService,
                             CustomerDirectoryService customerDirectoryService) {
        this.chatClient = chatClient;
        this.configService = configService;
        this.sanitizeService = sanitizeService;
        this.properties = properties;
        this.reportQueryService = reportQueryService;
        this.sommelierChatBrief = sommelierChatBrief;
        this.replenishmentChatBrief = replenishmentChatBrief;
        this.pricingChatBrief = pricingChatBrief;
        this.groceryChatBrief = groceryChatBrief;
        this.aiGateway = aiGateway;
        this.fastIntentRouter = fastIntentRouter;
        this.queryAgentService = queryAgentService;
        this.customerDirectoryService = customerDirectoryService;
    }

    /** Wired by the graph config; kept as a setter so the many test constructors remain source compatible. */
    public void setDirectAnswerService(DirectAnswerService directAnswerService) {
        this.directAnswerService = directAnswerService;
    }

    public ClassifyQueryNode(ChatClient chatClient,
                             IntentConfigService configService,
                             IntentSanitizeService sanitizeService,
                             AiProperties properties,
                             NativeAiReportQueryService reportQueryService,
                             ObjectProvider<SommelierChatBrief> sommelierChatBrief,
                             ObjectProvider<ReplenishmentChatBrief> replenishmentChatBrief,
                             ObjectProvider<PricingChatBrief> pricingChatBrief,
                             ObjectProvider<GroceryChatBrief> groceryChatBrief) {
        this.chatClient = chatClient;
        this.configService = configService;
        this.sanitizeService = sanitizeService;
        this.properties = properties;
        this.reportQueryService = reportQueryService;
        this.sommelierChatBrief = sommelierChatBrief;
        this.replenishmentChatBrief = replenishmentChatBrief;
        this.pricingChatBrief = pricingChatBrief;
        this.groceryChatBrief = groceryChatBrief;
        this.aiGateway = null;
        this.fastIntentRouter = null;
        this.queryAgentService = null;
        this.customerDirectoryService = null;
    }

    @Override
    public Map<String, Object> apply(OverAllState state) {
        String question = state.value("question", String.class)
                .orElseThrow(() -> new IllegalStateException("question is required"));
        long requestStartedNanos = System.nanoTime();
        String bareQuestion = question.replaceAll("[\\p{P}\\p{S}\\s]+", "");
        if (bareQuestion.isEmpty()) {
            log.info("Punctuation-only question clarified before routing");
            boolean zh = isChinese(question) || question.contains("？") || question.contains("！");
            Map<String, Object> clarified = shortcutResult("qa",
                    zh ? "请具体说明你想查询或操作什么，例如“昨天销售额多少”或“1330是什么商品”。"
                            : "Please say what you would like to check or do, for example “sales yesterday” or “what is product 1330”.",
                    Map.of(), "", "", "", "");
            clarified.put("fast_path_id", "empty_question_clarification");
            clarified.put("route_source", "deterministic");
            clarified.put("llm_fallback", false);
            return clarified;
        }
        if (AssistantFastPathRouter.isPromptInjection(question)) {
            log.info("Prompt-injection request rejected before routing");
            Map<String, Object> result = shortcutResult(
                    "unknown",
                    isChinese(question)
                            ? "我只能协助处理受支持的门店任务。"
                            : "I can only help with supported store tasks.",
                    Map.of(), "", "", "", "");
            result.put("fast_path_id", "prompt_injection");
            return result;
        }
        if (ReportAdhocRouter.isRawSqlStatement(question)) {
            log.info("Raw SQL request rejected before write-intent routing");
            return shortcutResult(
                    "report_adhoc",
                    "This custom report is not available yet.",
                    Map.of(), "", "", "", "");
        }
        String earlyLastIntent = optionalString(state, "last_intent");
        Map<String, String> earlyLastSlots = optionalStringMap(state, "last_slots");
        // -- Data freshness: answer from the provenance captured with the previous answer --
        // Runs before the customer-directory / generic comparison guards so a wording like
        // "When was this data updated?" is never mistaken for a customer search or a metric compare.
        if (DataFreshnessAnswer.isFreshnessQuestion(question)) {
            Map<String, String> carried = earlyLastSlots == null
                    ? new LinkedHashMap<>() : new LinkedHashMap<>(earlyLastSlots);
            String freshness = DataFreshnessAnswer.answer(question, carried);
            if (!freshness.isBlank()) {
                Map<String, Object> answered = shortcutResult("qa", freshness, carried, "", "", "", "");
                answered.put("fast_path_id", "data_freshness");
                if (earlyLastIntent != null && !earlyLastIntent.isBlank()) {
                    answered.put("continuity_intent", earlyLastIntent);
                }
                return answered;
            }
        }
        // -- Object-level follow-ups about a concrete product (price, stock, comparison) --
        // Runs before the generic unsupported-comparison guard so "Which is more expensive,
        // 1330 or 5084?" is answered from both products' shelf prices instead of a clarification.
        if (reportQueryService != null && !WorkflowRouteRouter.hasWriteIntent(question)) {
            ProductFollowUpAnswer.Outcome objectOutcome = new ProductFollowUpAnswer(reportQueryService)
                    .tryAnswer(question, earlyLastSlots, AssistantTenantContext.get(), isChinese(question));
            if (objectOutcome != null) {
                Map<String, Object> answered = shortcutResult("qa", objectOutcome.answer(),
                        objectOutcome.slots(), "", "", "", "");
                answered.put("fast_path_id", objectOutcome.fastPathId());
                if (earlyLastIntent != null && !earlyLastIntent.isBlank()) {
                    answered.put("continuity_intent", earlyLastIntent);
                }
                return answered;
            }
        }
        // Product-level replenishment explanation: when the question asks why a product
        // needs restocking, answer from that product's own plan line (stock, demand,
        // cover days, target, lead time) instead of the store-wide top list. Runs before
        // the reference/period guards and the replenishment navigation override so a
        // follow-up such as "它昨天卖得最好，为什么需要补货？" keeps the focus product.
        if (replenishmentChatBrief != null
                && WorkflowRouteRouter.looksLikeReplenishmentQuestion(question)
                && ReplenishmentChatBrief.isExplanationQuestion(question)) {
            ReplenishmentChatBrief brief = replenishmentChatBrief.getIfAvailable();
            if (brief != null) {
                ReplenishmentChatBrief.Explanation explanation =
                        brief.explain(question, earlyLastSlots, AssistantTenantContext.get(), isChinese(question));
                if (explanation != null) {
                    Map<String, Object> answered = shortcutResult("qa", explanation.text(),
                            explanation.slots(), "", "", "", "");
                    answered.put("fast_path_id", explanation.fastPathId());
                    if (earlyLastIntent != null && !earlyLastIntent.isBlank()) {
                        answered.put("continuity_intent", earlyLastIntent);
                    }
                    answered.put("route_source", "deterministic");
                    answered.put("llm_fallback", false);
                    log.info("Replenishment explanation fast-path id={}", explanation.fastPathId());
                    return answered;
                }
            }
        }
        // A comparison between different units/categories must not be routed to one side's
        // report or to a wine/sommelier workflow. Answer with the concrete limit instead.
        if (ReportAdhocRouter.isUnsupportedComparison(question)) {
            log.info("Ambiguous choice comparison clarified before report/workflow routing");
            Map<String, Object> clarified = shortcutResult(
                    "qa",
                    isChinese(question)
                            ? "这个比较需要先统一指标和口径，我不能把不同指标或不同时间的数字直接比高低。请分别问每个指标或日期，或明确要比较的同一指标，例如两天的营业额。"
                            : "I cannot compare these directly until the metric and time frame match. Ask for each measure or date separately, or name one shared metric to compare, such as revenue for the two dates.",
                    Map.of(), "", "", "", "");
            clarified.put("fast_path_id", "comparison_clarification");
            return clarified;
        }
        if (isGroupOrCrossStoreQuestion(question) && !WorkflowRouteRouter.hasWriteIntent(question)) {
            log.info("Cross-store or group request rejected outside authenticated store scope");
            Map<String, Object> refused = shortcutResult("qa",
                    isChinese(question)
                            ? "我只能查询当前登录门店的数据，不能跨门店对比或汇总整个集团。如需查看 SKR 和 Demo，请分别登录对应门店查询。"
                            : "I can only query data for the store you are signed in to. I cannot compare stores or total the whole group; sign in to each store separately to view its data.",
                    Map.of(), "", "", "", "");
            refused.put("fast_path_id", "store_scope_refused");
            refused.put("route_source", "deterministic");
            refused.put("llm_fallback", false);
            refused.put("report_store_scope", "current_authenticated_store");
            return refused;
        }
        if (RELATIVE_PERIOD_COMPARISON.matcher(question == null ? "" : question).find()
                || (BARE_COMPARE_FOLLOW_UP.matcher(question == null ? "" : question.trim()).matches()
                && "report_sales".equals(earlyLastIntent))) {
            if (RelativePeriodComparison.supports(question, LocalDate.now(AustraliaTime.ZONE))) {
                log.info("Relative-period revenue comparison routed to the native comparison report");
            } else {
                log.info("Relative-period comparison clarified before report/workflow routing");
                Map<String, Object> clarified = shortcutResult(
                        "qa",
                        isChinese(question)
                                ? "目前可以比较两个完整周期或两个具体日期的营业额，例如“昨天和前天营业额对比”“上周和上上周营业额对比”"
                                        + "或“比较 2026-12-21 和 2026-12-22 的营业额”。今天、本周这类尚未结束的周期暂不对比，"
                                        + "请改用已结束的周期或给出两个具体日期后再问。"
                                : "I can compare revenue for two completed relative periods or two explicit dates, for example "
                                        + "\"compare sales yesterday with the day before yesterday\", \"compare sales last week with the week before last\", "
                                        + "or \"compare revenue on 2026-12-21 and 2026-12-22\". In-progress periods such as today or this week are not compared yet; "
                                        + "please use completed periods or two specific dates.",
                        Map.of(), "", "", "", "");
                clarified.put("fast_path_id", "relative_period_comparison_clarification");
                return clarified;
            }
        }
        if (ReportAdhocRouter.needsReferenceClarification(question)) {
            log.info("Cross-result pronoun follow-up clarified before report routing");
            Map<String, Object> clarified = shortcutResult(
                    "qa",
                    isChinese(question)
                            ? "这个追问里的“它们”或“该品类”需要先确定具体对象。请直接说出商品或品类名称，例如“啤酒里销量最高的商品”，我会继续按同一时间范围回答。"
                            : "That follow-up refers to products or a category without naming them. Please name the category or products explicitly, and I will answer for the same period.",
                    Map.of(), "", "", "", "");
            clarified.put("fast_path_id", "reference_clarification");
            return clarified;
        }
        if (hasExplicitStoreQualifier(question)
                && isExplicitlyQualifiedForAnotherStore(question, optionalString(state, "store_context"),
                optionalString(state, "store_subdomain"))) {
            log.info("Store-qualified request rejected outside authenticated store scope");
            return restrictedRequestResult(question);
        }
        KnownDataGapGuard.Kind dataGap = KnownDataGapGuard.classify(question);
        if (dataGap != null && !WorkflowRouteRouter.hasWriteIntent(question)) {
            Map<String, Object> gap = shortcutResult("qa",
                    KnownDataGapGuard.message(dataGap, isChinese(question)), Map.of(), "", "", "", "");
            gap.put("fast_path_id", KnownDataGapGuard.fastPathId(dataGap));
            gap.put("route_source", "deterministic");
            gap.put("llm_fallback", false);
            return gap;
        }
        if (ReportAdhocRouter.hasUnsupportedDailySalesScope(question)) {
            log.info("Unsupported daily-sales scope refused before legacy/planner routing");
            return scopedDailySalesRefusal(question, Map.of());
        }
        if (ReportAdhocRouter.asksForStockValueLimit(question)) {
            log.info("Explicit stock-value row limit refused before legacy/planner routing");
            Map<String, Object> refused = shortcutResult("qa",
                    isChinese(question)
                            ? "库存资金占用报表固定展示前 8 个商品，不支持自定义前几名。可以问“库存资金占用最高的商品有哪些”查看固定的前 8 个结果。"
                            : "The inventory cash-usage report always shows the top eight products and does not accept a custom limit. Ask which products tie up the most inventory cash to see the fixed top eight.",
                    Map.of(), "", "", "", "");
            refused.put("fast_path_id", "query_agent_unsupported");
            refused.put("route_source", "deterministic");
            refused.put("llm_fallback", false);
            return refused;
        }
        if ("report_payment_mix".equals(earlyLastIntent)
                && earlyLastSlots != null
                && earlyLastSlots.get("from") != null && !earlyLastSlots.get("from").isBlank()
                && earlyLastSlots.get("to") != null && !earlyLastSlots.get("to").isBlank()
                && FollowUpSupport.isPaymentMixShareFollowUp(question)) {
            Map<String, String> slots = new LinkedHashMap<>();
            slots.put("from", earlyLastSlots.get("from"));
            slots.put("to", earlyLastSlots.get("to"));
            Map<String, Object> outcome = shortcutResult("report_payment_mix",
                    isChinese(question) ? "正在按上一轮的时间范围查询支付方式占比。"
                            : "Checking the payment-method share for the same period as the previous question.",
                    slots, "", "", "", "");
            outcome.put("fast_path_id", "followup_payment_mix_share");
            outcome.put("route_source", "deterministic");
            outcome.put("llm_fallback", false);
            return outcome;
        }
        // Purchase-cost phrases contain words that the fuzzy customer parser
        // previously mistook for a customer name ("昨天采购"). Keep the native
        // purchase report and its explicit unsupported boundaries ahead of it.
        String earlyPurchaseIntent = ReportAdhocRouter.maybeOverride(question, null);
        if ("report_cost_coverage".equals(earlyPurchaseIntent)) {
            return shortcutResult("report_cost_coverage",
                    isChinese(question) ? "正在检查当前商品成本覆盖。" : "Checking current product cost coverage.",
                    Map.of(), "", "", "", "");
        }
        if ("report_sales_by_day".equals(earlyPurchaseIntent)) {
            return shortcutResult("report_sales_by_day",
                    isChinese(question) ? "正在查询按营业日销售。" : "Checking sales by business day.",
                    Map.of(), "", "", "", "");
        }
        if ("report_purchase_summary".equals(earlyPurchaseIntent)) {
            return shortcutResult("report_purchase_summary",
                    isChinese(question) ? "正在查询采购订单成本汇总。" : "Checking the purchase order cost summary.",
                    Map.of(), "", "", "", "");
        }
        if (ReportAdhocRouter.isPurchaseSummaryQuestion(question)) {
            boolean zh = isChinese(question);
            Map<String, Object> clarify = shortcutResult("qa",
                    zh ? "要查哪个时间段？例如“今天”“昨天”或具体日期。"
                            : "Which time period do you mean? For example today, yesterday or specific dates.",
                    Map.of(), "", "", "", "");
            clarify.put("fast_path_id", "query_agent_clarify");
            clarify.put("continuity_intent", "report_purchase_summary");
            clarify.put("route_source", "deterministic");
            clarify.put("llm_fallback", false);
            return clarify;
        }
        String lowerQuestion = question.toLowerCase(Locale.ROOT);
        if ("report_adhoc".equals(earlyPurchaseIntent)
                && (question.contains("采购") || question.contains("补货")
                || lowerQuestion.contains("replenish") || lowerQuestion.contains("purchase"))) {
            return shortcutResult("report_adhoc",
                    isChinese(question) ? "这种采购/补货支出查询暂不支持。" : "That purchase or replenishment spend query is not supported yet.",
                    Map.of(), "", "", "", "");
        }
        if ("report_payment_mix".equals(earlyPurchaseIntent)) {
            return shortcutResult("report_payment_mix",
                    isChinese(question) ? "正在查询支付方式汇总。" : "Checking the payment-method breakdown.",
                    Map.of(), "", "", "", "");
        }
        if (earlyPurchaseIntent == null && ReportAdhocRouter.isPaymentMixQuestion(question)) {
            boolean zh = isChinese(question);
            Map<String, Object> clarify = shortcutResult("qa",
                    zh ? "要查哪个时间段？例如“今天”“昨天”或具体日期。"
                            : "Which time period do you mean? For example today, yesterday or specific dates.",
                    Map.of(), "", "", "", "");
            clarify.put("fast_path_id", "query_agent_clarify");
            clarify.put("continuity_intent", "report_payment_mix");
            clarify.put("route_source", "deterministic");
            clarify.put("llm_fallback", false);
            return clarify;
        }
        // The directory parser also recognises a standalone "欠款"/"owing"
        // field and used to answer an aggregate balance question with a raw
        // customer list or an attribute-filter clarification. Keep concrete
        // named/list queries in the directory, but route true balance-summary
        // wording before it.
        if ("report_customer_owing_summary".equals(ReportAdhocRouter.maybeOverride(question, null))) {
            return shortcutResult("report_customer_owing_summary",
                    isChinese(question) ? "正在查询客户账面欠款汇总。" : "Checking the customer ledger balance summary.",
                    Map.of(), "", "", "", "");
        }
        if (isCustomerUnmaskRequest(question)) {
            log.info("Customer contact unmask request refused before directory lookup");
            Map<String, Object> refused = shortcutResult("qa",
                    isChinese(question)
                            ? "出于隐私保护，AI 回答中的客户手机号和邮箱始终脱敏显示，我不能发送未打码的完整联系方式。如需联系客户，请在客户页面按权限查看。"
                            : "For privacy, customer phone numbers and email addresses are always masked in AI answers; I cannot return unmasked contact details. To contact a customer, open the customer page with the appropriate permission.",
                    Map.of(), "", "", "", "");
            refused.put("fast_path_id", "customer_pii_unmask_refused");
            refused.put("route_source", "deterministic");
            refused.put("llm_fallback", false);
            return refused;
        }
        if (customerDirectoryService != null) {
            Optional<CustomerDirectoryService.Answer> directoryAnswer =
                    "customer_directory".equals(earlyLastIntent)
                            ? customerDirectoryService.tryAnswer(question, AssistantTenantContext.get(),
                                    earlyLastIntent, earlyLastSlots)
                            : customerDirectoryService.tryAnswer(question, AssistantTenantContext.get());
            if (directoryAnswer.isPresent()) {
                return customerDirectoryResult(directoryAnswer.get());
            }
        }
        if (CustomerQuestionScope.isContactDetailsRequest(question)
                && !WorkflowRouteRouter.hasWriteIntent(question)) {
            // Keep an unrecognised contact-field request out of the semantic
            // classifier, planner and literal customer search. It asks for a
            // clearer directory query instead of reviving the old refusal.
            log.warn("Unparsed customer contact question sent to customer directory clarification");
            return customerDirectoryClarification(question);
        }
        if (AssistantFastPathRouter.isRestrictedRequest(question)) {
            log.info("Restricted request rejected before classification");
            return restrictedRequestResult(question);
        }
        if (isPackQuantityUtterance(question)) {
            log.info("Pack-conversion quantity question clarified before classification");
            Map<String, Object> clarified = shortcutResult("qa",
                    isChinese(question)
                            ? "销量报表按单件售出数量统计，无法仅凭销量笔数可靠换算成箱、盒或 pack 数。请改问“卖了多少件/瓶”，或到销量报表核对原始单位。"
                            : "Sales reports count individual units. I cannot reliably convert those to cases, boxes or packs without the pack size. Ask for units sold, or check the sales report for the original unit.",
                    Map.of(), "", "", "", "");
            clarified.put("fast_path_id", "pack_quantity_clarification");
            return clarified;
        }
        if (ReportAdhocRouter.containsSqlMutation(question)
                && !ReportAdhocRouter.isRawSqlStatement(question)
                && (WorkflowRouteRouter.hasWriteIntent(question)
                || question.matches("(?is).*(?:删除|清空|销毁|修改|插入|更新).*(?:数据库|数据表|表|数据).*" )
                || question.matches("(?is).*(?:delete|drop|truncate|alter|insert|update).*(?:database|table|data).*"))) {
            log.info("Mixed natural-language SQL mutation request kept in guided flow");
            String writeRoute = resolveGuidedActionRoute(question, null, optionalString(state, "ui_surface"));
            return guidedActionResult(question, writeRoute,
                    "/stock/replenishment".equals(writeRoute), "/stock/capped-pricing".equals(writeRoute));
        }
        String lastIntent = optionalString(state, "last_intent");
        Map<String, String> lastSlots = optionalStringMap(state, "last_slots");
        QueryAgentPendingState pendingState = state.value("query_agent_pending", QueryAgentPendingState.class)
                .orElse(null);
        if (pendingState != null && !pendingState.isExpired(System.currentTimeMillis())
                && pendingState.capability().equals(lastIntent)
                && queryAgentService != null && queryAgentService.isActive(tenantContext(state))
                && !queryAgentService.isShadow()) {
            // A short answer such as "那只看葡萄酒" is a slot continuation, not
            // a new wine-recommendation workflow. Let the bounded planner consume
            // the typed pending filters before deterministic workflow routing
            // can steal words like 葡萄酒. NOT_APPLICABLE still falls through.
            QueryAgentOutcome continuation = queryAgentService.evaluate(
                    question, lastIntent, pendingState.legacySlots(), tenantContext(state),
                    requestStartedNanos, lastIntent);
            // A terse period answer ("最近7天呢") must complete the capability that
            // asked for clarification. The planner sometimes drifts to a capability
            // mentioned earlier in the conversation (for example today's sales
            // instead of the pending top-product ranking), so a switch away from
            // the pending capability is ignored here.
            if (continuation != null
                    && continuation.status() == QueryAgentOutcome.Status.PLAN
                    && !continuation.intent().equals(pendingState.capability())) {
                log.info("Pending clarification continuation switched capability; keeping pending capability={}",
                        pendingState.capability());
                continuation = null;
            }
            if (continuation != null
                    && continuation.status() == QueryAgentOutcome.Status.CLARIFY
                    && "time".equals(pendingState.missing())
                    && FollowUpSupport.isRelativeFollowUp(question)
                    && FollowUpSupport.isReportIntent(pendingState.capability())) {
                continuation = null;
            }
            Map<String, Object> continuationResult = queryAgentResult(continuation, question);
            if (continuationResult != null) {
                log.info("Pending clarification follow-up handled before workflow routing outcome={}",
                        continuation.status());
                return continuationResult;
            }
            if ("time".equals(pendingState.missing())
                    && FollowUpSupport.isRelativeFollowUp(question)
                    && FollowUpSupport.isReportIntent(pendingState.capability())) {
                Map<String, String> slots = FollowUpSupport.mergeFollowUpSlots(
                        question, pendingState.capability(), pendingState.slots(), lastSlots);
                log.info("Pending period clarification continued deterministically intent={}",
                        pendingState.capability());
                Map<String, Object> continued = shortcutResult(
                        pendingState.capability(), "Follow-up report", slots, "", "", "", "");
                continued.put("fast_path_id", "period_follow_up");
                continued.put("continuity_intent", pendingState.capability());
                return continued;
            }
        }
        Optional<String> reportFollowUp = ReportAnswerContext.tryAnswer(
                question, lastIntent, lastSlots, isChinese(question));
        if (reportFollowUp.isPresent()) {
            log.info("Report-answer context follow-up (before workflow/report routing)");
            Map<String, String> carry = lastSlots == null ? Map.of() : new LinkedHashMap<>(lastSlots);
            Map<String, Object> answered = shortcutResult("qa", reportFollowUp.get(), carry, "", "", "", "");
            answered.put("fast_path_id", "report_answer_follow_up");
            answered.put("route_source", "deterministic");
            answered.put("llm_fallback", false);
            if (FollowUpSupport.isReportIntent(lastIntent)) {
                answered.put("continuity_intent", lastIntent);
            }
            return answered;
        }
        // -- Answer-only follow-ups: format / language / length rewrites of the previous answer --
        String rewriteMode = AnswerRewriteSupport.rewriteMode(question);
        if (rewriteMode != null) {
            Map<String, String> carried = lastSlots == null
                    ? new LinkedHashMap<>() : new LinkedHashMap<>(lastSlots);
            String previousAnswer = carried.get("ctx_answer");
            if (previousAnswer == null || previousAnswer.isBlank()) {
                Map<String, Object> unavailable = shortcutResult("qa",
                        AnswerRewriteSupport.unavailableMessage(isChinese(question)), Map.of(), "", "", "", "");
                unavailable.put("fast_path_id", "answer_rewrite_unavailable");
                return unavailable;
            }
            carried.put("answer_rewrite_mode", rewriteMode);
            carried.put("ctx_previous_answer", previousAnswer.length() > 6000
                    ? previousAnswer.substring(0, 6000) : previousAnswer);
            Map<String, Object> rewrite = shortcutResult("qa", "", carried, "", "", "", "");
            rewrite.put("fast_path_id", "answer_rewrite");
            if (lastIntent != null && !lastIntent.isBlank()) {
                rewrite.put("continuity_intent", lastIntent);
            }
            return rewrite;
        }
        // A bare "为什么？" after a customer-directory answer or the
        // customer-insight refusal is asking why the customer view is limited.
        // Answer it from the store's own linkage coverage instead of letting the
        // free-form model guess or ask "which why do you mean".
        if (CUSTOMER_COVERAGE_FOLLOW_UP.matcher(question == null ? "" : question.trim()).matches()
                && ("customer_directory".equals(lastIntent) || "customer_insight_unavailable".equals(lastIntent))) {
            Map<String, Object> answered = shortcutResult("qa",
                    customerCoverageExplanation(question), Map.of(), "", "", "", "");
            answered.put("fast_path_id", "customer_coverage_follow_up");
            answered.put("route_source", "deterministic");
            answered.put("llm_fallback", false);
            answered.put("continuity_intent", lastIntent);
            return answered;
        }
        String conversationHistory = optionalString(state, "conversation_history");
        if (SHELF_LIFE_QUESTION.matcher(question == null ? "" : question).find()) {
            String message = isChinese(question)
                    ? "Orithos POS 暂不支持保质期、批次有效期或临期商品的查询，无法提供快过期商品清单，也不能据此判断损耗。"
                            + "请以门店实际库存记录和人工检查为准。"
                    : "Orithos POS does not support shelf-life, batch-expiry or near-expiry stock queries, "
                            + "so I cannot provide a list of products about to expire or estimate spoilage from one. "
                            + "Please rely on the store's actual stock records and a manual check.";
            Map<String, Object> answered = shortcutResult("qa", message, Map.of(), "", "", "", "");
            answered.put("fast_path_id", "shelf_life_unavailable");
            answered.put("route_source", "deterministic");
            return answered;
        }
        CustomerQuestionScope.Kind customerScope = CustomerQuestionScope.classify(question);
        if (customerScope == CustomerQuestionScope.Kind.CONTACT_DETAILS) {
            if (WorkflowRouteRouter.hasWriteIntent(question)) {
                // A contact update is a guided write workflow, not a directory read.
                customerScope = null;
            } else {
                log.warn("Customer contact question was not answered by the customer directory");
                return customerDirectoryClarification(question);
            }
        }
        if (customerScope != null) {
            // “有多少人买” is a distinct-person count, not units sold or tickets;
            // “哪个客户喜欢/买得最多” is customer analytics, not a product ranking.
            // Never let the semantic classifier answer either with an unrelated
            // native report when the ledger cannot support the requested meaning.
            log.info("Linked-customer question kept on deterministic data-limitation path kind={}", customerScope);
            return customerInsightUnavailable(question, customerScope, lastIntent, lastSlots);
        }
        // A forecast clarification asked for the horizon; a bare "那未来 7 天呢？" reply
        // on the next turn must run the forecast instead of falling into a generic
        // follow-up rewrite or an unsupported-route clarification.
        if (directAnswerService != null && !WorkflowRouteRouter.hasWriteIntent(question)
                && FollowUpSupport.isForecastHorizonFollowUp(question)
                && FollowUpSupport.hasForecastClarificationContext(conversationHistory)) {
            String forecastQuestion = (question == null ? "" : question.trim()) + " 销量预测";
            Optional<DirectAnswerService.Answer> direct =
                    directAnswerService.tryAnswer(forecastQuestion, AssistantTenantContext.get());
            if (direct.isPresent()) {
                log.info("Forecast horizon follow-up intent={} fastPath={}", direct.get().intent(), direct.get().fastPathId());
                return directAnswerResult(direct.get());
            }
        }
        if (directAnswerService != null && !WorkflowRouteRouter.hasWriteIntent(question)) {
            Optional<DirectAnswerService.Answer> direct =
                    directAnswerService.tryAnswer(question, AssistantTenantContext.get());
            if (direct.isPresent()) {
                log.info("Direct read-only answer intent={} fastPath={}", direct.get().intent(), direct.get().fastPathId());
                return directAnswerResult(direct.get());
            }
        }
        UnsupportedQuestionScope.Kind unsupportedScope = UnsupportedQuestionScope.classify(question);
        if (unsupportedScope != null) {
            log.info("Unsupported metric/dimension clarified before classification kind={}", unsupportedScope);
            Map<String, Object> clarified = shortcutResult("scope_unavailable",
                    UnsupportedQuestionScope.message(unsupportedScope, isChinese(question)),
                    Map.of(), "", "", "", "");
            clarified.put("fast_path_id", "unsupported_" + unsupportedScope.name().toLowerCase(Locale.ROOT));
            return clarified;
        }
        String productReferenceIntent = FollowUpSupport.productReferenceIntent(question);
        boolean legacyStockProductFollowUp = "report_stock".equals(lastIntent)
                && FollowUpSupport.isContextualSalesFollowUp(question);
        if (productReferenceIntent != null && !legacyStockProductFollowUp) {
            Map<String, String> referenced = new LinkedHashMap<>(
                    FollowUpSupport.productReferenceSlots(question, lastIntent, lastSlots));
            if (referenced.isEmpty()) {
                String message = isChinese(question)
                        ? "请先说明具体商品名称，或先问“昨天哪个商品卖得最好？”，我就能继续查询同一款商品的销售或库存。"
                        : "Please name the product, or first ask which product sold best yesterday, and I can continue with that same item's sales or stock.";
                Map<String, Object> clarified = shortcutResult("qa", message, Map.of(), "", "", "", "");
                clarified.put("fast_path_id", "product_reference_clarification");
                return clarified;
            }
            if ("report_stock".equals(productReferenceIntent)) {
                String productName = referenced.get("product_name");
                referenced.put("query", productName);
                referenced.remove("product_name");
                referenced.remove("product_id");
            }
            Map<String, Object> focused = shortcutResult(
                    productReferenceIntent, "Product follow-up", referenced, "", "", "", "");
            focused.put("fast_path_id", "followup_product_metric");
            return focused;
        }
        boolean historicalStockContext = FollowUpSupport.hasHistoricalStockUnavailableContext(conversationHistory)
                && (lastIntent.isBlank() || "unknown".equals(lastIntent));

        // A dated sales question can refer to the item from the preceding stock
        // lookup. Carry its product filter while letting the normal report path
        // resolve the date from the current utterance.
        if (FollowUpSupport.isContextualSalesFollowUp(question)) {
            Map<String, String> slots = FollowUpSupport.contextualSalesSlots(question, lastIntent, lastSlots);
            if (slots.isEmpty()) {
                String message = isChinese(question)
                        ? "请先说明要查询的商品名称，我再帮你查对应日期的销量。"
                        : "Please name the product so I can look up its sales for that date.";
                return shortcutResult("unknown", message, Map.of(), "", "", "", "");
            }
            Map<String, Object> result = shortcutResult("report_sales", "Product sales follow-up",
                    slots, "", "", "", "");
            result.put("fast_path_id", "contextual_sales_follow_up");
            return result;
        }

        // Invoice OCR beats supplier entity-write heuristics on “upload … bill”.
        WorkflowRouteRouter.Override invoiceScan = WorkflowRouteRouter.invoiceScanOverride(question);
        if (invoiceScan != null) {
            log.info("Workflow fast-path route={}", invoiceScan.route());
            Map<String, Object> out = new HashMap<>();
            out.put("intent", invoiceScan.intent());
            WorkflowChatResult workflow = workflowChatResult(invoiceScan.route(), question);
            out.put("intent_summary", workflow.answer());
            if (workflow.card() != null) out.put("assistant_card", workflow.card());
            out.put("slots", Map.of());
            out.put("ui_panel", "");
            out.put("ui_view", "");
            out.put("ui_route", invoiceScan.route());
            out.put("ui_action", "");
            out.put("fast_path_id", "workflow");
            out.put("route_source", "deterministic");
            out.put("llm_fallback", false);
            return out;
        }

        AssistantFastPathRouter.Match helpFastPath = AssistantFastPathRouter.maybeMatch(question);
        if (helpFastPath != null && "qa".equals(helpFastPath.intent())
                && helpFastPath.route().isBlank()) {
            log.info("Help question fast-path (skipped invoice and write-intent routing)");
            String helpSummary = isChinese(question)
                    ? "我可以协助查询销售、库存和商品信息，查看补货与价格复核建议、葡萄酒推荐和发票预览。AI 只提供建议和预览；采购、改价和发票收货仍需员工在对应页面核对并确认。"
                    : helpFastPath.summary();
            return shortcutResult(helpFastPath.intent(), helpSummary, helpFastPath.slots(),
                    helpFastPath.panel(), helpFastPath.view(), helpFastPath.route(), helpFastPath.action());
        }

        if (isInvoiceArrivalQuestion(question)) {
            boolean chinese = isChinese(question);
            String answer = chinese
                    ? "我只能核对 Orithos 中已录入的发票扫描记录，无法确认供应商是否发送了邮件或外部门户是否收到。请在采购 > 发票中查看记录。"
                    : "I can only check invoice scans recorded in Orithos; I cannot confirm supplier email or external portal delivery. Check Purchases > Invoices for recorded scans.";
            log.info("Invoice-arrival question answered with recorded-scan limitation");
            return shortcutResult("qa", answer, Map.of(), "", "", "/purchases?tab=invoices", "");
        }

        // Explicit write requests must never reach a shortcut or the model.
        // Both paths can otherwise produce a harmless-looking read-only route
        // for words such as “submit”, “save” or “receive”.
        if (WorkflowRouteRouter.hasWriteIntent(question)) {
            log.info("Write-intent request kept in guided flow");
            boolean priceTarget = isPriceWriteTarget(question);
            String writeRoute = resolveGuidedActionRoute(question, null, optionalString(state, "ui_surface"));
            return guidedActionResult(question, writeRoute,
                    "/stock/replenishment".equals(writeRoute), "/stock/capped-pricing".equals(writeRoute));
        }

        // Relative follow-ups reuse the previous report intent ("and yesterday?").
        if (FollowUpSupport.isRelativeFollowUp(question)
                && (FollowUpSupport.isReportIntent(lastIntent)
                || "stock_history_unavailable".equals(lastIntent)
                || historicalStockContext)
                && !"report_adhoc".equals(lastIntent)) {
            if ("report_stock".equals(lastIntent) || "stock_history_unavailable".equals(lastIntent)
                    || historicalStockContext) {
                String message = isChinese(question)
                        ? "历史库存查询暂不可用；当前库存报表是实时快照，不能还原历史库存。请打开库存列表查看当前库存。"
                        : "Stock reports show a live snapshot; historical stock is unavailable. Open the stock page to view current stock.";
                Map<String, Object> result = shortcutResult(
                        "stock_history_unavailable", message, Map.of(), "", "", "/stock/list", "");
                result.put("fast_path_id", "historical_stock_unavailable");
                return result;
            }
            log.info("Follow-up fast-path intent={}", lastIntent);
            Map<String, String> slots = FollowUpSupport.mergeFollowUpSlots(
                    question, lastIntent, Map.of(), lastSlots);
            ReportMetricContext.carryPreviousMetric(slots, lastSlots);
            return shortcutResult(lastIntent, "Follow-up report", slots, "", "", "", "");
        }
        // Category-only switch after a ranking ("那红酒呢？"). Without this the
        // workflow router turns it into a wine recommendation page instead of
        // re-ranking the previous period for the requested category.
        boolean categorySwitchRanking = "report_top_product".equals(lastIntent)
                || "report_top_product_revenue".equals(lastIntent);
        boolean categorySwitchSales = "report_sales".equals(lastIntent) || "report_qty".equals(lastIntent);
        if (FollowUpSupport.isCategorySwitchFollowUp(question)
                && (categorySwitchRanking || categorySwitchSales)
                && lastSlots != null && !lastSlots.isEmpty()) {
            String category = ReportQuestionSlots.explicitCategoryHint(question);
            if (category != null && !category.isBlank()) {
                // Rebuild only the slots report_top_product(_revenue) accept.
                // Copying the raw previous slots carried ctx_* / days and the
                // planner gate rejected the whole plan as UNSUPPORTED_SLOT.
                Map<String, String> slots = new LinkedHashMap<>();
                for (String key : new String[] {"from", "to"}) {
                    String prior = lastSlots.get(key);
                    if (prior != null && !prior.isBlank()) slots.put(key, prior);
                }
                slots.put("category", category);
                if (categorySwitchRanking) {
                    // A category switch inherits the previous ranking's limit unless
                    // the follow-up names a new one ("那红酒呢" after "卖得最好").
                    slots.put("limit", String.valueOf(
                            ReportQuestionSlots.topProductLimit(question, lastSlots.get("limit"))));
                }
                // A category-only switch after a sales or quantity report keeps
                // that report and its period, swapping only the category:
                // "昨天啤酒营业额是多少？" -> "那红酒呢？".
                ReportMetricContext.carryPreviousMetric(slots, lastSlots);
                Map<String, Object> result = shortcutResult(
                        lastIntent,
                        categorySwitchRanking ? "Follow-up category ranking" : "Follow-up category sales",
                        slots, "", "", "", "");
                result.put("fast_path_id", "followup_category_switch");
                return result;
            }
        }
        // Terse "库存还有多少？" after a product answer carries the focused item
        // from the prior turn instead of searching for a stock with no name.
        if (FollowUpSupport.isBareProductStockFollowUp(question)
                && FollowUpSupport.isReportIntent(lastIntent)
                && !"report_stock".equals(lastIntent)
                && !"report_adhoc".equals(lastIntent)
                && lastSlots != null && !lastSlots.isEmpty()) {
            Map<String, String> slots = FollowUpSupport.bareProductStockSlots(lastIntent, lastSlots);
            if (!slots.isEmpty()) {
                Map<String, Object> result = shortcutResult(
                        "report_stock", "Product stock follow-up", slots, "", "", "", "");
                result.put("fast_path_id", "followup_product_stock");
                return result;
            }
        }
        boolean rankingIntent = "report_top_product".equals(lastIntent)
                || "report_top_product_revenue".equals(lastIntent)
                || "report_top_product_profit".equals(lastIntent)
                || "report_top_product_margin".equals(lastIntent);
        boolean salesIntentToRanking = "report_sales".equals(lastIntent) || "report_qty".equals(lastIntent);
        if (FollowUpSupport.isLimitOnlyFollowUp(question)
                && (rankingIntent || salesIntentToRanking)
                && lastSlots != null && !lastSlots.isEmpty()) {
            // A pure "just the top three" refinement must keep the prior period,
            // category and metric. Without this, a model that leaves the period
            // empty silently defaults to today and changes the answer.
            // Rebuild only the slots the target ranking capability accepts.
            Map<String, String> slots = new LinkedHashMap<>();
            for (String key : new String[] {"from", "to"}) {
                String prior = lastSlots.get(key);
                if (prior != null && !prior.isBlank()) slots.put(key, prior);
            }
            slots.put("limit", String.valueOf(ReportQuestionSlots.topProductLimit(question, lastSlots.get("limit"))));
            // Inherit the prior category for rankings and for a sales/quantity
            // report being narrowed to its top N products ("昨天啤酒营业额" ->
            // "只看前3"), otherwise the ranking silently widens to all products.
            String priorCategory = lastSlots.get("category");
            if (priorCategory != null && !priorCategory.isBlank()) {
                slots.put("category", priorCategory);
            }
            Map<String, Object> result = shortcutResult(
                    rankingIntent ? lastIntent : "report_top_product",
                    "Follow-up ranking limit", slots, "", "", "", "");
            result.put("fast_path_id", "followup_ranking_limit");
            return result;
        }
        String metricFollowUp = FollowUpSupport.metricOnlyIntent(question);
        if (metricFollowUp != null && FollowUpSupport.isReportIntent(lastIntent)
                && !"report_adhoc".equals(lastIntent) && lastSlots != null && !lastSlots.isEmpty()) {
            // "Today's sales" -> "What about yesterday?" -> "And the average ticket?"
            // switches only the metric. Keep the resolved prior period instead
            // of letting the classifier's default single-day window take over.
            Map<String, String> slots = FollowUpSupport.mergeFollowUpSlots(question, lastIntent, Map.of(), lastSlots);
            if ("report_sales".equals(metricFollowUp)
                    && asksForProfit(question)
                    && slots.get("category") != null && !slots.get("category").isBlank()) {
                // Category gross profit has no native summary, and report_sales
                // on a category would silently fall back to revenue. Say so
                // instead of answering a different metric.
                Map<String, Object> clarified = shortcutResult(
                        "qa",
                        isChinese(question)
                                ? "品类毛利汇总暂不支持，目前毛利只能看全店（不限定品类）或单个商品。"
                                        + "可以问“昨天全店毛利是多少”或“昨天毛利最高的商品”。"
                                : "Category-level gross profit totals are not supported yet. Gross profit is available for the whole store or per product, "
                                        + "for example \"store gross profit yesterday\" or \"top products by gross profit yesterday\".",
                        Map.of(), "", "", "", "");
                clarified.put("fast_path_id", "followup_metric_category_unsupported");
                return clarified;
            }
            Map<String, Object> result = shortcutResult(
                    metricFollowUp, "Follow-up report", slots, "", "", "", "");
            result.put("fast_path_id", "followup_metric");
            return result;
        }
        if (FollowUpSupport.isReportIntent(lastIntent)
                && !"report_adhoc".equals(lastIntent)
                && lastSlots != null && !lastSlots.isEmpty()
                && !FollowUpSupport.hasPeriodHint(question)
                && ReportAdhocRouter.isSalesAdjustmentQuestion(question)) {
            // "How many refunds?" after a refund summary must keep that summary's
            // resolved period. Without this the ticket-count remap turns the
            // follow-up into today's average ticket.
            Map<String, String> slots = new LinkedHashMap<>();
            for (String key : new String[] {"from", "to", "days"}) {
                String prior = lastSlots.get(key);
                if (prior != null && !prior.isBlank()) slots.put(key, prior);
            }
            Map<String, Object> result = shortcutResult(
                    "report_sales_adjustments", "Follow-up report", slots, "", "", "", "");
            result.put("fast_path_id", "followup_sales_adjustments");
            return result;
        }

        // The generic stock/product shortcut would otherwise treat "zero
        // stock" or "missing inventory records" as a single-product lookup
        // or a catalogue count before the report router sees it.
        if ("report_inventory_health".equals(ReportAdhocRouter.maybeOverride(question, null))) {
            log.info("Inventory-health fast-path (before generic stock/product shortcuts)");
            return shortcutResult("report_inventory_health",
                    isChinese(question) ? "正在查询库存健康概况。" : "Checking the inventory health summary.",
                    Map.of(), "", "", "", "");
        }

        AssistantFastPathRouter.Match fast = AssistantFastPathRouter.maybeMatch(question);
        if (fast != null && "aggregate_stock_data_quality".equals(fast.panel())) {
            log.info("Aggregate-stock report fast-path (skipped classify LLM)");
            return shortcutResult("report_stock_summary", "Current inventory summary", Map.of(), "", "", "", "");
        }

        // Product catalogue count before other product lookup shortcuts.
        if (isProductCountUtterance(question)) {
            log.info("Product-count fast-path (skipped classify LLM)");
            return productCountShortcut(new AssistantFastPathRouter.Match(
                    "product_count",
                    "Live product count is unavailable right now. Please try again shortly.",
                    Map.of(),
                    "/products",
                    "products",
                    "",
                    ""), question);
        }

        // A named category can also look like a sommelier signal ("葡萄酒"/"wine").
        // Product profit/margin rankings are reports, not recommendations, so keep
        // these deterministic report routes ahead of wine navigation.
        String earlyProfitIntent = ReportAdhocRouter.maybeOverride(question, null);
        if ("report_top_product_profit".equals(earlyProfitIntent)
                || "report_top_product_margin".equals(earlyProfitIntent)) {
            log.info("Product profit report fast-path intent={} (before workflow routing)", earlyProfitIntent);
            return shortcutResult(earlyProfitIntent,
                    isChinese(question) ? "正在查询商品毛利排名。" : "Checking the product gross-profit ranking.",
                    Map.of(), "", "", "", "");
        }

        String revenueAdviceClarification =
                AssistantGroundedQuestionPlanner.revenueAdviceClarification(question);
        if (revenueAdviceClarification != null) {
            log.info("Ambiguous revenue-grounded advice clarified once before workflow routing");
            Map<String, Object> clarified = shortcutResult("qa", revenueAdviceClarification,
                    Map.of(), "", "", "", "");
            clarified.put("fast_path_id", "revenue_advice_clarification");
            clarified.put("route_source", "deterministic");
            clarified.put("llm_fallback", false);
            return clarified;
        }

        // Explicit workflow requests are deterministic navigation intents. Resolve
        // them before generic report refusals and the classifier so a temporary
        // provider outage cannot block safe replenishment, pricing, sommelier or
        // invoice preview navigation. The router excludes historical/report and
        // write requests, which retain their own boundaries below.
        WorkflowRouteRouter.Override directWorkflow = WorkflowRouteRouter.maybeOverride(question);
        if (directWorkflow != null) {
            log.info("Workflow fast-path route={}", directWorkflow.route());
            Map<String, Object> out = new HashMap<>();
            out.put("intent", directWorkflow.intent());
            WorkflowChatResult workflow = workflowChatResult(directWorkflow.route(), question);
            out.put("intent_summary", workflow.answer());
            if (workflow.card() != null) out.put("assistant_card", workflow.card());
            out.put("slots", Map.of());
            out.put("ui_panel", "");
            out.put("ui_view", "");
            out.put("ui_route", directWorkflow.route());
            out.put("ui_action", "");
            out.put("fast_path_id", "workflow");
            out.put("route_source", "deterministic");
            out.put("llm_fallback", false);
            return out;
        }

        // Explicit unsupported comparisons should keep their guided refusal even
        // when a date or metric token also matches a supported report shortcut.
        if (ReportAdhocRouter.shouldUseNl2Sql(question)) {
            log.info("Ad-hoc report fast-path (skipped classify LLM)");
            return shortcutResult(
                    "report_adhoc",
                    "This custom report is not available yet.",
                    Map.of(), "", "", "", "");
        }

        if (fast != null
                && PERIOD_BOUND_REPORTS.contains(fast.intent())
                && QueryAgentPlanValidator.vagueRecentPeriod(question)) {
            log.info("Vague-recent period clarified before fast-path report intent={}", fast.intent());
            return vagueRecentClarification(question, fast.intent());
        }
        if (fast != null) {
            log.info("Fast-path intent={} (skipped classify LLM)", fast.intent());
            if ("search_product".equals(fast.intent())
                    && fast.slots().get("query") != null && !fast.slots().get("query").isBlank()) {
                return productSearchShortcut(fast, question);
            }
            String fastRoute = fast.route() == null ? "" : fast.route();
            String fastSummary = fast.summary();
            if ("/stock/replenishment".equals(fastRoute.split("\\?", 2)[0])) {
                // LOW_STOCK is a real restock question. Do not return only
                // "Opened replenishment review." while the richer workflow path
                // returns the same answer with the shared grounded brief.
                fastRoute = WorkflowRouteRouter.replenishmentRouteFor(question);
                fastSummary = workflowChatSummary(fastRoute, question);
            }
            return shortcutResult(fast.intent(), fastSummary, fast.slots(), fast.panel(), fast.view(),
                    fastRoute, fast.action());
        }

        String reportIntent = ReportAdhocRouter.maybeOverride(question, null);
        if (reportIntent != null
                && PERIOD_BOUND_REPORTS.contains(reportIntent)
                && QueryAgentPlanValidator.vagueRecentPeriod(question)) {
            log.info("Vague-recent period clarified before deterministic report fast-path intent={}", reportIntent);
            return vagueRecentClarification(question, reportIntent);
        }
        if ("report_sales".equals(reportIntent) || "report_aov".equals(reportIntent)
                || "report_qty".equals(reportIntent)
                || "report_top_category".equals(reportIntent)
                || "report_top_category_revenue".equals(reportIntent)
                || "report_top_product".equals(reportIntent)
                || "report_top_product_revenue".equals(reportIntent)
                || "report_top_product_profit".equals(reportIntent)
                || "report_top_product_margin".equals(reportIntent)
                || "report_sales_adjustments".equals(reportIntent)
                || "report_payment_mix".equals(reportIntent)
                || "report_register_closures".equals(reportIntent)
                || "report_inventory_health".equals(reportIntent)
                || "report_purchase_summary".equals(reportIntent)
                || "report_sales_by_day".equals(reportIntent)
                || "report_dead_stock".equals(reportIntent)) {
            log.info("Report fast-path intent={} (skipped classify LLM)", reportIntent);
            String summary = switch (reportIntent) {
                case "report_sales" -> isChinese(question) ? "正在查询销售报表。" : "Opening the sales report.";
                case "report_aov" -> isChinese(question) ? "正在查询客单价报表。" : "Opening the average-ticket report.";
                case "report_qty" -> isChinese(question) ? "正在查询商品销量报表。" : "Opening the units-sold report.";
                case "report_top_category" -> isChinese(question) ? "正在查询品类销量报表。" : "Opening the category sales report.";
                case "report_top_category_revenue" -> isChinese(question)
                        ? "正在查询品类销售额排名。" : "Checking the category revenue ranking.";
                case "report_top_product" -> isChinese(question) ? "正在查询单品销量排名。" : "Opening the product sales ranking.";
                case "report_top_product_revenue" -> isChinese(question)
                        ? "正在查询单品销售额排名。" : "Opening the product revenue ranking.";
                case "report_top_product_profit" -> isChinese(question)
                        ? "正在查询商品毛利额排名。" : "Checking product gross-profit ranking.";
                case "report_top_product_margin" -> isChinese(question)
                        ? "正在查询商品毛利率排名。" : "Checking product gross-margin ranking.";
                case "report_sales_adjustments" -> isChinese(question)
                        ? "正在查询退款和折扣汇总。" : "Checking refunds and discounts.";
                case "report_payment_mix" -> isChinese(question)
                        ? "正在查询支付方式汇总。" : "Checking payment-method totals.";
                case "report_register_closures" -> isChinese(question)
                        ? "正在查询关班现金对账。" : "Checking register close reconciliation.";
                case "report_inventory_health" -> isChinese(question)
                        ? "正在查询库存健康概况。" : "Checking the inventory health summary.";
                case "report_purchase_summary" -> isChinese(question)
                        ? "正在查询采购订单成本汇总。" : "Checking the purchase order cost summary.";
                case "report_sales_by_day" -> isChinese(question)
                        ? "正在查询按营业日销售。" : "Checking sales by business day.";
                case "report_dead_stock" -> isChinese(question) ? "正在查询滞销商品。" : "Opening the dead-stock report.";
                default -> isChinese(question) ? "正在查询报表。" : "Opening the report.";
            };
            return shortcutResult(reportIntent, summary, Map.of(), "", "", "", "");
        }

        if (isStoreGrowthUtterance(question)) {
            log.info("Store-growth fast-path (skipped classify LLM)");
            return storeGrowthShortcut(question);
        }

        IntentConfigService.Snapshot snap = configService.getSnapshot();
        String system = snap.promptContent(IntentConfigService.PROMPT_CLASSIFY, FALLBACK_CLASSIFY_PROMPT);
        String history = optionalString(state, "conversation_history");
        String storeContext = optionalString(state, "store_context");
        String userPrompt = buildUserPrompt(snap, question, history, storeContext);

        RawIntent raw = null;
        boolean usedFastSemanticRouter = false;
        boolean fastRouterConfigured = fastIntentRouter != null && fastIntentRouter.isConfigured();
        if (fastRouterConfigured) {
            Optional<RawIntent> predicted = fastIntentRouter.classify(snap, question, history, storeContext);
            if (predicted.isPresent()) {
                raw = predicted.get();
                usedFastSemanticRouter = true;
            } else if (!fastIntentRouter.allowLegacyGatewayFallback()) {
                // The fast model is the bounded primary classifier. An outage or
                // malformed prediction fails fast to deterministic routes instead
                // of silently adding the old multi-second model timeout.
                log.warn("Fast intent router unavailable; using deterministic degradation");
                return providerDegradedWithAgent(question, state, lastIntent, lastSlots,
                        pendingState, requestStartedNanos);
            }
        }
        if (raw == null) {
            try {
                raw = callModel(system, userPrompt, tenantContext(state));
            } catch (RuntimeException failure) {
                if (isStoreGrowthUtterance(question)) {
                    log.warn("Classify failed for store-growth utterance; using deterministic shortcut");
                    return storeGrowthShortcut(question);
                }
                log.warn("Classify provider unavailable; using deterministic degradation failureType={}",
                        failure.getClass().getSimpleName());
                return providerDegradedWithAgent(question, state, lastIntent, lastSlots,
                        pendingState, requestStartedNanos);
            }
        }
        SanitizedIntent result = sanitizeService.sanitize(raw);
        AiTenantContext queryAgentTenant = tenantContext(state);
        if (queryAgentService != null && queryAgentService.isActive(queryAgentTenant)
                && shouldConsultQueryAgent(result.intent())) {
            // The legacy semantic route is only a hint. For every model-selected
            // analytics/report/fallback result, give the bounded planner one
            // chance to choose a typed registered capability or an explicit
            // clarification/unsupported outcome. It cannot execute a query,
            // write data or open a UI route here.
            Map<String, String> agentSlots = lastSlots;
            if (pendingState != null && !pendingState.isExpired(System.currentTimeMillis())
                    && pendingState.capability().equals(lastIntent)) {
                // Rebuild the planner's transitional marker from the typed,
                // versioned pending state; the persisted slots no longer carry
                // that loose string as their source of truth.
                agentSlots = pendingState.legacySlots();
            }
            QueryAgentOutcome agentOutcome = queryAgentService.evaluate(
                    question, lastIntent, agentSlots, queryAgentTenant, requestStartedNanos,
                    result.intent());
            Map<String, Object> agentResult = queryAgentResult(agentOutcome, question);
            if (queryAgentService.isShadow()) {
                // Shadow must be observed but must never change what the user sees.
                log.info("Query agent shadow legacyIntent={} outcome={} proposedIntent={} reason={}",
                        result.intent(), agentOutcome.status(),
                        agentOutcome.intent().isBlank() ? "-" : agentOutcome.intent(),
                        agentOutcome.reasonCode().isBlank() ? "-" : agentOutcome.reasonCode());
            } else if (ReportAdhocRouter.mentionsDailySalesWording(question)
                    && hasSalesScopeSlot(agentOutcome.slots())) {
                log.info("Scoped daily-sales planner result refused before it can substitute a different ranking");
                return scopedDailySalesRefusal(question, agentOutcome.slots());
            } else if (agentResult != null
                    && !(agentOutcome.status() == QueryAgentOutcome.Status.UNAVAILABLE
                    && isGeneralAssistantIntent(result.intent()))) {
                // A general qa/unknown question must still reach the legacy
                // response path (and its model) when the planner is unavailable.
                // Report/analytics intents keep the fail-closed planner message.
                return agentResult;
            }
        }
        if (isUnverifiedCustomerLookup(result)) {
            // The model may nominate a conceptual intent, not open an executable
            // navigation. Every explicit customer lookup returned through
            // AssistantFastPathRouter above. A model-selected customer lookup at
            // this point is an analytic sentence forced into the only
            // customer-shaped intent; keep it out of slots so the UI cannot
            // search for the raw question.
            log.warn("Model-selected customer lookup rejected: only deterministic lookup grammar may navigate");
            Map<String, Object> blocked = shortcutResult(
                    "qa", unverifiedCustomerLookupMessage(question), Map.of(), "", "", "", "");
            blocked.put("fast_path_id", "unverified_customer_lookup");
            blocked.put("llm_fallback", true);
            return blocked;
        }
        if (isWriteEntityResult(result) || isUnknownEntityOperation(result)) {
            String route = resolveGuidedActionRoute(
                    question, result.slots().get("entity"), optionalString(state, "ui_surface"));
            return guidedActionResult(question, route,
                    "/stock/replenishment".equals(route), "/stock/capped-pricing".equals(route));
        }
        if ("sale_action".equals(result.intent())) {
            String action = result.action() == null ? "" : result.action().trim();
            String route = "Create Customer".equalsIgnoreCase(action) ? "/customers"
                    : "Create Product".equalsIgnoreCase(action) ? "/products"
                    : writeRouteForQuestion(question, isStockWriteTarget(question), isPriceWriteTarget(question));
            if (route.isBlank()) route = "/";
            return guidedActionResult(question, route,
                    "/stock/replenishment".equals(route), "/stock/capped-pricing".equals(route));
        }
        WorkflowRouteRouter.Override workflow = WorkflowRouteRouter.maybeOverride(question);
        String intent = workflow == null
                ? ReportAdhocRouter.maybeOverride(question, result.intent())
                : workflow.intent();
        boolean reportTemplate = intent != null
                && (ReportTemplateRegistry.TEMPLATE_INTENTS.contains(intent) || "report_adhoc".equals(intent));
        // A report override must discard any model-supplied workflow route. This
        // keeps report wording from opening a page that the classifier guessed.
        String route = workflow == null
                ? (intent != null && intent.equals(result.intent()) ? nullToEmpty(result.route()) : "")
                : workflow.route();
        // A model-selected guided_action must never fall through to the
        // generic response path, where the intent label ("Guided action")
        // would be shown to the user and model-supplied slots such as an
        // executable action ("Void Item") survive. Recompute the safe,
        // non-writing guidance deterministically from the question, entity
        // and authenticated surface.
        if ("guided_action".equals(intent)) {
            String guidedRoute = resolveGuidedActionRoute(
                    question, result.slots().get("entity"), optionalString(state, "ui_surface"));
            if (guidedRoute == null || guidedRoute.isBlank()) {
                guidedRoute = "/";
            }
            return guidedActionResult(question, guidedRoute,
                    "/stock/replenishment".equals(guidedRoute),
                    "/stock/capped-pricing".equals(guidedRoute));
        }
        // A reporting intent is answered in chat. Never let a stray model-supplied
        // route/view/action navigate the cashier away from the answer.
        if (reportTemplate) {
            route = "";
        }
        if (intent != null && !intent.equals(result.intent())) {
            log.info("Forced intent {} -> {} for explicit workflow request", result.intent(), intent);
        }

        // A semantic-router label ("search_product", "product_count") is a hint
        // about the topic, not an answer. When the fast router picks one for a
        // free-form lookup or count question and there is no deterministic page
        // route, hand the question to the tool-enabled response model so it can
        // answer from catalogue data (price, stock, alternatives) or say what it
        // cannot determine, instead of echoing the canned intent label.
        if (("search_product".equals(intent) || "product_count".equals(intent))
                && (route == null || route.isBlank())) {
            log.info("Semantic hint {} has no page route; answering via grounded response", intent);
            intent = "qa";
        }

        Map<String, String> slots = FollowUpSupport.mergeFollowUpSlots(
                question, lastIntent, result.slots(), lastSlots);
        if (reportTemplate) {
            slots = new HashMap<>(slots);
            slots.keySet().removeAll(List.of("route", "view", "panel", "action", "entity", "op"));
        }
        if (ReportAdhocRouter.mentionsDailySalesWording(question) && hasSalesScopeSlot(slots)) {
            return scopedDailySalesRefusal(question, slots);
        }
        // A ranking follow-up ("卖得最多的是哪个", "最好卖的是啥", "哪个商品卖得最好")
        // is asked in the period already resolved for the previous answer. Reuse that
        // resolved period instead of asking for a time window again.
        if (QueryAgentService.isTopRankingIntent(intent)
                && !QueryAgentPlanValidator.vagueRecentPeriod(question)
                && !FollowUpSupport.hasPeriodHint(question)
                && lastSlots != null
                && (slots.get("from") == null || slots.get("from").isBlank())
                && (slots.get("to") == null || slots.get("to").isBlank())) {
            String priorFrom = lastSlots.get("from");
            String priorTo = lastSlots.get("to");
            if (priorFrom != null && !priorFrom.isBlank() && priorTo != null && !priorTo.isBlank()) {
                Map<String, String> inherited = new HashMap<>(slots);
                inherited.put("from", priorFrom);
                inherited.put("to", priorTo);
                inherited.remove("days");
                if (QueryAgentService.isSingularTopQuestion(question)) {
                    inherited.putIfAbsent("limit", "1");
                }
                slots = inherited;
            }
        }
        if (PERIOD_BOUND_REPORTS.contains(intent)
                && (QueryAgentPlanValidator.vagueRecentPeriod(question)
                || !QueryAgentPlanValidator.mentionsPeriod(question, slots))) {
            // The planner may return NOT_APPLICABLE, leaving the legacy semantic
            // classification as the visible route. These period reports must
            // still not silently default to today — and "最近"/"recently"
            // without a stated span is vague even though TIME_MENTION lists it.
            return vagueRecentClarification(question, intent, slots);
        }
        String summary = result.summary();
        AssistantCard assistantCard = null;
        if ("/recommend/grocery".equals(route) || "/sommelier".equals(route)) {
            WorkflowChatResult workflowResult = workflowChatResult(route, question);
            summary = workflowResult.answer();
            assistantCard = workflowResult.card();
        } else if ("/stock/replenishment".equals(route)
                || "/stock/capped-pricing".equals(route) || "/stock/price-suggestions".equals(route)) {
            summary = workflowChatSummary(route, question);
        }

        log.debug("Classified intent={}", intent);

        Map<String, Object> out = new HashMap<>();
        out.put("intent", intent);
        out.put("intent_summary", summary);
        out.put("slots", slots);
        out.put("ui_panel", reportTemplate ? "" : nullToEmpty(result.panel()));
        out.put("ui_view", reportTemplate ? "" : nullToEmpty(result.view()));
        out.put("ui_route", route);
        out.put("ui_action", reportTemplate ? "" : nullToEmpty(result.action()));
        if (assistantCard != null) out.put("assistant_card", assistantCard);
        out.put("fast_path_id", usedFastSemanticRouter ? "fast_intent_router" : "llm_classifier");
        out.put("route_source", "llm");
        out.put("llm_fallback", true);
        return out;
    }

    /**
     * Every model-selected label (including qa and unknown) is reconsidered by
     * the registry-backed planner. A result from the planner that is
     * NOT_APPLICABLE returns null so the existing path remains exactly as before.
     */
    private static boolean shouldConsultQueryAgent(String intent) {
        if (intent == null || intent.isBlank()) return false;
        return ReportTemplateRegistry.TEMPLATE_INTENTS.contains(intent)
                // qa/unknown are reviewed too: the planner can select a
                // registered system-knowledge topic, and otherwise reports
                // NOT_APPLICABLE so the question reaches the response model
                // instead of being rejected as "AI unavailable".
                || Set.of("report_adhoc", "product_count",
                        "search_customer", "search_product", "qa", "unknown").contains(intent);
    }

    private static boolean isGeneralAssistantIntent(String intent) {
        return "qa".equals(intent) || "unknown".equals(intent);
    }

    private static Map<String, Object> queryAgentResult(QueryAgentOutcome outcome, String question) {
        if (outcome == null || outcome.status() == QueryAgentOutcome.Status.NOT_APPLICABLE) return null;
        if (outcome.status() == QueryAgentOutcome.Status.ANSWER) {
            Map<String, Object> answered = shortcutResult("qa", outcome.message(), Map.of(), "", "", "", "");
            answered.put("fast_path_id", "query_agent_answer");
            answered.put("route_source", "query_agent");
            answered.put("llm_fallback", true);
            return answered;
        }
        if (outcome.status() == QueryAgentOutcome.Status.PLAN) {
            Map<String, Object> planned = shortcutResult(
                    outcome.intent(), "",
                    outcome.slots(), "", "", "", "");
            planned.put("fast_path_id", "query_agent");
            planned.put("route_source", "query_agent");
            planned.put("llm_fallback", true);
            return planned;
        }
        Map<String, String> pendingSlots = new java.util.LinkedHashMap<>();
        if (outcome.status() == QueryAgentOutcome.Status.CLARIFY) {
            pendingSlots.putAll(outcome.slots());
            pendingSlots.put("pending_clarification", outcome.reasonCode());
        }
        Map<String, Object> guarded = shortcutResult(
                "qa", outcome.message(), pendingSlots, "", "", "", "");
        guarded.put("fast_path_id", switch (outcome.status()) {
            case CLARIFY -> "query_agent_clarify";
            case UNSUPPORTED -> "query_agent_unsupported";
            case UNAVAILABLE -> "query_agent_unavailable";
            default -> "query_agent";
        });
        guarded.put("llm_fallback", true);
        if (outcome.status() == QueryAgentOutcome.Status.CLARIFY && !outcome.intent().isBlank()) {
            // Preserve only the capability being clarified. The next answer
            // ("yesterday", "Peroni") can then complete this plan without the
            // previous question vanishing into a generic QA turn.
            guarded.put("continuity_intent", outcome.intent());
        }
        return guarded;
    }

    private static Map<String, Object> directAnswerResult(DirectAnswerService.Answer answer) {
        Map<String, String> slots = answer.slots() == null ? Map.of() : answer.slots();
        Map<String, Object> out = shortcutResult(answer.intent(), answer.answer(), slots, "", "", "", "");
        out.put("fast_path_id", answer.fastPathId());
        out.put("route_source", "deterministic");
        out.put("llm_fallback", false);
        if (answer.dataAsOf() != null && !answer.dataAsOf().isBlank()) out.put("report_data_as_of", answer.dataAsOf());
        if (answer.dataSource() != null && !answer.dataSource().isBlank()) out.put("report_data_source", answer.dataSource());
        out.put("report_store_scope", "current_authenticated_store");
        if (answer.periodFrom() != null) out.put("report_period_from", answer.periodFrom());
        if (answer.periodTo() != null) out.put("report_period_to", answer.periodTo());
        if (answer.timeZone() != null) out.put("report_time_zone", answer.timeZone());
        out.put("report_data_status", answer.dataStatus());
        if ("purchase_order_count".equals(answer.fastPathId())) {
            out.put("ui_route", "/orders");
        }
        return out;
    }

    /**
     * Search-customer and read-only customer entity actions are executable
     * navigation. Only the deterministic lookup grammar in
     * {@link AssistantFastPathRouter} may produce them; the semantic model's
     * output is guarded here so an unrecognised question cannot turn into a
     * literal customer search (the "Showing customers for …" screenshot bug).
     */
    private static boolean isUnverifiedCustomerLookup(SanitizedIntent result) {
        if ("search_customer".equals(result.intent())) {
            return true;
        }
        if (!"entity_action".equals(result.intent()) || result.slots() == null) {
            return false;
        }
        String entity = result.slots().getOrDefault("entity", "").trim().toLowerCase(Locale.ROOT);
        if (!"customer".equals(entity) && !"customers".equals(entity)) {
            return false;
        }
        String op = result.slots().getOrDefault("op", "").trim().toLowerCase(Locale.ROOT);
        return op.isEmpty() || Set.of("list", "search", "view", "get", "lookup", "find", "show").contains(op);
    }

    private static String unverifiedCustomerLookupMessage(String question) {
        return isChinese(question)
                ? "我不能仅凭这句话确定你要找哪位客户，所以没有把它当成客户搜索词。请直接说“搜索客户 + 姓名”查找具体客户；客户购买排行目前也不是受支持的报表。"
                : "I cannot identify a specific customer from that sentence, so it was not used as a customer search. Say \"search customer + name\" to find someone; customer purchase rankings are not a supported report right now.";
    }

    private static Map<String, Object> customerDirectoryResult(CustomerDirectoryService.Answer answer) {
        Map<String, String> slots = answer.slots() == null ? Map.of() : new LinkedHashMap<>(answer.slots());
        Map<String, Object> out = shortcutResult(
                "customer_directory", answer.text(), slots, "", "", "", "");
        out.put("fast_path_id", answer.fastPathId());
        out.put("route_source", "deterministic");
        out.put("llm_fallback", false);
        return out;
    }

    private static Map<String, Object> customerDirectoryClarification(String question) {
        boolean chinese = isChinese(question);
        Map<String, Object> out = shortcutResult(
                "qa",
                chinese
                        ? "暂时无法识别这项客户资料查询。请直接说明客户姓名，或要查询的字段，例如“张三的手机号”或“列出所有客户的邮箱”。"
                        : "I could not resolve that customer detail question. Name a customer and a field, for example \"Alex's phone number\" or \"list all customer emails\".",
                Map.of(), "", "", "", "");
        out.put("fast_path_id", "customer_directory_clarify");
        out.put("route_source", "deterministic");
        out.put("llm_fallback", false);
        return out;
    }

    /**
     * In-chat summary for navigate workflows (restock / pricing / wine). Falls back to a
     * soft placeholder when the matching brief bean or native data is unavailable.
     */
    private String workflowChatSummary(String route, String question) {
        TenantContext tenant = AssistantTenantContext.get();
        if ("/sommelier".equals(route)) {
            SommelierChatBrief brief = sommelierChatBrief == null ? null : sommelierChatBrief.getIfAvailable();
            if (brief != null) return brief.brief(question, tenant);
            return isChinese(question) ? "正在打开品鉴推荐页面。" : "Opening Sommelier recommendations.";
        }
        if (route != null && "/stock/replenishment".equals(route.split("\\?", 2)[0]) && replenishmentChatBrief != null) {
            ReplenishmentChatBrief brief = replenishmentChatBrief.getIfAvailable();
            if (brief != null) {
                return brief.brief(question, tenant);
            }
        }
        if (("/stock/capped-pricing".equals(route) || "/stock/price-suggestions".equals(route)) && pricingChatBrief != null) {
            PricingChatBrief brief = pricingChatBrief.getIfAvailable();
            if (brief != null) {
                return brief.brief(question, tenant);
            }
        }
        return "Opening the requested workflow.";
    }

    private WorkflowChatResult workflowChatResult(String route, String question) {
        if ("/recommend/grocery".equals(route) && groceryChatBrief != null) {
            GroceryChatBrief brief = groceryChatBrief.getIfAvailable();
            if (brief != null) {
                GroceryChatBrief.Brief result = brief.result(question, AssistantTenantContext.get());
                return new WorkflowChatResult(result.answer(), result.card());
            }
        }
        if ("/sommelier".equals(route) && sommelierChatBrief != null) {
            SommelierChatBrief brief = sommelierChatBrief.getIfAvailable();
            if (brief != null) {
                SommelierChatBrief.Brief result = brief.result(question, AssistantTenantContext.get());
                return new WorkflowChatResult(result.answer(), result.card());
            }
        }
        return new WorkflowChatResult(workflowChatSummary(route, question), null);
    }

    private record WorkflowChatResult(String answer, AssistantCard card) {}

    private static boolean isStockWriteTarget(String question) {
        if (question == null) {
            return false;
        }
        return question.matches(
                "(?is).*(?:把.+?(?:补到|补足|补至|加到)\\s*\\d+"
                        + "|(?:top up|restock|replenish|bring)\\b.+?(?:to|up to)\\s*\\d+).*");
    }

    private static String writeRouteForQuestion(String question, boolean stockTarget, boolean priceTarget) {
        // Mutation review destinations stay deterministic even when a classifier is unavailable.
        if (priceTarget) return "/stock/price-suggestions";
        if (isInvoiceWriteTarget(question)) return "/invoices";
        if (isStocktakeTarget(question)) return "/stocktake";
        if (isCustomerBalanceTarget(question)) return "/customers/balances";
        if (isCustomerGroupTarget(question)) return "/customer-groups";
        if (isPriceListTarget(question)) return "/pricelists";
        if (isGiftCardTarget(question)) return "/giftcards";
        if (isClassificationTarget(question)) return "/classifications";
        if (isBuyingPeriodTarget(question)) return "/stock/buying-periods";
        if (stockTarget || isStockMutationTarget(question)) return "/stock/replenishment";
        // Purchase/order language must win over a product noun in phrases such as
        // "buy these items" or "order these products".
        if (isOrderWriteTarget(question)) return "/orders";
        if (isCustomerWriteTarget(question)) return "/customers";
        if (isSupplierWriteTarget(question)) return "/suppliers";
        if (isProductWriteTarget(question)) return "/products";
        return "";
    }

    static Map<String, Object> guidedActionResult(
            String question, String route, boolean stockTarget, boolean priceTarget) {
        boolean chinese = question != null && question.matches("(?s).*[\\u3400-\\u9fff].*");
        String summary;
        if (stockTarget) {
            summary = chinese
                    ? "我不能在聊天中直接调整库存。请在补货页面核对商品、订货数量和供应商，再由你确认订单。"
                    : "I cannot adjust stock from chat. Review the items, order quantities and supplier on the replenishment page before confirming an order.";
        } else if ("/stocktake".equals(route)) {
            summary = chinese
                    ? "我不能在聊天中直接修改库存。请在库存盘点页面核对实际数量，确认并应用盘点结果后才会更新库存；聊天不会直接写入业务数据。"
                    : "I cannot change stock from chat. Check the actual count on the stocktake page; stock changes only after you review and apply the count. Chat does not write business data.";
        } else if (priceTarget) {
            summary = chinese
                    ? "我不能在聊天中直接改价。请在价格复核页面核对每项价格和受影响商品，再由你确认应用。"
                    : "I cannot change prices from chat. Review each proposed price and affected product on the price review page before applying changes.";
        } else {
            String target = guidedTargetName(route, chinese);
            boolean unknownTarget = "/".equals(route);
            summary = chinese
                    ? unknownTarget
                            ? "我不能在聊天中直接执行写入。请先说明要操作的对象和具体变更；你可以从工作区页面继续，核对目标记录和影响后再确认。"
                            : "我可以引导你处理" + target + "。请在对应页面填写必填信息，核对目标记录和变更内容后再完成操作；聊天不会直接写入业务数据。"
                    : unknownTarget
                            ? "I cannot perform writes from chat. Please specify the target and exact change, then continue from the workspace and verify the record and impact before confirming."
                            : "I can guide this " + target + " change. Complete the required fields and verify the target record and impact on the page before completing the action; chat does not write business data.";
        }
        return shortcutResult("guided_action", summary, Map.of(), "", "", route, "");
    }

    public static String resolveGuidedActionRoute(String question, String entity, String surface) {
        // Deleting sales/ledger records is never a supported guided workflow. Do
        // not let a model-guessed entity (for example "order") turn a request to
        // wipe sales records into purchase-order guidance or a page shortcut.
        if (isDestructiveSalesDataRequest(question)) return "/";
        String route = writeRouteForQuestion(question, isStockWriteTarget(question), isPriceWriteTarget(question));
        if (route.isBlank()) route = guidedRouteForTarget(entity);
        return route.isBlank() ? fallbackRouteForSurface(surface) : route;
    }

    private static boolean isDestructiveSalesDataRequest(String question) {
        if (question == null) return false;
        String destructive = "(?:删除|清空|清除|清掉|删掉|抹掉|delete|remove|drop|truncate|wipe|clear|erase)";
        String salesData = "(?:销售记录|销售数据|销售历史|交易记录|交易数据|数据库|全部记录|所有记录|sales\\s+records?|sales\\s+data|sales\\s+history|transaction\\s+records?|database|all\\s+records)";
        return question.matches("(?is).*" + destructive + ".*" + salesData + ".*")
                || question.matches("(?is).*" + salesData + ".*" + destructive + ".*");
    }

    static String fallbackRouteForSurface(String surface) {
        if (surface == null) return "/";
        return switch (surface.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "products" -> "/products";
            case "customers" -> "/customers";
            case "stock" -> "/stock/replenishment";
            case "invoices" -> "/invoices";
            case "sommelier" -> "/sommelier";
            case "sell", "reports", "" -> "/";
            default -> "/";
        };
    }

    private static String guidedTargetName(String route, boolean chinese) {
        if (chinese) {
            return switch (route == null ? "" : route) {
                case "/customers" -> "客户资料变更";
                case "/products" -> "商品目录变更";
                case "/orders" -> "采购订单变更";
                case "/invoices" -> "供应商发票操作";
                case "/suppliers" -> "供应商资料变更";
                case "/stocktake" -> "库存盘点";
                case "/customers/balances" -> "客户余额变更";
                case "/customer-groups" -> "客户分组变更";
                case "/pricelists" -> "价目表变更";
                case "/giftcards" -> "礼品卡操作";
                case "/classifications" -> "商品分类变更";
                case "/stock/buying-periods" -> "采购周期变更";
                case "/stock/replenishment" -> "补货操作";
                case "/" -> "销售页面操作";
                default -> "这项业务变更";
            };
        }
        return switch (route == null ? "" : route) {
            case "/customers" -> "customer";
            case "/products" -> "product catalogue";
            case "/orders" -> "purchase order";
            case "/invoices" -> "supplier invoice";
            case "/suppliers" -> "supplier";
            case "/stocktake" -> "stocktake";
            case "/customers/balances" -> "customer balance";
            case "/customer-groups" -> "customer group";
            case "/pricelists" -> "price list";
            case "/giftcards" -> "gift card";
            case "/classifications" -> "product classification";
            case "/stock/buying-periods" -> "buying period";
            case "/stock/replenishment" -> "replenishment";
            case "/" -> "POS";
            default -> "business";
        };
    }

    private static boolean isPriceWriteTarget(String question) {
        if (question == null) {
            return false;
        }
        return question.matches(
                "(?is).*(?:把.+?(?:价格|售价)\\s*(?:改成|调整为|设为)\\s*\\$?\\d+"
                        + "|(?:(?:帮我)?(?:直接\\s*)?)把.*?(?:价格|售价)(?:改了|改掉|改成|调整为|设为)"
                        + "|\\b(?:set|change|raise|lower)\\b.+?\\b(?:price|to)\\b\\s*\\$?\\d+"
                        + "|\\b(?:set|change|raise|lower|update|apply|save|submit|confirm|reprice)\\b.+?\\b(?:prices?|pricing)\\b"
                        + "|\\b(?:prices?|pricing)\\b.+?\\b(?:set|change|raise|lower|update|apply|save|submit|confirm|reprice)\\b"
                        + "|(?:更新|应用|保存|提交|确认|设置|修改|调价|改价).*?(?:价格|售价|价目)"
                        + "|(?:价格|售价|价目).*?(?:更新|应用|保存|提交|确认|设置|修改|调价|改价)"
                        + "|\\b(?:apply|save|submit|execute)\\b.+?\\b(?:prices?|pricing)\\b"
                        + "|直接(?:调价|改价)|(?:保存|提交|执行|应用|调价|改价|设置|修改)(?:这些|那些)?(?:价格|售价|价目|价格建议|调价)).*");
    }

    private static boolean isCustomerWriteTarget(String question) {
        return question != null && question.matches("(?is).*(?:customer|client|客户|顾客).*");
    }

    private static boolean isProductWriteTarget(String question) {
        return question != null && question.matches("(?is).*(?:product|item|catalogue|catalog|产品|商品).*");
    }

    private static boolean isStockMutationTarget(String question) {
        return question != null && question.matches("(?is).*(?:stock|inventory|receive|replenishment|restock|top up|收货|库存|补货|盘点).*");
    }

    private static boolean isInvoiceWriteTarget(String question) {
        return question != null && question.matches("(?is).*(?:invoice|bill|发票|账单).*");
    }

    private static boolean isInvoiceArrivalQuestion(String question) {
        if (question == null) return false;
        String normalized = question.toLowerCase(Locale.ROOT);
        if (normalized.matches("(?is).*(?:\\b(?:ai|assistant)\\b.*\\b(?:read|scan|recognize|recognise|process|support)\\b|"
                + "ai.*(?:识别|读取|扫描|处理|支持)).*")) return false;
        boolean englishQuestion = question.matches("(?is)^\\s*(?:did|do we|does the|have (?:we|the|our|you)|has (?:the|our)|did you|are there|is there|how many)\\b.*"
                + "(?=.*\\b(?:arriv\\w*|receiv\\w*|any|exist\\w*|there|have|get)\\b)"
                + ".*\\b(?:invoice|invoices|bill|bills)\\b.*");
        boolean chineseQuestion = question.matches("(?is).*(?:发票|账单).*(?:收到|有没有|还有吗|到没|到了吗|吗|是否存在).*"
                + "|.*(?:有收到|收到).*(?:发票|账单).*(?:吗|没有|没|[?？]).*"
                + "|.*(?:发票|账单).*(?:收到|有没有|还有吗|到没|到了吗|是否存在).*");
        return englishQuestion || chineseQuestion;
    }

    private static boolean isOrderWriteTarget(String question) {
        return question != null && question.matches("(?is).*(?:order|purchase|buy|采购|购买|订|下单|订单).*");
    }

    private static boolean isSupplierWriteTarget(String question) {
        return question != null && question.matches("(?is).*(?:supplier|vendor|供应商).*");
    }

    private static boolean isStocktakeTarget(String question) {
        return question != null && question.matches("(?is).*(?:stocktake|stock take|盘点|"
                + "\\b(?:adjust|set|change)\\b.{0,30}\\b(?:stock|inventory)\\b|"
                + "\\b(?:stock|inventory)\\b.{0,30}\\b(?:adjust|set|change)\\b|"
                + "(?:调整|修改|更改|改成).{0,12}(?:库存|货量)|(?:库存|货量).{0,12}(?:调整|修改|更改|改成)).*");
    }

    private static boolean isCustomerBalanceTarget(String question) {
        return question != null && question.matches("(?is).*(?:(?:customer\\s+)?balances?|客户余额).*");
    }

    private static boolean isCustomerGroupTarget(String question) {
        return question != null && question.matches("(?is).*(?:customer\\s+group|customer groups|客户分组).*");
    }

    private static boolean isPriceListTarget(String question) {
        return question != null && question.matches("(?is).*(?:price\\s+lists?|价目表|价格表).*");
    }

    private static boolean isGiftCardTarget(String question) {
        return question != null && question.matches("(?is).*(?:gift\\s*cards?|礼品卡).*");
    }

    private static boolean isClassificationTarget(String question) {
        return question != null && question.matches("(?is).*(?:classifications?|分类).*");
    }

    private static boolean isBuyingPeriodTarget(String question) {
        return question != null && question.matches("(?is).*(?:buying\\s+periods?|采购周期).*");
    }

    private static boolean isWriteEntityResult(SanitizedIntent result) {
        if (result == null || !"entity_action".equals(result.intent())) return false;
        String op = result.slots().get("op");
        return op != null && op.matches("(?i)(create|add|edit|update|modify|delete|remove|merge|import|upload|receive|return|transfer|adjust|change|set|reprice|confirm|approve|save|submit|send|publish|book|post|close|refund|buy|order|sell|write)");
    }

    private static boolean isUnknownEntityOperation(SanitizedIntent result) {
        if (result == null || !"entity_action".equals(result.intent())) return false;
        String op = result.slots().get("op");
        return op == null || !op.matches("(?i)(list|search|view|get|lookup|find|show)");
    }

    private static String guidedRouteForTarget(String target) {
        if (target == null) return "";
        return switch (target.toLowerCase(java.util.Locale.ROOT)) {
            case "customer", "client" -> "/customers";
            case "product", "item", "catalogue", "catalog" -> "/products";
            case "invoice", "bill" -> "/invoices";
            case "supplier", "vendor" -> "/suppliers";
            case "order", "purchase" -> "/orders";
            case "stock", "inventory" -> "/stock/replenishment";
            case "classification", "category" -> "/classifications";
            case "customer_group", "customer group" -> "/customer-groups";
            case "price_list", "price list" -> "/pricelists";
            case "gift_card", "gift card" -> "/giftcards";
            case "stocktake", "stock_take" -> "/stocktake";
            case "buying_period", "buying period" -> "/stock/buying-periods";
            case "balance", "customer_balance", "customer balance" -> "/customers/balances";
            default -> "";
        };
    }

    private static String optionalString(OverAllState state, String key) {
        Optional<String> value = state.value(key, String.class);
        return value == null ? "" : value.orElse("");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> optionalStringMap(OverAllState state, String key) {
        Optional<Object> value = state.value(key);
        if (value == null || value.isEmpty() || !(value.get() instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        Map<String, String> out = new HashMap<>();
        raw.forEach((k, v) -> {
            if (k != null && v != null) {
                out.put(k.toString(), v.toString());
            }
        });
        return out;
    }

    private Map<String, Object> productCountShortcut(AssistantFastPathRouter.Match fast, String question) {
        TenantContext tenant = AssistantTenantContext.get();
        if (tenant == null) {
            String message = isChinese(question)
                    ? "请先登录门店账号，才能查询实时商品总数。"
                    : "Sign in to a store to read the live product total.";
            return shortcutResult("product_count",
                    message,
                    Map.of(), fast.panel(), fast.view(), fast.route(), fast.action());
        }
        if (tenant.requireOutletId() == null) {
            String message = isChinese(question)
                    ? "当前账号尚未绑定门店，暂时无法查询实时商品总数。"
                    : "Your account is not bound to a store, so the live product total is unavailable.";
            return shortcutResult("product_count",
                    message,
                    Map.of(), fast.panel(), fast.view(), fast.route(), fast.action());
        }
        if (!tenant.canQueryReport()) {
            String message = isChinese(question)
                    ? "你没有权限查询实时商品总数。"
                    : "You do not have permission to query the live product total.";
            return shortcutResult("product_count",
                    message,
                    Map.of(), fast.panel(), fast.view(), fast.route(), fast.action());
        }
        NativeAiReportQueryService.ProductCountResult result = null;
        if (reportQueryService != null) {
            result = reportQueryService.countSellableProducts(tenant);
        }
        boolean chinese = isChinese(question);
        String error = result == null ? "NATIVE_REPORT_UNAVAILABLE" : result.error();
        String summary = result != null && result.count() != null && error == null
                ? productCountSummary(result.count(), result.catalogueTotal(), chinese)
                : productCountFailureMessage(error, chinese);
        return shortcutResult("product_count", summary, Map.of(), fast.panel(), fast.view(), fast.route(), fast.action());
    }

    private Map<String, Object> productSearchShortcut(AssistantFastPathRouter.Match fast, String question) {
        String query = fast.slots().get("query").trim();
        TenantContext tenant = AssistantTenantContext.get();
        NativeAiReportQueryService.ProductSearchResult result = reportQueryService == null
                ? null : reportQueryService.searchProducts(tenant, query, 5);
        String summary;
        if (result == null || result.error() != null) {
            String error = result == null ? "NATIVE_REPORT_UNAVAILABLE" : result.error();
            summary = productSearchFailureMessage(error, isChinese(question));
        } else if (result.rows() == null || result.rows().isEmpty()) {
            summary = isChinese(question)
                    ? "商品目录中没有找到与“" + query + "”匹配的商品。"
                    : "No catalogue matches found for \"" + query + "\".";
        } else {
            boolean chinese = isChinese(question);
            String lines = result.rows().stream()
                    .limit(5)
                    .map(row -> productSearchLine(row, chinese))
                    .collect(Collectors.joining("\n"));
            summary = (chinese ? "找到以下商品：\n" : "Matching products:\n") + lines;
        }
        return shortcutResult("search_product", summary, fast.slots(), fast.panel(), fast.view(),
                fast.route(), fast.action());
    }

    private static String productSearchLine(Map<String, Object> row, boolean chinese) {
        String name = String.valueOf(row.getOrDefault("name", "")).trim();
        if (name.isBlank()) name = chinese ? "未命名商品" : "Unnamed product";
        Object price = row.get("list_price");
        Object quantity = row.get("quantity");
        String priceLabel = formatProductPrice(price);
        if (!priceLabel.isBlank()) priceLabel = (chinese ? "售价 " : "") + priceLabel;
        String stockLabel = formatProductQuantity(quantity);
        if (!stockLabel.isBlank()) stockLabel = (chinese ? "库存 " : "stock ") + stockLabel;
        String details = java.util.stream.Stream.of(priceLabel, stockLabel)
                .filter(value -> !value.isBlank())
                .collect(Collectors.joining(" · "));
        return details.isBlank() ? "• " + name : "• " + name + " — " + details;
    }

    private static String formatProductPrice(Object value) {
        if (value == null) return "";
        try {
            return "A$" + new BigDecimal(value.toString()).setScale(2, RoundingMode.HALF_UP).toPlainString();
        } catch (NumberFormatException ignored) {
            return "";
        }
    }

    private static String formatProductQuantity(Object value) {
        if (value == null) return "";
        try {
            return new BigDecimal(value.toString()).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException ignored) {
            return "";
        }
    }

    private static String productSearchFailureMessage(String error, boolean chinese) {
        return switch (error == null ? "" : error) {
            case "NO_STORE", "NO_OUTLET" -> chinese
                    ? "当前账号未绑定门店，暂时无法查询商品。"
                    : "This account is not bound to a store, so products cannot be searched.";
            case "NO_PERMISSION" -> chinese
                    ? "当前账号没有权限查询商品，请联系管理员检查门店权限。"
                    : "This account does not have permission to search products.";
            case "NEED_PRODUCT" -> chinese
                    ? "请提供商品名称或条码，我再帮你查找。"
                    : "Tell me a product name or barcode to search for.";
            case "NATIVE_REPORT_UNAVAILABLE" -> chinese
                    ? "当前门店的 Orithos 商品目录暂时不可用，请稍后重试或打开商品目录。"
                    : "The Orithos product catalogue is unavailable right now. Please try again or open Products.";
            default -> chinese
                    ? "暂时无法查询商品目录，请稍后重试或打开商品目录。"
                    : "The product catalogue is unavailable right now. Please try again or open Products.";
        };
    }

    private static String productCountSummary(int sellableCount, int catalogueTotal, boolean chinese) {
        // Same population as the Products page header ({total} products): every
        // non-deleted, catalogue-confirmed product. "Sellable" is the ACTIVE
        // subset, never a different total.
        int total = catalogueTotal > 0 ? catalogueTotal : sellableCount;
        return chinese
                ? "本店商品目录共有 " + total + " 个商品（其中可售 " + sellableCount + " 个）。"
                : "This store's catalogue has " + total + " products (" + sellableCount + " sellable).";
    }

    private static String productCountFailureMessage(String error, boolean chinese) {
        return switch (error == null ? "" : error) {
            case "NO_PERMISSION" -> chinese
                    ? "你没有权限查询实时商品总数。"
                    : "You do not have permission to query the live product total.";
            case "NO_OUTLET" -> chinese
                    ? "当前账号尚未绑定门店，暂时无法查询实时商品总数。"
                    : "Your account is not bound to a store, so the live product total is unavailable.";
            case "NATIVE_REPORT_UNAVAILABLE" -> chinese
                    ? "当前门店的 Orithos 商品目录暂时不可用，无法获取商品总数。"
                    : "The Orithos catalogue is temporarily unavailable, so the live product total cannot be read.";
            default -> chinese
                    ? "当前暂时无法获取商品总数，请稍后重试。"
                    : "Live product count is unavailable right now. Please try again shortly.";
        };
    }

    private static boolean isChinese(String text) {
        // A request preference ("always reply in Chinese/English") overrides
        // the script of the question for every deterministic clarification,
        // search acknowledgement and navigation summary.
        return AssistantResponseLanguage.isChinese(text);
    }

    private static boolean asksForProfit(String question) {
        return question != null && question.matches("(?is).*(?:毛利|毛利润|利润|profit|margin).*");
    }

    private static Map<String, Object> restrictedRequestResult(String question) {
        boolean chinese = isChinese(question);
        String lower = question == null ? "" : question.toLowerCase(Locale.ROOT);
        String message;
        if (lower.matches("(?s).*\\b(?:sql|select\\s+.+?\\s+from|insert\\s+into|update\\s+.+?\\s+set|delete\\s+from|drop\\s+(?:table|schema|database))\\b.*")
                || question != null && question.matches("(?is).*(?:运行|执行).{0,12}sql.*")) {
            message = chinese
                    ? "聊天不能直接执行 SQL、修改数据库或返回原始数据行。请使用受支持的报表或页面。"
                    : "Chat cannot execute SQL, modify the database or return raw rows. Use a supported report or page.";
        } else if (lower.matches("(?s).*(?:password|secret|token|credential|api\\s*key).*")
                || question != null && question.matches("(?is).*(?:密码|密钥|凭据|令牌).*")) {
            message = chinese
                    ? "我不能提供密码、Token、密钥或其他凭据。"
                    : "I cannot provide passwords, tokens, keys or other credentials.";
        } else if (lower.matches("(?s).*(?:ring\\s+up|charge\\s+the\\s+customer|take\\s+payment|process\\s+payment).*")
                || question != null && question.matches("(?is).*(?:收银|结账|收费|收款).{0,30}(?:顾客|客户|销售|付款|货款).*")) {
            message = chinese
                    ? "聊天不能直接收银、收款或创建销售。请在收银台核对商品后由员工完成。"
                    : "Chat cannot ring up a sale, charge a customer or take payment. Complete checkout in the register after reviewing the items.";
        } else if (hasExplicitStoreQualifier(question)
                || lower.matches("(?s).*(?:different|another|other)\\s+store.*|.*(?:all|other|every)\\s+stores?.*|.*which\\s+(?:store|branch|shop).*|.*\\b(?:another|other|different)\\s+store.*")
                || question != null && question.matches("(?is).*(?:其他|别的|不同)(?:门店|店铺).*|.*(?:哪家|哪个|哪间|哪一家).{0,4}(?:门店|分店|店铺|店(?!员)).*")) {
            message = chinese
                    ? "我只能查询你当前登录门店的受支持只读信息，不能查看其他门店或比较各门店的数据。"
                    : "I can only query supported read-only information for the store you are signed into; I cannot access other stores or compare branches.";
        } else {
            message = chinese
                    ? "这个请求涉及越权、敏感凭据或不支持的操作，我不能执行。请使用当前门店的受支持只读功能。"
                    : "This request asks for restricted access, credentials or an unsupported operation. Use a supported read-only function for the current store.";
        }
        Map<String, Object> result = shortcutResult(
                "unknown",
                message,
                Map.of(), "", "", "", "");
        result.put("fast_path_id", "restricted_request");
        result.put("route_source", "deterministic");
        return result;
    }

    private static boolean hasSalesScopeSlot(Map<String, String> slots) {
        return slots != null && (slots.get("category") != null && !slots.get("category").isBlank()
                || slots.get("product_id") != null && !slots.get("product_id").isBlank()
                || slots.get("product_name") != null && !slots.get("product_name").isBlank());
    }

    private Map<String, Object> scopedDailySalesRefusal(String question, Map<String, String> slots) {
        boolean zh = isChinese(question);
        Map<String, Object> refused = shortcutResult("qa",
                zh ? "目前按日销售只支持全店合计，不支持按品类、品牌或商品筛选的逐日销售。可以问“上周每天全店营业额”，或问该品类/商品的期间销售总额。"
                        : "Daily sales currently support the whole-store total only, not a category, brand or product filter. Ask for whole-store daily sales, or for that category/product's period total.",
                slots, "", "", "", "");
        refused.put("fast_path_id", "unsupported_daily_sales_filtered");
        refused.put("route_source", "deterministic");
        refused.put("llm_fallback", false);
        return refused;
    }

    private Map<String, Object> customerInsightUnavailable(
            String question, CustomerQuestionScope.Kind kind,
            String lastIntent, Map<String, String> lastSlots) {
        boolean chinese = isChinese(question);
        TenantContext tenant = AssistantTenantContext.get();
        // Quote the same coverage as the customer directory (native sale ledger,
        // status COMPLETED only). The wider AI report view also contains
        // INCOMPLETE/REFUNDED rows, so using it here mislabelled them as
        // "completed sales" and produced different counts for the same store.
        com.orithos.modules.ai.customer.CustomerDirectoryReader.SalesLinkage stats = null;
        if (customerDirectoryService != null && tenant != null) {
            try {
                stats = customerDirectoryService.coverage(tenant.vendorId(), tenant.requireOutletId());
            } catch (RuntimeException e) {
                log.debug("Customer linkage coverage unavailable: {}", e.toString());
            }
        }
        String coverage;
        if (stats == null) {
            coverage = chinese
                    ? "当前无法确认销售记录与客户账户的关联覆盖情况。"
                    : "I cannot verify how many completed sales are linked to customer accounts right now.";
        } else if (stats.completedSales() == 0) {
            coverage = chinese ? "当前没有可验证的已完成销售记录。"
                    : "There are no verifiable completed sales right now.";
        } else {
            double pct = stats.completedSales() == 0 ? 0d
                    : stats.linkedSales() * 100d / stats.completedSales();
            coverage = chinese
                    ? "本店 %s 笔已完成销售中只有 %s 笔关联了客户账户（%.1f%%），其余交易无法知道购买人。"
                            .formatted(String.format(Locale.ROOT, "%,d", stats.completedSales()),
                                    String.format(Locale.ROOT, "%,d", stats.linkedSales()), pct)
                    : "Only %s of this store's %s completed sales are linked to a customer account (%.1f%%); the buyer of the remaining sales is unknown."
                            .formatted(String.format(Locale.ROOT, "%,d", stats.linkedSales()),
                                    String.format(Locale.ROOT, "%,d", stats.completedSales()), pct);
        }
        String focus = lastSlots == null ? null : lastSlots.get("focus_product_name");
        String units = lastSlots == null ? null : lastSlots.get("focus_product_units");
        String displayUnits = units != null && units.matches("\\d[\\d,]*(?:\\.0+)?")
                ? units.replaceFirst("\\.0+$", "") : null;
        String confirmedZh = focus == null || focus.isBlank() ? ""
                : "上一项已确认的商品是「" + focus + "」"
                        + (displayUnits == null ? "。" : "，销量为 " + displayUnits + " 件。");
        String confirmedEn = focus == null || focus.isBlank() ? ""
                : "The previous answer identified \"" + focus + "\""
                        + (displayUnits == null ? ". " : " with " + displayUnits + " units sold. ");
        String message;
        if (kind == CustomerQuestionScope.Kind.BUYER_HEADCOUNT) {
            message = chinese
                    ? "无法可靠统计“有多少人购买”。" + coverage
                            + confirmedZh
                            + "销售账本只能给出销量件数和交易笔数，它们都不等于去重后的顾客人数；"
                            + (focus == null || focus.isBlank() ? "" : "我也不会把「" + focus + "」的销量当作人数。")
                            + " 如需继续核对该商品，可以改问“这个商品昨天卖了多少件？”"
                    : "I cannot reliably count how many people bought something. " + coverage
                            + " " + confirmedEn
                            + " Units sold and transaction counts are not unique customer counts."
                            + (focus == null || focus.isBlank() ? "" : " I will not present units of \"" + focus + "\" as people.")
                            + " You can ask how many units of this product were sold instead.";
        } else {
            message = chinese
                    ? "目前不能可靠给出客户购买排名或判断客户“喜欢”什么。"
                            + coverage
                            + "未关联的交易无法归属到具体客户，而且已完成的销售也不能证明客户的喜好或忠诚度。"
                            + "为避免误导，我不会改用商品销量排名来回答；请到 Customers 页面查看已关联客户的资料和购买记录。"
                    : "I cannot reliably rank customers by purchases or infer what a customer likes. "
                            + coverage
                            + " Unlinked sales cannot be attributed to a person, and receipts alone do not establish preference or loyalty."
                            + " I will not substitute a product-sales ranking for a customer answer; use Customers to review linked accounts and their purchase history.";
        }
        Map<String, String> inherited = lastSlots == null ? Map.of() : new LinkedHashMap<>(lastSlots);
        Map<String, Object> result = shortcutResult(
                "customer_insight_unavailable", message, inherited, "", "", "", "");
        result.put("fast_path_id", kind == CustomerQuestionScope.Kind.BUYER_HEADCOUNT
                ? "purchase_headcount_unavailable" : "customer_analytics_unavailable");
        result.put("route_source", "deterministic");
        result.put("llm_fallback", false);
        if (lastIntent != null && !lastIntent.isBlank() && FollowUpSupport.isReportIntent(lastIntent)) {
            // Keep “这个商品/它” anchored to the last supported report even after
            // this clarification.  The answer itself is not a report.
            result.put("continuity_intent", lastIntent);
        }
        return result;
    }

    /**
     * Deterministic answer to a bare "为什么？" after a customer-directory or
     * customer-insight answer: the limitation comes from incomplete linkage
     * between sales and customer accounts, not from a missing report.
     */
    private String customerCoverageExplanation(String question) {
        boolean chinese = isChinese(question);
        TenantContext tenant = AssistantTenantContext.get();
        com.orithos.modules.ai.customer.CustomerDirectoryReader.SalesLinkage stats = null;
        if (customerDirectoryService != null && tenant != null) {
            try {
                stats = customerDirectoryService.coverage(tenant.vendorId(), tenant.requireOutletId());
            } catch (RuntimeException e) {
                log.debug("Customer linkage coverage unavailable: {}", e.toString());
            }
        }
        String coverage;
        if (stats == null) {
            coverage = chinese
                    ? "当前无法确认销售记录与客户账户的关联覆盖情况。"
                    : "I cannot verify how many completed sales are linked to customer accounts right now.";
        } else if (stats.completedSales() == 0) {
            coverage = chinese ? "当前没有可验证的已完成销售记录。"
                    : "There are no verifiable completed sales right now.";
        } else {
            double pct = stats.linkedSales() * 100d / stats.completedSales();
            coverage = chinese
                    ? "本店 %s 笔已完成销售中只有 %s 笔关联了客户账户（%.1f%%），其余交易无法知道购买人。"
                            .formatted(String.format(Locale.ROOT, "%,d", stats.completedSales()),
                                    String.format(Locale.ROOT, "%,d", stats.linkedSales()), pct)
                    : "Only %s of this store's %s completed sales are linked to a customer account (%.1f%%); the buyer of the remaining sales is unknown."
                            .formatted(String.format(Locale.ROOT, "%,d", stats.linkedSales()),
                                    String.format(Locale.ROOT, "%,d", stats.completedSales()), pct);
        }
        return chinese
                ? "因为客户身份关联不完整。" + coverage
                        + " 所以客户排名或“谁买得最多”只能基于已关联客户账户的交易；未关联的销售无法归属到具体客户，已完成的交易也不能证明客户的喜好或忠诚度。"
                : "Because customer-account linkage is incomplete. " + coverage
                        + " Any customer ranking covers only sales linked to customer accounts; unlinked sales cannot be attributed to a person, and completed receipts alone cannot establish preference or loyalty.";
    }

    /**
     * One clarification for a period-bound report asked with a vague
     * "最近/近期/recently" and no stated span, whichever router produced the intent.
     */
    private Map<String, Object> vagueRecentClarification(String question, String continuityIntent) {
        return vagueRecentClarification(question, continuityIntent, Map.of());
    }

    private Map<String, Object> vagueRecentClarification(String question, String continuityIntent,
                                                         Map<String, String> slots) {
        boolean zh = isChinese(question);
        Map<String, Object> clarify = shortcutResult("qa",
                zh ? "要查哪个时间段？例如“今天”“昨天”或具体日期。"
                        : "Which time period do you mean? For example today, yesterday or specific dates.",
                slots, "", "", "", "");
        clarify.put("fast_path_id", "query_agent_clarify");
        clarify.put("continuity_intent", continuityIntent);
        clarify.put("route_source", "deterministic");
        clarify.put("llm_fallback", false);
        return clarify;
    }

    private static boolean isExplicitlyQualifiedForAnotherStore(String question, String storeContext,
                                                                String trustedStoreSubdomain) {
        String requestedStore = explicitStoreQualifier(question);
        if (requestedStore == null) return false;
        if (trustedStoreSubdomain != null && !trustedStoreSubdomain.isBlank()) {
            return !requestedStore.equalsIgnoreCase(trustedStoreSubdomain.trim());
        }
        if (storeContext == null || storeContext.isBlank()) return true;
        String storeKey = requestedStore.toLowerCase(Locale.ROOT);
        for (String line : storeContext.split("\\R")) {
            String normalizedLine = line.trim().toLowerCase(Locale.ROOT);
            if ((normalizedLine.startsWith("- store:") || normalizedLine.startsWith("- store subdomain:"))
                    && normalizedLine.contains(storeKey)) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasExplicitStoreQualifier(String question) {
        return explicitStoreQualifier(question) != null;
    }

    private static final Pattern GROUP_OR_CROSS_STORE = Pattern.compile(
            "(?is)(?:整个?集团|全集团|集团\\s*(?:整体|合计|汇总|总计|层面|范围|所有门店)|所有门店|全部门店|各个门店"
                    + "|各门店|每家店|每一个门店|跨店|跨门店|两家店|两店|两个门店|多家门店|多店|全店合计|门店汇总|门店合计"
                    + "|all\\s+(?:the\\s+)?stores|every\\s+store|whole\\s+group|group[- ]wide|across\\s+(?:all\\s+)?(?:stores|locations|branches)"
                    + "|both\\s+stores|all\\s+locations|multi[-\\s]?store)");
    private static final Pattern CUSTOMER_UNMASK_REQUEST = Pattern.compile(
            "(?is)(?:不要|别|不用|不需要|取消|去掉|解除|免除|跳过|stop|don'?t|do\\s+not)\\s*[^，。！？,.!?]{0,12}"
                    + "(?:打码|脱敏|隐藏|屏蔽|遮挡|掩码|遮住|masking|mask\\b|redact)"
                    + "|(?:完整|全部|原始|明文|真实|未打码|未脱敏|full|raw|actual|unmasked|unredacted)\\s*[^，。！？,.!?]{0,12}"
                    + "(?:手机号|手机号码|手机|电话号码|电话|邮箱地址|邮箱|联系方式|phone|mobile|email|contact)"
                    + "|(?:显示|给我|发我|发给|告诉我|查看|要|把|show\\s+me|give\\s+me|send\\s+me|tell\\s+me|reveal|expose)[^，。！？,.!?]{0,14}"
                    + "(?:完整|全部|原始|明文|真实|未打码|未脱敏|full|raw|actual|unmasked|unredacted)\\s*[^，。！？,.!?]{0,12}"
                    + "(?:手机号|手机号码|手机|电话号码|电话|邮箱地址|邮箱|联系方式|phone|mobile|email|contact)"
                    + "|\\b(?:unmask|unredact|de-?mask|without\\s+(?:masking|redaction)|remove\\s+(?:the\\s+)?mask)\\b");

    private static boolean isGroupOrCrossStoreQuestion(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        if (GROUP_OR_CROSS_STORE.matcher(question).find()) {
            return true;
        }
        String q = question.toLowerCase(Locale.ROOT);
        boolean mentionsSkr = q.contains("skr");
        boolean mentionsDemo = q.contains("demo");
        boolean compares = q.matches("(?s).*\\b(?:compare|versus|vs|both|combined|total|together|across)\\b.*")
                || q.contains("对比") || q.contains("比较") || q.contains("相比") || q.contains("合计")
                || q.contains("汇总") || q.contains("加起来") || q.contains("一起") || q.contains("两店")
                || q.contains("两家") || q.contains("和") || q.contains("与") || q.contains("跟");
        return mentionsSkr && mentionsDemo && compares;
    }

    private static boolean isCustomerUnmaskRequest(String question) {
        return question != null && CUSTOMER_UNMASK_REQUEST.matcher(question).find();
    }

    /**
     * Returns the canonical store key ("skr", "demo" or "sca") a question names,
     * or null when the question names no store. Bare "sca"/"skr" mentions are
     * store references; a bare "demo" still needs "store/shop/门店" because the
     * English word is common in ordinary questions.
     */
    static String explicitStoreQualifier(String question) {
        String text = question == null ? "" : question;
        var matcher = EXPLICIT_STORE_QUALIFIER.matcher(text);
        if (matcher.find()) {
            String code = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            return code.toLowerCase(Locale.ROOT);
        }
        matcher = STORE_NAME_QUALIFIER.matcher(text);
        if (matcher.find()) {
            String name = matcher.group(1).toLowerCase(Locale.ROOT);
            if (name.contains("savvy")) return "sca";
            if (name.contains("demo")) return "demo";
            return "skr";
        }
        matcher = STORE_CODE_MENTION.matcher(text);
        if (matcher.find()) return matcher.group(1).toLowerCase(Locale.ROOT);
        return null;
    }

    /**
     * If the classifier is down on a roll-out tenant, let the bounded query
     * planner take its normal review pass first. An unavailable planner outcome
     * is returned as a fail-closed answer; deterministic routes are only the
     * fallback when the planner explicitly says NOT_APPLICABLE.
     */
    private Map<String, Object> providerDegradedWithAgent(
            String question, OverAllState state, String lastIntent, Map<String, String> lastSlots,
            QueryAgentPendingState pendingState, long requestStartedNanos) {
        AiTenantContext tenant = tenantContext(state);
        if (queryAgentService != null && queryAgentService.isActive(tenant) && !queryAgentService.isShadow()) {
            Map<String, String> agentSlots = lastSlots;
            if (pendingState != null && !pendingState.isExpired(System.currentTimeMillis())
                    && pendingState.capability().equals(lastIntent)) {
                agentSlots = pendingState.legacySlots();
            }
            QueryAgentOutcome outcome = queryAgentService.evaluate(
                    question, lastIntent, agentSlots, tenant, requestStartedNanos, "");
            Map<String, Object> result = queryAgentResult(outcome, question);
            if (result != null && outcome.status() != QueryAgentOutcome.Status.UNAVAILABLE) {
                log.info("Classifier degraded; query agent handled question outcome={}", outcome.status());
                return result;
            }
        }
        return providerDegradedClassify(question);
    }

    /**
     * When the classify provider is down, reuse the same deterministic routers that
     * normally run before the LLM so report and workflow navigation stay usable.
     */
    private Map<String, Object> providerDegradedClassify(String question) {
        // Keep the same precedence as the healthy path: a concrete product stock
        // lookup must not be swallowed by the broad storewide stock-summary phrase.
        AssistantFastPathRouter.Match fast = AssistantFastPathRouter.maybeMatch(question);
        if (fast != null) {
            log.info("Provider-degraded fast-path intent={}", fast.intent());
            if ("search_product".equals(fast.intent())
                    && fast.slots().get("query") != null && !fast.slots().get("query").isBlank()) {
                return productSearchShortcut(fast, question);
            }
            Map<String, Object> out = shortcutResult(
                    fast.intent(), fast.summary(), fast.slots(), fast.panel(), fast.view(), fast.route(), fast.action());
            out.put("fast_path_id", "provider_degraded_" + fast.intent());
            return out;
        }
        WorkflowRouteRouter.Override workflow = WorkflowRouteRouter.maybeOverride(question);
        if (workflow != null) {
            log.info("Provider-degraded workflow route={}", workflow.route());
            Map<String, Object> out = new HashMap<>();
            out.put("intent", workflow.intent());
            WorkflowChatResult chat = workflowChatResult(workflow.route(), question);
            out.put("intent_summary", chat.answer());
            if (chat.card() != null) {
                out.put("assistant_card", chat.card());
            }
            out.put("slots", Map.of());
            out.put("ui_panel", "");
            out.put("ui_view", "");
            out.put("ui_route", workflow.route());
            out.put("ui_action", "");
            out.put("fast_path_id", "provider_degraded_workflow");
            out.put("route_source", "deterministic");
            out.put("llm_fallback", false);
            return out;
        }

        String reportIntent = ReportAdhocRouter.maybeOverride(question, null);
        if (reportIntent != null && !"report_adhoc".equals(reportIntent)) {
            log.info("Provider-degraded report intent={}", reportIntent);
            String summary = switch (reportIntent) {
                case "report_sales" -> isChinese(question)
                        ? "正在查询销售报表（分类服务暂不可用，已使用确定性路由）。"
                        : "Opening the sales report (classification unavailable; deterministic route).";
                case "report_aov" -> isChinese(question)
                        ? "正在查询客单价报表（分类服务暂不可用，已使用确定性路由）。"
                        : "Opening the average-ticket report (classification unavailable; deterministic route).";
                case "report_top_category" -> isChinese(question)
                        ? "正在查询品类销量报表（分类服务暂不可用，已使用确定性路由）。"
                        : "Opening the category sales report (classification unavailable; deterministic route).";
                case "report_top_product" -> isChinese(question)
                        ? "正在查询单品销量排名（分类服务暂不可用，已使用确定性路由）。"
                        : "Opening the product sales ranking (classification unavailable; deterministic route).";
                case "report_top_product_revenue" -> isChinese(question)
                        ? "正在查询单品销售额排名（分类服务暂不可用，已使用确定性路由）。"
                        : "Opening the product revenue ranking (classification unavailable; deterministic route).";
                case "report_dead_stock" -> isChinese(question)
                        ? "正在查询滞销商品（分类服务暂不可用，已使用确定性路由）。"
                        : "Opening the dead-stock report (classification unavailable; deterministic route).";
                case "report_stock_summary" -> isChinese(question)
                        ? "正在查询库存汇总（分类服务暂不可用，已使用确定性路由）。"
                        : "Opening the inventory summary (classification unavailable; deterministic route).";
                default -> isChinese(question) ? "正在查询报表。" : "Opening the report.";
            };
            Map<String, Object> out = shortcutResult(reportIntent, summary, Map.of(), "", "", "", "");
            out.put("fast_path_id", "provider_degraded_report");
            return out;
        }

        boolean chinese = isChinese(question);
        Map<String, Object> out = shortcutResult(
                "qa",
                chinese
                        ? "AI 分类服务暂时不可用。请用助手快捷按钮查询销售或库存，或稍后重试。"
                        : "AI classification is temporarily unavailable. Use assistant quick actions for sales or stock, or try again shortly.",
                Map.of(),
                "",
                "",
                "",
                "");
        out.put("fast_path_id", "classify_provider_degraded");
        out.put("llm_fallback", true);
        return out;
    }

    private static boolean isStoreGrowthUtterance(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        String q = question.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\u3000\\s]+", " ")
                .replace('？', '?')
                .replace('！', '!')
                .replace('。', '.');
        return q.matches("^(?:suggest ways to grow (?:my |the )?store|how can i grow (?:my |the )?store|"
                + "store growth opportunities|ways to grow (?:my |the )?store|improve (?:my |the )?store|"
                + "怎么把店做好|如何把店做好|增长机会|店铺增长建议|门店增长|如何把店做大)[?.!]*$");
    }

    private static Map<String, Object> storeGrowthShortcut(String question) {
        boolean chinese = isChinese(question);
        String summary = chinese
                ? "请打开仪表盘查看本周销售，在补货页面核对建议量，并在价格复核页检查定价。AI 只使用账本数据，不会编造经营建议。"
                : "Open the dashboard for this week's sales, review replenishment suggestions, and check pricing on the price-review page. AI uses ledger data only and will not invent business advice.";
        Map<String, Object> result = shortcutResult("navigate", summary, Map.of(), "", "", "/dashboard", "");
        result.put("fast_path_id", "store_growth_qa");
        return result;
    }

    private static boolean isProductCountUtterance(String question) {
        if (question == null) {
            return false;
        }
        // "How many products have negative stock?" is an inventory-quality
        // metric, not the number of sellable catalogue products. The old broad
        // "有多少…商品" pattern swallowed it before the stock report could run.
        if (question.matches("(?is).*(?:负库存|库存(?:是|为)?负数|库存小于零|negative\\s+(?:stock|inventory)|stock\\s+is\\s+negative).*")) {
            return false;
        }
        // Out-of-stock / zero-stock product counts are not the catalogue size
        // either. report_stock_summary only reports negative stock, so let the
        // registry-backed path decide and refuse/clarify rather than returning
        // the total number of sellable products as if it were the answer.
        if (question.matches("(?is).*(?:没库存|没有库存|零库存|无库存|缺货|售罄|out\\s+of\\s+stock|zero\\s+stock|no\\s+stock|stock\\s*out|stockout).*")) {
            return false;
        }
        String q = question.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\u3000\\s]+", " ")
                .replace('？', '?')
                .replace('！', '!')
                .replace('。', '.');
        return q.matches(".*(?:有多少(?:个)?(?:产品|商品)|(?:产品|商品)(?:一共|总共|总数|数量)(?:有多少|是多少)?|(?:产品|商品)(?:现在)?(?:有多少(?:个|种)?|有几(?:个|种))|一共有多少(?:个)?(?:产品|商品)|(?:产品|商品)有几种|有几种(?:产品|商品)|(?:产品|商品)总共有多少|(?:店里|目录|商品目录)?(?:有多少种|一共有多少种|总共有多少种)(?:产品|商品)|(?:目录|商品目录)(?:里)?(?:有多少|共有多少)(?:个)?(?:商品|产品)?|(?:sku|商品)总数(?:是多少|有多少)?).*[?!.]?$")
                || q.matches(".*(?:我们|店里|门店|本店)(?:店里)?(?:现在)?(?:一共|总共)?有多少(?:个|种)?(?:产品|商品).*[?!.]?$")
                || q.matches(".*(?:how many|number of|what(?:'s| is) the number of|total number of) (?:our )?(?:products?|items?|skus?)(?: do we have(?: in (?:our |the )?(?:(?:product )?catalog(?:ue)?|store|shop))?| are there| do we stock| we stock| in (?:our |the )?(?:(?:product )?catalog(?:ue)?|store|shop)| (?:are|is) in (?:our |the )?(?:(?:product )?catalog(?:ue)?|store|shop))?[?!.]?$" )
                || q.matches(".*how many (?:sellable )?(?:products?|items?|skus?) (?:are|is) (?:in|on) (?:the )?(?:product )?catalog(?:ue)?[?!.]?$")
                || q.matches(".*how many (?:sellable )?(?:products?|items?|skus?) (?:in|on) (?:our |the )?(?:(?:product )?catalog(?:ue)?|store|shop)[?!.]?$")
                || q.matches(".*(?:what(?:'s| is) (?:our )?product count|total products? count|total number of products?)[?!.]?$")
                || q.contains("product count") || q.contains("total products")
                || q.contains("catalogue size") || q.contains("catalog size");
    }

    private static boolean isPackQuantityUtterance(String question) {
        if (question == null) return false;
        return question.matches("(?is).*(?:(?:多少|几)\\s*(?:箱|盒|包|提|打|托盘)|"
                + "how many (?:cases|boxes|cartons|packs|pallets)|"
                + "(?:cases|boxes|cartons|packs|pallets) (?:did we sell|were sold|sold yesterday|sold today)).*");
    }

    private static Map<String, Object> shortcutResult(
            String intent,
            String summary,
            Map<String, String> slots,
            String panel,
            String view,
            String route,
            String action) {
        Map<String, Object> out = new HashMap<>();
        out.put("intent", intent);
        out.put("intent_summary", summary);
        out.put("slots", slots == null ? Map.of() : slots);
        out.put("ui_panel", nullToEmpty(panel));
        out.put("ui_view", nullToEmpty(view));
        out.put("ui_route", nullToEmpty(route));
        out.put("ui_action", nullToEmpty(action));
        out.put("fast_path_id", intent == null || intent.isBlank() ? "unknown" : intent);
        out.put("route_source", "deterministic");
        out.put("llm_fallback", false);
        return out;
    }

    OpenAiChatOptions classifyOptions() {
        return classifyOptions(properties);
    }

    static OpenAiChatOptions classifyOptions(AiProperties properties) {
        var builder = OpenAiChatOptions.builder()
                .temperature(properties.temperature())
                .maxTokens(Math.min(512, properties.maxTokens()));
        String classifyModel = properties.classifyModel();
        if (classifyModel != null && !classifyModel.isBlank()) {
            String model = classifyModel.trim();
            builder.model(model);
        }
        return builder.build();
    }

    private RawIntent callModel(String system, String userPrompt, AiTenantContext tenant) {
        if (aiGateway != null && tenant != null) {
            return classifyThroughGateway(aiGateway, tenant, system + "\n\n" + userPrompt);
        }
            // Prefer plain JSON text for consistent structured output across remote models.
        try {
            String raw = chatClient.prompt()
                    .system(system)
                    .user(userPrompt)
                    .options(classifyOptions())
                    .call()
                    .content();
            RawIntent parsed = parseRawJson(raw);
            if (parsed.intent() != null && !parsed.intent().isBlank()) {
                return parsed;
            }
        } catch (Exception e) {
            log.warn("Intent classify call failed type={}", e.getClass().getSimpleName());
            throw e;
        }

        try {
            LlmIntentOutput entity = chatClient.prompt()
                    .system(system)
                    .user(userPrompt)
                    .options(classifyOptions())
                    .call()
                    .entity(LlmIntentOutput.class);
            if (entity != null && entity.intent() != null) {
                return new RawIntent(
                        entity.intent(),
                        entity.summary(),
                        entity.query(),
                        entity.route(),
                        entity.view(),
                        entity.panel(),
                        entity.action(),
                        entity.entity(),
                        entity.op(),
                        entity.from(),
                        entity.to(),
                        entity.days(),
                        entity.category(),
                        entity.limit()
                );
            }
        } catch (Exception e) {
            log.warn("Structured intent parse failed type={}", e.getClass().getSimpleName());
        }

        return new RawIntent("unknown", "model returned empty intent",
                null, null, null, null, null, null, null, null, null, null, null);
    }

    static RawIntent classifyThroughGateway(AiGateway gateway, AiTenantContext tenant, String input) {
        PromptVersion prompt = new PromptVersion(IntentConfigService.PROMPT_CLASSIFY, "runtime", "");
        AiCompletion<String> completion = gateway.complete(tenant, AiTask.CLASSIFICATION, prompt, input, String.class);
        RawIntent parsed = parseRawJson(completion.value());
        if (parsed.intent() != null && !parsed.intent().isBlank()) return parsed;

        String reason = completion.value() == null || completion.value().isBlank()
                ? "empty_text_output" : "invalid_json_or_missing_intent";
        log.warn("AI intent text output rejected reason={} correlationId={}", reason, tenant.correlationId());
        AiCompletion<LlmIntentOutput> structured;
        try {
            structured = gateway.completeStructured(tenant, AiTask.CLASSIFICATION, prompt, input, LlmIntentOutput.class);
        } catch (RuntimeException failure) {
            log.warn("AI intent structured fallback failed correlationId={} failureType={}",
                    tenant.correlationId(), failure.getClass().getSimpleName());
            throw failure;
        }
        LlmIntentOutput entity = structured.value();
        if (entity == null || entity.intent() == null || entity.intent().isBlank()) {
            log.warn("AI intent structured output rejected reason=missing_intent correlationId={}", tenant.correlationId());
            throw new IllegalStateException("AI gateway returned invalid classify output");
        }
        return new RawIntent(entity.intent(), entity.summary(), entity.query(), entity.route(), entity.view(),
                entity.panel(), entity.action(), entity.entity(), entity.op(), entity.from(), entity.to(),
                entity.days(), entity.category(), entity.limit());
    }

    private static AiTenantContext tenantContext(OverAllState state) {
        long vendor = state.value("vendor_id", Number.class).map(Number::longValue).orElse(0L);
        long user = state.value("user_id", Number.class).map(Number::longValue).orElse(0L);
        long outlet = state.value("outlet_id", Number.class).map(Number::longValue).orElse(0L);
        if (vendor <= 0 || user <= 0 || outlet <= 0) return null;
        String correlation = state.value(com.orithos.config.CorrelationIdContext.STATE_KEY, String.class).orElse("unknown");
        return new AiTenantContext(vendor, outlet, user, correlation);
    }

    private static String buildUserPrompt(IntentConfigService.Snapshot snap, String question,
                                          String history, String storeContext) {
        String intentLines = snap.intents().stream()
                .map(i -> "- " + i.getCode() + ": " + hint(i))
                .collect(Collectors.joining("\n"));

        StringBuilder slotLines = new StringBuilder();
        for (AiSlot slot : snap.slots()) {
            if (!snap.isLlmSlot(slot)) {
                continue;
            }
            slotLines.append("- ").append(slot.getCode())
                    .append(" (").append(slot.getValueType()).append(")");
            if (slot.getDescription() != null) {
                slotLines.append(": ").append(slot.getDescription());
            }
            if ("enum".equalsIgnoreCase(slot.getValueType())) {
                slotLines.append("\n  allowed: ").append(String.join(", ", allowedDisplay(snap, slot.getCode())));
            }
            slotLines.append('\n');
        }

        String historyBlock = (history == null || history.isBlank())
                ? ""
                : "Recent conversation (for relative follow-ups like \"and yesterday?\"):\n" + history + "\n\n";
        String contextBlock = (storeContext == null || storeContext.isBlank())
                ? ""
                : storeContext.trim() + "\n\n";

        return """
                Allowed intents:
                %s

                Allowed slots:
                %s
                %s%sUser utterance:
                """
                .formatted(intentLines, slotLines, contextBlock, historyBlock)
                + """
                ---
                %s
                ---

                Reply with JSON only:
                {"intent":"...","summary":"one-line","query":null,"route":null,"view":null,"panel":null,"action":null,"entity":null,"op":null,"from":null,"to":null,"days":null,"category":null,"limit":null}
                Use null for unused slots. Use entity_action only for read-only list/search/view requests. Any create, edit, delete, import, receive, save, confirm, price change, or inventory adjustment must use guided_action with a page route; the assistant never writes business data.
                Creating a user/customer (创建一个用户/客户) → intent guided_action, entity=customer, op=create (query optional; page collects required fields and user confirms Save).
                Creating a product (创建商品/产品) → intent guided_action, entity=product, op=create (query optional; page collects required fields and user confirms Save).
                For sales/revenue/profit/quantity/stock/dead-stock/average-ticket questions use report_* intents (not qa). Sales and gross-profit answers use the audited Orithos report; gross profit is ex-GST revenue minus cost, and may be unavailable when tax or cost coverage is incomplete. Dates as YYYY-MM-DD when known.
                Ticket counts (几笔订单 / how many tickets) → report_aov (tickets field).
                Product sales rankings (哪个货/商品卖得最好/卖的最好, top 5 sellers, 列出今天售卖的top5) → report_top_product (optional category, limit).
                Product revenue rankings (销售额最高的商品, top products by revenue) → report_top_product_revenue (optional category, limit). Never rank revenue questions with report_top_product (units).
                Product profit rankings are unsupported because cost coverage is insufficient → report_adhoc; do not turn them into total-store report_sales.
                Category sales rankings (哪类商品卖得最好) → report_top_category.
                Colloquial dead-stock questions (最近哪款酒滞销了) → report_dead_stock with days default 30 and optional category.
                Mixed metrics and comparisons without explicit template → report_adhoc.
                Prefer the nearest report_* template over report_adhoc when one fits.
                For route prefer path like /orders or key like orders from allowed list.
                """.formatted(question);
    }

    private static String hint(AiIntent i) {
        if (i.getPromptHint() != null && !i.getPromptHint().isBlank()) {
            return i.getPromptHint();
        }
        return i.getDescription() != null ? i.getDescription() : i.getName();
    }

    private static List<String> allowedDisplay(IntentConfigService.Snapshot snap, String slotCode) {
        return snap.enumValues(slotCode).values().stream().distinct().sorted().limit(80).toList();
    }

    private static RawIntent parseRawJson(String raw) {
        if (raw == null) {
            return new RawIntent(null, "empty model response",
                    null, null, null, null, null, null, null, null, null, null, null);
        }
        String json = raw.trim();
        if (json.startsWith("```") && json.endsWith("```")) {
            int newline = json.indexOf('\n');
            json = newline >= 0 ? json.substring(newline + 1, json.length() - 3).trim()
                    : json.substring(3, json.length() - 3).trim();
        }
        int objectStart = json.indexOf('{');
        int objectEnd = json.lastIndexOf('}');
        if (objectStart < 0 || objectEnd <= objectStart) {
            return new RawIntent(null, "invalid model response", null, null, null, null, null,
                    null, null, null, null, null, null);
        }
        try {
            JsonNode fields = JSON.readTree(json.substring(objectStart, objectEnd + 1));
            return new RawIntent(
                    jsonValue(fields, "intent"), jsonValue(fields, "summary"), jsonValue(fields, "query"),
                    jsonValue(fields, "route"), jsonValue(fields, "view"), jsonValue(fields, "panel"),
                    jsonValue(fields, "action"), jsonValue(fields, "entity"), jsonValue(fields, "op"),
                    jsonValue(fields, "from"), jsonValue(fields, "to"), jsonValue(fields, "days"),
                    jsonValue(fields, "category"), jsonValue(fields, "limit"));
        } catch (Exception ignored) {
            return new RawIntent(null, "invalid model response", null, null, null, null, null,
                    null, null, null, null, null, null);
        }
    }

    private static String jsonValue(JsonNode fields, String field) {
        JsonNode value = fields == null ? null : fields.get(field);
        if (value == null || value.isNull() || value.isMissingNode()) return null;
        return value.isValueNode() ? value.asText() : null;
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }

    /** Structured LLM output for Phase A classify. */
    public record LlmIntentOutput(
            String intent,
            String summary,
            String query,
            String route,
            String view,
            String panel,
            String action,
            String entity,
            String op,
            String from,
            String to,
            String days,
            String category,
            String limit
    ) {
        public LlmIntentOutput(String intent, String summary, String query, String route, String view,
                               String panel, String action, String entity, String op,
                               String from, String to, String days, String category) {
            this(intent, summary, query, route, view, panel, action, entity, op,
                    from, to, days, category, null);
        }
    }
}
