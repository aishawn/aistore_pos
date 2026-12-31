package com.orithos.modules.ai.agent;

import com.orithos.modules.ai.AssistantResponseLanguage;
import com.orithos.modules.ai.WorkflowRouteRouter;
import com.orithos.modules.ai.answer.SystemKnowledge;
import com.orithos.modules.ai.gateway.AiTenantContext;
import com.orithos.modules.ai.report.ReportAdhocRouter;
import com.orithos.modules.ai.report.ReportQuestionSlots;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Bounded read-only query-agent entry point.
 *
 * <p>This class decides the user-visible outcome of one planning attempt:
 * a validated report plan, a clarification, an unsupported boundary, or
 * not-applicable. It does not execute SQL or mutate any state. The caller
 * hands a PLAN back to the existing report graph, which remains the only
 * component that reads report numbers.</p>
 */
@Service
public class QueryAgentService {
    private static final Logger log = LoggerFactory.getLogger(QueryAgentService.class);
    private static final Pattern COUNT_UNIT_ONLY = Pattern.compile(
            "(?i)^(?:bottles?|cans?|cases?|packs?|units?|pieces?|items?|pcs?|件|瓶|罐|盒|箱|个)$");
    private static final Pattern OUT_OF_STOCK_COUNT = Pattern.compile(
            "(?is).*(?:没库存|没有库存|零库存|无库存|缺货(?:商品|的)?|售罄"
                    + "|out\\s+of\\s+stock|zero\\s+stock|no\\s+stock|stock\\s*out|stockout).*");
    private static final Pattern SINGULAR_TOP_QUESTION = Pattern.compile(
            "(?is).*(?:\\b(?:which|what)\\s+(?:was|is|were|are)?\\s*(?:the\\s+)?"
                    + "(?:top|best|best[- ]selling|number[- ]?one|no\\.?\\s*1|hottest|most\\s+popular)\\s+"
                    + "(?:product|item|sku|seller)\\b(?!s)"
                    + "|\\b(?:best[- ]?seller|top seller|number one seller|the top product)\\b"
                    + "|(?:哪款|哪一款|哪个|哪一个).{0,24}(?:最(?:好|多|受|热|熱|抢|搶|畅|暢|火|旺|火爆|走量|跑量)|卖爆|卖疯|抢疯|销冠|銷冠|冠军|冠軍)"
                    + "|.*(?:卖[得的]?(?:比较|较)?(?:好|多|不错|畅销|受欢迎|热卖)|比较好卖|比较畅销|比较受欢迎|比较热卖)"
                    + "(?:的)?(?:商品|产品|货|款)?是(?:哪个|哪一个|哪款|哪一款|啥|什么)?[?.!。！？]*$"
                    + "|.*(?:卖[得的]?(?:比较|较)?(?:好|多|不错|畅销|受欢迎|热卖)|比较好卖|比较畅销|比较受欢迎|比较热卖)"
                    + ".{0,16}(?:的)?(?:商品|产品|货|款)?是(?:哪个|哪一个|哪款|哪一款|啥|什么)"
                    + "|.*(?:卖[得的]?最(?:多|好|火)|销(?:量|售)最(?:高|好|多)|最好卖|最热卖|最畅销)"
                    + ".{0,16}(?:的)?(?:商品|产品|货|款)?是(?:哪个|哪一个|哪款|哪一款|啥|什么)"
                    + "|.*(?:卖[得的]?最(?:多|好|火)|销(?:量|售)最(?:高|好|多)|最好卖|最热卖|最畅销)"
                    + "(?:的)?(?:商品|产品|货|款)?是(?:哪个|哪一个|哪款|哪一款|啥|什么)?[?.!。！？]*$"
                    + "|.*\\b(?:which|what)\\s+(?:product|item|sku|one)\\b[^?.!]{0,50}"
                    + "\\b(?:sold|sells|sell|was|is)\\b[^?.!]{0,20}\\b(?:most|best|highest)\\b"
                    + ").*");
    private static final java.util.Set<String> TOP_RANKING_CAPABILITIES =
            java.util.Set.of("report_top_product", "report_top_product_revenue",
                    "report_top_product_profit", "report_top_product_margin");

