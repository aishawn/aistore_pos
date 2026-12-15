package com.orithos.modules.product;

import lombok.Data;

@Data
public class CompetitorSourceView {
    private Long id;
    private String sourceKey;
    private String name;
    private String baseUrl;
    private String sourceType;
    private String accessMode;
    private String termsUrl;
    private java.time.LocalDateTime termsReviewedAt;
    private String reviewSummary;
    private String permittedFields;
    private String retentionTerms;
    private String rateLimitTerms;
    private boolean enabled;
    private String postcode;
    private String fulfillment;
    private int refreshDays;
    /** The platform review version this store accepted, null until accepted. */
    private Long acceptedReviewId;
    /** Latest published terms review for this source, shared by every store. */
    private Long platformReviewId;
    private Integer platformReviewVersion;
    private String platformAccessMode;
    private String platformTermsUrl;
    private String platformReviewSummary;
    private String platformPermittedFields;
    private String platformRetentionTerms;
    private String platformRateLimitTerms;
    private Long platformReviewedBy;
    private java.time.LocalDateTime platformReviewedAt;
}
