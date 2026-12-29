package com.orithos.modules.ai;

import com.orithos.common.BusinessException;
import com.orithos.common.ApiResult;
import com.orithos.modules.ai.dto.AssistantRequest;
import com.orithos.modules.ai.dto.AiReportSnapshotResponse;
import com.orithos.modules.ai.chat.AiCompoundMetricsResponse;
import com.orithos.modules.ai.chat.AiCompoundMetricsService;
import com.orithos.modules.ai.chat.AiChatHistoryService;
import com.orithos.modules.ai.report.AiReportAuditService;
import com.orithos.modules.ai.report.AiReportMetricsService;
import com.orithos.modules.ai.report.AiReportSnapshotService;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.modules.report.OwnerFirstLookService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiAssistantControllerTest {

    @Test
    @SuppressWarnings("unchecked")
    void disabledAssistantFailsClosedAndAuditsWithoutCallingGraph() {
        ObjectProvider<PosAssistantGraphService> graph = mock(ObjectProvider.class);
        when(graph.getIfAvailable()).thenReturn(null);
        TenantContext tenant = new TenantContext(42L, 7L, 3L, java.util.List.of(3L),
                java.util.Set.of(TenantContext.PERM_QUERY));
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        when(tenants.fromSecurity()).thenReturn(tenant);
        AiReportAuditService audit = mock(AiReportAuditService.class);
        AiAssistantController controller = controller(graph, mock(ObjectProvider.class), tenants, audit);

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.assistant(new AssistantRequest("What were today's sales?", null)));

        assertEquals(50301, error.getCode());
        assertTrue(error.getMessage().contains("AI assistant is disabled"));
        verify(audit).recordAssistant(eq(tenant), eq("unknown"), eq(false), anyInt(),
                eq("What were today's sales?"), isNull());
    }

    @Test
    @SuppressWarnings("unchecked")
    void providerFailureReturnsSafeMessageAndDoesNotExposeProviderDetails() {
        ObjectProvider<PosAssistantGraphService> graph = mock(ObjectProvider.class);
        PosAssistantGraphService service = mock(PosAssistantGraphService.class);
        when(graph.getIfAvailable()).thenReturn(service);
        when(service.ask(eq("What should I reorder?"), isNull(), any(TenantContext.class), isNull(),
                eq("auto"), eq("standard")))
                .thenThrow(new IllegalStateException("provider request id=secret-123",
                        new IllegalArgumentException("api-key=private-value")));
        TenantContext tenant = new TenantContext(42L, 7L, 3L, java.util.List.of(3L),
                java.util.Set.of(TenantContext.PERM_QUERY));
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        when(tenants.fromSecurity()).thenReturn(tenant);
        AiReportAuditService audit = mock(AiReportAuditService.class);
        AiAssistantController controller = controller(graph, mock(ObjectProvider.class), tenants, audit);
        ReflectionTestUtils.setField(controller, "aiServiceBaseUrl", "https://ai.orithos.com.au");
        ReflectionTestUtils.setField(controller, "aiServiceToken", "test-token");

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.assistant(new AssistantRequest("What should I reorder?", null)));

        assertEquals(50210, error.getCode());
        assertFalse(error.getMessage().contains("secret-123"));
        assertFalse(error.getMessage().contains("private-value"));
        assertTrue(error.getMessage().contains("temporarily unavailable"));
        verify(audit).recordAssistant(eq(tenant), eq("unknown"), eq(false), anyInt(),
                eq("What should I reorder?"), isNull());
    }

    @Test
    @SuppressWarnings("unchecked")
    void assistantResponseExposesAuthoritativeReportMetadata() {
        ObjectProvider<PosAssistantGraphService> graph = mock(ObjectProvider.class);
        PosAssistantGraphService service = mock(PosAssistantGraphService.class);
        when(graph.getIfAvailable()).thenReturn(service);
        TenantContext tenant = new TenantContext(55L, 7L, 87L, java.util.List.of(87L),
                java.util.Set.of(TenantContext.PERM_QUERY, TenantContext.PERM_COST));
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        when(tenants.fromSecurity()).thenReturn(tenant);
        AiReportAuditService audit = mock(AiReportAuditService.class);
        AiChatHistoryService history = mock(AiChatHistoryService.class);
        PosAssistantGraphService.AssistantResult assistantResult = new PosAssistantGraphService.AssistantResult(
                "55:7:test-thread", "report_sales", "Sales and gross profit", "Sales for yesterday",
                java.util.Map.of(), new com.orithos.modules.ai.dto.UiAction(null, null, null, null),
                null, 91L, java.util.List.of(), java.util.List.of(), "report_sales", "deterministic", false,
                "2026-11-12T07:30:00+10:30", "orithos_ledger", "current_authenticated_store",
                "2026-11-11", "2026-11-11", "Australia/Melbourne", "available",
                java.util.List.of());
        when(service.ask(eq("What were sales and profit yesterday?"), isNull(), eq(tenant), isNull(),
                eq("auto"), eq("standard")))
                .thenReturn(assistantResult);
        when(history.appendTurn(any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(501L);
        AiAssistantController controller = new AiAssistantController(
                graph, mock(ObjectProvider.class), tenants, mock(AiReportSnapshotService.class),
                mock(AiReportMetricsService.class), audit, history);
        ReflectionTestUtils.setField(controller, "aiServiceBaseUrl", "https://ai.orithos.com.au");
        ReflectionTestUtils.setField(controller, "aiServiceToken", "test-token");

        ApiResult<com.orithos.modules.ai.dto.AssistantResponse> result = controller.assistant(
                new AssistantRequest("What were sales and profit yesterday?", null));

        assertEquals("orithos_ledger", result.data().dataSource());
        assertEquals("2026-11-11", result.data().reportPeriodFrom());
        assertEquals("2026-11-11", result.data().reportPeriodTo());
        assertEquals("Australia/Melbourne", result.data().reportTimeZone());
        assertEquals("available", result.data().reportDataStatus());
        assertEquals(Long.valueOf(501L), result.data().assistantMessageId());
        assertTrue(result.data().writeRequests().isEmpty());
        verify(history).appendTurn(eq(tenant), eq("55:7:test-thread"),
                eq("What were sales and profit yesterday?"), eq("report_sales"), eq("Sales for yesterday"),
                eq(91L), eq(java.util.Map.of()),
                  eq("deterministic"), eq("2026-11-12T07:30:00+10:30"), eq("orithos_ledger"),
                eq("current_authenticated_store"), eq("2026-11-11"), eq("2026-11-11"),
                eq("Australia/Melbourne"), eq("available"), eq(java.util.List.of()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void previewQuestionGetsTheEstimatedWaitWithoutCallingTheModelOrCountingAsAnAnswer() {
        ObjectProvider<PosAssistantGraphService> graph = mock(ObjectProvider.class);
        PosAssistantGraphService service = mock(PosAssistantGraphService.class);
        when(graph.getIfAvailable()).thenReturn(service);
        TenantContext tenant = new TenantContext(42L, 7L, 3L, java.util.List.of(3L),
                java.util.Set.of(TenantContext.PERM_QUERY));
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        when(tenants.fromSecurity()).thenReturn(tenant);
        AiReportAuditService audit = mock(AiReportAuditService.class);
        AiChatHistoryService history = mock(AiChatHistoryService.class);
        OwnerFirstLookService firstLook = mock(OwnerFirstLookService.class);
        when(firstLook.waitFor(42L, 3L)).thenReturn(new OwnerFirstLookService.WaitInfo(
                true, "backfilling", 5, 8, null, null, 1, 90));
        AiAssistantController controller = new AiAssistantController(
                graph, mock(ObjectProvider.class), tenants, mock(AiReportSnapshotService.class),
                mock(AiReportMetricsService.class), audit, history);
        controller.setOwnerFirstLookService(firstLook);

        ApiResult<com.orithos.modules.ai.dto.AssistantResponse> result = controller.assistant(
                new AssistantRequest("What should I reorder?", null));

        assertEquals("first_look_wait", result.data().intent());
        assertEquals("first_look_wait", result.data().source());
        assertTrue(result.data().answer().contains("about 5-8 more minutes"));
        assertTrue(result.data().answer().contains("first snapshot report"));
        assertEquals("5", result.data().slots().get("waitMinutesMin"));
        assertEquals("8", result.data().slots().get("waitMinutesMax"));
        assertEquals(0, result.data().cards().size());
        verifyNoInteractions(service, audit, history);

        String retryAt = "2026-12-26T10:02:00Z";
        when(firstLook.waitFor(42L, 3L)).thenReturn(new OwnerFirstLookService.WaitInfo(
                true, "retrying", null, null, null, null, 1, 90, java.time.Instant.parse(retryAt)));
        ApiResult<com.orithos.modules.ai.dto.AssistantResponse> retry = controller.assistant(
                new AssistantRequest("What should I reorder?", null));
        assertEquals("retrying", retry.data().slots().get("waitStage"));
        assertNull(retry.data().slots().get("waitMinutesMin"));
        assertNull(retry.data().slots().get("waitMinutesMax"));
        assertEquals(retryAt, retry.data().slots().get("waitNextRetryAt"));
        assertTrue(retry.data().answer().contains("will retry automatically"));
        verifyNoInteractions(service, audit, history);
    }

    @Test
    void reportSnapshotPassesCurrentTenantToOwnerScopedService() {
        ObjectProvider<PosAssistantGraphService> graph = mock(ObjectProvider.class);
        ObjectProvider<AiTranscriptionService> transcription = mock(ObjectProvider.class);
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        AiReportSnapshotService snapshots = mock(AiReportSnapshotService.class);
        AiReportMetricsService metrics = mock(AiReportMetricsService.class);
        AiReportAuditService audit = mock(AiReportAuditService.class);
        TenantContext tenant = new TenantContext(42L, 7L, 3L, java.util.List.of(3L),
                java.util.Set.of(TenantContext.PERM_QUERY));
        AiReportSnapshotResponse expected = new AiReportSnapshotResponse(
                91L, "report_sales", "sales today", "Sales today", null, java.util.Map.of(), null);
        when(tenants.fromSecurity()).thenReturn(tenant);
        when(snapshots.getOwned(91L, tenant)).thenReturn(expected);
        AiAssistantController controller = new AiAssistantController(
                graph, transcription, tenants, snapshots, metrics, audit, mock(AiChatHistoryService.class));

        ApiResult<AiReportSnapshotResponse> result = controller.reportSnapshot(91L);

        assertSame(expected, result.data());
        verify(snapshots).getOwned(91L, tenant);
    }

    @Test
    @SuppressWarnings("unchecked")
    void compoundMetricsAreReadThroughTheVendorScopedService() {
        ObjectProvider<PosAssistantGraphService> graph = mock(ObjectProvider.class);
        ObjectProvider<AiTranscriptionService> transcription = mock(ObjectProvider.class);
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        AiCompoundMetricsService metrics = mock(AiCompoundMetricsService.class);
        AiCompoundMetricsResponse expected = new AiCompoundMetricsResponse(
                48, java.time.LocalDateTime.of(2026, 11, 11, 0, 0),
                java.time.LocalDateTime.of(2026, 11, 13, 0, 0),
                10, 4, 9, 7, 5, 40.0, 77.78, 55.56);
        when(metrics.get(48)).thenReturn(expected);
        AiAssistantController controller = new AiAssistantController(
                graph, transcription, tenants, mock(AiReportSnapshotService.class),
                mock(AiReportMetricsService.class), mock(AiReportAuditService.class),
                mock(AiChatHistoryService.class));
        controller.setCompoundMetricsService(metrics);

        ApiResult<AiCompoundMetricsResponse> result = controller.compoundMetrics(48);

        assertSame(expected, result.data());
        verify(metrics).get(48);
    }

    @Test
    @SuppressWarnings("unchecked")
    void renderedAcknowledgementIsOwnerScopedAndRejectsMissingMessages() {
        ObjectProvider<PosAssistantGraphService> graph = mock(ObjectProvider.class);
        ObjectProvider<AiTranscriptionService> transcription = mock(ObjectProvider.class);
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        TenantContext tenant = new TenantContext(42L, 7L, 3L, java.util.List.of(3L),
                java.util.Set.of(TenantContext.PERM_QUERY));
        when(tenants.fromSecurity()).thenReturn(tenant);
        AiChatHistoryService history = mock(AiChatHistoryService.class);
        when(history.acknowledgeRendered(eq(tenant), eq(501L), eq(3))).thenReturn(true);
        when(history.acknowledgeRendered(eq(tenant), eq(502L), eq(1))).thenReturn(false);
        AiAssistantController controller = new AiAssistantController(
                graph, transcription, tenants, mock(AiReportSnapshotService.class),
                mock(AiReportMetricsService.class), mock(AiReportAuditService.class), history);

        ApiResult<java.util.Map<String, Object>> result = controller.acknowledgeRendered(
                501L, new AiAssistantController.RenderedPartsRequest(3));

        assertEquals(java.util.Map.of("messageId", 501L, "renderedParts", 3, "acknowledged", true),
                result.data());
        verify(history).acknowledgeRendered(tenant, 501L, 3);

        BusinessException missing = assertThrows(BusinessException.class,
                () -> controller.acknowledgeRendered(
                        502L, new AiAssistantController.RenderedPartsRequest(1)));
        assertEquals(40400, missing.getCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void queuedBriefCardIsForwardedToTheGroundedAttentionOverload() {
        ObjectProvider<PosAssistantGraphService> graph = mock(ObjectProvider.class);
        PosAssistantGraphService service = mock(PosAssistantGraphService.class);
        when(graph.getIfAvailable()).thenReturn(service);
        TenantContext tenant = new TenantContext(55L, 7L, 87L, java.util.List.of(87L),
                java.util.Set.of(TenantContext.PERM_QUERY));
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        when(tenants.fromSecurity()).thenReturn(tenant);
        AiReportAuditService audit = mock(AiReportAuditService.class);
        AiChatHistoryService history = mock(AiChatHistoryService.class);
        PosAssistantGraphService.AssistantResult assistantResult = new PosAssistantGraphService.AssistantResult(
                "55:7:thread-attention", "brief_attention", "Grounded in the daily brief",
                "**Inventory data needs review**", java.util.Map.of("attentionCardId", "inventory-coverage"),
                new com.orithos.modules.ai.dto.UiAction(null, null, null, null), null, null,
                java.util.List.of(), java.util.List.of(), "manager_brief_attention", "deterministic", false,
                "2026-12-26T13:00:44.532966Z", "orithos_daily_brief", "current_authenticated_store",
                "2026-12-27", "2026-12-27", "Australia/Melbourne", "available", java.util.List.of());
        String question = "Inventory data needs review. Inventory coverage or freshness is below the verified threshold. "
                + "What should I do next, and what in my store data supports that?";
        when(service.ask(eq(question), isNull(), eq(tenant), isNull(), eq("auto"), eq("standard"),
                eq("inventory-coverage"))).thenReturn(assistantResult);
        when(history.appendTurn(any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(701L);
        AiAssistantController controller = new AiAssistantController(
                graph, mock(ObjectProvider.class), tenants, mock(AiReportSnapshotService.class),
                mock(AiReportMetricsService.class), audit, history);
        ReflectionTestUtils.setField(controller, "aiServiceBaseUrl", "https://ai.orithos.com.au");
        ReflectionTestUtils.setField(controller, "aiServiceToken", "test-token");

        ApiResult<com.orithos.modules.ai.dto.AssistantResponse> result = controller.assistant(
                new AssistantRequest(question, null, null, "auto", "standard", "inventory-coverage"));

        assertEquals("brief_attention", result.data().intent());
        assertEquals("orithos_daily_brief", result.data().dataSource());
        assertEquals("inventory-coverage", result.data().slots().get("attentionCardId"));
        assertEquals(Long.valueOf(701L), result.data().assistantMessageId());
        verify(service).ask(eq(question), isNull(), eq(tenant), isNull(), eq("auto"), eq("standard"),
                eq("inventory-coverage"));
    }

    @SuppressWarnings("unchecked")
    private static AiAssistantController controller(
            ObjectProvider<PosAssistantGraphService> graph,
            ObjectProvider<AiTranscriptionService> transcription,
            TenantContextFactory tenants,
            AiReportAuditService audit) {
        return new AiAssistantController(
                graph,
                transcription,
                tenants,
                mock(AiReportSnapshotService.class),
                mock(AiReportMetricsService.class),
                audit,
                mock(AiChatHistoryService.class));
    }
}
