package com.orithos.modules.ai;

import com.alibaba.cloud.ai.graph.CompiledGraph;
import com.alibaba.cloud.ai.graph.NodeOutput;
import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.state.StateSnapshot;
import com.orithos.config.CorrelationIdContext;
import com.orithos.modules.ai.context.AnswerLengthPreference;
import com.orithos.modules.ai.context.CustomerQuestionScope;
import com.orithos.modules.ai.context.FollowUpSupport;
import com.orithos.modules.ai.context.ReportAnswerContext;
import com.orithos.modules.ai.context.StoreContextPack;
import com.orithos.modules.ai.context.StoreContextPackAssembler;
import com.orithos.modules.ai.dto.AssistantAnswerPart;
import com.orithos.modules.ai.dto.AssistantCard;
import com.orithos.modules.ai.dto.AssistantCardCta;
import com.orithos.modules.ai.dto.QueryAgentEvidence;
import com.orithos.modules.ai.dto.ReportTable;
import com.orithos.modules.ai.dto.UiAction;
import com.orithos.modules.ai.managerbrief.AiAttentionAdviceService;
import com.orithos.modules.ai.report.AiReportSnapshotService;
import com.orithos.modules.ai.report.ReportAdhocRouter;
import com.orithos.modules.ai.report.ReportJsonCells;
import com.orithos.modules.ai.report.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Graph-backed NLQ assistant. Bound to {@code app.ai.enabled} (not {@code @ConditionalOnBean})
 * so registration is not skipped when {@link CompiledGraph} is defined later in the same context.
 */
@Service
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true")
public class PosAssistantGraphService {

    private static final Logger log = LoggerFactory.getLogger(PosAssistantGraphService.class);

    private final CompiledGraph posAssistantGraph;
    private final AiReportSnapshotService snapshotService;
    private final AiConversationMemory conversationMemory;
    private final StoreContextPackAssembler contextPackAssembler;
    private final AiProperties properties;
    private final AiAttentionAdviceService attentionAdvice;

    public PosAssistantGraphService(CompiledGraph posAssistantGraph,
                                    AiReportSnapshotService snapshotService,
                                    AiConversationMemory conversationMemory,
                                    StoreContextPackAssembler contextPackAssembler,
                                    AiProperties properties,
                                    AiAttentionAdviceService attentionAdvice) {
        this.posAssistantGraph = posAssistantGraph;
        this.snapshotService = snapshotService;
        this.conversationMemory = conversationMemory;
        this.contextPackAssembler = contextPackAssembler;
        this.properties = properties;
        this.attentionAdvice = attentionAdvice;
    }

    public AssistantResult ask(String question, String threadId, TenantContext tenant) {
        return ask(question, threadId, tenant, null);
    }

    public AssistantResult ask(String question, String threadId, TenantContext tenant, String surface) {
        return ask(question, threadId, tenant, surface, "auto", "standard");
    }

    public AssistantResult ask(String question, String threadId, TenantContext tenant, String surface,
                               String responseLanguage, String responseLength) {
        return ask(question, threadId, tenant, surface, responseLanguage, responseLength, null);
    }

    /**
     * Answers an AI Today review item from its stored daily-brief evidence. The optional card id
     * is a structured context hint, not a tenant key: lookup always uses the authenticated tenant's
     * latest brief, so a caller cannot pull another outlet's card or inject evidence via the prompt.
     */
    public AssistantResult ask(String question, String threadId, TenantContext tenant, String surface,
                               String responseLanguage, String responseLength, String attentionCardId) {
        if (attentionCardId != null && !attentionCardId.isBlank()) {
            return answerAttentionCard(question, threadId, tenant, attentionCardId, responseLanguage);
        }
        String effectiveThreadId = resolveThreadId(threadId, tenant);
        String history = conversationMemory.formatHistory(effectiveThreadId);
        StoreContextPack pack = contextPackAssembler.assemble(
                tenant, effectiveThreadId, FollowUpSupport.normalizeSurface(surface));
        // 「根据这几天的营业额，给我采购建议」 contains two supported directions
        // but no exact period. Ask once about the result the user wants; do not
        // split it into two unrelated clarification bubbles.
        if (AssistantGroundedQuestionPlanner.needsRevenueAdviceClarification(question)) {
            return askSingle(question.trim(), question, effectiveThreadId, tenant, history, pack, true,
                    responseLanguage, responseLength);
        }
        // A same-turn pronoun can refer to rows the previous clause would compute. Do not
        // split it into an independent store-wide report; let the deterministic classifier
        // ask for the concrete category/product instead.
        AssistantQuestionDecomposer.Plan single = new AssistantQuestionDecomposer.Plan(
                List.of(question == null ? "" : question.trim()), false);
        AssistantQuestionDecomposer.Plan plan;
        AssistantQuestionDecomposer.Plan groundedPlan =
                AssistantGroundedQuestionPlanner.plan(question, pack);
        if (groundedPlan != null) {
            plan = groundedPlan;
        } else if (ReportAdhocRouter.hasTrailingRevenueQualifier(question)) {
            plan = single;
        } else {
            plan = AssistantQuestionDecomposer.plan(question);
            if (ReportAdhocRouter.needsReferenceClarification(question)
                    && !supportsDecomposedBuyerHeadcountFollowUp(plan)) {
                plan = single;
            }
        }
        if (!plan.compound()) {
            String singleQuestion = plan.questions().isEmpty() ? question : plan.questions().getFirst();
            return askSingle(singleQuestion, question, effectiveThreadId, tenant, history, pack, true,
                    responseLanguage, responseLength);
        }
        return askCompound(question, plan, effectiveThreadId, tenant, history, pack,
                responseLanguage, responseLength);
    }

