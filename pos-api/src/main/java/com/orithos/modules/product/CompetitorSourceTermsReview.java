package com.orithos.modules.product;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * Terms review of a public competitor source, published once by the platform and
 * accepted per store. The store's copy lives in vendor_competitor_source_permission
 * and points at the review version it accepted.
 */
@Data
public class CompetitorSourceTermsReview {
    private Long id;
    private Long sourceId;
    private Integer version;
    private String accessMode;
    private String termsUrl;
    private String reviewSummary;
    private String permittedFields;
    private String retentionTerms;
    private String rateLimitTerms;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private Boolean active;
}
