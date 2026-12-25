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
}