    /**
     * "昨天卖得最好的商品是什么，又有多少人买了这个商品" has a safe same-turn reading:
     * the first clause names the product, and the second asks only for its buyer count.
     * A category-ranking or other anaphor does not name a concrete object and must keep the
     * existing clarification path. Customer analytics/contact scopes are never split here.
     */
    static boolean supportsDecomposedBuyerHeadcountFollowUp(AssistantQuestionDecomposer.Plan plan) {
        if (plan == null || plan.questions().size() < 2) {
            return false;
        }
        String first = plan.questions().getFirst();
        if (ReportAdhocRouter.needsReferenceClarification(first)
                || CustomerQuestionScope.classify(first) != null) {
            return false;
        }
        for (int i = 1; i < plan.questions().size(); i++) {
            if (CustomerQuestionScope.classify(plan.questions().get(i))
                    != CustomerQuestionScope.Kind.BUYER_HEADCOUNT) {
                return false;
            }
        }
        return true;
    }

    private AssistantResult answerAttentionCard(String question, String threadId, TenantContext tenant,
                                                String attentionCardId, String responseLanguage) {
        String effectiveThreadId = resolveThreadId(threadId, tenant);
        boolean chinese = AssistantResponseLanguage.isChinese(responseLanguage, question);
        Optional<AiAttentionAdviceService.Advice> found = attentionAdvice.lookup(tenant, attentionCardId.trim());
        if (found.isEmpty()) {
            String safeCardId = attentionCardId.trim();
            Map<String, String> slots = Map.of("attentionCardId",
                    safeCardId.length() > 160 ? safeCardId.substring(0, 160) : safeCardId);
            String answer = chinese
                    ? "今天的每日简报中已找不到这项提醒，我没有可引用的记录来回答。请返回 AI Today 刷新检查后再试。我没有修改任何数据。"
                    : "I couldn't find that item in today's daily brief, so I don't have recorded evidence to answer it. Return to AI Today to refresh the checks and try again. I have not changed any data.";
            conversationMemory.append(effectiveThreadId, question, "brief_attention_unavailable", answer, slots);
            return new AssistantResult(
                    effectiveThreadId, "brief_attention_unavailable", "Review item is not in today's brief",
                    answer, slots, null, null, null, List.of(), List.of(),
                    AiAttentionAdviceService.FAST_PATH_ID, AiAttentionAdviceService.DATA_SOURCE, false,
                    null, AiAttentionAdviceService.DATA_SOURCE, null, null, null, null, "no_data",
                    List.of(), AiAttentionAdviceService.INTENT);
        }
        AiAttentionAdviceService.Advice advice = found.get();
        String answer = attentionAdvice.answer(advice, chinese);
        Map<String, String> slots = new LinkedHashMap<>();
        slots.put("attentionCardId", advice.card().id());
        if (advice.card().type() != null) slots.put("attentionType", advice.card().type());
        if (advice.brief().businessDate() != null) slots.put("businessDate", advice.brief().businessDate().toString());
        conversationMemory.append(effectiveThreadId, question, AiAttentionAdviceService.INTENT, answer, slots);
        conversationMemory.saveLastSlots(effectiveThreadId, AiAttentionAdviceService.INTENT, slots);
        String businessDate = advice.brief().businessDate() == null ? null : advice.brief().businessDate().toString();
        String dataAsOf = advice.brief().dataAsOf() == null ? null : advice.brief().dataAsOf().toString();
        String qualityStatus = advice.brief().dataQuality() == null ? null : advice.brief().dataQuality().status();
        String dataStatus = "FRESH".equalsIgnoreCase(qualityStatus) ? "available" : "incomplete";
        return new AssistantResult(
                effectiveThreadId, AiAttentionAdviceService.INTENT,
                "Explained today's review item from its recorded daily-brief evidence",
                answer, slots, null, null, null, List.of(), List.of(),
                AiAttentionAdviceService.FAST_PATH_ID, AiAttentionAdviceService.DATA_SOURCE, false,
                dataAsOf, AiAttentionAdviceService.DATA_SOURCE, "current_authenticated_store",
                businessDate, businessDate, advice.brief().timezone(), dataStatus,
                List.of(), AiAttentionAdviceService.INTENT);
    }