    public static boolean isTopRankingIntent(String intent) {
        return intent != null && TOP_RANKING_CAPABILITIES.contains(intent);
    }

    public static boolean isSingularTopQuestion(String question) {
        return question != null && SINGULAR_TOP_QUESTION.matcher(question.trim()).matches();
    }

    private final QueryAgentProperties properties;
    private final QueryAgentPlanner planner;
    private final QueryAgentPlanValidator validator;
    private final QueryAgentMetricsService metrics;

    @Autowired
    public QueryAgentService(QueryAgentProperties properties,
                             QueryAgentPlanner planner,
                             QueryAgentPlanValidator validator,
                             QueryAgentMetricsService metrics) {
        this.properties = properties;
        this.planner = planner;
        this.validator = validator;
        this.metrics = metrics;
    }

    QueryAgentService(QueryAgentProperties properties,
                      QueryAgentPlanner planner,
                      QueryAgentPlanValidator validator) {
        this(properties, planner, validator, null);
    }

    public boolean isEnabled() {
        return properties.isEnabled();
    }

    /** Master switch plus the deployment's optional vendor/outlet allowlist. */
    public boolean isActive(AiTenantContext tenant) {
        return properties.isEnabled() && tenant != null
                && properties.allows(tenant.vendorId(), tenant.outletId());
    }

    /** Shadow records the planner outcome but never changes the user-visible route. */
    public boolean isShadow() {
        return properties.isShadow();
    }

    public QueryAgentOutcome evaluate(String question, String lastIntent,
                                      Map<String, String> lastSlots, AiTenantContext tenant) {
        return evaluate(question, lastIntent, lastSlots, tenant, System.nanoTime());
    }

    public QueryAgentOutcome evaluate(String question, String lastIntent,
                                      Map<String, String> lastSlots, AiTenantContext tenant,
                                      long requestStartedNanos) {
        return evaluate(question, lastIntent, lastSlots, tenant, requestStartedNanos, "");
    }

    /**
     * @param candidateIntent the legacy semantic candidate that the agent is
     * reviewing. It is only a continuity hint if the model's clarification
     * omitted the capability and no previous tentative intent exists; it is
     * never executable without the normal validator.
     */
    public QueryAgentOutcome evaluate(String question, String lastIntent,
                                      Map<String, String> lastSlots, AiTenantContext tenant,
                                      long requestStartedNanos, String candidateIntent) {
        if (!isActive(tenant) || question == null || question.isBlank()) {
            return QueryAgentOutcome.notApplicable();
        }
        long elapsedBeforePlannerMs = Math.max(0, (System.nanoTime() - requestStartedNanos) / 1_000_000);
        long remainingMs = properties.getTotalBudgetMs() - elapsedBeforePlannerMs;
        QueryAgentOutcome outcome = withQuestionDerivedClarificationSlots(
                decideWithin(question, lastIntent, lastSlots, tenant, remainingMs, candidateIntent), question);
        long totalElapsedMs = Math.max(0, (System.nanoTime() - requestStartedNanos) / 1_000_000);
        log.info("Query agent outcome={} intent={} reason={} elapsedMs={} vendorId={} outletId={}",
                outcome.status(), outcome.intent().isBlank() ? "-" : outcome.intent(),
                outcome.reasonCode().isBlank() ? "-" : outcome.reasonCode(),
                totalElapsedMs, tenant.vendorId(), tenant.outletId());
        if (metrics != null) metrics.record(tenant, outcome, totalElapsedMs);
        return outcome;
    }

