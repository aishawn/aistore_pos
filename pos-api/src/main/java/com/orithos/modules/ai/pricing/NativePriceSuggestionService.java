package com.orithos.modules.ai.pricing;

import com.orithos.modules.ai.report.TenantContext;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Assistant/preview adapter over the same server-side policy as the price-review
 * page. It reviews the top 80 sellers and reports at most three actionable rows.
 */
@Service
public class NativePriceSuggestionService {
    private static final int REVIEW_SCAN_SIZE = 80;
    private static final int BRIEF_LIMIT = 3;

    private final PriceSuggestionService suggestions;

    public NativePriceSuggestionService(PriceSuggestionService suggestions) {
        this.suggestions = suggestions;
    }

    public PriceReviewBrief review(TenantContext tenant) {
        return review(tenant, PriceSuggestionService.DEFAULT_MARGIN, null);
    }

    public PriceReviewBrief review(TenantContext tenant, String productSearch) {
        return review(tenant, PriceSuggestionService.DEFAULT_MARGIN, productSearch);
    }

    public PriceReviewBrief review(TenantContext tenant, double marginTarget) {
        return review(tenant, marginTarget, null);
    }

    public PriceReviewBrief review(TenantContext tenant, double marginTarget, String productSearch) {
        DetailedReview detailed = detailedReview(tenant, marginTarget, productSearch);
        return detailed == null ? null : detailed.brief();
    }

    public DetailedReview detailedReview(TenantContext tenant) {
        return detailedReview(tenant, PriceSuggestionService.DEFAULT_MARGIN, null);
    }

    public DetailedReview detailedReview(TenantContext tenant, double marginTarget, String productSearch) {
        if (tenant == null || tenant.requireOutletId() == null || !tenant.canQueryCost()) return null;
        PriceSuggestionPage page = suggestions.page(tenant, marginTarget, 0, REVIEW_SCAN_SIZE, productSearch);
        if (page == null) return null;
        double margin = page.marginTarget();
        List<PriceReviewItem> reviews = page.items().stream()
                .filter(row -> PriceSuggestionPolicy.RAISE.equals(row.status())
                        || PriceSuggestionPolicy.LOWER.equals(row.status())
                        || PriceSuggestionPolicy.CLEARANCE.equals(row.status())
                        || row.status().startsWith("review_")
                        || PriceSuggestionPolicy.MISSING_COST.equals(row.status()))
                .map(row -> new PriceReviewItem(row.id(), row.name(),
                        row.soldUnits() == null ? 0 : row.soldUnits(), row.currentPrice(),
                        row.suggestedPrice(), row.status()))
                .limit(BRIEF_LIMIT)
                .toList();
        // matchedProducts keeps its existing meaning: rows examined (capped at 80), not the
        // catalogue size. Shadow readiness uses that to detect a truncated scan.
        return new DetailedReview(new PriceReviewBrief(margin, reviews, page.items().size()), page);
    }

    /** Brief plus the full server-evaluated page, used to persist an auditable preview snapshot. */
    public record DetailedReview(PriceReviewBrief brief, PriceSuggestionPage page) {
    }
}
