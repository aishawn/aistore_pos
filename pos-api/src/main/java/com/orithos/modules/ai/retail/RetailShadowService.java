package com.orithos.modules.ai.retail;

import com.orithos.modules.ai.retail.RetailShadowDtos.Snapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Read-only bridge between the POS dashboard and the retail platform shadow run.
 *
 * <p>Every failure mode is reported as data ({@code DISABLED}/{@code UNAVAILABLE}/
 * {@code NO_DATA}) so a platform outage can never break the dashboard. The
 * service never posts, approves, or persists anything.
 */
@Service
public class RetailShadowService {

    private static final Logger log = LoggerFactory.getLogger(RetailShadowService.class);
    private static final long FAILURE_CACHE_SECONDS = 10L;
    private static final String EMPTY_RECOMMENDATIONS = "{\"recommendations\":[]}";
    private static final String NOT_CONFIGURED_MESSAGE = "AI retail service is not configured.";

    private final RetailShadowMapper mapper;
    private final RetailShadowClient client;
    private final RetailShadowPosLookup posLookup;
    private final boolean enabled;
    private final boolean posEnrichmentEnabled;
    private final String serviceToken;
    private final String storeId;
    private final Map<Long, String> tenantByVendor;
    private final long cacheSeconds;
    private final int maxLines;
    private final long fetchTimeoutMs;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();
    private final AtomicBoolean tokenWarningLogged = new AtomicBoolean(false);

    public RetailShadowService(
            RetailShadowMapper mapper,
            RetailShadowClient client,
            RetailShadowPosLookup posLookup,
            @Value("${app.ai.retail.enabled:false}") boolean enabled,
            @Value("${app.ai.retail.pos-enrichment-enabled:true}") boolean posEnrichmentEnabled,
            @Value("${app.ai.retail.service-token:}") String serviceToken,
            @Value("${app.ai.retail.tenant-by-vendor:}") String tenantByVendor,
            @Value("${app.ai.retail.store-id:main}") String storeId,
            @Value("${app.ai.retail.cache-seconds:60}") long cacheSeconds,
            @Value("${app.ai.retail.max-lines:300}") int maxLines,
            @Value("${app.ai.retail.fetch-timeout-ms:8000}") long fetchTimeoutMs) {
        this.mapper = mapper;
        this.client = client;
        this.posLookup = posLookup;
        this.enabled = enabled;
        this.posEnrichmentEnabled = posEnrichmentEnabled;
        this.serviceToken = serviceToken == null ? "" : serviceToken.trim();
        this.storeId = storeId == null || storeId.isBlank() ? "main" : storeId.trim();
        this.tenantByVendor = parseTenantMap(tenantByVendor);
        this.cacheSeconds = Math.max(0L, cacheSeconds);
        this.maxLines = Math.max(0, maxLines);
        this.fetchTimeoutMs = Math.max(1000L, fetchTimeoutMs);
    }

    /**
     * @param vendorId POS vendor (55 = SKR, 1 = Demo)
     * @param outletId current POS outlet, used to enrich lines with on-hand stock
     * @param refresh  bypass the short-lived cache when the user presses refresh
     */
    public Snapshot snapshot(long vendorId, Long outletId, boolean refresh) {
        if (!enabled) {
            return disabled();
        }
        String tenant = tenantByVendor.get(vendorId);
        if (tenant == null) {
            return disabled();
        }
        if (serviceToken.isBlank()) {
            if (tokenWarningLogged.compareAndSet(false, true)) {
                log.warn("retail shadow is enabled but no AI service token is configured; card stays unavailable");
            }
            return unavailable(tenant, NOT_CONFIGURED_MESSAGE);
        }

        String cacheKey = vendorId + "|" + tenant + "|" + storeId + "|" + outletId;
        if (!refresh) {
            Cached cached = cache.get(cacheKey);
            if (cached != null && cached.expiresAtMillis() > System.currentTimeMillis()) {
                return cached.snapshot();
            }
        }

        long startedAt = System.nanoTime();
        UpstreamSet upstream = fetch(tenant);
        Snapshot snapshot = enrich(map(tenant, upstream), tenant, outletId);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

        long ttl = RetailShadowDtos.STATE_UNAVAILABLE.equals(snapshot.state()) ? FAILURE_CACHE_SECONDS : cacheSeconds;
        if (ttl > 0) {
            cache.put(cacheKey, new Cached(snapshot, System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(ttl)));
        }
        log.info("retail shadow tenant={} store={} state={} readinessStatus={} recommendationsStatus={} elapsedMs={} runs={}",
                tenant, storeId, snapshot.state(), upstream.readiness().status(), upstream.recommendations().status(),
                elapsedMs, snapshot.recentRuns().size());
        return snapshot;
    }

    /** Retail-platform tenant (store key) for a POS vendor, or null when AI retail is off. */
    public String tenantFor(long vendorId) {
        return tenantByVendor.get(vendorId);
    }

