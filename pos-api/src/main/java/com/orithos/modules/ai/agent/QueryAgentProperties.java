package com.orithos.modules.ai.agent;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Feature switches for the bounded read-only query agent.
 *
 * <p>The canary deployment default is on (and can be explicitly disabled with
 * {@code AI_QUERY_AGENT_ENABLED=false}). The agent reviews only model-selected
 * report/fallback results; deterministic safety and report handlers are
 * unchanged.</p>
 */
@Component
@ConfigurationProperties(prefix = "app.ai.query-agent")
public class QueryAgentProperties {
    private boolean enabled = true;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
}
