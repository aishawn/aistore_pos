package com.orithos.modules.ai;

import com.alibaba.cloud.ai.graph.CompiledGraph;
import com.orithos.modules.ai.managerbrief.AiAttentionAdviceService;
import com.orithos.modules.ai.managerbrief.AiManagerDailyBriefResponse;
import com.orithos.modules.ai.managerbrief.AiManagerDailyBriefService;
import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PosAssistantGraphServiceAttentionTest {

    private static final TenantContext TENANT = new TenantContext(55L, 7L, 87L, List.of(87L), Set.of());

    @Test
    void answersAQueuedReviewCardFromItsStoredEvidenceWithoutRunningTheQuestionGraph() {
        AiManagerDailyBriefService briefs = mock(AiManagerDailyBriefService.class);
        AiConversationMemory memory = mock(AiConversationMemory.class);
        CompiledGraph graph = mock(CompiledGraph.class);
        AiManagerDailyBriefResponse brief = briefWith(reviewCard());
        when(briefs.getOrRefresh(TENANT, false)).thenReturn(brief);
        PosAssistantGraphService service = new PosAssistantGraphService(
                graph, null, memory, null, null, new AiAttentionAdviceService(briefs));

        String question = "Inventory data needs review. Inventory coverage or freshness is below the verified threshold. "
                + "What should I do next, and what in my store data supports that?";
        PosAssistantGraphService.AssistantResult result = service.ask(
                question, "attention-thread", TENANT, "assistant", "en", "standard", " inventory-coverage ");

        assertEquals("55:7:attention-thread", result.threadId());
        assertEquals("brief_attention", result.intent());
        assertEquals("manager_brief_attention", result.fastPathId());
        assertEquals("orithos_daily_brief", result.dataSource());
        assertEquals("current_authenticated_store", result.storeScope());
        assertEquals("Australia/Melbourne", result.reportTimeZone());
        assertEquals("2026-12-27", result.reportPeriodFrom());
        assertEquals("2026-12-27", result.reportPeriodTo());
        assertEquals("incomplete", result.reportDataStatus());
        assertFalse(result.llmFallback());
        assertEquals("inventory-coverage", result.slots().get("attentionCardId"));
        assertEquals("INVENTORY_DATA_QUALITY", result.slots().get("attentionType"));
        assertTrue(result.answer().contains("99.83%"));
        assertTrue(result.answer().contains("10,858 of 10,876"));
        assertTrue(result.answer().contains("8 invalid snapshots"));
        assertFalse(result.answer().contains("Please provide the exact product name or barcode"));
        assertTrue(result.answer().contains("I have not changed any stock, prices or orders."));

        verify(briefs).getOrRefresh(TENANT, false);
        verify(memory).append("55:7:attention-thread", question, "brief_attention", result.answer(), result.slots());
        verify(memory).saveLastSlots("55:7:attention-thread", "brief_attention", result.slots());
        verifyNoInteractions(graph);
    }

    @Test
    void localizesTheGroundedAnswerAndDoesNotCallAModel() {
        AiManagerDailyBriefService briefs = mock(AiManagerDailyBriefService.class);
        AiConversationMemory memory = mock(AiConversationMemory.class);
        when(briefs.getOrRefresh(TENANT, false)).thenReturn(briefWith(reviewCard()));
        PosAssistantGraphService service = new PosAssistantGraphService(
                null, null, memory, null, null, new AiAttentionAdviceService(briefs));

        PosAssistantGraphService.AssistantResult result = service.ask(
                "Inventory data needs review. What should I do next?", null, TENANT, "assistant", "zh", "standard",
                "inventory-coverage");

        assertTrue(result.answer().contains("库存数据需要核对"));
        assertTrue(result.answer().contains("99.83%"));
        assertTrue(result.answer().contains("26 小时"));
        assertFalse(result.llmFallback());
        assertTrue(result.threadId().startsWith("55:7:"));
        verify(memory).append(eq(result.threadId()), any(), eq("brief_attention"), eq(result.answer()), eq(result.slots()));
    }

    @Test
    void refusesToInventAnAnswerWhenTheCardIsNoLongerInTheTenantsBrief() {
        AiManagerDailyBriefService briefs = mock(AiManagerDailyBriefService.class);
        AiConversationMemory memory = mock(AiConversationMemory.class);
        CompiledGraph graph = mock(CompiledGraph.class);
        when(briefs.getOrRefresh(TENANT, false)).thenReturn(briefWith());
        PosAssistantGraphService service = new PosAssistantGraphService(
                graph, null, memory, null, null, new AiAttentionAdviceService(briefs));

        PosAssistantGraphService.AssistantResult result = service.ask(
                "What should I do next?", "missing-thread", TENANT, "assistant", "en", "standard", "removed-card");

        assertEquals("brief_attention_unavailable", result.intent());
        assertEquals("no_data", result.reportDataStatus());
        assertTrue(result.answer().contains("couldn't find that item in today's daily brief"));
        assertTrue(result.answer().contains("I have not changed any data."));
        assertTrue(result.slots().containsKey("attentionCardId"));
        verify(memory).append(eq(result.threadId()), any(), eq("brief_attention_unavailable"), eq(result.answer()), eq(result.slots()));
        verify(memory, never()).saveLastSlots(any(), any(), any());
        verifyNoInteractions(graph);
    }

    @Test
    void lookupAlwaysUsesTheAuthenticatedTenantAndRejectsBlankIds() {
        AiManagerDailyBriefService briefs = mock(AiManagerDailyBriefService.class);
        AiConversationMemory memory = mock(AiConversationMemory.class);
        CompiledGraph graph = mock(CompiledGraph.class);
        AiAttentionAdviceService advice = new AiAttentionAdviceService(briefs);
        PosAssistantGraphService service = new PosAssistantGraphService(graph, null, memory, null, null, advice);
        when(briefs.getOrRefresh(TENANT, false)).thenReturn(briefWith(reviewCard()));

        assertTrue(advice.lookup(TENANT, "   ").isEmpty());
        assertTrue(advice.lookup(TENANT, "x".repeat(161)).isEmpty());
        assertTrue(advice.lookup(null, "inventory-coverage").isEmpty());
        assertEquals("inventory-coverage", advice.lookup(TENANT, "inventory-coverage").orElseThrow().card().id());
        verify(briefs).getOrRefresh(TENANT, false);
        verify(briefs, never()).getOrRefresh(null, false);
    }

    private static AiManagerDailyBriefResponse.Card reviewCard() {
        return new AiManagerDailyBriefResponse.Card(
                "inventory-coverage", "INVENTORY_DATA_QUALITY", 0,
                "Inventory data needs review", "库存数据需要核对",
                "Inventory coverage or freshness is below the verified threshold.", "库存覆盖率或时效未达到已验证标准。",
                null, null,
                Map.of("status", "REVIEW", "expectedProducts", 10876, "capturedProducts", 10858,
                        "coverage", 0.998344979771975d, "gapDays", 0),
                "/stock/replenishment", "Review inventory data", "核对库存数据", true);
    }

    private static AiManagerDailyBriefResponse briefWith(AiManagerDailyBriefResponse.Card... cards) {
        return new AiManagerDailyBriefResponse(
                110L, LocalDate.of(2026, 12, 27), "Australia/Melbourne", Instant.parse("2026-12-26T13:00:44.532966Z"),
                new AiManagerDailyBriefResponse.DataQuality("REVIEW", 10876, 10858, 0.998344979771975d, 32, 0, 8),
                1, "USED", "30 items need review.", "30 项需要核对。", List.of(cards), Instant.parse("2026-12-26T13:05:00Z"));
    }
}
