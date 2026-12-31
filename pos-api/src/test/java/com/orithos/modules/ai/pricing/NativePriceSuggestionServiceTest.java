package com.orithos.modules.ai.pricing;

import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NativePriceSuggestionServiceTest {
    private final PriceSuggestionService suggestions = mock(PriceSuggestionService.class);
    private final NativePriceSuggestionService service = new NativePriceSuggestionService(suggestions);
    private final TenantContext tenant = new TenantContext(1L, 1L, 87L, List.of(87L), Set.of("ROLE_ADMIN"));

    private static PriceSuggestionView view(long id, String status, double soldUnits,
                                            Double currentPrice, Double suggestedPrice) {
        return new PriceSuggestionView(id, "Product " + id, "sku-" + id, null, 750, null, "units",
                soldUnits, 5, 8.0, currentPrice, null, suggestedPrice, null, status, "reason " + status,
                List.of(), null, null, null, null, currentPrice, suggestedPrice, "product_cost.landed_cost",
                null, null, null, 10.0, "STANDARD", "Wine", "pr-test-" + id, "hash-" + id,
                null, null, null, null, null, null);
    }

    @Test
    void requiresCostPermissionWithoutTouchingTheSharedQuery() {
        TenantContext clerk = new TenantContext(1L, 1L, 87L, List.of(87L), Set.of("ROLE_CLERK"));

        assertNull(service.review(clerk));
        assertNull(service.review(null));
        verifyNoInteractions(suggestions);
    }

    @Test
    void reviewsOnlyActionableRowsFromTheSharedPageAndKeepsSalesOrder() {
        when(suggestions.page(tenant, 0.30, 0, 80, null)).thenReturn(new PriceSuggestionPage(0.30, List.of(
                view(1, "raise", 90, 10.0, 12.6),
                view(2, "ok", 80, 10.0, null),
                view(3, "fixed_price", 70, 5.0, null),
                view(4, "review_stock", 60, 10.0, null),
                view(5, "missing_cost", 50, 10.0, null),
                view(6, "review_tax", 40, 10.0, null)
        ), 1000, 1, 80, "2026-12-22T00:00:00Z", PriceSuggestionService.ENGINE_VERSION));

        PriceReviewBrief brief = service.review(tenant);

        assertEquals(0.30, brief.marginTarget());
        assertEquals(3, brief.top().size());
        assertEquals(List.of("raise", "review_stock", "missing_cost"),
                brief.top().stream().map(PriceReviewItem::status).toList());
        assertEquals(List.of(1L, 4L, 5L), brief.top().stream().map(PriceReviewItem::productId).toList());
        assertEquals(6, brief.matchedProducts()); // rows examined, not the catalogue total
        verify(suggestions).page(tenant, 0.30, 0, 80, null);
    }

    @Test
    void forwardsTheRequestedTargetAndProductSearch() {
        when(suggestions.page(tenant, 0.35, 0, 80, "Shiraz")).thenReturn(new PriceSuggestionPage(
                0.35, List.of(), 0, 1, 80, "2026-12-22T00:00:00Z", PriceSuggestionService.ENGINE_VERSION));

        PriceReviewBrief brief = service.review(tenant, 0.35, "Shiraz");

        assertEquals(0.35, brief.marginTarget());
        assertEquals(0, brief.matchedProducts());
        verify(suggestions).page(tenant, 0.35, 0, 80, "Shiraz");
    }

    @Test
    void detailedReviewExposesTheFullEvaluatedPageForTheAuditSnapshot() {
        PriceSuggestionPage page = new PriceSuggestionPage(0.30, List.of(
                view(1, "raise", 90, 10.0, 12.6),
                view(2, "ok", 80, 10.0, null)
        ), 2, 1, 80, "2026-12-22T00:00:00Z", PriceSuggestionService.ENGINE_VERSION);
        when(suggestions.page(tenant, 0.30, 0, 80, null)).thenReturn(page);

        NativePriceSuggestionService.DetailedReview detailed = service.detailedReview(tenant);

        assertSame(page, detailed.page());
        assertEquals(1, detailed.brief().top().size());
        assertEquals(PriceSuggestionService.ENGINE_VERSION, detailed.page().engineVersion());
    }
}