    /**
     * Executes one question against the graph. A compound turn calls this once per clause but
     * records only one combined conversation turn after all clauses have completed.
     */
    private AssistantResult askSingle(String question, String snapshotQuestion, String effectiveThreadId,
                                      TenantContext tenant, String history, StoreContextPack pack,
                                      boolean appendConversation, String responseLanguage, String responseLength) {
        RunnableConfig config = RunnableConfig.builder()
                .threadId(effectiveThreadId)
                .build();

        Map<String, Object> initialState = new HashMap<>();
        initialState.put("question", question);
        initialState.put("conversation_history", history == null ? "" : history);
        initialState.put("store_context", pack.promptSummary());
        initialState.put("store_subdomain", pack.subdomain());
        initialState.put("last_intent", pack.lastIntent());
        initialState.put("last_slots", pack.lastSlots());
        initialState.put("query_agent_pending", pack.pendingClarification());
        initialState.put("ui_surface", pack.surface());
        initialState.put("response_language", responseLanguage == null ? "auto" : responseLanguage);
        initialState.put("response_length", responseLength == null ? "standard" : responseLength);
        initialState.put(CorrelationIdContext.STATE_KEY, CorrelationIdContext.current());
        clearTurnOutputState(initialState);
        if (tenant != null) {
            initialState.put("vendor_id", tenant.vendorId());
            initialState.put("user_id", tenant.userId());
            initialState.put("outlet_id", tenant.currentOutletId());
            initialState.put("outlet_ids", tenant.outletIds() == null ? List.of() : tenant.outletIds());
            initialState.put("can_report_query", tenant.canQueryReport());
            initialState.put("can_report_cost", tenant.canQueryCost());
            initialState.put("can_view_customers", tenant.canViewCustomers());
        }

        AssistantResponseLanguage.bind(responseLanguage);
        AssistantTenantContext.set(tenant);
        try {
            Flux<NodeOutput> stream = posAssistantGraph.stream(initialState, config);
            stream.blockLast(Duration.ofSeconds(Math.max(5, properties.timeoutSeconds())));

            StateSnapshot snapshot = posAssistantGraph.getState(config);
            Map<String, Object> data = snapshot.state().data();

            Map<String, String> slots = Collections.emptyMap();
            Object slotsObj = data.get("slots");
            if (slotsObj instanceof Map<?, ?> m) {
                Map<String, String> copy = new LinkedHashMap<>();
                m.forEach((k, v) -> {
                    if (k != null && v != null) {
                        copy.put(k.toString(), v.toString());
                    }
                });
                slots = copy;
            }

            String route = normalizeAssistantRoute(stringValue(data, "ui_route"));
            UiAction ui = new UiAction(
                    emptyToNull(stringValue(data, "ui_panel")),
                    emptyToNull(stringValue(data, "ui_view")),
                    emptyToNull(route),
                    emptyToNull(stringValue(data, "ui_action"))
            );

            ReportTable table = tableFrom(data);
            String answer = stringValue(data, "answer");
            String intent = stringValue(data, "intent");
            String fastPathId = stringValue(data, "fast_path_id");
            String source = stringValue(data, "route_source");
            boolean llmFallback = Boolean.parseBoolean(stringValue(data, "llm_fallback"));
            if (!llmFallback && "deterministic".equalsIgnoreCase(source)) {
                answer = AnswerLengthPreference.apply(answer, responseLength,
                        AssistantResponseLanguage.isChinese(responseLanguage, question), data);
            }
            slots = withAnswerContext(intent, withProductFocus(intent, slots, table), table);
            slots = withAnswerProvenance(slots, answer, data);
            Long reportId = snapshotService.save(tenant, intent, snapshotQuestion, answer, table, slots);
            String dataAsOf = stringValue(data, "report_data_as_of");
            String dataSource = stringValue(data, "report_data_source");
            String storeScope = stringValue(data, "report_store_scope");
            String periodFrom = stringValue(data, "report_period_from");
            String periodTo = stringValue(data, "report_period_to");
            String timeZone = stringValue(data, "report_time_zone");
            String dataStatus = stringValue(data, "report_data_status");
            List<AssistantCard> cards = cardsFor(intent, ui, answer, question, fastPathId);
            Object assistantCard = data.get("assistant_card");
            if (assistantCard instanceof AssistantCard card) {
                List<AssistantCard> combined = new ArrayList<>(cards);
                combined.removeIf(existing -> existing.type().equals(card.type()));
                combined.add(card);
                cards = List.copyOf(combined);
            }

            if (appendConversation) {
                conversationMemory.append(effectiveThreadId, question, intent, answer, slots);
                conversationMemory.saveLastSlots(effectiveThreadId, resultContinuityIntent(data, intent), slots);
            }

            return new AssistantResult(
                    effectiveThreadId,
                    intent,
                    stringValue(data, "intent_summary"),
                    answer,
                    slots,
                    ui,
                    table,
                    reportId,
                    cards,
                    List.of(),
                    fastPathId,
                    source,
                    llmFallback,
                    dataAsOf,
                    dataSource,
                    storeScope,
                    periodFrom,
                    periodTo,
                    timeZone,
                    dataStatus,
                    List.of(),
                    resultContinuityIntent(data, intent)
            );
        } finally {
            AssistantResponseLanguage.clear();
            AssistantTenantContext.clear();
        }
    }

    /**
     * Answers each high-confidence clause separately, carries the resolved date and filters into
     * bare follow-up clauses, and returns one readable answer with structured per-clause results.
     * Each clause uses the existing routing/report pipeline; no secondary SQL or model answer is
     * synthesized here.
     */
    private AssistantResult askCompound(String originalQuestion, AssistantQuestionDecomposer.Plan plan,
                                        String effectiveThreadId, TenantContext tenant, String history,
                                        StoreContextPack pack, String responseLanguage, String responseLength) {
        List<AssistantAnswerPart> parts = new ArrayList<>();
        List<AssistantResult> results = new ArrayList<>();
        List<String> writeRequests = new ArrayList<>();
        AssistantResult lastSuccessful = null;
        AssistantResult continuityAnchor = null;
        RuntimeException firstFailure = null;
        boolean anyLlmFallback = false;
        for (int i = 0; i < plan.questions().size(); i++) {
            String clause = plan.questions().get(i);
            String effectiveQuestion = clause;
            StoreContextPack partPack = pack;
            if (continuityAnchor != null) {
                effectiveQuestion = AssistantQuestionDecomposer.inheritPeriod(
                        clause, continuityAnchor.reportPeriodFrom(), continuityAnchor.reportPeriodTo());
                partPack = pack.withContinuity(continuityAnchor.intent(), continuityAnchor.slots());
            }
            try {
                AssistantResult result = askSingle(effectiveQuestion, clause, effectiveThreadId, tenant,
                        history, partPack, false, responseLanguage, responseLength);
                results.add(result);
                lastSuccessful = result;
                if (result.intent().equals(result.continuityIntent())) {
                    continuityAnchor = result;
                }
                anyLlmFallback |= result.llmFallback();
                for (String request : result.writeRequests()) {
                    if (!writeRequests.contains(request)) {
                        writeRequests.add(request);
                    }
                }
                parts.add(partFrom(i + 1, clause, result));
            } catch (RuntimeException e) {
                if (firstFailure == null) {
                    firstFailure = e;
                }
                log.warn("Compound assistant sub-question failed: correlationId={}, index={}, category={}, exceptionType={}",
                        CorrelationIdContext.current(), i + 1, AiFailureDiagnostics.category(e),
                        e.getClass().getSimpleName());
                parts.add(failedPart(i + 1, clause, isChinese(clause)));
            }
        }
        if (results.isEmpty()) {
            throw firstFailure == null
                    ? new IllegalStateException("Compound assistant produced no answers")
                    : firstFailure;
        }

        boolean chinese = isChinese(originalQuestion);
        String composedAnswer = combineAnswers(parts, plan.truncated(), chinese);
        AssistantResult contextResult = continuityAnchor != null ? continuityAnchor : lastSuccessful;
        conversationMemory.append(effectiveThreadId, originalQuestion, contextResult.intent(),
                composedAnswer, contextResult.slots());
        conversationMemory.saveLastSlots(effectiveThreadId, contextResult.intent(), contextResult.slots());

        return new AssistantResult(
                effectiveThreadId,
                "compound",
                chinese ? "已分别回答 " + plan.questions().size() + " 个问题"
                        : "Answered " + plan.questions().size() + " questions separately",
                composedAnswer,
                contextResult.slots(),
                null,
                null,
                null,
                List.of(),
                List.copyOf(writeRequests),
                "compound_questions",
                "compound",
                anyLlmFallback,
                contextResult.dataAsOf(),
                commonValue(parts, AssistantAnswerPart::dataSource),
                commonValue(parts, AssistantAnswerPart::storeScope),
                commonValue(parts, AssistantAnswerPart::reportPeriodFrom),
                commonValue(parts, AssistantAnswerPart::reportPeriodTo),
                commonValue(parts, AssistantAnswerPart::reportTimeZone),
                combinedDataStatus(parts),
                List.copyOf(parts),
                contextResult.intent()
        );
    }

