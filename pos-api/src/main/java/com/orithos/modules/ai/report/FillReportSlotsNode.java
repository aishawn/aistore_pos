package com.orithos.modules.ai.report;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.action.NodeAction;
import com.orithos.common.AustraliaTime;
import com.orithos.modules.ai.context.FollowUpSupport;
import org.springframework.stereotype.Component;

import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Component
public class FillReportSlotsNode implements NodeAction {

    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE;

    private final ReportPeriodResolver periodResolver;
    private final AiReportQuotaService quotaService;

    public FillReportSlotsNode(ReportPeriodResolver periodResolver,
                               AiReportQuotaService quotaService) {
        this.periodResolver = periodResolver;
        this.quotaService = quotaService;
    }

    @Override
    public Map<String, Object> apply(OverAllState state) {
        Map<String, String> slots = new HashMap<>(ReportGraphState.slots(state));
        Map<String, String> lastSlots = optionalStringMap(state, "last_slots");
        String question = ReportGraphState.string(state, "question");
        String intent = ReportGraphState.string(state, "intent");
        String lastIntent = ReportGraphState.string(state, "last_intent");
        slots = new HashMap<>(FollowUpSupport.mergeFollowUpSlots(
                question, lastIntent, slots, lastSlots));
        String category = ReportTemplateRegistry.sanitizeCategory(slots.get("category"));
        if (category == null) {
            slots.remove("category");
        } else {
            slots.put("category", category);
        }
        // A counting unit ("件"/"瓶"/"units") is never a product category. Some model
        // predictions placed it in the category slot for "卖了多少件", yielding an empty
        // filtered quantity report even though the unfiltered series was available.
        if ("report_qty".equals(intent) && category != null && category.trim().matches(
                "(?i)件|瓶|罐|个|单位|units?|bottles?|cans?|items?")) {
            slots.remove("category");
        }
        // "Recently" means the default dead-stock window (30 days). A model
        // sometimes invents 90 days for that word; only an explicit phrase such
        // as "last 60 days" may change the window.
        if ("report_dead_stock".equals(intent) && !ReportQuestionSlots.hasExplicitLookback(question)) {
            slots.remove("days");
        }
        int defaultDays = "report_dead_stock".equals(intent) ? 30 : 1;
        TenantContext tenant = ReportGraphState.tenant(state);
        ReportPeriodResolver.Window window = periodResolver.resolve(slots, question, defaultDays, AustraliaTime.ZONE);
        slots.put("from", window.from().toLocalDate().format(ISO));
        slots.put("to", window.toExclusive().minusSeconds(1).toLocalDate().format(ISO));
        int days = (int) (window.toExclusive().toLocalDate().toEpochDay()
                - window.from().toLocalDate().toEpochDay());
        slots.put("days", String.valueOf(Math.max(1, days)));
        if ("report_top_product".equals(intent) || "report_top_product_revenue".equals(intent)) {
            slots.put("limit", String.valueOf(ReportQuestionSlots.topProductLimit(question, slots.get("limit"))));
            String categoryHint = ReportQuestionSlots.salesCategoryHint(question);
            if (categoryHint != null) {
                // An explicit, concrete class in the utterance beats any model guess.
                slots.put("category", categoryHint);
            } else if (ReportQuestionSlots.isVagueRankingCategory(slots.get("category"))) {
                slots.remove("category");
            }
        }
        if ("report_dead_stock".equals(intent) && !slots.containsKey("category")) {
            String categoryHint = ReportQuestionSlots.deadStockCategory(question);
            if (categoryHint != null) {
                slots.put("category", categoryHint);
            }
        }
        Map<String, Object> out = new HashMap<>();
        out.put("slots", slots);
        out.put("report_from", window.from());
        out.put("report_to", window.toExclusive());
        out.put("report_t0", System.currentTimeMillis());
        out.put("sql_error", "");
        Long outletId = tenant.requireOutletId();
        if (outletId != null) {
            try {
                quotaService.acquire(outletId, 1, AiReportQuotaService.estimateTokens(question));
            } catch (SqlGuardException e) {
                out.put("sql_error", "QUOTA_EXCEEDED");
            }
        }
        return out;
    }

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
}
