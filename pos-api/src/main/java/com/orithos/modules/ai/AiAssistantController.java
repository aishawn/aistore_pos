package com.orithos.modules.ai;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.dto.AiReportSnapshotResponse;
import com.orithos.modules.ai.dto.AssistantRequest;
import com.orithos.modules.ai.dto.AssistantResponse;
import com.orithos.modules.ai.dto.TranscriptionResponse;
import com.orithos.modules.ai.dto.QueryAgentEvidence;
import com.orithos.modules.ai.chat.AiCompoundMetricsResponse;
import com.orithos.modules.ai.chat.AiCompoundMetricsService;
import com.orithos.modules.ai.chat.AiChatHistoryService;
import com.orithos.modules.ai.agent.QueryAgentMetricsService;
import com.orithos.modules.ai.agent.QueryAgentMetricsService.QueryAgentMetricsResponse;
import com.orithos.modules.ai.report.AiReportSnapshotService;
import com.orithos.modules.ai.report.AiReportMetricsResponse;
import com.orithos.modules.ai.report.AiReportMetricsService;
import com.orithos.modules.ai.report.AiReportAuditService;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.modules.report.OwnerFirstLookService;
import com.orithos.security.AdminAccess;
import com.orithos.security.AuthUser;
import com.orithos.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

@RestController
@RequestMapping("/api/ai")
public class AiAssistantController {

    private static final Logger log = LoggerFactory.getLogger(AiAssistantController.class);

    private final ObjectProvider<PosAssistantGraphService> graphService;
    private final ObjectProvider<AiTranscriptionService> transcriptionService;
    private final TenantContextFactory tenantContextFactory;
    private final AiReportSnapshotService snapshotService;
    private final AiReportMetricsService metricsService;
    private QueryAgentMetricsService queryAgentMetricsService;
    private AiCompoundMetricsService compoundMetricsService;
    private final AiReportAuditService auditService;
    private final AiChatHistoryService chatHistoryService;
    private OwnerFirstLookService ownerFirstLook;
    private AssistantTurnIdempotencyService assistantTurnIdempotencyService;
    @Value("${app.ai.enabled:false}")
    private boolean aiEnabled;
    @Value("${AI_SERVICE_BASE_URL:https://ai.orithos.com.au}")
    private String aiServiceBaseUrl;
    @Value("${AI_SERVICE_TOKEN:}")
    private String aiServiceToken;
    @Value("${SOURCE_COMMIT:unknown}")
    private String sourceCommit;

    public AiAssistantController(
            ObjectProvider<PosAssistantGraphService> graphService,
            ObjectProvider<AiTranscriptionService> transcriptionService,
            TenantContextFactory tenantContextFactory,
            AiReportSnapshotService snapshotService,
            AiReportMetricsService metricsService,
            AiReportAuditService auditService,
            AiChatHistoryService chatHistoryService) {
        this.graphService = graphService;
        this.transcriptionService = transcriptionService;
        this.tenantContextFactory = tenantContextFactory;
        this.snapshotService = snapshotService;
        this.metricsService = metricsService;
        this.auditService = auditService;
        this.chatHistoryService = chatHistoryService;
    }

    @Autowired
    void setQueryAgentMetricsService(QueryAgentMetricsService queryAgentMetricsService) {
        this.queryAgentMetricsService = queryAgentMetricsService;
    }

    @Autowired
    void setCompoundMetricsService(AiCompoundMetricsService compoundMetricsService) {
        this.compoundMetricsService = compoundMetricsService;
    }

    @Autowired(required = false)
    void setOwnerFirstLookService(OwnerFirstLookService ownerFirstLook) {
        this.ownerFirstLook = ownerFirstLook;
    }

    @Autowired
    void setAssistantTurnIdempotencyService(AssistantTurnIdempotencyService assistantTurnIdempotencyService) {
        this.assistantTurnIdempotencyService = assistantTurnIdempotencyService;
    }

    /** Phase A: classify intent + return UI instructions; frontend dispatches search/navigation. */
    @PostMapping("/assistant")
    public ApiResult<AssistantResponse> assistant(@Valid @RequestBody AssistantRequest request,
                                                   HttpServletRequest httpRequest) {
        return assistant(request, header(httpRequest, "X-Request-Id", 64),
                header(httpRequest, "X-Orithos-Extension-Version", 32),
                header(httpRequest, "X-Orithos-Readiness", 32));
    }

