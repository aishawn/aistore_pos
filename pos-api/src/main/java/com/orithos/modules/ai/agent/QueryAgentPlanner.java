package com.orithos.modules.ai.agent;

import com.orithos.modules.ai.gateway.AiTenantContext;

import java.util.Map;
import java.util.Optional;

/** Semantic planning boundary; implementations never execute a report. */
public interface QueryAgentPlanner {
    Optional<QueryAgentDecision> plan(
            String question,
            String lastIntent,
            Map<String, String> lastSlots,
            AiTenantContext tenant
    );

    /**
     * Planning call bounded by the time left in the request's end-to-end
     * model budget. Implementations that do not support a per-call deadline
     * keep the original four-argument behaviour.
     */
    default Optional<QueryAgentDecision> plan(
            String question,
            String lastIntent,
            Map<String, String> lastSlots,
            AiTenantContext tenant,
            long timeoutMs
    ) {
        return plan(question, lastIntent, lastSlots, tenant);
    }

    /** Whether the configured planner can be called at all. */
    default boolean isConfigured() {
        return true;
    }
}
