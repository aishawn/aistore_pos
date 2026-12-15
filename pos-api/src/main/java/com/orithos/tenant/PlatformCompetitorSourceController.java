package com.orithos.tenant;

import com.orithos.common.ApiResult;
import com.orithos.modules.product.CompetitorSourceReviewService;
import com.orithos.modules.product.CompetitorSourceView;
import com.orithos.modules.product.mapper.CompetitorPriceMapper;
import com.orithos.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Platform-level management of the shared competitor price source catalogue and its
 * terms reviews. Store-scoped data (observations, sales, suggestions) never appears
 * in these responses.
 */
@RestController
@RequestMapping("/api/admin/competitor-sources")
public class PlatformCompetitorSourceController {
    private final CompetitorPriceMapper mapper;
    private final CompetitorSourceReviewService reviewService;
    private final PlatformAccessService platformAccess;

    public PlatformCompetitorSourceController(CompetitorPriceMapper mapper,
                                              CompetitorSourceReviewService reviewService,
                                              PlatformAccessService platformAccess) {
        this.mapper = mapper;
        this.reviewService = reviewService;
        this.platformAccess = platformAccess;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public ApiResult<List<CompetitorSourceView>> sources() {
        platformAccess.requirePlatformAdmin();
        return ApiResult.ok(mapper.listPlatformSources());
    }

    @PostMapping("/{sourceId}/reviews")
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    public ApiResult<List<CompetitorSourceView>> publishReview(@PathVariable Long sourceId,
                                                               @Valid @RequestBody ReviewRequest body) {
        platformAccess.requirePlatformAdmin();
        reviewService.publish(sourceId, body.accessMode(), body.termsUrl(), body.reviewSummary(),
                body.permittedFields(), body.retentionTerms(), body.rateLimitTerms(), CurrentUser.id());
        return ApiResult.ok(mapper.listPlatformSources());
    }

    public record ReviewRequest(
            @NotBlank @Pattern(regexp = "MANUAL_ONLY|AUTOMATION_ALLOWED|BLOCKED") String accessMode,
            String termsUrl,
            String reviewSummary,
            String permittedFields,
            String retentionTerms,
            String rateLimitTerms) {
    }
}