    /** Direct invocation path used by existing controller unit tests. */
    ApiResult<AssistantResponse> assistant(AssistantRequest request) {
        return assistant(request, "unknown", "unknown", "unknown");
    }

    private ApiResult<AssistantResponse> assistant(AssistantRequest request, String requestId,
                                                    String extensionVersion, String readiness) {
        String correlationId = AiFailureDiagnostics.correlationId();
        TenantContext tenant = tenantContextFactory.fromSecurity();
        long startedAt = System.nanoTime();
        Long outletId = tenant.requireOutletId();
        if (ownerFirstLook != null && outletId != null) {
            OwnerFirstLookService.WaitInfo wait = ownerFirstLook.waitFor(tenant.vendorId(), outletId);
            if (wait.active()) {
                return ApiResult.ok(waitingForFullHistory(request, wait, outletId));
            }
        }
        PosAssistantGraphService service = graphService.getIfAvailable();
        if (service == null || !AiProviderConfig.isValidBaseUrl(aiServiceBaseUrl) || aiServiceToken.isBlank()) {
            auditService.recordAssistant(tenant, "unknown", false, elapsedMs(startedAt), request.question(), null);
            throw new BusinessException(50301,
                    "AI assistant is disabled. Configure app.ai.enabled and the remote AI service.");
        }

        AssistantTurnIdempotencyService.Claim turnClaim = null;
        if (assistantTurnIdempotencyService != null) {
            turnClaim = assistantTurnIdempotencyService.claim(tenant, outletId, request);
            if (turnClaim.replay()) {
                log.info("AI assistant replayed completed turn=true requestId={} clientTurnId={} extensionVersion={} readiness={}",
                        requestId, request.clientTurnId(), extensionVersion, readiness);
                return ApiResult.ok(turnClaim.response());
            }
        }

        AssistantResponse response;
        try {
            response = executeAssistant(service, request, tenant, correlationId, startedAt,
                    requestId, extensionVersion, readiness);
        } catch (RuntimeException e) {
            if (assistantTurnIdempotencyService != null) {
                assistantTurnIdempotencyService.release(turnClaim);
            }
            throw e;
        }
        if (assistantTurnIdempotencyService != null) {
            assistantTurnIdempotencyService.complete(turnClaim, response);
        }
        return ApiResult.ok(response);
    }

    private AssistantResponse executeAssistant(PosAssistantGraphService service, AssistantRequest request,
                                                 TenantContext tenant,
                                                 String correlationId, long startedAt,
                                                 String requestId, String extensionVersion,
                                                 String readiness) {
        PosAssistantGraphService.AssistantResult result;
        try {
            if (request.attentionCardId() != null && !request.attentionCardId().isBlank()) {
                result = service.ask(request.question(), request.threadId(), tenant, request.surface(),
                        request.responseLanguage(), request.responseLength(), request.attentionCardId());
            } else {
                result = service.ask(request.question(), request.threadId(), tenant, request.surface(),
                        request.responseLanguage(), request.responseLength());
            }
        } catch (BusinessException e) {
            auditService.recordAssistant(tenant, "unknown", false, elapsedMs(startedAt), request.question(), null);
            throw e;
        } catch (Exception e) {
            auditService.recordAssistant(tenant, "unknown", false, elapsedMs(startedAt), request.question(), null);
            Throwable rootCause = rootCauseOf(e);
            log.warn("AI assistant request failed: correlationId={}, category={}, exceptionType={}, rootCauseType={}, elapsedMs={}, requestId={}, clientTurnId={}, extensionVersion={}, readiness={}",
                    correlationId, AiFailureDiagnostics.category(e), e.getClass().getSimpleName(), rootCause.getClass().getSimpleName(),
                    elapsedMs(startedAt), requestId, request.clientTurnId(), extensionVersion, readiness);
            // Do not expose provider URLs, request ids, or model configuration details to store staff.
            throw new BusinessException(50210,
                    "AI assistant is temporarily unavailable. Check the AI configuration and try again.");
        }

        auditService.recordAssistant(tenant, result.intent(), true, elapsedMs(startedAt), request.question(), result.answer());
        Long assistantMessageId = chatHistoryService.appendTurn(tenant, result.threadId(), request.question(), result.continuityIntent(),
                result.answer(), result.reportId(), result.slots(), result.source(), result.dataAsOf(), result.dataSource(),
                result.storeScope(), result.reportPeriodFrom(), result.reportPeriodTo(),
                result.reportTimeZone(), result.reportDataStatus(), result.parts());
        log.info("AI assistant observed fastPathId={} intent={} parts={} assistantMessageIdPersisted={} source={} llmFallback={} sourceCommit={} runtimeCommit={} writeRequests={} requestId={} clientTurnId={} extensionVersion={} readiness={}",
                result.fastPathId(), result.intent(), result.parts().size(), assistantMessageId != null, result.source(), result.llmFallback(),
                sourceCommit, runtimeCommit(), result.writeRequests(), requestId, request.clientTurnId(),
                extensionVersion, readiness);

        return new AssistantResponse(
                result.threadId(),
                result.intent(),
                result.intentSummary(),
                result.answer(),
                result.slots(),
                result.ui(),
                result.table(),
                result.reportId(),
                result.cards(),
                result.writeRequests(),
                result.fastPathId(),
                result.source(),
                result.llmFallback(),
                result.dataAsOf(),
                result.dataSource(),
                result.storeScope(),
                result.reportPeriodFrom(),
                result.reportPeriodTo(),
                result.reportTimeZone(),
                result.reportDataStatus(),
                result.parts(),
                assistantMessageId,
                QueryAgentEvidence.from(result));
    }