    /**
     * When a model asks for the period but omits an already explicit ranking
     * limit, remember the server-derived value. The reply "前天" must resume
     * the original five-row request, not run the default ten-row report.
     */
    private static QueryAgentOutcome withQuestionDerivedClarificationSlots(
            QueryAgentOutcome outcome, String question) {
        if (outcome.status() != QueryAgentOutcome.Status.CLARIFY || outcome.intent().isBlank()) {
            return outcome;
        }
        if (!"report_top_product".equals(outcome.intent())
                && !"report_top_product_revenue".equals(outcome.intent())) {
            return outcome;
        }
        Map<String, String> slots = new LinkedHashMap<>(outcome.slots());
        slots.putIfAbsent("limit", String.valueOf(
                ReportQuestionSlots.topProductLimit(question, slots.get("limit"))));
        return new QueryAgentOutcome(outcome.status(), outcome.intent(), slots,
                outcome.message(), outcome.reasonCode());
    }

    private QueryAgentOutcome decideWithin(String question, String lastIntent,
                                           Map<String, String> lastSlots, AiTenantContext tenant,
                                           long remainingMs, String candidateIntent) {
        Optional<SystemKnowledge.Answer> knowledge = SystemKnowledge.answer(question);
        if (knowledge.isPresent()) {
            return QueryAgentOutcome.answer(knowledge.get().answer(), knowledge.get().topicId());
        }
        // Product-identity lookups ("1330是什么商品", "5084和1330的区别") are answered
        // by the main assistant's product lookup tool from verified catalogue data.
        // Handing them to the report planner would apply its "no exact report
        // capability -> unsupported" contract to a question that is not a report,
        // producing a refusal or a stock clarification for an answerable lookup.
        if (ProductEntityQuestion.matches(question)) {
            return QueryAgentOutcome.notApplicable();
        }
        if (!planner.isConfigured()) {
            return unavailable(question, "PLANNER_NOT_CONFIGURED");
        }
        if (remainingMs < 100) {
            return unavailable(question, "TIME_BUDGET");
        }
        if (ReportAdhocRouter.asksForStockValueLimit(question)) {
            // The report always shows the fixed top eight. Reject before the
            // planner so wording like "前五" cannot alternate between an
            // explicit limit refusal and a vague generic clarification.
            return QueryAgentOutcome.unsupported(
                    unsupportedMessage(question, "LIMIT_NOT_SUPPORTED"), "LIMIT_NOT_SUPPORTED");
        }

        Optional<QueryAgentDecision> proposal;
        try {
            proposal = planner.plan(question, lastIntent, lastSlots, tenant, remainingMs);
        } catch (QueryAgentUnavailableException unavailable) {
            return unavailable(question, unavailable.reasonCode());
        } catch (RuntimeException failure) {
            log.warn("Query agent planning failed type={}", failure.getClass().getSimpleName());
            return unavailable(question, "PLANNER_FAILED");
        }
        if (proposal == null || proposal.isEmpty() || proposal.get() == null) {
            return unavailable(question, "EMPTY_PLANNER_RESPONSE");
        }

        QueryAgentDecision decision = proposal.get();
        String action = lower(decision.decision());
        if ("answer".equals(action)) {
            // The planner may only select a registered knowledge topic by id.
            // The user-visible text is always produced here, never by the model.
            Optional<SystemKnowledge.Answer> answer = SystemKnowledge.answerFor(
                    decision.capability(), AssistantResponseLanguage.isChinese(question));
            return answer.map(a -> QueryAgentOutcome.answer(a.answer(), a.topicId()))
                    .orElseGet(QueryAgentOutcome::notApplicable);
        }
        if ("query".equals(action)) {
            QueryAgentPlanValidator.Validation validation = validator.validate(decision);
            if (validation.ok()) {
                // report_stock_summary covers negative stock only. A model must
                // not relabel an out-of-stock/zero-stock count as that report:
                // "0 negative-stock products" is a different fact from "how
                // many products have no stock".
                if ("report_stock_summary".equals(validation.capability())
                        && OUT_OF_STOCK_COUNT.matcher(question).find()) {
                    return QueryAgentOutcome.unsupported(
                            unsupportedMessage(question, "UNSUPPORTED_METRIC"), "UNSUPPORTED_METRIC");
                }
                if ("report_stock_summary".equals(validation.capability())
                        && WorkflowRouteRouter.looksLikeReplenishmentQuestion(question)) {
                    return QueryAgentOutcome.unsupported(
                            unsupportedMessage(question, "MISROUTED_RESTOCK_COUNT"), "MISROUTED_RESTOCK_COUNT");
                }
                if ("report_stock_summary".equals(validation.capability())
                        && ReportAdhocRouter.isStockQuantityRanking(question)) {
                    return QueryAgentOutcome.unsupported(
                            unsupportedMessage(question, "UNSUPPORTED_STOCK_RANKING"), "UNSUPPORTED_STOCK_RANKING");
                }
                Map<String, String> effectiveSlots = countUnitIsNotAProduct(
                        validation, question);
                if (TOP_RANKING_CAPABILITIES.contains(validation.capability())
                        && SINGULAR_TOP_QUESTION.matcher(question).find()) {
                    Map<String, String> singular = new LinkedHashMap<>(effectiveSlots);
                    singular.put("limit", "1");
                    effectiveSlots = Map.copyOf(singular);
                }
                if (validation.requiresPeriod()
                        && (QueryAgentPlanValidator.vagueRecentPeriod(question)
                        || !QueryAgentPlanValidator.mentionsPeriod(question, effectiveSlots))) {
                    // The model tends to choose a report and let the resolver default
                    // to today when no period was given. That produces a confident
                    // "no sales today" answer to a different question. Enforce the
                    // capability metadata here, after the model, not only in a prompt.
                    // "最近"/"recently" without a stated range is one of those
                    // missing periods even though the planner eagerly fills
                    // from/to with today's date.
                    return timeClarificationOrInheritedRanking(question,
                            validation.capability(), effectiveSlots, lastSlots);
                }
                return QueryAgentOutcome.plan(validation.capability(), effectiveSlots);
            }
            if (!validation.missing().isBlank()) {
                String tentative = tentativeIntent(question, decision, lastIntent, candidateIntent);
                if ("time".equals(normalizeMissing(validation.missing()))) {
                    return timeClarificationOrInheritedRanking(question, tentative,
                            validation.slots(), lastSlots);
                }
                return QueryAgentOutcome.clarify(clarificationMessage(question, validation.missing()),
                        validation.missing(), tentative, validation.slots());
            }
            return QueryAgentOutcome.unsupported(unsupportedMessage(question, validation.reasonCode()),
                    validation.reasonCode());
        }
        if ("clarify".equals(action)) {
            String missing = normalizeMissing(decision.missing());
            QueryAgentPlanValidator.Validation partial = validator.validate(decision);
            String tentative = tentativeIntent(question, decision, lastIntent, candidateIntent);
            if ("time".equals(missing) && partial.ok()
                    && (!partial.requiresPeriod()
                    || (QueryAgentPlanValidator.mentionsPeriod(question, partial.slots())
                    && !QueryAgentPlanValidator.vagueRecentPeriod(question)))) {
                // The model occasionally asks for a period even when the
                // question already names one, or for a capability whose
                // documented behavior has a default window. Do not bounce the
                // user with a redundant time question; execute the validated
                // candidate and let the existing period resolver bind it. A
                // vague "最近"/"recently" must stay a clarification: "最近"
                // alone is not a period, even though it matches TIME_MENTION.
                return QueryAgentOutcome.plan(partial.capability(), partial.slots());
            }
            if ("time".equals(missing) && "report_dead_stock".equals(tentative)) {
                // Dead-stock has a documented default lookback of 30 days.
                // Asking for a period here is not needed and made identical
                // wording alternate between an answer and a clarification.
                return QueryAgentOutcome.plan("report_dead_stock", partial.slots());
            }
            if ("time".equals(missing)) {
                return timeClarificationOrInheritedRanking(question, tentative,
                        partial.slots(), lastSlots);
            }
            return QueryAgentOutcome.clarify(clarificationMessage(question, missing), missing,
                    tentative, partial.slots());
        }
        if ("unsupported".equals(action)) {
            return QueryAgentOutcome.unsupported(unsupportedMessage(question, "CAPABILITY_NOT_REGISTERED"),
                    "CAPABILITY_NOT_REGISTERED");
        }
        // "not_applicable" and any unknown planned action must never be
        // executed. The caller keeps the pre-existing path.
        return QueryAgentOutcome.notApplicable();
    }

