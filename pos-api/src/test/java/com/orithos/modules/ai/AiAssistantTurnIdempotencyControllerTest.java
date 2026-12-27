package com.orithos.modules.ai;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.chat.AiChatHistoryService;
import com.orithos.modules.ai.dto.AssistantRequest;
import com.orithos.modules.ai.dto.AssistantResponse;
import com.orithos.modules.ai.report.AiReportAuditService;
import com.orithos.modules.ai.report.AiReportMetricsService;
import com.orithos.modules.ai.report.AiReportSnapshotService;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.report.TenantContextFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AiAssistantTurnIdempotencyControllerTest {

    private ObjectProvider<PosAssistantGraphService> graphProvider;
    private PosAssistantGraphService graph;
    private AiReportAuditService audit;
    private AiChatHistoryService history;
    private AssistantTurnIdempotencyService idempotency;
    private AiAssistantController controller;
    private TenantContext tenant;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        graphProvider = mock(ObjectProvider.class);
        graph = mock(PosAssistantGraphService.class);
        when(graphProvider.getIfAvailable()).thenReturn(graph);
        tenant = new TenantContext(55L, 7L, 87L, List.of(87L), Set.of(TenantContext.PERM_QUERY));
        TenantContextFactory tenants = mock(TenantContextFactory.class);
        when(tenants.fromSecurity()).thenReturn(tenant);
        audit = mock(AiReportAuditService.class);
        history = mock(AiChatHistoryService.class);
        idempotency = mock(AssistantTurnIdempotencyService.class);
        controller = new AiAssistantController(graphProvider, mock(ObjectProvider.class), tenants,
                mock(AiReportSnapshotService.class), mock(AiReportMetricsService.class), audit, history);
        controller.setAssistantTurnIdempotencyService(idempotency);
        ReflectionTestUtils.setField(controller, "aiServiceBaseUrl", "https://ai.orithos.com.au");
        ReflectionTestUtils.setField(controller, "aiServiceToken", "test-token");
    }

    @Test
    void aCompletedTurnIsReplayedWithoutGeneratingAuditingOrPersistingAgain() {
        AssistantResponse cached = response("Cached answer");
        AssistantRequest request = new AssistantRequest("What were today's sales?", null, null,
                "auto", "standard", null, "turn-12345678");
        when(idempotency.claim(tenant, 87L, request))
                .thenReturn(new AssistantTurnIdempotencyService.Claim("key", null, false, cached));

        ApiResult<AssistantResponse> result = controller.assistant(request);

        assertSame(cached, result.data());
        verify(idempotency).claim(tenant, 87L, request);
        verify(idempotency, never()).complete(any(), any());
        verifyNoInteractions(audit, history, graph);
    }

    @Test
    void anOwnedTurnIsCompletedAfterItsAnswerIsPersisted() {
        AssistantRequest request = new AssistantRequest("What were today's sales?", null, null,
                "auto", "standard", null, "turn-22345678");
        AssistantTurnIdempotencyService.Claim claim =
                new AssistantTurnIdempotencyService.Claim("key", "owner", false, null);
        when(idempotency.claim(tenant, 87L, request)).thenReturn(claim);
        PosAssistantGraphService.AssistantResult answer = result("What were today's sales?", "$100");
        when(graph.ask(eq(request.question()), isNull(), eq(tenant), isNull(), eq("auto"), eq("standard")))
                .thenReturn(answer);
        when(history.appendTurn(any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any())).thenReturn(501L);

        ApiResult<AssistantResponse> result = controller.assistant(request);

        assertEquals("$100", result.data().answer());
        assertEquals(501L, result.data().assistantMessageId());
        verify(idempotency).complete(eq(claim), any(AssistantResponse.class));
        verify(idempotency, never()).release(any());
        verify(audit).recordAssistant(eq(tenant), eq("report_sales"), eq(true), anyInt(),
                eq(request.question()), eq("$100"));
        verify(history).appendTurn(eq(tenant), eq("thread-1"), eq(request.question()), eq("report_sales"),
                eq("$100"), eq(91L), any(), eq("fast_path"), any(), eq("ledger"), eq("outlet:87"),
                any(), any(), any(), any(), any());
    }

    @Test
    void aFailedTurnReleasesItsClaimSoTheSameRequestCanBeRetried() {
        AssistantRequest request = new AssistantRequest("What were today's sales?", null, null,
                "auto", "standard", null, "turn-32345678");
        AssistantTurnIdempotencyService.Claim claim =
                new AssistantTurnIdempotencyService.Claim("key", "owner", false, null);
        when(idempotency.claim(tenant, 87L, request)).thenReturn(claim);
        when(graph.ask(eq(request.question()), isNull(), eq(tenant), isNull(), eq("auto"), eq("standard")))
                .thenThrow(new IllegalStateException("provider failed"));

        BusinessException error = assertThrows(BusinessException.class,
                () -> controller.assistant(request));

        assertEquals(50210, error.getCode());
        verify(idempotency).release(claim);
        verify(idempotency, never()).complete(any(), any());
        verifyNoInteractions(history);
    }

    private AssistantResponse response(String text) {
        return new AssistantResponse("thread-1", "report_sales", "Sales", text, Map.of(), null, null, 91L,
                List.of(), List.of(), "report_sales", "fast_path", false, "2026-12-27", "ledger", "outlet:87",
                null, null, "Australia/Melbourne", "available", List.of(), 501L, null);
    }

    private PosAssistantGraphService.AssistantResult result(String question, String answer) {
        return new PosAssistantGraphService.AssistantResult(
                "thread-1", "report_sales", "Sales", answer, Map.of(), null, null, 91L,
                List.of(), List.of(), "report_sales", "fast_path", false, "2026-12-27", "ledger",
                "outlet:87", null, null, "Australia/Melbourne", "available", List.of());
    }
}