    static AssistantAnswerPart partFrom(int index, String question, AssistantResult result) {
        return new AssistantAnswerPart(index, question, result.intent(), result.intentSummary(),
                result.answer(), result.slots(), result.cards(), result.reportId(), result.table(),
                result.fastPathId(), result.source(), result.llmFallback(), false,
                result.dataAsOf(), result.dataSource(), result.storeScope(),
                result.reportPeriodFrom(), result.reportPeriodTo(), result.reportTimeZone(),
                result.reportDataStatus(), QueryAgentEvidence.from(result));
    }

    private static AssistantAnswerPart failedPart(int index, String question, boolean chinese) {
        return new AssistantAnswerPart(index, question, "unavailable",
                chinese ? "这个问题暂时无法查询" : "This question is temporarily unavailable",
                chinese ? "这个问题暂时无法查询，请稍后单独重试。"
                        : "This question could not be answered right now. Please try it separately in a moment.",
                Map.of(), List.of(), null, null, "compound_part_unavailable", "unavailable",
                false, true, null, null, null, null, null, null, "unavailable",
                QueryAgentEvidence.unavailablePart());
    }

    static String combineAnswers(List<AssistantAnswerPart> parts, boolean truncated, boolean chinese) {
        StringBuilder answer = new StringBuilder();
        for (AssistantAnswerPart part : parts) {
            if (answer.length() > 0) {
                answer.append("\n\n");
            }
            answer.append(part.index()).append(". ").append(part.question()).append('\n')
                    .append(part.answer() == null ? "" : part.answer().trim());
        }
        if (truncated) {
            answer.append("\n\n").append(chinese
                    ? "一次最多回答 " + AssistantQuestionDecomposer.MAX_QUESTIONS
                    + " 个问题；其余问题请分开询问。"
                    : "I can answer up to " + AssistantQuestionDecomposer.MAX_QUESTIONS
                    + " questions at once; please ask any remaining questions separately.");
        }
        return answer.toString();
    }

    private static <T> T commonValue(List<AssistantAnswerPart> parts,
                                     Function<AssistantAnswerPart, T> getter) {
        T common = null;
        boolean seen = false;
        for (AssistantAnswerPart part : parts) {
            if (part.failed()) {
                continue;
            }
            T value = getter.apply(part);
            if (!seen) {
                common = value;
                seen = true;
            } else if (!Objects.equals(common, value)) {
                return null;
            }
        }
        return common;
    }

    private static String combinedDataStatus(List<AssistantAnswerPart> parts) {
        if (parts.stream().anyMatch(AssistantAnswerPart::failed)) {
            return "incomplete";
        }
        String common = commonValue(parts, AssistantAnswerPart::reportDataStatus);
        return common == null ? "incomplete" : common;
    }

    private static ReportTable tableFrom(Map<String, Object> data) {
        Object cols = data.get("report_columns");
        Object rows = data.get("report_rows");
        if (!(cols instanceof List<?> colList) || !(rows instanceof List<?> rowList) || rowList.isEmpty()) {
            return null;
        }
        List<String> columns = new ArrayList<>();
        for (Object c : colList) {
            if (c != null) {
                columns.add(c.toString());
            }
        }
        List<Map<String, Object>> tableRows = new ArrayList<>();
        for (Object r : rowList) {
            if (r instanceof Map<?, ?> m) {
                Map<String, Object> copy = new LinkedHashMap<>();
                m.forEach((k, v) -> {
                    if (k != null) {
                        copy.put(k.toString(), ReportJsonCells.toJsonValue(v));
                    }
                });
                tableRows.add(copy);
            }
        }
        if (columns.isEmpty() || tableRows.isEmpty()) {
            return null;
        }
        return new ReportTable(columns, tableRows);
    }

    /**
     * Preserve the concrete item a ranking actually returned so a following
     * “这个商品/它” resolves to the item the answer ranks first instead of the
     * loose word in the question or a model guess, and never turns a product
     * follow-up into a store-wide quantity answer. A ranking table can hold
     * several rows ("top 10"); the best-ranked row is the focus.
     */
    private static Map<String, String> withAnswerContext(
            String intent, Map<String, String> slots, ReportTable table) {
        Map<String, String> captured = ReportAnswerContext.captureIntoSlots(intent, table);
        if (captured.isEmpty()) {
            return slots;
        }
        Map<String, String> merged = new LinkedHashMap<>(slots == null ? Map.of() : slots);
        merged.putAll(captured);
        return Collections.unmodifiableMap(merged);
    }

