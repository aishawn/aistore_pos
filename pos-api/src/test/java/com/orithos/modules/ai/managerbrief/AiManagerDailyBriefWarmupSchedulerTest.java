package com.orithos.modules.ai.managerbrief;

import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AiManagerDailyBriefWarmupSchedulerTest {

    @SuppressWarnings("unchecked")
    @Test
    void warmsEveryActiveOutletWithASystemAdminContext() {
        var jdbc = mock(JdbcTemplate.class);
        var briefs = mock(AiManagerDailyBriefService.class);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<AiManagerDailyBriefWarmupScheduler.Store>>any()))
                .thenReturn(List.of(new AiManagerDailyBriefWarmupScheduler.Store(1L, 1L, 1L),
                        new AiManagerDailyBriefWarmupScheduler.Store(55L, 87L, 76L)));
        when(briefs.warm(any())).thenReturn(true);

        new AiManagerDailyBriefWarmupScheduler(jdbc, briefs, true, true).warmTodayBriefs();

        var captor = ArgumentCaptor.forClass(TenantContext.class);
        verify(briefs, times(2)).warm(captor.capture());
        var tenants = captor.getAllValues();
        assertEquals(1L, tenants.get(0).vendorId());
        assertEquals(1L, tenants.get(0).currentOutletId().longValue());
        assertEquals(55L, tenants.get(1).vendorId());
        assertEquals(87L, tenants.get(1).currentOutletId().longValue());
        assertEquals(1L, tenants.get(0).userId());
        assertEquals(76L, tenants.get(1).userId());
        assertEquals(Set.of("ROLE_ADMIN"), tenants.get(0).authorities());
    }

    @SuppressWarnings("unchecked")
    @Test
    void keepsWarmingOtherOutletsWhenOneGenerationFails() {
        var jdbc = mock(JdbcTemplate.class);
        var briefs = mock(AiManagerDailyBriefService.class);
        org.mockito.Mockito.doReturn(List.of(new AiManagerDailyBriefWarmupScheduler.Store(1L, 1L, 1L),
                new AiManagerDailyBriefWarmupScheduler.Store(55L, 87L, 76L)))
                .when(jdbc).query(anyString(),
                        org.mockito.ArgumentMatchers.<RowMapper<AiManagerDailyBriefWarmupScheduler.Store>>any());
        when(briefs.warm(any())).thenThrow(new RuntimeException("provider unavailable")).thenReturn(true);

        new AiManagerDailyBriefWarmupScheduler(jdbc, briefs, true, true).warmTodayBriefs();

        verify(briefs, times(2)).warm(any());
    }

    @Test
    void doesNothingWhenWarmupOrAiIsDisabled() {
        var jdbc = mock(JdbcTemplate.class);
        var briefs = mock(AiManagerDailyBriefService.class);

        new AiManagerDailyBriefWarmupScheduler(jdbc, briefs, false, true).warmTodayBriefs();
        new AiManagerDailyBriefWarmupScheduler(jdbc, briefs, true, false).warmTodayBriefs();

        verifyNoInteractions(jdbc, briefs);
    }

    @SuppressWarnings("unchecked")
    @Test
    void skipsOutletsWithoutAnActiveAdminUser() {
        var jdbc = mock(JdbcTemplate.class);
        var briefs = mock(AiManagerDailyBriefService.class);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<AiManagerDailyBriefWarmupScheduler.Store>>any()))
                .thenReturn(List.of(new AiManagerDailyBriefWarmupScheduler.Store(55L, 87L, null)));

        new AiManagerDailyBriefWarmupScheduler(jdbc, briefs, true, true).warmTodayBriefs();

        verifyNoInteractions(briefs);
    }
}
