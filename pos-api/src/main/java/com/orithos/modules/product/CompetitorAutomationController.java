package com.orithos.modules.product;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

/**
 * Machine-to-machine endpoints for the daily collector. Authentication is a dedicated
 * shared token (never a user JWT); source approval, outlet scope and review state are
 * still enforced by {@link CompetitorAutomationService}.
 */
@RestController
@Validated
@RequestMapping("/api/competition-prices/automation")
public class CompetitorAutomationController {
    private final CompetitorAutomationService service;
    private final String token;

    public CompetitorAutomationController(CompetitorAutomationService service,
                                          @Value("${app.competitor.integration-token:}") String token) {
        this.service = service;
        this.token = token == null ? "" : token.trim();
    }

    @GetMapping("/watchlist")
    public ApiResult<Map<String, Object>> watchlist(
            @RequestHeader(value = "X-Competitor-Integration-Token", required = false) String supplied,
            @RequestParam @Positive Long outletId,
            @RequestParam(defaultValue = "40") int topN,
            @RequestParam(required = false) String mode,
            @RequestParam(required = false) Integer maxAgeDays) {
        requireToken(supplied);
        return ApiResult.ok(service.watchlist(outletId, topN, mode, maxAgeDays));
    }

    @PostMapping("/runs")
    public ApiResult<Map<String, Object>> startRun(
            @RequestHeader(value = "X-Competitor-Integration-Token", required = false) String supplied,
            @Valid @RequestBody RunStartRequest body) {
        requireToken(supplied);
        long runId = service.startRun(body.outletId(), body.sourceId());
        return ApiResult.ok(Map.of("runId", runId));
    }

    @PatchMapping("/runs/{runId}")
    public ApiResult<Void> finishRun(
            @RequestHeader(value = "X-Competitor-Integration-Token", required = false) String supplied,
            @PathVariable long runId,
            @Valid @RequestBody RunFinishRequest body) {
        requireToken(supplied);
        service.finishRun(body.outletId(), runId, body.status(), body.productsTargeted(),
                body.familiesTargeted(), body.requestsIssued(), body.observationsInserted(),
                body.observationsSkipped(), body.errorCode(), body.notes(), body.egressIp());
        return ApiResult.ok();
    }

    @PostMapping("/observations")
    public ApiResult<Map<String, Object>> ingest(
            @RequestHeader(value = "X-Competitor-Integration-Token", required = false) String supplied,
            @Valid @RequestBody ObservationBatch body) {
        requireToken(supplied);
        return ApiResult.ok(service.ingest(body.outletId(), body.runId(), body.sourceId(),
                body.observations(), body.egressIp()));
    }

    @PostMapping("/lookups")
    public ApiResult<Map<String, Object>> lookups(
            @RequestHeader(value = "X-Competitor-Integration-Token", required = false) String supplied,
            @Valid @RequestBody LookupBatch body) {
        requireToken(supplied);
        return ApiResult.ok(service.recordLookups(body.outletId(), body.runId(), body.sourceId(), body.lookups()));
    }

    private void requireToken(String supplied) {
        if (token.isBlank()) {
            throw new BusinessException(50300, "Competitor automation token is not configured.");
        }
        byte[] expected = token.getBytes(StandardCharsets.UTF_8);
        byte[] actual = supplied == null ? new byte[0] : supplied.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new BusinessException(40100, "Unauthorized");
        }
    }

    public record RunStartRequest(@NotNull @Positive Long outletId, @NotNull @Positive Long sourceId) {
    }

    public record RunFinishRequest(
            @NotNull @Positive Long outletId,
            String status,
            Integer productsTargeted,
            Integer familiesTargeted,
            Integer requestsIssued,
            Integer observationsInserted,
            Integer observationsSkipped,
            String errorCode,
            String notes,
            String egressIp) {
        public RunFinishRequest {
            productsTargeted = productsTargeted == null ? 0 : productsTargeted;
            familiesTargeted = familiesTargeted == null ? 0 : familiesTargeted;
            requestsIssued = requestsIssued == null ? 0 : requestsIssued;
            observationsInserted = observationsInserted == null ? 0 : observationsInserted;
            observationsSkipped = observationsSkipped == null ? 0 : observationsSkipped;
        }
    }

    public record ObservationBatch(
            @NotNull @Positive Long outletId,
            @NotNull @Positive Long runId,
            @NotNull @Positive Long sourceId,
            List<CompetitorAutomationService.AutomatedObservation> observations,
            String egressIp) {
    }

    public record LookupBatch(
            @NotNull @Positive Long outletId,
            @NotNull @Positive Long runId,
            @NotNull @Positive Long sourceId,
            List<CompetitorAutomationService.LookupRow> lookups) {
    }
}