    /**
     * Carry the previous answer and its data provenance with the conversation
     * state so the next turn can rewrite the answer (format/language/length)
     * or answer questions about how fresh the data is without re-querying.
     */
    static Map<String, String> withAnswerProvenance(
            Map<String, String> slots, String answer, Map<String, Object> data) {
        Map<String, String> source = slots == null ? Map.of() : slots;
        Map<String, String> out = new LinkedHashMap<>(source);
        boolean changed = false;
        if (answer != null && !answer.isBlank()) {
            String clipped = answer.length() > 6000 ? answer.substring(0, 6000) : answer;
            if (!clipped.equals(out.put("ctx_answer", clipped))) changed = true;
        } else if (out.remove("ctx_answer") != null) {
            changed = true;
        }
        // A format rewrite keeps the previous answer's facts (and therefore its
        // provenance). Every other turn must not inherit the previous answer's
        // data-as-of time, otherwise freshness questions would describe the wrong answer.
        Object rewrite = source.get("answer_rewrite_mode");
        if (rewrite == null || rewrite.toString().isBlank()) {
            changed |= copyProvenance(out, "ctx_data_as_of", data, "report_data_as_of");
            changed |= copyProvenance(out, "ctx_data_source", data, "report_data_source");
            changed |= copyProvenance(out, "ctx_data_status", data, "report_data_status");
            changed |= copyProvenance(out, "ctx_period_from", data, "report_period_from");
            changed |= copyProvenance(out, "ctx_period_to", data, "report_period_to");
            changed |= copyProvenance(out, "ctx_time_zone", data, "report_time_zone");
        }
        return changed ? Collections.unmodifiableMap(out) : source;
    }

    private static boolean copyProvenance(
            Map<String, String> out, String target, Map<String, Object> data, String key) {
        Object value = data == null ? null : data.get(key);
        String text = value == null ? "" : value.toString();
        if (text.isBlank()) {
            return out.remove(target) != null;
        }
        out.put(target, text);
        return true;
    }

    static Map<String, String> withProductFocus(
            String intent, Map<String, String> slots, ReportTable table) {
        if (!("report_top_product".equals(intent) || "report_top_product_revenue".equals(intent))
                || table == null || table.rows() == null || table.rows().isEmpty()) {
            return slots;
        }
        Map<String, Object> row = table.rows().getFirst();
        Object id = row.get("id");
        Object name = row.get("name");
        if (id == null || name == null || name.toString().isBlank()) {
            return slots;
        }
        Map<String, String> focused = new LinkedHashMap<>(slots);
        focused.put("focus_product_id", id.toString());
        focused.put("focus_product_name", name.toString());
        Object units = row.get("units_sold");
        if (units != null) focused.put("focus_product_units", units.toString());
        return Collections.unmodifiableMap(focused);
    }

    private static String resultContinuityIntent(Map<String, Object> data, String intent) {
        String continuation = stringValue(data, "continuity_intent");
        return continuation == null || continuation.isBlank() ? intent : continuation;
    }

    static void clearTurnOutputState(Map<String, Object> state) {
        state.put("intent", "");
        state.put("intent_summary", "");
        // A clarification can temporarily preserve the preceding report intent.
        // That value must never leak into the next ordinary turn's history or
        // follow-up slots.
        state.put("continuity_intent", "");
        state.put("fast_path_id", "");
        state.put("source", "");
        state.put("route_source", "");
        state.put("llm_fallback", false);
        state.put("slots", Map.of());
        state.put("ui_panel", "");
        state.put("ui_view", "");
        state.put("ui_route", "");
        state.put("ui_action", "");
        state.put("answer", "");
        state.put("assistant_card", "");
        state.put("sql", "");
        state.put("sql_raw", "");
        state.put("sql_path", "");
        state.put("sql_params", List.of());
        state.put("sql_error", "");
        state.put("report_rows", List.of());
        state.put("report_columns", List.of());
        state.put("report_from", "");
        state.put("report_to", "");
        state.put("report_t0", "");
        state.put("report_data_as_of", "");
        state.put("report_data_source", "");
        state.put("report_store_scope", "");
        state.put("report_period_from", "");
        state.put("report_period_to", "");
        state.put("report_time_zone", "");
        state.put("report_data_status", "");
    }

    static String resolveThreadId(String threadId, TenantContext tenant) {
        String session = (threadId == null || threadId.isBlank()) ? UUID.randomUUID().toString() : threadId.trim();
        if (tenant == null) {
            return session;
        }
        String prefix = tenant.vendorId() + ":" + tenant.userId() + ":";
        if (session.startsWith(prefix)) {
            return session;
        }
        return prefix + session;
    }

    private static String stringValue(Map<String, Object> data, String key) {
        Object value = data.get(key);
        return value == null ? null : value.toString();
    }

    static List<AssistantCard> cardsFor(String intent, UiAction ui, String answer) {
        return cardsFor(intent, ui, answer, null);
    }

    static List<AssistantCard> cardsFor(String intent, UiAction ui, String answer, String question) {
        return cardsFor(intent, ui, answer, question, null);
    }

