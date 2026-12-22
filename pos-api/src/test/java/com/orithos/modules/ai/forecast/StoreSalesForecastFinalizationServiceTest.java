package com.orithos.modules.ai.forecast;

import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StoreSalesForecastFinalizationServiceTest {
    private static final long VENDOR = 42L;
    private static final long OUTLET = 3L;
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 23);
    private static final TenantContext TENANT = new TenantContext(VENDOR, 7L, OUTLET, List.of(OUTLET), Set.of());

    private final StoreSalesForecastService forecasts = mock(StoreSalesForecastService.class);
    private final StoreSalesForecastPublicationRepository publications =
            mock(StoreSalesForecastPublicationRepository.class);
    private final BusinessTimezoneService zones = mock(BusinessTimezoneService.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    private StoreSalesForecastFinalizationService service() {
        when(zones.today(VENDOR)).thenReturn(TODAY);
        return new StoreSalesForecastFinalizationService(forecasts, publications, zones, jdbc);
    }

    @Test
    void existingDailyFinalIsReusedWithoutRecomputingOrWriting() {
        var week = stored(7, 2);
        var fourWeeks = stored(28, 2);
        when(publications.current(VENDOR, OUTLET, 7, TODAY)).thenReturn(Optional.of(week));
        when(publications.current(VENDOR, OUTLET, 28, TODAY)).thenReturn(Optional.of(fourWeeks));

        var result = service().finalizeDaily(TENANT, "MANUAL_INITIAL", "user:7", false);

        assertEquals(List.of("EXISTING", "EXISTING"), result.stream().map(r -> r.outcome()).toList());
        assertEquals(2, result.getFirst().publication().revision());
        verify(forecasts, never()).computeBundle(any(), anyInt());
        verify(publications, never()).publish(anyLong(), anyLong(), anyInt(), any(), any(), any(), any(), anyBoolean());
        verify(forecasts, never()).persistSnapshot(any(), any(), anyInt());
    }

    @Test
    void publishesOnlyTheTwoOfficialHorizonsAndArchivesCreatedRevisions() {
        when(publications.current(anyLong(), anyLong(), anyInt(), any())).thenReturn(Optional.empty());
        var week = bundle(7);
        var fourWeeks = bundle(28);
        var storedWeek = stored(7, 1);
        var storedFourWeeks = stored(28, 1);
        when(forecasts.computeBundle(TENANT, 7)).thenReturn(week);
        when(forecasts.computeBundle(TENANT, 28)).thenReturn(fourWeeks);
        when(publications.publish(eq(VENDOR), eq(OUTLET), eq(7), eq(TODAY), any(), eq("MANUAL_INITIAL"),
                eq("user:7"), eq(false))).thenReturn(storedWeek);
        when(publications.publish(eq(VENDOR), eq(OUTLET), eq(28), eq(TODAY), any(), eq("MANUAL_INITIAL"),
                eq("user:7"), eq(false))).thenReturn(storedFourWeeks);

        var result = service().finalizeDaily(TENANT, "MANUAL_INITIAL", "user:7", false);

        assertEquals(List.of(7, 28), result.stream().map(r -> r.horizonDays()).toList());
        assertEquals(List.of("CREATED", "CREATED"), result.stream().map(r -> r.outcome()).toList());
        verify(publications, times(2)).publish(eq(VENDOR), eq(OUTLET), anyInt(), eq(TODAY), any(),
                eq("MANUAL_INITIAL"), eq("user:7"), eq(false));
        verify(forecasts, times(2)).persistSnapshot(eq(TENANT), any(), eq(1000));
    }

    @Test
    void forcedRepublicationIsAnExplicitNewRevision() {
        var oldWeek = stored(7, 1);
        var oldFourWeeks = stored(28, 1);
        var newWeek = stored(7, 2);
        var newFourWeeks = stored(28, 2);
        var week = bundle(7);
        var fourWeeks = bundle(28);
        when(publications.current(VENDOR, OUTLET, 7, TODAY)).thenReturn(Optional.of(oldWeek));
        when(publications.current(VENDOR, OUTLET, 28, TODAY)).thenReturn(Optional.of(oldFourWeeks));
        when(forecasts.computeBundle(TENANT, 7)).thenReturn(week);
        when(forecasts.computeBundle(TENANT, 28)).thenReturn(fourWeeks);
        when(publications.publish(eq(VENDOR), eq(OUTLET), eq(7), eq(TODAY), any(), eq("MANUAL_REVISION"),
                eq("user:7"), eq(true))).thenReturn(newWeek);
        when(publications.publish(eq(VENDOR), eq(OUTLET), eq(28), eq(TODAY), any(), eq("MANUAL_REVISION"),
                eq("user:7"), eq(true))).thenReturn(newFourWeeks);

        var result = service().finalizeDaily(TENANT, "MANUAL_REVISION", "user:7", true);

        assertEquals(List.of("CREATED", "CREATED"), result.stream().map(r -> r.outcome()).toList());
        assertEquals(2, result.getFirst().publication().revision());
        assertTrue(result.getFirst().publication().finalized());
        verify(publications, times(2)).publish(eq(VENDOR), eq(OUTLET), anyInt(), eq(TODAY), any(),
                eq("MANUAL_REVISION"), eq("user:7"), eq(true));
    }

    @Test
    void insufficientHistoryIsNeverPublishedAsFinal() {
        when(publications.current(anyLong(), anyLong(), anyInt(), any())).thenReturn(Optional.empty());
        StoreSalesForecastDtos.Response invalid = mock(StoreSalesForecastDtos.Response.class);
        when(invalid.status()).thenReturn("INSUFFICIENT_HISTORY");
        when(forecasts.computeBundle(eq(TENANT), anyInt()))
                .thenAnswer(invocation -> new StoreSalesForecastService.ForecastBundle(
                        invalid, Map.of(), Map.of()));

        var result = service().finalizeDaily(TENANT, "DAILY_SCHEDULE", "system:daily-schedule", false);

        assertEquals(List.of("SKIPPED_INSUFFICIENT_HISTORY", "SKIPPED_INSUFFICIENT_HISTORY"),
                result.stream().map(r -> r.outcome()).toList());
        assertFalse(result.stream().anyMatch(r -> r.publication() != null));
    }

    private static StoreSalesForecastService.ForecastBundle bundle(int horizon) {
        StoreSalesForecastDtos.Response response = mock(StoreSalesForecastDtos.Response.class);
        when(response.status()).thenReturn("VALID");
        when(response.horizonDays()).thenReturn(horizon);
        when(response.historyDaysUsed()).thenReturn(1000);
        return new StoreSalesForecastService.ForecastBundle(response, Map.of(), Map.of());
    }

    private static StoreSalesForecastPublicationRepository.StoredForecast stored(int horizon, int revision) {
        StoreSalesForecastDtos.Response response = mock(StoreSalesForecastDtos.Response.class);
        when(response.status()).thenReturn("VALID");
        when(response.horizonDays()).thenReturn(horizon);
        when(response.historyDaysUsed()).thenReturn(1000);
        StoreSalesForecastDtos.Publication publication = new StoreSalesForecastDtos.Publication(
                true, TODAY, revision, Instant.parse("2026-12-22T20:15:00Z"),
                revision > 1 ? "MANUAL_REVISION" : "MANUAL_INITIAL");
        when(response.publication()).thenReturn(publication);
        return new StoreSalesForecastPublicationRepository.StoredForecast(
                new StoreSalesForecastService.ForecastBundle(response, Map.of(), Map.of()));
    }
}
