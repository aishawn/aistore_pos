package com.orithos.modules.ai.retail;

import com.fasterxml.jackson.databind.JsonNode;
import com.orithos.modules.ai.retail.RetailLeadTimeBacklogDtos.Backlog;
import com.orithos.modules.ai.retail.RetailShadowDtos.Snapshot;
import com.orithos.modules.ai.retail.RetailReplenishmentHandoffDtos.Preview;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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

    /**
     * Fetch a read-only approved V2 handoff and resolve its platform SKU and
     * supplier ids to native POS ids. This method never creates drafts or writes
     * stock; POS approval and native drafting remain a separate explicit action.
     */
    public Preview handoffPreview(long vendorId, Long outletId, String recommendationId) {
        if (!enabled) {
            return handoffDisabled(null, recommendationId);
        }
        String tenant = tenantByVendor.get(vendorId);
        if (tenant == null) {
            return handoffDisabled(null, recommendationId);
        }
        if (serviceToken.isBlank()) {
            return handoffState(RetailReplenishmentHandoffDtos.STATE_UNAVAILABLE,
                    "AI retail service is not configured.", tenant, recommendationId, null);
        }
        if (recommendationId == null || recommendationId.isBlank()) {
            return handoffState(RetailReplenishmentHandoffDtos.STATE_NOT_FOUND,
                    "Recommendation identifier is required.", tenant, recommendationId, null);
        }
        RetailShadowClient.Upstream upstream;
        try {
            upstream = client.replenishmentHandoff(serviceToken, tenant, storeId, recommendationId)
                    .get(fetchTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return handoffState(RetailReplenishmentHandoffDtos.STATE_UNAVAILABLE,
                    "AI replenishment handoff is temporarily unavailable.", tenant, recommendationId, null);
        } catch (Exception error) {
            log.warn("retail replenishment handoff fetch failed causeType={}", error.getClass().getSimpleName());
            return handoffState(RetailReplenishmentHandoffDtos.STATE_UNAVAILABLE,
                    "AI replenishment handoff is temporarily unavailable.", tenant, recommendationId, null);
        }
        if (!upstream.ok()) {
            return handoffFailure(tenant, recommendationId, upstream.status(), upstream.body());
        }
        try {
            Preview preview = mapper.mapHandoff(tenant, storeId, upstream.body());
            return ReplenishmentHandoffHash.stamp(enrichHandoff(preview, tenant, outletId));
        } catch (RetailShadowMapper.RetailShadowMappingException error) {
            log.warn("retail replenishment handoff payload rejected reason={}", error.getMessage());
            return handoffState(RetailReplenishmentHandoffDtos.STATE_UNAVAILABLE,
                    "AI replenishment handoff could not be read.", tenant, recommendationId, null);
        }
    }

    /**
     * Read-only operator work queue of suppliers whose product lead times are
     * not confirmed. Platform supplier ids are mapped to native POS supplier ids
     * so the operator can open the existing supplier edit form.
     */
    public Backlog leadTimeBacklog(long vendorId, Long outletId, int requestedLimit) {
        int limit = requestedLimit <= 0 ? 50 : Math.min(200, requestedLimit);
        String tenant = enabled ? tenantByVendor.get(vendorId) : null;
        if (!enabled || tenant == null) {
            return backlogDisabled(limit);
        }
        if (serviceToken.isBlank()) {
            return backlogUnavailable("AI retail service is not configured.", tenant, limit);
        }
        RetailShadowClient.Upstream upstream;
        try {
            upstream = client.leadTimeBacklog(serviceToken, tenant, storeId, limit)
                    .get(fetchTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return backlogUnavailable("Supplier lead-time backlog is temporarily unavailable.", tenant, limit);
        } catch (Exception error) {
            log.warn("retail lead-time backlog fetch failed causeType={}", error.getClass().getSimpleName());
            return backlogUnavailable("Supplier lead-time backlog is temporarily unavailable.", tenant, limit);
        }
        if (!upstream.ok()) {
            return backlogUnavailable("Supplier lead-time backlog is temporarily unavailable.", tenant, limit);
        }
        try {
            Backlog backlog = mapper.mapLeadTimeBacklog(tenant, storeId, upstream.body());
            return enrichBacklog(backlog, tenant, outletId);
        } catch (RetailShadowMapper.RetailShadowMappingException error) {
            log.warn("retail lead-time backlog payload rejected reason={}", error.getMessage());
            return backlogUnavailable("Supplier lead-time backlog could not be read.", tenant, limit);
        }
    }

    /**
     * Explicit operator approval of a pending retail-platform recommendation.
     * It only changes the recommendation status; it never creates a POS order.
     */
    public ApproveOutcome approveRecommendation(long vendorId, String recommendationId) {
        if (!enabled) {
            return new ApproveOutcome(false, 0, null, "AI retail service is not configured for this store.");
        }
        String tenant = tenantByVendor.get(vendorId);
        if (tenant == null) {
            return new ApproveOutcome(false, 0, null, "AI retail service is not configured for this store.");
        }
        if (serviceToken.isBlank()) {
            return new ApproveOutcome(false, 0, null, "AI retail service is not configured.");
        }
        if (recommendationId == null || recommendationId.isBlank()) {
            return new ApproveOutcome(false, 404, "NOT_FOUND", "Recommendation identifier is required.");
        }
        RetailShadowClient.Upstream upstream;
        try {
            upstream = client.approveRecommendation(serviceToken, tenant, storeId, recommendationId)
                    .get(fetchTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return new ApproveOutcome(false, 0, null, "AI replenishment approval is temporarily unavailable.");
        } catch (Exception error) {
            log.warn("retail recommendation approve failed causeType={}", error.getClass().getSimpleName());
            return new ApproveOutcome(false, 0, null, "AI replenishment approval is temporarily unavailable.");
        }
        if (upstream.ok()) {
            return new ApproveOutcome(true, upstream.status(), null, null);
        }
        String code = null;
        String message = null;
        try {
            if (upstream.body() != null && !upstream.body().isBlank()) {
                JsonNode error = mapper.parse(upstream.body());
                code = error.path("code").asText(null);
                message = error.path("message").asText(null);
            }
        } catch (RuntimeException ignored) {
            // An unparseable upstream error is reported as a generic failure.
        }
        if (message == null || message.isBlank()) {
            message = upstream.status() == 409
                    ? "The recommendation cannot be approved in its current state."
                    : "AI replenishment approval is temporarily unavailable.";
        }
        if (message.length() > 300) {
            message = message.substring(0, 300);
        }
        return new ApproveOutcome(false, upstream.status(), code, message);
    }

    private Backlog enrichBacklog(Backlog backlog, String tenant, Long outletId) {
        if (backlog.suppliers().isEmpty()) {
            return backlog;
        }
        if (outletId == null) {
            return withBacklog(
                    backlog,
                    backlog.suppliers(),
                    List.of(RetailReplenishmentHandoffDtos.WARNING_POS_MAPPING_UNAVAILABLE));
        }
        try {
            List<String> sourceIds = backlog.suppliers().stream()
                    .map(RetailLeadTimeBacklogDtos.Supplier::supplierId)
                    .distinct()
                    .toList();
            Map<String, Long> ids = posLookup.supplierIds(outletId, tenant, sourceIds);
            Map<String, String> names = posLookup.supplierNames(outletId, tenant, sourceIds);
            List<RetailLeadTimeBacklogDtos.Supplier> mapped = new ArrayList<>(backlog.suppliers().size());
            for (RetailLeadTimeBacklogDtos.Supplier supplier : backlog.suppliers()) {
                Long posSupplierId = ids.get(supplier.supplierId());
                String name = names.get(supplier.supplierId());
                mapped.add(new RetailLeadTimeBacklogDtos.Supplier(
                        supplier.supplierId(),
                        name == null || name.isBlank() ? supplier.supplierName() : name,
                        posSupplierId,
                        posSupplierId != null,
                        supplier.status(),
                        supplier.productTerms(),
                        supplier.confirmedProductTerms(),
                        supplier.unconfirmedProductTerms(),
                        supplier.missingLeadTimeProductTerms(),
                        supplier.unresolvedProductTerms(),
                        supplier.recentlySoldProductTerms(),
                        supplier.recentlySoldUnresolvedProductTerms(),
                        supplier.leadTimeSources(),
                        supplier.rawLeadTimeDays(),
                        supplier.sampleUnresolvedSkus()));
            }
            return withBacklog(backlog, List.copyOf(mapped), backlog.warnings());
        } catch (RuntimeException error) {
            log.warn("retail lead-time backlog supplier mapping skipped causeType={}", error.getClass().getSimpleName());
            return withBacklog(
                    backlog,
                    backlog.suppliers(),
                    List.of(RetailReplenishmentHandoffDtos.WARNING_POS_MAPPING_UNAVAILABLE));
        }
    }

    private Backlog withBacklog(Backlog backlog, List<RetailLeadTimeBacklogDtos.Supplier> suppliers,
                                List<String> warnings) {
        return new Backlog(backlog.enabled(), backlog.state(), backlog.message(), backlog.tenantId(),
                backlog.storeId(), backlog.generatedAt(), backlog.summary(), suppliers, backlog.limit(),
                backlog.suppliersTruncated(), warnings);
    }

    private Backlog backlogDisabled(int limit) {
        return new Backlog(false, RetailLeadTimeBacklogDtos.STATE_DISABLED,
                "AI retail service is not configured for this store.", null, storeId, null,
                emptyBacklogSummary(), List.of(), limit, false, List.of());
    }

    private Backlog backlogUnavailable(String message, String tenant, int limit) {
        return new Backlog(true, RetailLeadTimeBacklogDtos.STATE_UNAVAILABLE, message, tenant, storeId, null,
                emptyBacklogSummary(), List.of(), limit, false, List.of());
    }

    private static RetailLeadTimeBacklogDtos.ReportSummary emptyBacklogSummary() {
        return new RetailLeadTimeBacklogDtos.ReportSummary(0, 0, Map.of(), 0, 0, 0, 0, 0, 0);
    }

    private Preview handoffFailure(String tenant, String recommendationId, int status, String body) {
        String code = "";
        String message = "";
        String mode = null;
        try {
            if (body != null && !body.isBlank()) {
                JsonNode error = mapper.parse(body);
                code = error.path("code").asText("");
                message = error.path("message").asText("");
                JsonNode detailMode = error.path("detail").path("mode");
                mode = detailMode.isTextual() ? detailMode.asText() : null;
            }
        } catch (RuntimeException ignored) {
            // An unparseable upstream error is reported as a generic unavailable state.
        }
        if (status == 404 || "NOT_FOUND".equals(code)) {
            return handoffState(RetailReplenishmentHandoffDtos.STATE_NOT_FOUND,
                    "Recommendation was not found for this store.", tenant, recommendationId, null);
        }
        if ("APPROVAL_REQUIRED".equals(code)) {
            return handoffState(RetailReplenishmentHandoffDtos.STATE_APPROVAL_REQUIRED,
                    "The recommendation must be approved before a POS draft handoff is available.",
                    tenant, recommendationId, mode);
        }
        if (status == 409) {
            if (mode != null && !"EXECUTABLE".equals(mode)) {
                return handoffState(RetailReplenishmentHandoffDtos.STATE_NOT_EXECUTABLE,
                        "Replenishment is not executable for this store yet.", tenant, recommendationId, mode);
            }
            if (message.toLowerCase(Locale.ROOT).contains("no draft-eligible lines")) {
                return handoffState(RetailReplenishmentHandoffDtos.STATE_NO_DRAFTABLE_LINES,
                        "This recommendation has no draft-eligible lines.", tenant, recommendationId, mode);
            }
        }
        return handoffState(RetailReplenishmentHandoffDtos.STATE_UNAVAILABLE,
                "AI replenishment handoff is temporarily unavailable.", tenant, recommendationId, mode);
    }

    private Preview enrichHandoff(Preview preview, String tenant, Long outletId) {
        if (preview.lines().isEmpty()) {
            return preview;
        }
        if (outletId == null) {
            List<String> warnings = new ArrayList<>(preview.warnings());
            warnings.add(RetailReplenishmentHandoffDtos.WARNING_POS_MAPPING_UNAVAILABLE);
            return new Preview(preview.enabled(), preview.state(), preview.message(), preview.tenantId(),
                    preview.storeId(), preview.recommendationId(), preview.asOf(), preview.readinessMode(),
                    preview.executionOwner(), preview.requiresPosApproval(), preview.transmitted(),
                    preview.lineCount(), preview.lines(), List.copyOf(warnings), null);
        }
        try {
            List<String> skuIds = preview.lines().stream()
                    .map(RetailReplenishmentHandoffDtos.Line::skuId)
                    .filter(id -> id != null && !id.isBlank())
                    .distinct()
                    .toList();
            List<String> supplierIds = preview.lines().stream()
                    .map(RetailReplenishmentHandoffDtos.Line::supplierId)
                    .filter(id -> id != null && !id.isBlank())
                    .distinct()
                    .toList();
            Map<String, RetailShadowDtos.PosProduct> products = posLookup.lookup(outletId, tenant, skuIds);
            Map<String, Long> supplierIdsBySource = posLookup.supplierIds(outletId, tenant, supplierIds);
            Map<String, String> supplierNames = posLookup.supplierNames(outletId, tenant, supplierIds);
            List<RetailReplenishmentHandoffDtos.Line> mapped = new ArrayList<>(preview.lines().size());
            boolean unmappedProducts = false;
            boolean unmappedSuppliers = false;
            for (RetailReplenishmentHandoffDtos.Line line : preview.lines()) {
                RetailShadowDtos.PosProduct product = products.get(line.skuId());
                Long posSupplierId = line.supplierId() == null ? null : supplierIdsBySource.get(line.supplierId());
                String supplierName = supplierNames.getOrDefault(line.supplierId(), line.supplierName());
                boolean resolved = product != null && product.posProductId() != null && posSupplierId != null;
                unmappedProducts |= product == null || product.posProductId() == null;
                unmappedSuppliers |= posSupplierId == null;
                mapped.add(new RetailReplenishmentHandoffDtos.Line(
                        line.skuId(), line.name(),
                        product == null ? null : product.posProductId(),
                        line.supplierId(), posSupplierId, supplierName,
                        line.suggestedUnits(), line.unitCostExGst(), line.orderValueExGst(),
                        line.purchaseUnit(), line.unitsPerPurchaseUnit(),
                        line.leadTimeDays(), line.leadTimeSource(), line.leadTimeConfirmed(),
                        line.forecastModel(), line.dataQuality(), line.risk(), line.policyVersion(),
                        line.issues(), resolved));
            }
            List<String> warnings = new ArrayList<>(preview.warnings());
            if (unmappedProducts) {
                warnings.add(RetailReplenishmentHandoffDtos.WARNING_UNMAPPED_PRODUCT_LINES);
            }
            if (unmappedSuppliers) {
                warnings.add(RetailReplenishmentHandoffDtos.WARNING_UNMAPPED_SUPPLIER_LINES);
            }
            return new Preview(preview.enabled(), preview.state(), preview.message(), preview.tenantId(),
                    preview.storeId(), preview.recommendationId(), preview.asOf(), preview.readinessMode(),
                    preview.executionOwner(), preview.requiresPosApproval(), preview.transmitted(),
                    preview.lineCount(), List.copyOf(mapped), List.copyOf(warnings), null);
        } catch (RuntimeException error) {
            log.warn("retail replenishment handoff POS mapping skipped causeType={}", error.getClass().getSimpleName());
            List<String> warnings = new ArrayList<>(preview.warnings());
            warnings.add(RetailReplenishmentHandoffDtos.WARNING_POS_MAPPING_UNAVAILABLE);
            return new Preview(preview.enabled(), preview.state(), preview.message(), preview.tenantId(),
                    preview.storeId(), preview.recommendationId(), preview.asOf(), preview.readinessMode(),
                    preview.executionOwner(), preview.requiresPosApproval(), preview.transmitted(),
                    preview.lineCount(), preview.lines(), List.copyOf(warnings), null);
        }
    }

    private Preview handoffDisabled(String tenant, String recommendationId) {
        return new Preview(false, RetailReplenishmentHandoffDtos.STATE_DISABLED,
                "AI retail service is not configured for this store.", tenant, storeId,
                recommendationId, null, null, null, null, null, 0, List.of(), List.of(), null);
    }

    private Preview handoffState(String state, String message, String tenant,
                                 String recommendationId, String readinessMode) {
        return new Preview(true, state, message, tenant, storeId, recommendationId,
                null, readinessMode, null, null, null, 0, List.of(), List.of(), null);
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

    /** Outcome of the explicit retail-platform recommendation approval. */
    public record ApproveOutcome(boolean ok, int status, String code, String message) { }
}
