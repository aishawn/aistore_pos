package com.orithos.modules.product;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class CompetitorSourceView {
    @Schema(description = "Competitor source identifier.", example = "3")
    private Long id;
    @Schema(description = "Stable key of the competitor source.", example = "dan-murphys")
    private String sourceKey;
    @Schema(description = "Display name of the competitor source.", example = "Dan Murphy's")
    private String name;
    @Schema(description = "Base URL of the competitor site.", example = "https://www.danmurphys.com.au")
    private String baseUrl;
    @Schema(description = "Competitor source type, such as RETAILER or MANUFACTURER.", example = "RETAILER")
    private String sourceType;
    @Schema(description = "Store access mode for this source: UNREVIEWED, MANUAL_ONLY, AUTOMATION_ALLOWED or BLOCKED.",
            example = "MANUAL_ONLY")
    private String accessMode;
    @Schema(description = "URL of the competitor terms reviewed for this source.")
    private String termsUrl;
    @Schema(description = "Timestamp when the store reviewed the terms.")
    private java.time.LocalDateTime termsReviewedAt;
    @Schema(description = "Store summary of the terms review.")
    private String reviewSummary;
    @Schema(description = "Fields the source terms permit collecting.")
    private String permittedFields;
    @Schema(description = "Retention terms recorded for collected data.")
    private String retentionTerms;
    @Schema(description = "Rate-limit terms recorded for this source.")
    private String rateLimitTerms;
    @Schema(description = "Whether this source is enabled for the current outlet.", example = "true")
    private boolean enabled;
    @Schema(description = "Postcode configured for this source at the current outlet.", example = "3004")
    private String postcode;
    @Schema(description = "Fulfillment context configured for this source.", example = "IN_STORE")
    private String fulfillment;
    @Schema(description = "Days between automated refreshes.", example = "7")
    private int refreshDays;
    /**
     * The platform review version this store accepted, null until accepted.
     */
    @Schema(description = "Platform review version this store accepted; null until accepted.", example = "12")
    private Long acceptedReviewId;
    /**
     * Latest published terms review for this source, shared by every store.
     */
    @Schema(description = "Latest published terms review identifier for this source, shared by every store.",
            example = "12")
    private Long platformReviewId;
    @Schema(description = "Version of the latest published platform terms review.", example = "3")
    private Integer platformReviewVersion;
    @Schema(description = "Platform-recommended access mode for this source.", example = "MANUAL_ONLY")
    private String platformAccessMode;
    @Schema(description = "URL of the platform terms review.")
    private String platformTermsUrl;
    @Schema(description = "Summary of the latest platform terms review.")
    private String platformReviewSummary;
    @Schema(description = "Permitted fields from the latest platform review.")
    private String platformPermittedFields;
    @Schema(description = "Retention terms from the latest platform review.")
    private String platformRetentionTerms;
    @Schema(description = "Rate-limit terms from the latest platform review.")
    private String platformRateLimitTerms;
    @Schema(description = "User or platform actor that completed the latest review.", example = "1")
    private Long platformReviewedBy;
    @Schema(description = "Timestamp of the latest platform terms review.")
    private java.time.LocalDateTime platformReviewedAt;
}