    static QueryAgentOutcome unavailable(String question, String reasonCode) {
        boolean chinese = AssistantResponseLanguage.isChinese(question);
        String message = chinese
                ? "当前无法完成这项分析：查询规划服务暂时不可用。请稍后重试；我不会改用未经验证的其他报表或指标来回答。"
                : "I cannot complete that analysis right now because the query planner is unavailable. Please try again shortly; I will not substitute an unverified report or metric.";
        return QueryAgentOutcome.unavailable(message, reasonCode);
    }

    static String clarificationMessage(String question, String missing) {
        boolean chinese = AssistantResponseLanguage.isChinese(question);
        return switch (normalizeMissing(missing)) {
            case "product" -> chinese
                    ? "要查哪个商品？请告诉我商品名称或条码。"
                    : "Which product do you mean? Give me the product name or barcode.";
            case "time" -> chinese
                    ? "要查哪个时间段？例如“今天”“昨天”或具体日期。"
                    : "Which time period do you mean? For example today, yesterday or specific dates.";
            case "category" -> chinese
                    ? "要查哪个品类？"
                    : "Which category do you mean?";
            default -> chinese
                    ? "我还需要更具体的信息才能查询。请补充要查的商品、时间范围或筛选条件。"
                    : "I need one more detail before I can query: the product, time period, or filter.";
        };
    }

