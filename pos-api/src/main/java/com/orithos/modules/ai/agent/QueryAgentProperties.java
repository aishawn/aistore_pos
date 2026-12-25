package com.orithos.modules.ai.agent;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Feature switches for the bounded read-only query agent.
 *
 * <p>The default is off. The agent is an additive fallback for questions that
 * the deterministic and legacy semantic routers could not confidently answer;
 * deploying the code must not silently expose a new model route.</p>
 */
@Component
@ConfigurationProperties(prefix = "app.ai.query-agent")
public class QueryAgentProperties {
    private boolean enabled = false;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
}