    private UpstreamSet fetch(String tenant) {
        CompletableFuture<RetailShadowClient.Upstream> readiness =
                client.readiness(serviceToken, tenant, storeId);
        CompletableFuture<RetailShadowClient.Upstream> recommendations =
                client.recommendations(serviceToken, tenant, storeId);
        try {
            CompletableFuture.allOf(readiness, recommendations).get(fetchTimeoutMs, TimeUnit.MILLISECONDS);
            return new UpstreamSet(readiness.join(), recommendations.join());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return new UpstreamSet(RetailShadowClient.Upstream.unavailable(),
                    RetailShadowClient.Upstream.unavailable());
        } catch (Exception error) {
            log.warn("retail shadow fetch did not complete causeType={}", error.getClass().getSimpleName());
            return new UpstreamSet(RetailShadowClient.Upstream.unavailable(),
                    RetailShadowClient.Upstream.unavailable());
        }
    }

    private Snapshot map(String tenant, UpstreamSet upstream) {
        RetailShadowClient.Upstream recommendations = upstream.recommendations();
        String readinessBody = upstream.readiness().ok() ? upstream.readiness().body() : null;
        try {
            if (recommendations.notFound()) {
                return mapper.map(tenant, storeId, readinessBody, EMPTY_RECOMMENDATIONS, maxLines);
            }
            if (!recommendations.ok()) {
                return unavailable(tenant, "AI shadow data is temporarily unavailable.");
            }
            return mapper.map(tenant, storeId, readinessBody, recommendations.body(), maxLines);
        } catch (RetailShadowMapper.RetailShadowMappingException error) {
            log.warn("retail shadow payload rejected reason={}", error.getMessage());
            return unavailable(tenant, "AI shadow data could not be read.");
        } catch (RuntimeException error) {
            log.warn("retail shadow mapping failed causeType={}", error.getClass().getSimpleName());
            return unavailable(tenant, "AI shadow data could not be read.");
        }
    }

    /** Adds POS on-hand / on-order / lead time to the replenishment lines. */
    private Snapshot enrich(Snapshot snapshot, String tenant, Long outletId) {
        if (!posEnrichmentEnabled || outletId == null
                || snapshot.replenishment() == null || snapshot.replenishment().lines().isEmpty()) {
            return snapshot;
        }
        try {
            List<RetailShadowDtos.Line> lines = snapshot.replenishment().lines();
            List<String> skuIds = lines.stream()
                    .map(RetailShadowDtos.Line::skuId)
                    .filter(id -> id != null && !id.isBlank())
                    .distinct()
                    .toList();
            Map<String, RetailShadowDtos.PosProduct> ledger =
                    posLookup.lookup(outletId, tenant, skuIds);
            List<String> supplierIds = lines.stream()
                    .map(RetailShadowDtos.Line::supplierId)
                    .filter(id -> id != null && !id.isBlank())
                    .distinct()
                    .toList();
            Map<String, String> supplierNames = posLookup.supplierNames(outletId, tenant, supplierIds);
            if (ledger.isEmpty() && supplierNames.isEmpty()) {
                return snapshot;
            }
            List<RetailShadowDtos.Line> enriched = lines.stream()
                    .map(line -> {
                        String resolvedName = line.supplierId() == null ? null : supplierNames.get(line.supplierId());
                        return line.withPos(ledger.get(line.skuId())).withResolvedSupplierName(resolvedName);
                    })
                    .toList();
            return snapshot.withLines(enriched);
        } catch (RuntimeException error) {
            log.warn("retail shadow POS enrichment skipped causeType={}", error.getClass().getSimpleName());
            return snapshot;
        }
    }

    private Snapshot disabled() {
        return new Snapshot(false, RetailShadowDtos.STATE_DISABLED, null, null, null, null, null,
                Map.of(), null, null, null, List.of(), List.of(), null);
    }

    private Snapshot unavailable(String tenant, String message) {
        return new Snapshot(true, RetailShadowDtos.STATE_UNAVAILABLE, message, tenant, storeId, null, null,
                Map.of(), null, null, null, List.of(), List.of(), null);
    }

    private static Map<Long, String> parseTenantMap(String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        Map<Long, String> result = new LinkedHashMap<>();
        for (String pair : raw.split(",")) {
            String trimmed = pair.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String[] parts = trimmed.split(":", 2);
            if (parts.length != 2) {
                log.warn("ignoring malformed AI_RETAIL_TENANT_BY_VENDOR entry");
                continue;
            }
            try {
                long vendorId = Long.parseLong(parts[0].trim());
                String tenant = parts[1].trim();
                if (!tenant.isEmpty()) {
                    result.put(vendorId, tenant);
                }
            } catch (NumberFormatException error) {
                log.warn("ignoring AI_RETAIL_TENANT_BY_VENDOR entry with a non-numeric vendor id");
            }
        }
        return Map.copyOf(result);
    }

    private record UpstreamSet(RetailShadowClient.Upstream readiness,
                               RetailShadowClient.Upstream recommendations) { }

    private record Cached(Snapshot snapshot, long expiresAtMillis) { }
}
