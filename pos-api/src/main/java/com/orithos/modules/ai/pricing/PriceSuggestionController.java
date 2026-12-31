package com.orithos.modules.ai.pricing;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.math.BigDecimal;

/** Server-computed price-review queue consumed by the price suggestions page. */
@RestController
@RequestMapping("/api/products")
public class PriceSuggestionController {
    private final PriceSuggestionService suggestions;
    private final PriceSuggestionOutcomeService outcomes;

    public PriceSuggestionController(PriceSuggestionService suggestions, PriceSuggestionOutcomeService outcomes) {
        this.suggestions = suggestions;
        this.outcomes = outcomes;
    }

    @GetMapping("/price-suggestions")
    public ApiResult<PriceSuggestionPage> priceSuggestions(
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "80") int limit,
            @RequestParam(defaultValue = "0.30") double marginTarget,
            @RequestParam(required = false) String q) {
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        return ApiResult.ok(suggestions.page(vendorId, outletId, marginTarget, offset, limit, q));
    }

    /** Whole-queue funnel for observability: statuses, review reasons and guard coverage. */
    @GetMapping("/price-suggestions/metrics")
    public ApiResult<PriceSuggestionMetricsReport> priceSuggestionMetrics(
            @RequestParam(defaultValue = "0.30") double marginTarget,
            @RequestParam(required = false) String q) {
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        return ApiResult.ok(suggestions.metrics(vendorId, outletId, marginTarget, q));
    }

    /**
     * Called after a manual bulk-price-edit save when the editor was opened from a
     * suggestion link. Readback happens in the server price ledger, so "APPLIED"
     * means the saved price was actually observed there, not just that the UI
     * reported a successful request.
     */
    @PostMapping("/price-suggestions/outcomes")
    public ApiResult<PriceSuggestionOutcomeService.Outcome> recordOutcome(@Valid @RequestBody OutcomeRequest body) {
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        return ApiResult.ok(outcomes.record(vendorId, outletId, CurrentUser.id(), body.productId(),
                body.suggestionId(), body.appliedPrice(), body.engineVersion()));
    }

    /** Reconciliation view: server readback outcomes for this store in a bounded window. */
    @GetMapping("/price-suggestions/outcomes")
    public ApiResult<PriceSuggestionOutcomeService.OutcomeReport> outcomeReport(
            @RequestParam(defaultValue = "30") int days,
            @RequestParam(defaultValue = "10") int limit) {
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        return ApiResult.ok(outcomes.report(vendorId, outletId, days, limit));
    }

    public record OutcomeRequest(
            @NotNull @Positive Long productId,
            @NotBlank @Pattern(regexp = "pr-[0-9a-f]{64}") String suggestionId,
            @NotNull @DecimalMin("0.01") BigDecimal appliedPrice,
            @Size(max = 32) String engineVersion) {
    }
}