    /**
     * Preview is now a first-report experience, not a weak question-answering
     * one. Returning a normal assistant message lets every existing chat
     * surface show the current wait honestly. Nothing is sent to the model,
     * audited as a successful answer or appended as a chat answer; therefore
     * these waiting replies cannot satisfy the migration value gate.
     */
    private static AssistantResponse waitingForFullHistory(AssistantRequest request,
                                                             OwnerFirstLookService.WaitInfo wait,
                                                             long outletId) {
        Map<String, String> slots = new LinkedHashMap<>();
        slots.put("phase", "first_look");
        // This wait is the 90-day sales-history capability, not a generic pause
        // on the whole assistant. Snapshot reports remain readable.
        slots.put("blockedCapability", "sales90d");
        if (wait.stage() != null) slots.put("waitStage", wait.stage());
        if (wait.minutesMin() != null && wait.minutesMax() != null) {
            slots.put("waitMinutesMin", String.valueOf(wait.minutesMin()));
            slots.put("waitMinutesMax", String.valueOf(wait.minutesMax()));
        }
        if (wait.earliestReadyAt() != null) slots.put("earliestReadyAt", wait.earliestReadyAt().toString());
        if (wait.latestReadyAt() != null) slots.put("latestReadyAt", wait.latestReadyAt().toString());
        if (wait.nextRetryAt() != null) slots.put("waitNextRetryAt", wait.nextRetryAt().toString());
        slots.put("salesCoverageDays", String.valueOf(wait.coverageDays()));
        slots.put("targetCoverageDays", String.valueOf(wait.targetCoverageDays()));
        String answer = OwnerFirstLookService.waitingMessage(
                wait, request.responseLanguage(), request.question());
        return new AssistantResponse(
                request.threadId(),
                "first_look_wait",
                "Sales history is still syncing. Your snapshot report is ready to read.",
                answer,
                slots,
                null,
                null,
                null,
                List.of(),
                List.of(),
                "first_look_wait",
                "first_look_wait",
                false,
                null,
                "orithos_store_sync",
                "outlet:" + outletId,
                null,
                null,
                null,
                null,
                List.of()
        );
    }

    /** Cashier-owned chat threads for the floating assistant history panel. */
    @GetMapping("/threads")
    public ApiResult<List<Map<String, Object>>> listThreads() {
        TenantContext tenant = tenantContextFactory.fromSecurity();
        return ApiResult.ok(chatHistoryService.listThreads(tenant));
    }

    @GetMapping("/threads/{id}")
    public ApiResult<Map<String, Object>> getThread(@PathVariable String id) {
        TenantContext tenant = tenantContextFactory.fromSecurity();
        return ApiResult.ok(chatHistoryService.getThread(tenant, id));
    }

    private static int elapsedMs(long startedAt) {
        return (int) Math.max(0, (System.nanoTime() - startedAt) / 1_000_000L);
    }