    /**
     * A ranking follow-up ("那销量最好的商品是哪个") with no period of its own
     * inherits the period already resolved for the preceding answer. The model
     * often asks for the period again and forgets the inherited window; only
     * unmistakable top-product ranking wording and an existing resolved period
     * qualify, so unrelated questions still clarify instead of borrowing dates.
     */
    private QueryAgentOutcome timeClarificationOrInheritedRanking(String question, String tentative,
                                                                 Map<String, String> slots,
                                                                 Map<String, String> lastSlots) {
        boolean inheritableRanking = TOP_RANKING_CAPABILITIES.contains(tentative)
                && !QueryAgentPlanValidator.vagueRecentPeriod(question)
                && !QueryAgentPlanValidator.mentionsPeriod(question, Map.of())
                && lastSlots != null
                && !lastSlots.getOrDefault("from", "").isBlank()
                && !lastSlots.getOrDefault("to", "").isBlank();
        if (inheritableRanking) {
            Map<String, String> inherited = new LinkedHashMap<>(slots == null ? Map.of() : slots);
            inherited.put("from", lastSlots.get("from"));
            inherited.put("to", lastSlots.get("to"));
            if (SINGULAR_TOP_QUESTION.matcher(question == null ? "" : question).find()) {
                inherited.put("limit", "1");
            }
            return QueryAgentOutcome.plan(tentative, inherited);
        }
        return QueryAgentOutcome.clarify(clarificationMessage(question, "time"), "time",
                tentative, slots);
    }

    private String tentativeIntent(String question, QueryAgentDecision decision,
                                   String lastIntent, String candidateIntent) {
        String fromDecision = validator.tentativeIntent(decision.capability());
        if (!fromDecision.isBlank()) return fromDecision;
        String fromQuestion = validator.tentativeIntent(ReportAdhocRouter.topRankingCapability(question));
        if (!fromQuestion.isBlank()) return fromQuestion;
        String fromLast = validator.tentativeIntent(lastIntent);
        if (!fromLast.isBlank()) return fromLast;
        return validator.tentativeIntent(candidateIntent);
    }

