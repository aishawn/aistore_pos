package com.orithos.modules.product;

import com.orithos.common.BusinessException;
import com.orithos.modules.product.mapper.CompetitorPriceMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Publishing a terms review is a platform decision about a public source. Accepting it
 * is a store decision. Splitting them lets every store reuse the same evidence instead
 * of re-entering the terms URL, permitted fields, retention and rate limits.
 */
@Service
public class CompetitorSourceReviewService {
    private static final List<String> MODES = List.of("MANUAL_ONLY", "AUTOMATION_ALLOWED", "BLOCKED");

    private final CompetitorPriceMapper mapper;

    public CompetitorSourceReviewService(CompetitorPriceMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional
    public int publish(Long sourceId, String accessMode, String termsUrl, String reviewSummary,
                       String permittedFields, String retentionTerms, String rateLimitTerms,
                       Long reviewedBy) {
        if (accessMode == null || !MODES.contains(accessMode)) {
            throw new BusinessException(40000, "Only MANUAL_ONLY, AUTOMATION_ALLOWED, or BLOCKED can be published.");
        }
        if (!mapper.sourceExists(sourceId)) {
            throw new BusinessException(40410, "Competitor source not found.");
        }
        String safeUrl = null;
        if (!"BLOCKED".equals(accessMode)) {
            if (isBlank(termsUrl) || isBlank(reviewSummary) || isBlank(permittedFields)
                    || isBlank(retentionTerms) || isBlank(rateLimitTerms)) {
                throw new BusinessException(40000, "Record the terms URL, permitted fields, retention terms, rate limits, and the review summary before publishing.");
            }
            safeUrl = httpUri(termsUrl);
        }
        CompetitorSourceTermsReview review = new CompetitorSourceTermsReview();
        review.setSourceId(sourceId);
        review.setVersion(mapper.nextReviewVersion(sourceId));
        review.setAccessMode(accessMode);
        review.setTermsUrl(safeUrl);
        review.setReviewSummary(trimToEmpty(reviewSummary));
        review.setPermittedFields(trimToEmpty(permittedFields));
        review.setRetentionTerms(trimToEmpty(retentionTerms));
        review.setRateLimitTerms(trimToEmpty(rateLimitTerms));
        review.setReviewedBy(reviewedBy);
        review.setReviewedAt(LocalDateTime.now(ZoneOffset.UTC));
        mapper.insertReview(review);
        // Publishing supersedes earlier versions. A store that accepted one of them must
        // accept the new terms before collection resumes; its old evidence is not valid.
        mapper.deactivateOtherReviews(sourceId, review.getId());
        mapper.auditStaleAcceptances(sourceId, review.getId(), reviewedBy);
        mapper.revokeStaleAcceptances(sourceId, review.getId());
        return review.getVersion();
    }

    @Transactional
    public int accept(Long vendorId, Long sourceId, Long acceptedBy) {
        if (mapper.sourceAccessMode(sourceId, vendorId) == null) {
            throw new BusinessException(40410, "Competitor source not found.");
        }
        int saved = mapper.acceptSourceReview(vendorId, sourceId, acceptedBy);
        if (saved == 0) {
            throw new BusinessException(40000, "No current terms review is published for this source yet.");
        }
        return saved;
    }

    private static String httpUri(String raw) {
        try {
            URI uri = URI.create(raw.trim());
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    || uri.getHost() == null) {
                throw new IllegalArgumentException("not an http URL");
            }
            return uri.toString();
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(40000, "The terms URL must be an http(s) URL.");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
