package com.orithos.modules.ai.routing;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Low-latency semantic intent router. The credential is server-side only and is
 * never sent to the browser or included in diagnostics.
 */
@Component
@ConfigurationProperties(prefix = "app.ai.intent-router")
public class FastIntentProperties {
    private boolean enabled = true;
    private String apiKey = "";
    private String baseUrl = "https://openrouter.ai/api";
    private String model = "mistralai/mistral-small-2603";
    private int timeoutMs = 3500;
    private int maxTokens = 220;
    /**
     * On a fast-router error, fail closed to deterministic routes by default.
     * Operators can opt into the older gateway classifier as a slower fallback.
     */
    private boolean fallbackToGateway = false;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey == null ? "" : apiKey.trim(); }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl == null ? "" : baseUrl.trim(); }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model == null ? "" : model.trim(); }
    public int getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(int timeoutMs) { this.timeoutMs = Math.max(200, Math.min(10000, timeoutMs)); }
    public int getMaxTokens() { return maxTokens; }
    public void setMaxTokens(int maxTokens) { this.maxTokens = Math.max(80, Math.min(512, maxTokens)); }
    public boolean isFallbackToGateway() { return fallbackToGateway; }
    public void setFallbackToGateway(boolean fallbackToGateway) { this.fallbackToGateway = fallbackToGateway; }
}