    /**
     * "How many bottles of wine..." contains a container/unit word and a
     * category, not a product called "bottles". When a model puts a unit-only
     * value in report_qty.query, recover the existing category hint from the
     * question before the deterministic report normalizer runs.
     */
    private static Map<String, String> countUnitIsNotAProduct(
            QueryAgentPlanValidator.Validation validation, String question) {
        if (!"report_qty".equals(validation.capability())
                || validation.slots().get("query") == null
                || !COUNT_UNIT_ONLY.matcher(validation.slots().get("query").trim()).matches()) {
            return validation.slots();
        }
        Map<String, String> slots = new LinkedHashMap<>(validation.slots());
        slots.remove("query");
        if (!slots.containsKey("category")) {
            String hint = ReportQuestionSlots.salesCategoryHint(question);
            if (hint != null && !hint.isBlank()) slots.put("category", hint);
        }
        return Map.copyOf(slots);
    }

    static String unsupportedMessage(String question, String reasonCode) {
        boolean chinese = AssistantResponseLanguage.isChinese(question);
        if ("FILTER_NOT_SUPPORTED".equals(reasonCode)) {
            return chinese
                    ? "这个报表不支持你提到的筛选条件；我不会去掉条件后用其他范围的数据回答。请换一个查询条件或查看对应报表。"
                    : "That report does not support the filter you asked for. I will not remove the filter and answer with a different scope; try another query or open the relevant report.";
        }
        if ("LIMIT_NOT_SUPPORTED".equals(reasonCode)) {
            return chinese
                    ? "库存资金占用报表固定展示前 8 个商品，不支持自定义前几名。可以问“库存资金占用最高的商品有哪些”查看固定的前 8 个结果。"
                    : "The inventory cash-usage report always shows the top eight products and does not accept a custom limit. Ask which products tie up the most inventory cash to see the fixed top eight.";
        }
        if ("UNSUPPORTED_STOCK_RANKING".equals(reasonCode)) {
            return chinese
                    ? "目前没有按当前库存件数给商品排行的报表，也不会把全店库存概况当作库存排行。可以查具体商品的库存、全店库存概况、库存资金占用或滞销商品。"
                    : "There is no report that ranks products by current stock quantity, and I will not substitute the storewide stock summary. You can check a specific product, the storewide summary, inventory value, or dead stock.";
        }
        if ("MISROUTED_RESTOCK_COUNT".equals(reasonCode)) {
            return chinese
                    ? "要补多少种商品属于补货建议，不是全店正/负库存概况。可以问“哪些商品需要补货”或“要补哪些货”，我会按销售速度和覆盖天数给出需要订购的商品种类数与建议量。"
                    : "How many product types need restocking is a replenishment question, not the storewide positive/negative stock summary. "
                            + "Ask which items need restocking or what to order; I'll return the SKU count and suggested quantities from sales pace and cover days.";
        }
        if ("PROFIT_RANKING_UNSUPPORTED".equals(reasonCode)) {
            return chinese
                    ? "目前没有单品利润或毛利的排行能力，不会把销售额或销量当作“赚的钱”来回答。可以查全店销售与已审计毛利，或查看商品销售额/销量排行。"
                    : "There is no product-level profit or margin ranking, and I will not treat revenue or units as earnings. You can ask for the storewide sales and gross-profit summary, or product revenue/unit rankings.";
        }
        return chinese
                ? "这个分析目前不在受支持的只读报表能力中，我不会改用其他指标或排行榜来代替。可以继续查销售额、销量、平均客单价、商品排行、库存或滞销。"
                        + "如果你想看采购建议，可以问“根据最近一周的营业额给我一些采购建议”，我会打开补货建议并说明数量是怎么估算的。"
                : "That analysis is not in the supported read-only report capabilities, and I will not substitute another metric or ranking. "
                        + "I can still answer sales, units, average ticket, product rankings, stock or dead-stock questions. "
                        + "For purchasing guidance, ask “Give me purchasing advice based on last week's revenue”; "
                        + "I'll open replenishment suggestions and explain how the quantities are estimated.";
    }

    private static String normalizeMissing(String missing) {
        String value = lower(missing);
        return switch (value) {
            case "product", "time", "category" -> value;
            default -> "general";
        };
    }

    private static String lower(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