    private static Throwable rootCauseOf(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    private String runtimeCommit() {
        Properties properties = new Properties();
        try (var resource = getClass().getResourceAsStream("/build-identity.properties")) {
            if (resource != null) properties.load(resource);
        } catch (Exception ignored) {
            return "unknown";
        }
        String commit = properties.getProperty("commit", "");
        return commit.matches("[a-f0-9]{40}") ? commit : "unknown";
    }

    /** Full AI report snapshot for the dedicated results page. */
    @GetMapping("/reports/{id}")
    public ApiResult<AiReportSnapshotResponse> reportSnapshot(@PathVariable long id) {
        TenantContext tenant = tenantContextFactory.fromSecurity();
        return ApiResult.ok(snapshotService.getOwned(id, tenant));
    }

    /** Administrator-only, vendor-scoped report audit metrics. */
    @GetMapping("/metrics")
    public ApiResult<AiReportMetricsResponse> metrics(
            @RequestParam(value = "hours", defaultValue = "24") int hours) {
        return ApiResult.ok(metricsService.get(hours));
    }

    /** Administrator-only, vendor-scoped query-agent outcomes (aggregates only). */
    @GetMapping("/query-agent/metrics")
    public ApiResult<QueryAgentMetricsResponse> queryAgentMetrics(
            @RequestParam(value = "days", defaultValue = "7") int days) {
        AdminAccess.requireAdmin();
        AuthUser user = CurrentUser.get();
        long vendorId = user.vendorId() == null ? TenantContext.DEFAULT_VENDOR_ID : user.vendorId();
        return ApiResult.ok(queryAgentMetricsService.forVendor(vendorId, days));
    }

    /** Administrator-only, vendor-scoped compound-answer delivery health (aggregates only). */
    @GetMapping("/metrics/compound")
    public ApiResult<AiCompoundMetricsResponse> compoundMetrics(
            @RequestParam(value = "hours", defaultValue = "24") int hours) {
        return ApiResult.ok(compoundMetricsService.get(hours));
    }

    /**
     * Client acknowledgement that is sent once after a compound reply has
     * actually entered the message list. The server bounds the count by what
     * it stored and records it monotonically, so retries cannot inflate it.
     */
    @PostMapping("/threads/{messageId}/rendered")
    public ApiResult<Map<String, Object>> acknowledgeRendered(
            @PathVariable long messageId,
            @Valid @RequestBody RenderedPartsRequest request) {
        TenantContext tenant = tenantContextFactory.fromSecurity();
        boolean acknowledged = chatHistoryService.acknowledgeRendered(
                tenant, messageId, request.renderedParts());
        if (!acknowledged) throw new BusinessException(40400, "Assistant message not found");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("messageId", messageId);
        result.put("renderedParts", request.renderedParts());
        result.put("acknowledged", true);
        return ApiResult.ok(result);
    }

    public record RenderedPartsRequest(@Min(1) int renderedParts) {}

    private static String header(HttpServletRequest request, String name, int maxLength) {
        String raw = request == null ? null : request.getHeader(name);
        if (raw == null || raw.isBlank()) {
            return "unknown";
        }
        String cleaned = raw.replaceAll("[^A-Za-z0-9._:-]", "_");
        return cleaned.length() <= maxLength ? cleaned : cleaned.substring(0, maxLength);
    }

    /** Administrator-only, non-sensitive audit schema diagnostics. */
    @GetMapping("/metrics/diagnostics")
    public ApiResult<Map<String, Object>> metricsDiagnostics() {
        return ApiResult.ok(metricsService.auditDiagnostics());
    }

    /**
     * Cloud speech-to-text through the remote AI service. Frontend falls back to Web Speech API on error.
     *
     * @param file audio from MediaRecorder
     * @param lang optional hint: {@code en}, {@code zh}, {@code en-AU}, {@code zh-CN}, or {@code auto}
     */
    @PostMapping(value = "/transcribe", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<TranscriptionResponse> transcribe(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "lang", required = false) String lang) {
        AiTranscriptionService service = transcriptionService.getIfAvailable();
        if (!aiEnabled || service == null || !AiProviderConfig.isValidBaseUrl(aiServiceBaseUrl) || aiServiceToken.isBlank()) {
            throw new BusinessException(50301,
                    "AI transcription is disabled. Configure app.ai.enabled and the remote AI service.");
        }
        String text = service.transcribe(file, lang);
        String normalized = AiTranscriptionService.normalizeLang(lang);
        return ApiResult.ok(new TranscriptionResponse(text, normalized != null ? normalized : "auto"));
    }
}