    static List<AssistantCard> cardsFor(
            String intent, UiAction ui, String answer, String question, String fastPathId) {
        String route = ui == null ? null : ui.route();
        String routePath = route == null ? null : route.split("\\?", 2)[0];
        String type = "historical_stock_unavailable".equals(fastPathId) ? "stock_history"
                : "product_count".equals(intent) ? "product_count"
                : "guided_action".equals(intent) ? "guided_action"
                : "/sommelier".equals(routePath) ? "sommelier"
                : "/recommend/grocery".equals(routePath) ? "recommend"
                : "/stock/replenishment".equals(routePath) ? "replenishment"
                : "/stock/capped-pricing".equals(routePath) || "/stock/price-suggestions".equals(routePath) ? "pricing" : null;
        if (type == null) return List.of();

        String text = answer == null ? "" : answer;
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        List<Map<String, Object>> parsedItems = cardItems(type, answer);
        boolean hasPartialReplenishmentResults = "replenishment".equals(type) && !parsedItems.isEmpty();
        boolean incompleteReplenishment = "replenishment".equals(type)
                && (lower.contains("some items are excluded pending data review")
                || lower.contains("replenishment data is incomplete")
                || lower.contains("data gaps:")
                || lower.contains("部分商品因数据不全暂未纳入")
                || lower.contains("补货建议数据不完整")
                || lower.contains("数据缺口："));
        boolean missingReplenishmentSalesHistory = "replenishment".equals(type)
                && (lower.contains("no verifiable sales history")
                || lower.contains("没有可验证的销售历史"));
        boolean unavailable = "stock_history".equals(type)
                || answer == null || answer.isBlank()
                || lower.contains("timeout") || lower.contains("timed out")
                || lower.contains("not available") && !hasPartialReplenishmentResults && !incompleteReplenishment
                || lower.contains("unavailable") && !hasPartialReplenishmentResults && !incompleteReplenishment
                || lower.contains("不可用") && !hasPartialReplenishmentResults && !incompleteReplenishment
                || lower.contains("超时")
                || lower.contains("无法取得") || lower.contains("无法获取")
                || lower.contains("暂时无法") || lower.contains("无法查询")
                || lower.contains("not configured")
                || lower.contains("尚未配置 orithos") || lower.contains("未配置 orithos")
                || lower.contains("请先登录") || lower.contains("尚未绑定")
                || lower.contains("未绑定门店") || lower.contains("sign in")
                || lower.contains("not bound") || lower.contains("permission")
                || lower.contains("没有权限") || lower.contains("无权限")
                || lower.contains("权限不足") || lower.contains("无法访问");
        boolean partial = !unavailable && incompleteReplenishment;
        boolean empty = !unavailable && !partial && (missingReplenishmentSalesHistory
                || "product_count".equals(type) && productCountIsZero(text)
                || lower.contains("no restock")
                || lower.contains("no items need")
                || lower.contains("no products need")
                || lower.contains("no wine products")
                || lower.contains("nothing in stock matches")
                || lower.contains("could not pick")
                || lower.contains("no matching")
                || lower.contains("没有推荐")
                || lower.contains("没有补货数量建议")
                || lower.contains("没有补货建议")
                || lower.contains("没有需要提高毛利的价格建议")
                || lower.contains("没有符合条件的酒款")
                || lower.contains("没有匹配的酒款")
                || lower.contains("no prices need")
                || lower.contains("no price suggestions")
                || lower.contains("no prices to review")
                || lower.contains("没有需要复核的价格")
                || lower.contains("no recommendation")
                || lower.contains("no grocery recommendations")
                || lower.contains("没有可推荐的商品")
                || lower.contains("没有符合条件的商品"));
        boolean chinese = isChinese(question);
        String title = cardTitle(type, chinese);
        String unavailableReason = unavailableReason(type, text, chinese);
        String routeTarget = "product_count".equals(type) ? "/products"
                : "stock_history".equals(type) ? "/stock/list"
                : "guided_action".equals(type) ? route == null || route.isBlank() ? "/" : normalizeAssistantRoute(route)
                : "/sommelier".equals(routePath) ? "/sommelier"
                : "/recommend/grocery".equals(routePath) ? "/recommend/grocery"
                : "/stock/capped-pricing".equals(routePath) || "/stock/price-suggestions".equals(routePath) ? "/stock/price-suggestions"
                : routePath != null && "/stock/replenishment".equals(routePath) ? route : "/stock/replenishment";
        List<Map<String, Object>> items = unavailable || empty ? List.of() : parsedItems;
        String source = "sommelier".equals(type) || "recommend".equals(type) ? "catalogue"
                : "guided_action".equals(type) ? "assistant" : "orithos";
        String ctaLabel = cardCtaLabel(type, routeTarget, chinese);
        String emptySummary = "product_count".equals(type)
                ? productCountSummary(text)
                : missingReplenishmentSalesHistory ? text.trim() : emptyReason(type, chinese);
        boolean retryable = unavailable && !"stock_history".equals(type) && !isNonRetryableFailure(text);
        return List.of(new AssistantCard(
                type,
                title,
                unavailable ? unavailableReason
                : empty ? emptySummary
                : "product_count".equals(type) ? productCountSummary(text)
                : partial ? cardDetailsSummary(answer) : cardSummary(answer, items),
                items,
                source,
                Instant.now().toString(),
                unavailable ? unavailableReason
                        : empty && !missingReplenishmentSalesHistory
                            ? emptyReason(type, isChinese(question)) : null,
                unavailable ? "unavailable" : partial ? "partial" : empty ? "empty" : "ready",
                ctaLabel,
                routeTarget,
                new AssistantCardCta(ctaLabel, routeTarget),
                retryable));
    }

    private static boolean isNonRetryableFailure(String answer) {
        String lower = answer == null ? "" : answer.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("permission") || lower.contains("no access")
                || lower.contains("sign in") || lower.contains("not bound")
                || lower.contains("not connected") || lower.contains("not linked")
                || lower.contains("not configured")
                || lower.contains("尚未配置 orithos") || lower.contains("未配置 orithos")
                || answer != null && (answer.contains("没有权限") || answer.contains("无权限")
                || answer.contains("权限不足") || answer.contains("无法访问")
                || answer.contains("请先登录") || answer.contains("尚未绑定")
                || answer.contains("未绑定门店") || answer.contains("尚未连接"));
    }

