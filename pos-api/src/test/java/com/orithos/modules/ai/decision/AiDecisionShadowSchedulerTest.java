package com.orithos.modules.ai.decision;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.pricing.NativePriceSuggestionService;
import com.orithos.modules.ai.pricing.PriceReviewBrief;
import com.orithos.modules.ai.report.TenantContext;
import com.orithos.modules.ai.replenishment.NativeReplenishmentService;
import com.orithos.modules.ai.replenishment.ReplenishmentPlan;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiDecisionShadowSchedulerTest {
    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void dailyRunWritesBlockedAuditSnapshotsWhenDataGatesFail() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BusinessTimezoneService timezones = mock(BusinessTimezoneService.class);
        NativeReplenishmentService replenishment = mock(NativeReplenishmentService.class);
        NativePriceSuggestionService pricing = mock(NativePriceSuggestionService.class);
        AiDecisionRepository repository = mock(AiDecisionRepository.class);
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("vendor_id")).thenReturn(55L);
        when(rs.getLong("outlet_id")).thenReturn(87L);
        when(jdbc.query(anyString(), any(RowMapper.class))).thenAnswer(call -> {
            RowMapper mapper = call.getArgument(1);
            return List.of(mapper.mapRow(rs, 0));
        });
        when(jdbc.queryForObject(contains("COUNT(DISTINCT business_date)"), eq(Integer.class), eq(87L)))
                .thenReturn(7);
        when(jdbc.queryForMap(contains("received_at IS NOT NULL"), eq(87L)))
                .thenReturn(Map.of("received_count", 100L, "valid_count", 2L));
        when(jdbc.queryForMap(contains("cost_tax_issue_count"), eq(87L)))
                .thenReturn(Map.of("active_count", 100L, "cost_tax_issue_count", 20L));
        when(timezones.zoneForVendor(55L)).thenReturn(ZoneId.of("Australia/Melbourne"));
        when(replenishment.plan(any(TenantContext.class))).thenReturn(new ReplenishmentPlan(
                21, 4, List.of(), "DATA_INCOMPLETE", List.of("stock incomplete"), Instant.now()));
        when(pricing.review(any(TenantContext.class))).thenReturn(new PriceReviewBrief(0.3, List.of(), 80));
        when(repository.insertShadow(any(TenantContext.class), anyString(), any(Instant.class), anyString(),
                anyString(), any(), any(), any())).thenReturn(UUID.randomUUID());

        AiDecisionShadowScheduler scheduler = new AiDecisionShadowScheduler(jdbc, timezones,
                replenishment, pricing, repository, true, 180, 0.8, false);

        scheduler.generateDailyShadowSnapshots();

        verify(repository).insertShadow(any(TenantContext.class), eq("REPLENISHMENT"), any(Instant.class),
                eq("shadow-replenishment-v1"), eq("BLOCKED"), any(), any(), any());
        verify(repository).insertShadow(any(TenantContext.class), eq("PRICING"), any(Instant.class),
                eq("shadow-pricing-v1"), eq("BLOCKED"), any(), any(), any());
    }
}
