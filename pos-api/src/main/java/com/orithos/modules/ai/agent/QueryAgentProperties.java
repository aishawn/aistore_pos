package com.orithos.modules.ai.agent;

import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Feature switches for the bounded read-only query agent.
 *
 * <p>The master switch defaults off. A deployment must opt in explicitly and
 * can narrow the blast radius with an outlet/vendor allowlist. A shadow run
 * records the planner comparison but always keeps the legacy response.</p>
 */
@Component
@ConfigurationProperties(prefix = "app.ai.query-agent")
public class QueryAgentProperties {
    private boolean enabled = false;
    private boolean shadow = false;
    private Set<Long> vendorIds = Set.of();
    private Set<Long> outletIds = Set.of();
    private int totalBudgetMs = 8000;
    private int tokensPerDay = 5_000_000;
    private int requestsPerMinute = 60;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public boolean isShadow() { return shadow; }
    public void setShadow(boolean shadow) { this.shadow = shadow; }

    public Set<Long> getVendorIds() { return vendorIds; }
    public void setVendorIds(Set<Long> vendorIds) {
        this.vendorIds = vendorIds == null ? Set.of() : Set.copyOf(new LinkedHashSet<>(vendorIds));
    }

    public Set<Long> getOutletIds() { return outletIds; }
    public void setOutletIds(Set<Long> outletIds) {
        this.outletIds = outletIds == null ? Set.of() : Set.copyOf(new LinkedHashSet<>(outletIds));
    }

    /** Empty allowlists mean every authenticated tenant, provided the master switch is on. */
    public boolean allows(long vendorId, long outletId) {
        return (vendorIds.isEmpty() || vendorIds.contains(vendorId))
                && (outletIds.isEmpty() || outletIds.contains(outletId));
    }

    public int getTotalBudgetMs() { return totalBudgetMs; }
    public void setTotalBudgetMs(int totalBudgetMs) {
        this.totalBudgetMs = Math.max(500, Math.min(30_000, totalBudgetMs));
    }

    public int getTokensPerDay() { return tokensPerDay; }
    public void setTokensPerDay(int tokensPerDay) {
        this.tokensPerDay = Math.max(1_000, Math.min(100_000_000, tokensPerDay));
    }

    public int getRequestsPerMinute() { return requestsPerMinute; }
    public void setRequestsPerMinute(int requestsPerMinute) {
        this.requestsPerMinute = Math.max(1, Math.min(10_000, requestsPerMinute));
    }
}