    public static List<AssistantCard> cardsForHistory(String intent, String answer, String question) {
        UiAction ui;
        if ("stock_history_unavailable".equals(intent)) {
            ui = new UiAction("stock", "stock", "/stock/list", "navigate");
            return cardsFor(intent, ui, answer, question, "historical_stock_unavailable");
        } else if ("product_count".equals(intent)) {
            ui = new UiAction("products", "products", "/products", "navigate");
        } else if ("guided_action".equals(intent)) {
            String route = com.orithos.modules.ai.node.ClassifyQueryNode
                    .resolveGuidedActionRoute(question, null, null);
            ui = new UiAction(null, null, route, "guided_action");
        } else if ("navigate".equals(intent)) {
            WorkflowRouteRouter.Override workflow = WorkflowRouteRouter.maybeOverride(question);
            if (workflow == null) return List.of();
            ui = new UiAction(null, null, workflow.route(), "navigate");
        } else {
            return List.of();
        }
        return cardsFor(intent, ui, answer, question);
    }

    private static String unavailableReason(String type, String answer, boolean chinese) {
        // Keep the full historical-stock refusal, including the stock-page CTA sentence.
        // unavailableText() strips trailing "Open …" navigation prompts meant for other cards.
        if ("stock_history".equals(type)) {
            return answer == null ? "" : answer.trim();
        }
        String text = unavailableText(answer);
        if (!chinese) {
            return text.isBlank() ? "Live data is unavailable"
                    : "product_count".equals(type) ? productCountSummary(text) : text;
        }
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("permission") || lower.contains("no access")
                || text.contains("没有权限") || text.contains("无权限")
                || text.contains("权限不足") || text.contains("无法访问")) {
            return "当前账号没有权限查询此数据，请联系管理员或检查门店权限。";
        }
        if (lower.contains("not configured") || lower.contains("尚未配置 orithos") || lower.contains("未配置 orithos")) {
            return "当前门店尚未配置此功能，请联系管理员完成配置。";
        }
        if (lower.contains("sign in") || lower.contains("not bound")
                || text.contains("请先登录") || text.contains("尚未绑定") || text.contains("未绑定门店")) {
            return "请先登录并确认账号已绑定门店，然后重试。";
        }
        if (text.isBlank() || lower.contains("unavailable") || lower.contains("not available")
                || text.contains("不可用") || text.contains("无法取得") || text.contains("无法获取")
                || text.contains("暂时无法") || text.contains("无法查询")) {
            return switch (type) {
                case "product_count" -> "暂时无法获取实时商品总数，请稍后重试。";
                case "sommelier" -> "品鉴推荐暂不可用，请稍后重试。";
                case "recommend" -> "商品推荐暂不可用，请稍后重试。";
                case "pricing" -> "价格复核建议暂不可用，请稍后重试。";
                default -> "补货建议暂不可用，请稍后重试。";
            };
        }
        return text;
    }

    private static String unavailableText(String answer) {
        if (answer == null || answer.isBlank()) return "";
        String firstLine = answer.lines().map(String::trim).filter(line -> !line.isBlank())
                .findFirst().orElse("");
        return firstLine.replaceFirst(
                "(?i)\\s*(?:retry(?:\\s+or)?\\s+)?(?:tap below to\\s+)?open\\s+.+?(?:to retry|to browse(?: the catalogue)?)?[.!。！]*\\s*$",
                "").trim();
    }

    private static String cardTitle(String type, boolean chinese) {
        if (chinese) {
            return switch (type) {
                case "product_count" -> "商品目录";
                case "stock_history" -> "历史库存";
                case "guided_action" -> "操作指引";
                case "sommelier" -> "品鉴推荐";
                case "recommend" -> "商品推荐";
                case "pricing" -> "价格复核建议";
                default -> "补货建议";
            };
        }
        return switch (type) {
            case "product_count" -> "Product catalogue";
            case "stock_history" -> "Historical stock";
            case "guided_action" -> "Action guide";
            case "sommelier" -> "Wine recommendations";
            case "recommend" -> "Grocery recommendations";
            case "pricing" -> "Price review suggestions";
            default -> "Replenishment suggestions";
        };
    }

    private static String cardCtaLabel(String type, String route, boolean chinese) {
        if ("guided_action".equals(type)) return guidedCtaLabel(route, chinese);
        if ("stock_history".equals(type)) return chinese ? "打开库存列表" : "Open stock list";
        if (chinese) {
            return switch (type) {
                case "product_count" -> "打开商品目录";
                case "pricing" -> "打开价格建议";
                case "sommelier" -> "打开品鉴推荐";
                case "recommend" -> "打开商品推荐";
                default -> "打开补货建议";
            };
        }
        return "product_count".equals(type) ? "Open products"
                : "pricing".equals(type) ? "Open price suggestions"
                : "sommelier".equals(type) ? "Open Sommelier"
                : "recommend".equals(type) ? "Open grocery recommendations" : "Open replenishment";
    }

    private static String guidedCtaLabel(String route, boolean chinese) {
        if (chinese) {
            return switch (route == null ? "" : route) {
                case "/customers" -> "打开客户页面";
                case "/customers/balances" -> "打开客户余额";
                case "/products" -> "打开商品目录";
                case "/orders" -> "打开采购订单";
                case "/classifications" -> "打开商品分类";
                case "/customer-groups" -> "打开客户分组";
                case "/pricelists" -> "打开价目表";
                case "/giftcards" -> "打开礼品卡";
                case "/stock/replenishment" -> "打开补货页面";
                case "/stock/capped-pricing", "/stock/price-suggestions" -> "打开价格建议";
                case "/stock/buying-periods" -> "打开采购周期";
                case "/stocktake" -> "打开库存盘点";
                case "/invoices", "/invoices/scan" -> "打开供应商发票";
                case "/invoices/new" -> "扫描供应商发票";
                case "/suppliers" -> "打开供应商";
                case "/" -> "打开工作区";
                default -> "打开业务页面";
            };
        }
        return switch (route == null ? "" : route) {
            case "/customers" -> "Open customers";
            case "/customers/balances" -> "Open customer balances";
            case "/products" -> "Open products";
            case "/orders" -> "Open orders";
            case "/classifications" -> "Open classifications";
            case "/customer-groups" -> "Open customer groups";
            case "/pricelists" -> "Open price lists";
            case "/giftcards" -> "Open gift cards";
            case "/stock/replenishment" -> "Open replenishment";
            case "/stock/capped-pricing", "/stock/price-suggestions" -> "Open price suggestions";
            case "/stock/buying-periods" -> "Open buying periods";
            case "/stocktake" -> "Open stocktake";
            case "/invoices" -> "Open supplier invoices";
            case "/invoices/scan" -> "Open supplier invoices";
            case "/invoices/new" -> "Scan supplier invoice";
            case "/suppliers" -> "Open suppliers";
            case "/" -> "Open workspace";
            default -> "Open workflow";
        };
    }

    private static String normalizeAssistantRoute(String route) {
        return "/stock/capped-pricing".equals(route) ? "/stock/price-suggestions" : route;
    }

    private static String emptyReason(String type, boolean chinese) {
        if (chinese) {
            return switch (type) {
                case "product_count" -> "当前商品目录中没有可售商品。";
                case "pricing" -> "当前没有需要复核的价格建议。";
                case "replenishment" -> "当前没有补货建议。";
                case "recommend" -> "目前没有符合条件的商品推荐。";
                default -> "目前没有符合条件的推荐。";
            };
        }
        return switch (type) {
            case "product_count" -> "No sellable products are currently available in the catalogue.";
            case "pricing" -> "No price suggestions need review right now.";
            case "replenishment" -> "No replenishment suggestions are available right now.";
            case "recommend" -> "No grocery recommendations match those preferences right now.";
            default -> "No matching recommendations.";
        };
    }

    private static boolean productCountIsZero(String answer) {
        if (answer == null) return false;
        // The product-count answer can carry a parenthetical sellable breakdown
        // ("... 0 products (0 sellable)."); ignore it when detecting an empty count.
        String primary = answer.replaceAll("（[^）]*）", "").replaceAll("\\([^)]*\\)", "");
        return primary.matches(
                "(?is).*\\b(?:has|have|contains|there are|total is)\\s+0\\s+(?:sellable\\s+)?(?:products?|items?|skus?)\\b.*")
                || primary.matches("(?s).*(?:(?:产品|商品|SKU)(?:总数|数量)?|(?:商品)?目录(?:里)?)\\s*(?:是|为|共有|有)?\\s*0(?:个|件|种)?(?:可售)?(?:产品|商品|SKU)?[^0-9]*$");
    }

    private static String productCountSummary(String answer) {
        if (answer == null) return "";
        return answer.replaceFirst(
                  "(?i)\\s*(?:open products to browse(?: the catalogue)?|打开商品(?:页|目录)查看(?:目录)?)[。.!！]*\\s*$",
                "").trim();
    }

    private static boolean isChinese(String text) {
        return text != null && text.matches("(?s).*[\\u3400-\\u9fff].*");
    }

    private static List<Map<String, Object>> cardItems(String type, String answer) {
        if (answer == null || answer.isBlank() || "product_count".equals(type)) return List.of();
        List<Map<String, Object>> items = new ArrayList<>();
        for (String line : answer.split("\\R")) {
            String trimmed = line.trim();
            String itemText = cardItemText(trimmed);
            if (itemText == null) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", itemText.trim());
            items.add(item);
            if (items.size() == 3) break;
        }
        return items;
    }

    private static String cardSummary(String answer, List<Map<String, Object>> items) {
        if (answer == null) return "";
        if (items.isEmpty()) return answer;
        return answer.lines().map(String::trim).filter(line -> cardItemText(line) == null)
                .findFirst().orElse(answer);
    }

    private static String cardDetailsSummary(String answer) {
        if (answer == null) return "";
        return String.join("\n", answer.lines().map(String::trim)
                .filter(line -> cardItemText(line) == null).toList());
    }

    private static String cardItemText(String line) {
        if (line == null || line.isBlank()) return null;
        String itemText = line.replaceFirst("^(?:[•*-]|\\d+[.)])\\s*", "");
        return itemText.equals(line) || itemText.isBlank() ? null : itemText.trim();
    }

    private static String emptyToNull(String v) {
        return v == null || v.isBlank() ? null : v;
    }

    public record AssistantResult(
            String threadId,
            String intent,
            String intentSummary,
            String answer,
            Map<String, String> slots,
            UiAction ui,
            ReportTable table,
            Long reportId,
            List<AssistantCard> cards,
            List<String> writeRequests,
            String fastPathId,
            String source,
            boolean llmFallback,
            String dataAsOf,
            String dataSource,
            String storeScope,
            String reportPeriodFrom,
            String reportPeriodTo,
            String reportTimeZone,
            String reportDataStatus,
            List<AssistantAnswerPart> parts,
            String continuedIntent
    ) {
        public AssistantResult(
                String threadId, String intent, String intentSummary, String answer,
                Map<String, String> slots, UiAction ui, ReportTable table, Long reportId,
                List<AssistantCard> cards, List<String> writeRequests, String fastPathId,
                String source, boolean llmFallback, String dataAsOf, String dataSource,
                String storeScope, String reportPeriodFrom, String reportPeriodTo,
                String reportTimeZone, String reportDataStatus, List<AssistantAnswerPart> parts) {
            this(threadId, intent, intentSummary, answer, slots, ui, table, reportId, cards,
                    writeRequests, fastPathId, source, llmFallback, dataAsOf, dataSource,
                    storeScope, reportPeriodFrom, reportPeriodTo, reportTimeZone, reportDataStatus,
                    parts, intent);
        }

        public AssistantResult {
            parts = parts == null ? List.of() : List.copyOf(parts);
            continuedIntent = continuedIntent == null || continuedIntent.isBlank()
                    ? intent : continuedIntent;
        }

        /** Intent that should anchor the next ordinary conversational follow-up. */
        public String continuityIntent() {
            return continuedIntent;
        }
    }
}
