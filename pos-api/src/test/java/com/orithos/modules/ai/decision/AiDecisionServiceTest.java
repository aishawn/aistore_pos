package com.orithos.modules.ai.decision;

import com.orithos.common.BusinessException;
import com.orithos.modules.ai.pricing.NativePriceSuggestionService;
import com.orithos.modules.ai.pricing.PriceReviewBrief;
import com.orithos.modules.ai.pricing.PriceSuggestionPage;
import com.orithos.modules.ai.pricing.PriceSuggestionService;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.replenishment.ReplenishmentWorkspaceService;
import com.orithos.modules.ai.replenishment.ReplenishmentPlan;
import com.orithos.modules.ai.forecast.ForecastDtos;
import com.orithos.modules.ai.forecast.ForecastService;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

class AiDecisionServiceTest {
    private final NativePriceSuggestionService pricing = mock(NativePriceSuggestionService.class);
    private final ReplenishmentWorkspaceService replenishment = mock(ReplenishmentWorkspaceService.class);
    private final AiDecisionRepository repository = mock(AiDecisionRepository.class);
    private final PermissionAccess permissions = mock(PermissionAccess.class);
    private final AiDecisionService service = new AiDecisionService(pricing, replenishment, repository, permissions);
    private final TenantContext tenant = new TenantContext(7, 11, 13L, List.of(13L), Set.of());

    @Test
    void replenishmentHistoryRequiresReplenishmentPermission() {
        service.list(tenant, "replenishment", 10);

        verify(permissions).requirePermission("stock.replenishment");
        verify(permissions, never()).requirePermission("ai.price_suggestions");
        verify(repository).list(tenant, "REPLENISHMENT", 10);
    }

    @Test
    void replenishmentFeedbackRequiresReplenishmentPermission() {
        UUID snapshotId = UUID.randomUUID();
        when(repository.decisionType(tenant, snapshotId)).thenReturn("REPLENISHMENT");

        service.feedback(tenant, snapshotId, new AiDecisionService.FeedbackRequest("ACCEPTED", null, null, null));

        verify(permissions).requirePermission("stock.replenishment");
        verify(repository).feedback(tenant, snapshotId, "ACCEPTED", null, null, null);
    }

    @Test
    void deniedFeedbackDoesNotWriteAudit() {
        UUID snapshotId = UUID.randomUUID();
        when(repository.decisionType(tenant, snapshotId)).thenReturn("PRICING");
        doThrow(new BusinessException(40300, "forbidden"))
                .when(permissions).requirePermission("ai.price_suggestions");

        assertThrows(BusinessException.class, () -> service.feedback(tenant, snapshotId,
                new AiDecisionService.FeedbackRequest("ACCEPTED", null, null, null)));

        verify(repository, never()).feedback(tenant, snapshotId, "ACCEPTED", null, null, null);
    }

    @Test
    void missingSnapshotDoesNotReachPermissionOrAuditWrite() {
        UUID snapshotId = UUID.randomUUID();
        when(repository.decisionType(tenant, snapshotId))
                .thenThrow(new BusinessException(40410, "not found"));

        assertThrows(BusinessException.class, () -> service.feedback(tenant, snapshotId,
                new AiDecisionService.FeedbackRequest("ACCEPTED", null, null, null)));

        verify(permissions, never()).requirePermission("ai.price_suggestions");
        verify(repository, never()).feedback(tenant, snapshotId, "ACCEPTED", null, null, null);
    }

    @Test
    void replenishmentSnapshotPersistsTheForecastEvidenceReturnedToTheCaller() {
        ForecastService forecast = mock(ForecastService.class);
        AiDecisionService forecastAwareService = new AiDecisionService(
                pricing, replenishment, repository, permissions, forecast);
        when(repository.insert(any(TenantContext.class), any(), any(Instant.class), any(), any(), any(), any(), any()))
                .thenReturn(UUID.randomUUID());
        when(replenishment.replenishmentSnapshot(tenant)).thenReturn(new ReplenishmentPlan(14, 1, List.of(),
                "VALID", List.of(), Instant.parse("2026-12-02T00:00:00Z")));
        ForecastDtos.Response forecastResponse = new ForecastDtos.Response("tsb_v1", "model-7",
                "ledger-42", 14, List.of(new ForecastDtos.Item(99L,
                List.of(new ForecastDtos.Point(java.time.LocalDate.parse("2026-12-03"), 2, 3, 4)),
                "VALID", "HIGH")));
        when(forecast.forecast(tenant, 14)).thenReturn(forecastResponse);

        forecastAwareService.previewReplenishment(tenant);

        ArgumentCaptor<Object> decisionCaptor = ArgumentCaptor.forClass(Object.class);
        verify(repository).insert(eq(tenant), eq("REPLENISHMENT"), any(Instant.class),
                eq("weighted-velocity-v1"), eq("orithos-native"), eq("live"), any(), decisionCaptor.capture());
        Map<?, ?> decision = assertInstanceOf(Map.class, decisionCaptor.getValue());
        Map<?, ?> persistedForecast = assertInstanceOf(Map.class, decision.get("forecast"));
        assertEquals("AVAILABLE", persistedForecast.get("status"));
        assertEquals("tsb_v1", persistedForecast.get("model"));
        assertEquals("model-7", persistedForecast.get("modelVersion"));
        assertEquals("ledger-42", persistedForecast.get("sourceVersion"));
    }

    @Test
    void pricingPreviewPersistsTheFullServerEvaluatedPageAtItsGeneratedTime() {
        Instant generatedAt = Instant.parse("2026-12-22T04:00:00Z");
        PriceSuggestionPage page = new PriceSuggestionPage(0.30, List.of(), 123, 1, 80,
                generatedAt.toString(), PriceSuggestionService.ENGINE_VERSION);
        when(pricing.detailedReview(tenant)).thenReturn(new NativePriceSuggestionService.DetailedReview(
                new PriceReviewBrief(0.30, List.of(), 0), page));
        UUID snapshotId = UUID.randomUUID();
        when(repository.insert(eq(tenant), eq("PRICING"), eq(generatedAt), eq("margin-review-v6"),
                eq("orithos-native"), eq("live"), any(), any())).thenReturn(snapshotId);

        Map<String, Object> response = service.previewPricing(tenant);

        verify(permissions).requirePermission("ai.price_suggestions");
        ArgumentCaptor<Object> decisionCaptor = ArgumentCaptor.forClass(Object.class);
        verify(repository).insert(eq(tenant), eq("PRICING"), eq(generatedAt), eq("margin-review-v6"),
                eq("orithos-native"), eq("live"), any(), decisionCaptor.capture());
        Map<?, ?> snapshot = assertInstanceOf(Map.class, decisionCaptor.getValue());
        assertSame(page, snapshot.get("review"));
        assertEquals("margin-review-v6", snapshot.get("engine") instanceof Map<?, ?> engine ? engine.get("version") : null);
        assertEquals(0, snapshot.get("itemsEvaluated"));
        assertEquals(123L, snapshot.get("catalogTotal"));
        assertEquals(snapshotId, response.get("snapshotId"));
        assertEquals(generatedAt, response.get("dataAsOf"));
        assertEquals(123L, response.get("catalogTotal"));
    }
}
