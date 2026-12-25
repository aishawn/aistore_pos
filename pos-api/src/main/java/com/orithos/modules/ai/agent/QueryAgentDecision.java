package com.orithos.modules.ai.agent;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Model output for the bounded query planner. This is a proposal only:
 * {@link QueryAgentService} validates every value against the registry before
 * it can become an executable report intent.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record QueryAgentDecision(
        String decision,
        String capability,
        String from,
        String to,
        String category,
        String query,
        String days,
        String limit,
        String missing
) {
}
