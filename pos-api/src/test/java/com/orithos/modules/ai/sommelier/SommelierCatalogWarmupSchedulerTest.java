package com.orithos.modules.ai.sommelier;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Arrays;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SommelierCatalogWarmupSchedulerTest {

    @Test
    void warmsEveryActiveOutletAndContinuesAfterOneFails() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SommelierCatalogService catalog = mock(SommelierCatalogService.class);
        when(jdbc.queryForList(anyString(), eq(Long.class))).thenReturn(List.of(87L, 55L));
        when(catalog.listWines(87L)).thenThrow(new IllegalStateException("catalogue unavailable"));
        when(catalog.listWines(55L)).thenReturn(List.of());

        new SommelierCatalogWarmupScheduler(jdbc, catalog, true).warmActiveOutlets();

        verify(catalog).listWines(87L);
        verify(catalog).listWines(55L);
    }

    @Test
    void disabledSchedulerDoesNotQueryOrWarm() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SommelierCatalogService catalog = mock(SommelierCatalogService.class);

        new SommelierCatalogWarmupScheduler(jdbc, catalog, false).warmActiveOutlets();

        verifyNoInteractions(jdbc, catalog);
    }

    @Test
    void outletLookupFailureDoesNotPropagate() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SommelierCatalogService catalog = mock(SommelierCatalogService.class);
        when(jdbc.queryForList(anyString(), eq(Long.class))).thenThrow(new IllegalStateException("db down"));

        new SommelierCatalogWarmupScheduler(jdbc, catalog, true).warmActiveOutlets();

        verifyNoInteractions(catalog);
    }

    @Test
    void skipsInvalidOutletIds() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SommelierCatalogService catalog = mock(SommelierCatalogService.class);
        when(jdbc.queryForList(anyString(), eq(Long.class))).thenReturn(Arrays.asList(null, 0L, 5L, null));
        when(catalog.listWines(5L)).thenReturn(List.of());

        new SommelierCatalogWarmupScheduler(jdbc, catalog, true).warmActiveOutlets();

        verify(catalog).listWines(5L);
        verify(catalog, never()).listWines((Long) null);
        verify(catalog, never()).listWines(0L);
    }
}
