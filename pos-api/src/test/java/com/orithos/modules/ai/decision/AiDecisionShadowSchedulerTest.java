package com.orithos.modules.ai.decision;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.pricing.NativePriceSuggestionService;
import com.orithos.modules.ai.pricing.PriceReviewBrief;
import com.orithos.modules.ai.pricing.PriceSuggestionPage;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.replenishment.ReplenishmentPlan;
import com.orithos.modules.ai.replenishment.ReplenishmentWorkspaceService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiDecisionShadowSchedulerTest {
    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void dailyRunWritesBlockedAuditSnapshotsWhenDataGatesFail() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BusinessTimezoneService timezones = mock(BusinessTimezoneService.class);
        ReplenishmentWorkspaceService replenishment = mock(ReplenishmentWorkspaceService.class);
        NativePriceSuggestionService pricing = mock(NativePriceSuggestionService.class);
        AiDecisionRepository repository = mock(AiDecisionRepository.class);
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("vendor_id")).thenReturn(55L);
        when(rs.getLong("outlet_id")).thenReturn(87L);
        when(jdbc.query(anyString(), any(RowMapper.class))).thenAnswer(call -> {
            RowMapper mapper = call.getArgument(1);
            return List.of(mapper.mapRow(rs, 0));
        });
        when(jdbc.queryForObject(contains("generate_series"), eq(Integer.class), any(), eq(180), any(), eq(87L)))
                .thenReturn(7);
        when(jdbc.queryForMap(contains("FROM purchase_order order_row"), eq(87L)))
                .thenReturn(Map.of("received_count", 10L, "valid_count", 9L));
        when(jdbc.queryForMap(contains("cost_tax_issue_count"), eq(87L)))
                .thenReturn(Map.of("active_count", 100L, "cost_tax_issue_count", 20L));
        when(timezones.zoneForVendor(55L)).thenReturn(ZoneId.of("Australia/Melbourne"));
        when(replenishment.replenishmentSnapshot(any(TenantContext.class))).thenReturn(new ReplenishmentPlan(
                21, 4, List.of(), "DATA_INCOMPLETE", List.of("stock incomplete"), Instant.now()));
        PriceSuggestionPage page = new PriceSuggestionPage(0.3, List.of(), 120, 1, 80,
                "2026-12-22T15:00:00Z", "margin-review-v6");
        when(pricing.detailedReview(any(TenantContext.class))).thenReturn(
                new NativePriceSuggestionService.DetailedReview(new PriceReviewBrief(0.3, List.of(), 80), page));
        when(repository.insertShadow(any(TenantContext.class), anyString(), any(Instant.class), anyString(),
                anyString(), any(), any(), any())).thenReturn(UUID.randomUUID());

        AiDecisionShadowScheduler scheduler = new AiDecisionShadowScheduler(jdbc, timezones,
                replenishment, pricing, repository, true, 180, 0.8, 10, false);

        scheduler.generateDailyShadowSnapshots();

        ArgumentCaptor<String> storeQuery = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(storeQuery.capture(), any(RowMapper.class));
        assertTrue(storeQuery.getValue().contains("m.outlet_id = o.id::text"));

        verify(repository).insertShadow(any(TenantContext.class), eq("REPLENISHMENT"), any(Instant.class),
                eq("shadow-replenishment-v1"), eq("BLOCKED"), any(), any(), any());
        verify(repository).insertShadow(any(TenantContext.class), eq("PRICING"), any(Instant.class),
                eq("shadow-pricing-v1"), eq("BLOCKED"), any(), any(), any());
        verify(jdbc).queryForObject(contains("generate_series"), eq(Integer.class), any(), eq(180), any(), eq(87L));
        ArgumentCaptor<String> leadTimeQuery = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).queryForMap(leadTimeQuery.capture(), eq(87L));
        assertTrue(leadTimeQuery.getAllValues().stream()
                .anyMatch(query -> query.contains("COUNT(receipt.id) FILTER (WHERE receipt.received_at IS NOT NULL)")));

        ArgumentCaptor<Object> decisions = ArgumentCaptor.forClass(Object.class);
        verify(repository, times(2)).insertShadow(any(TenantContext.class), anyString(), any(Instant.class),
                anyString(), eq("BLOCKED"), any(LocalDate.class), any(), decisions.capture());
        for (Object decision : decisions.getAllValues()) {
            Map<?, ?> value = (Map<?, ?>) decision;
            org.junit.jupiter.api.Assertions.assertEquals(true, value.get("candidateCountSuppressed"));
            org.junit.jupiter.api.Assertions.assertFalse(value.get("candidateCountSuppressed") instanceof Number);
            org.junit.jupiter.api.Assertions.assertTrue(((List<?>) value.get("reasonCodes"))
                    .contains("LOW_PURCHASE_LEAD_TIME_COVERAGE"));
        }

        ArgumentCaptor<Map> qualitySnapshots = ArgumentCaptor.forClass(Map.class);
        verify(repository, times(2)).insertShadow(any(TenantContext.class), anyString(), any(Instant.class),
                anyString(), anyString(), any(LocalDate.class), qualitySnapshots.capture(), any());
        for (Map<?, ?> quality : qualitySnapshots.getAllValues()) {
            org.junit.jupiter.api.Assertions.assertEquals(10, quality.get("minimumValidLeadTimeSamples"));
            org.junit.jupiter.api.Assertions.assertEquals(9, quality.get("validSentToReceiptDurations"));
            org.junit.jupiter.api.Assertions.assertEquals(0.9, quality.get("validLeadTimeCoverage"));
            org.junit.jupiter.api.Assertions.assertEquals("purchase_receipt rows with received_at",
                    quality.get("leadTimeCoverageDenominator"));
        }

        ArgumentCaptor<Object> pricingDecision = ArgumentCaptor.forClass(Object.class);
        verify(repository).insertShadow(any(TenantContext.class), eq("PRICING"),
                eq(Instant.parse(page.generatedAt())), eq("shadow-pricing-v1"), eq("BLOCKED"),
                any(LocalDate.class), any(), pricingDecision.capture());
        Map<?, ?> decisionMap = (Map<?, ?>) pricingDecision.getValue();
        org.junit.jupiter.api.Assertions.assertEquals("BLOCKED", decisionMap.get("mode"));
        org.junit.jupiter.api.Assertions.assertEquals(page, decisionMap.get("review"));
        org.junit.jupiter.api.Assertions.assertEquals(0, decisionMap.get("itemsEvaluated"));
        org.junit.jupiter.api.Assertions.assertEquals(120L, decisionMap.get("catalogTotal"));
        org.junit.jupiter.api.Assertions.assertEquals(
                Map.of("status", "NATIVE_LEDGER", "version", "margin-review-v6"), decisionMap.get("engine"));
        verify(pricing, org.mockito.Mockito.never()).review(any(TenantContext.class));
    }
}
