package com.orithos.modules.workspace;

import com.orithos.modules.integration.connector.ConnectorReadinessService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only value signals for the voluntary AI-only to POS migration. Nothing
 * here changes an outlet, creates a preview or authorises checkout.
 */
@Service
public class PosMigrationGuidanceService {
    public static final int RECOMMENDED_ANSWERS = 3;

    private final JdbcTemplate jdbc;
    private final ConnectorReadinessService readiness;
    private final AiTrialService trials;

    public PosMigrationGuidanceService(JdbcTemplate jdbc, ConnectorReadinessService readiness,
                                       AiTrialService trials) {
        this.jdbc = jdbc;
        this.readiness = readiness;
        this.trials = trials;
    }

    public Map<String, Object> guidance(long vendorId, long outletId) {
        String mode = jdbc.queryForObject(
                "SELECT workspace_mode FROM outlet WHERE id = ? AND vendor_id = ? AND deleted_at IS NULL",
                String.class, outletId, vendorId);
        Map<String, Object> result = new LinkedHashMap<>();
        boolean aiOnly = "AI_ONLY".equals(mode);
        result.put("eligible", aiOnly);
        result.put("workspaceMode", mode);
        result.put("requiredAnswers", RECOMMENDED_ANSWERS);
        if (!aiOnly) {
            result.put("recommended", false);
            result.put("answersReceived", 0);
            result.put("deepDataReady", true);
            result.put("coverageDays", 0);
            result.put("trialStatus", "");
            result.put("why", List.of());
            return result;
        }

        AiTrialService.TrialView trial = trials.describe(outletId, vendorId);
        boolean deepReady = false;
        long coverageDays = 0;
        List<Long> sourceIds = jdbc.queryForList(
                "SELECT id FROM connector_source WHERE outlet_id = ? AND vendor_id = ? ORDER BY id DESC",
                Long.class, outletId, vendorId);
        for (Long sourceId : sourceIds) {
            try {
                Map<String, Object> view = readiness.readiness(sourceId, vendorId, outletId);
                if (view.get("inventoryAdvice") instanceof ConnectorReadinessService.AdviceReadiness advice) {
                    deepReady = advice.ready();
                }
                if (view.get("sales") instanceof Map<?, ?> sales && sales.get("coverageDays") instanceof Number n) {
                    coverageDays = n.longValue();
                }
                break;
            } catch (RuntimeException ignored) {
                // Continue to the next source; guidance must never break the workspace home.
            }
        }

        return evaluateAiOnly(trial, deepReady, coverageDays, countAssistantAnswers(vendorId));
    }

    /** Pure decision function so the recommendation is easy to test and tune. */
    static Map<String, Object> evaluateAiOnly(AiTrialService.TrialView trial, boolean deepReady,
                                               long coverageDays, int answers) {
        boolean trialActive = "TRIAL".equals(trial.status()) && trial.canUseAi();
        List<String> why = new java.util.ArrayList<>();
        if (!trialActive) {
            why.add(trial.previewActive()
                    ? "Your full 90-day picture is still finishing in the background."
                    : "Ask Orithos a few questions once your AI access is active.");
        }
        if (!deepReady) why.add("Full sales history is still needed for the complete advice.");
        if (answers < RECOMMENDED_ANSWERS) {
            why.add("Use the assistant for a few real questions so we can prove it is useful for this store.");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("eligible", true);
        result.put("workspaceMode", "AI_ONLY");
        result.put("requiredAnswers", RECOMMENDED_ANSWERS);
        result.put("recommended", trialActive && deepReady && answers >= RECOMMENDED_ANSWERS);
        result.put("answersReceived", answers);
        result.put("deepDataReady", deepReady);
        result.put("coverageDays", coverageDays);
        result.put("trialStatus", trial.status());
        result.put("why", why);
        return result;
    }

    private int countAssistantAnswers(long vendorId) {
        try {
            Integer count = jdbc.queryForObject("""
                    SELECT COUNT(*)
                      FROM ai_chat_message m
                      JOIN ai_chat_thread t ON t.id = m.thread_id
                     WHERE t.vendor_id = ? AND m.role = 'assistant'
                    """, Integer.class, vendorId);
            return count == null ? 0 : count;
        } catch (RuntimeException ignored) {
            // Some lightweight test databases do not include the chat history
            // schema. No count is safer than an invented usage signal.
            return 0;
        }
    }
}
