package com.orithos.modules.ai.retail;

import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Read-only client for the retail platform, reached through the AI gateway
 * (https://ai.orithos.com.au/v1/retail/*). POS never talks to the platform
 * directly and never sends a write.
 */
@Component
public class RetailShadowClient {

    private static final String READINESS_PATH = "/v1/retail/data/readiness";
    private static final String RECOMMENDATIONS_PATH = "/v1/retail/recommendations";
    private static final String HANDOFF_PREFIX = "/v1/retail/recommendations/";
    private static final String HANDOFF_SUFFIX = "/replenishment-handoff";

    private final HttpClient http;
    private final String baseUrl;
    private final Duration readTimeout;

    public RetailShadowClient(
            @Value("${app.ai.retail.base-url:https://ai.orithos.com.au}") String baseUrl,
            @Value("${app.ai.retail.connect-timeout-ms:2000}") long connectTimeoutMs,
            @Value("${app.ai.retail.read-timeout-ms:6000}") long readTimeoutMs) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        this.readTimeout = Duration.ofMillis(Math.max(500L, readTimeoutMs));
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(Math.max(500L, connectTimeoutMs)))
                .build();
    }

    public CompletableFuture<Upstream> readiness(String token, String tenant, String storeId) {
        return get(READINESS_PATH + "?store_id=" + encode(storeId), token, tenant, storeId);
    }

    public CompletableFuture<Upstream> recommendations(String token, String tenant, String storeId) {
        return get(RECOMMENDATIONS_PATH + "?store_id=" + encode(storeId), token, tenant, storeId);
    }

    /** Read-only, gate-checked handoff for POS to preview or draft an approved recommendation. */
    public CompletableFuture<Upstream> replenishmentHandoff(
            String token, String tenant, String storeId, String recommendationId) {
        return get(HANDOFF_PREFIX + encodePath(recommendationId) + HANDOFF_SUFFIX, token, tenant, storeId);
    }

    private CompletableFuture<Upstream> get(String path, String token, String tenant, String storeId) {
        if (baseUrl.isBlank()) {
            return CompletableFuture.completedFuture(Upstream.unavailable());
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + path))
                .timeout(readTimeout)
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .header("X-Orithos-Tenant", tenant)
                .header("X-Orithos-Store", storeId)
                .GET();
        String correlationId = MDC.get("correlationId");
        if (correlationId != null && !correlationId.isBlank()) {
            builder.header("X-Request-ID", correlationId);
        }
        HttpRequest request = builder.build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> new Upstream(response.statusCode(), response.body()))
                .exceptionally(error -> Upstream.unavailable());
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String encodePath(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** Outcome of one platform GET. status 0 means the call never completed. */
    public record Upstream(int status, String body) {
        public boolean ok() {
            return status >= 200 && status < 300;
        }

        public boolean notFound() {
            return status == 404;
        }

        public static Upstream unavailable() {
            return new Upstream(0, null);
        }
    }
}
