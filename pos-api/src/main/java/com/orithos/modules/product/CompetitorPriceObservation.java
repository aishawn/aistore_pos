package com.orithos.modules.product;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class CompetitorPriceObservation {
    @Schema(description = "Observation identifier.", example = "1001")
    private Long id;
    @Schema(description = "Store product matched to the observation.", example = "42")
    private Long productId;
    @Schema(description = "Configured competitor source identifier.", example = "3")
    private Long sourceId;
    @Schema(description = "Stable key of the competitor source.", example = "dan-murphys")
    private String sourceKey;
    /**
     * LOCAL_STORE feeds the weighted reference; ONLINE_SHIP is a benchmark only.
     */
    @Schema(description = "Source class: LOCAL_STORE feeds the weighted reference; ONLINE_SHIP is a benchmark only.",
            example = "LOCAL_STORE")
    private String sourceClass;
    @Schema(description = "Competitor display name.", example = "Dan Murphy's")
    private String competitor;
    @Schema(description = "Competitor source type, such as RETAILER or MANUFACTURER.", example = "RETAILER")
    private String sourceType;
    @Schema(description = "Product name shown by the competitor.", example = "Example Shiraz 750mL")
    private String competitorProductName;
    @Schema(description = "Barcode recorded for the competitor product, when available.", example = "9300000000000")
    private String barcode;
    @Schema(description = "Pack volume in millilitres.", example = "750")
    private Integer volumeMl;
    @Schema(description = "Vintage label shown by the competitor.", example = "2023")
    private String vintage;
    @Schema(description = "Number of sellable units in the observed pack.", example = "1")
    private Integer packSize;
    @Schema(description = "Observed price type: STANDARD, PROMOTION, MULTIBUY, MEMBER or CLEARANCE.",
            example = "STANDARD")
    private String priceType;
    @Schema(description = "Whether the observed price includes GST: INCLUDES_GST, EXCLUDES_GST or UNKNOWN.",
            example = "INCLUDES_GST")
    private String priceTaxBasis;
    @Schema(description = "Observed shelf or online price.", example = "24.99")
    private BigDecimal observedPrice;
    @Schema(description = "Member-only price recorded with the observation, when available.", example = "21.99")
    private BigDecimal memberPrice;
    @Schema(description = "Normalised unit price derived from the observed price and volume.", example = "33.32")
    private BigDecimal unitPrice;
    @Schema(description = "Basis for unitPrice: PER_LITRE or PER_UNIT.", example = "PER_LITRE")
    private String unitPriceBasis;
    @Schema(description = "Conditions attached to a promotion, member or clearance price.")
    private String promotionTerms;
    @Schema(description = "Promotion start timestamp in UTC.", example = "2026-12-01T00:00:00")
    private LocalDateTime promotionStartsAt;
    @Schema(description = "Promotion end timestamp in UTC.", example = "2026-12-31T00:00:00")
    private LocalDateTime promotionEndsAt;
    @Schema(description = "Postcode used for the competitor price check.", example = "3004")
    private String postcode;
    @Schema(description = "Fulfillment context used for the observation, such as IN_STORE or ONLINE_SHIP.",
            example = "IN_STORE")
    private String fulfillment;
    @Schema(description = "URL of the competitor product page.", example = "https://example.com/product")
    private String sourceUrl;
    @Schema(description = "URL of the evidence captured for the observation.",
            example = "https://example.com/evidence")
    private String evidenceUrl;
    @Schema(description = "How the observation was captured: MANUAL or AUTOMATED_BROWSER.", example = "MANUAL")
    private String captureMethod;
    @Schema(description = "How the competitor product was matched: EAN, ATTRIBUTE or MANUAL.", example = "MANUAL")
    private String matchMethod;
    @Schema(description = "Product-match confidence between 0 and 1.", example = "0.95")
    private BigDecimal matchConfidence;
    @Schema(description = "Overall review status: PENDING_REVIEW, VERIFIED or REJECTED.",
            example = "PENDING_REVIEW")
    private String reviewStatus;
    @Schema(description = "Product-match review result: PENDING, PASS or FAIL.", example = "PENDING")
    private String matchReviewStatus;
    @Schema(description = "Price review result: PENDING, PASS or FAIL.", example = "PENDING")
    private String priceReviewStatus;
    @Schema(description = "Observation timestamp in UTC.", example = "2026-12-18T01:02:03")
    private LocalDateTime observedAt;
    @Schema(description = "IANA timezone in which the observation was recorded.", example = "Australia/Melbourne")
    private String observedTimezone;
    @Schema(description = "Timestamp when the observation was verified, if any.", example = "2026-12-18T02:00:00")
    private LocalDateTime verifiedAt;
    @Schema(description = "User identifier that created the observation.", example = "42")
    private Long createdBy;
    @Schema(description = "Reviewer note for the observation.")
    private String reviewNote;
}
