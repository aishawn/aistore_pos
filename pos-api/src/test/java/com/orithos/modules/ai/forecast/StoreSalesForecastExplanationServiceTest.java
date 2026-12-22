package com.orithos.modules.ai.forecast;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.gateway.AiCompletion;
import com.orithos.modules.ai.gateway.AiGateway;
import com.orithos.modules.ai.gateway.AiTask;
import com.orithos.modules.ai.report.TenantContext;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StoreSalesForecastExplanationServiceTest {
    private static final LocalDate THROUGH = LocalDate.of(2026, 12, 21);
    private static final TenantContext TENANT = new TenantContext(55L, 9L, 87L, List.of(87L), Set.of());

    @Test
    void groundedLlmNarrativeIsReturnedAndAnIdenticalExplanationIsCached() {
        var forecasts = mock(StoreSalesForecastService.class);
        var gateway = mock(AiGateway.class);
        var bundle = bundle(false);
        when(forecasts.forecastForExplanation(TENANT, 7)).thenReturn(bundle);
        when(gateway.completeStructured(any(), eq(AiTask.EXPLANATION),
                eq(StoreSalesForecastExplanationService.PROMPT), anyString(),
                eq(StoreSalesForecastExplanationDtos.Explanation.class)))
                .thenReturn(completion(goodExplanation()));
        var service = new StoreSalesForecastExplanationService(forecasts, gateway, new ObjectMapper());

        var first = service.explain(TENANT, 7, null);
        var second = service.explain(TENANT, 7, null);

        assertEquals("LLM_GENERATED", first.source());
        assertEquals("HORIZON", first.scope());
        assertFalse(first.cached());
        assertTrue(second.cached());
        assertNotNull(first.explanation());
        assertEquals("Store-weekly momentum and the calendar shape", first.explanation().headline());
        assertEquals(4, first.explanation().drivers().size());
        assertTrue(first.evidence().size() >= 6);
        assertTrue(first.evidence().stream().anyMatch(e -> e.label().equals("Christmas Eve retail event")));
        assertTrue(first.evidence().stream().anyMatch(e -> e.value().contains("$29,437.38")));
        for (var driver : first.explanation().drivers()) {
            assertFalse(driver.evidenceIds().isEmpty());
            for (String id : driver.evidenceIds()) {
                assertTrue(first.evidence().stream().anyMatch(e -> e.id().equals(id)));
            }
        }
        assertTrue(first.disclaimer().contains("not model inputs"));
        verify(gateway, times(1)).completeStructured(any(), eq(AiTask.EXPLANATION),
                eq(StoreSalesForecastExplanationService.PROMPT), anyString(),
                eq(StoreSalesForecastExplanationDtos.Explanation.class));
    }

    @Test
    void numericHallucinationIsRejectedWithoutLosingVerifiedEvidence() {
        var forecasts = mock(StoreSalesForecastService.class);
        var gateway = mock(AiGateway.class);
        when(forecasts.forecastForExplanation(TENANT, 7)).thenReturn(bundle(false));
        var bad = goodExplanation();
        bad = new StoreSalesForecastExplanationDtos.Explanation(bad.headline(),
                "The forecast should gain 987654% according to the seasonal evidence.", bad.drivers());
        when(gateway.completeStructured(any(), eq(AiTask.EXPLANATION),
                eq(StoreSalesForecastExplanationService.PROMPT), anyString(),
                eq(StoreSalesForecastExplanationDtos.Explanation.class))).thenReturn(completion(bad));
        var service = new StoreSalesForecastExplanationService(forecasts, gateway, new ObjectMapper());

        var response = service.explain(TENANT, 7, null);

        assertEquals("EVIDENCE_ONLY", response.source());
        assertNull(response.explanation());
        assertEquals(7, response.evidence().size());
        assertEquals("Median forecast", response.evidence().getFirst().label());
        assertTrue(response.evidence().getFirst().value().contains("$29,437.38"));
    }

    @Test
    void aNumberCopiedExactlyFromVerifiedEvidenceIsAllowed() {
        var forecasts = mock(StoreSalesForecastService.class);
        var gateway = mock(AiGateway.class);
        when(forecasts.forecastForExplanation(TENANT, 7)).thenReturn(bundle(false));
        var grounded = goodExplanation();
        grounded = new StoreSalesForecastExplanationDtos.Explanation(
                grounded.headline() + " towards $29,437",
                grounded.summary(), grounded.drivers());
        when(gateway.completeStructured(any(), eq(AiTask.EXPLANATION),
                eq(StoreSalesForecastExplanationService.PROMPT), anyString(),
                eq(StoreSalesForecastExplanationDtos.Explanation.class))).thenReturn(completion(grounded));
        var service = new StoreSalesForecastExplanationService(forecasts, gateway, new ObjectMapper());

        var response = service.explain(TENANT, 7, null);

        assertEquals("LLM_GENERATED", response.source());
        assertTrue(response.explanation().headline().contains("$29,437"));
    }

    @Test
    void unsupportedWeatherClaimAndUnknownEvidenceIdAreRejected() {
        var forecasts = mock(StoreSalesForecastService.class);
        var gateway = mock(AiGateway.class);
        when(forecasts.forecastForExplanation(TENANT, 7)).thenReturn(bundle(false));
        var bad = goodExplanation();
        bad = new StoreSalesForecastExplanationDtos.Explanation("Weather lifts demand",
                bad.summary(), List.of(new StoreSalesForecastExplanationDtos.Driver(
                "Weather", "Hot weather should lift demand.", List.of("e1", "e2")),
                new StoreSalesForecastExplanationDtos.Driver("Season", "The seasonal shape is supportive.",
                        List.of("e5"))));
        when(gateway.completeStructured(any(), eq(AiTask.EXPLANATION),
                eq(StoreSalesForecastExplanationService.PROMPT), anyString(),
                eq(StoreSalesForecastExplanationDtos.Explanation.class))).thenReturn(completion(bad));
        var service = new StoreSalesForecastExplanationService(forecasts, gateway, new ObjectMapper());

        assertEquals("EVIDENCE_ONLY", service.explain(TENANT, 7, null).source());

        var unknownId = goodExplanation();
        unknownId = new StoreSalesForecastExplanationDtos.Explanation(unknownId.headline(), unknownId.summary(),
                List.of(new StoreSalesForecastExplanationDtos.Driver("Momentum", "Recently stronger trading.",
                        List.of("e99")), new StoreSalesForecastExplanationDtos.Driver("Weekday", "Usual weekly pattern.",
                        List.of("e2"))));
        when(gateway.completeStructured(any(), eq(AiTask.EXPLANATION),
                eq(StoreSalesForecastExplanationService.PROMPT), anyString(),
                eq(StoreSalesForecastExplanationDtos.Explanation.class))).thenReturn(completion(unknownId));
        assertEquals("EVIDENCE_ONLY", service.explain(TENANT, 7, null).source());
    }

    @Test
    void providerFailureFallsBackToTheSameServerEvidence() {
        var forecasts = mock(StoreSalesForecastService.class);
        var gateway = mock(AiGateway.class);
        when(forecasts.forecastForExplanation(TENANT, 7)).thenReturn(bundle(false));
        when(gateway.completeStructured(any(), eq(AiTask.EXPLANATION),
                eq(StoreSalesForecastExplanationService.PROMPT), anyString(),
                eq(StoreSalesForecastExplanationDtos.Explanation.class)))
                .thenThrow(new IllegalStateException("AI gateway is disabled"));
        var service = new StoreSalesForecastExplanationService(forecasts, gateway, new ObjectMapper());

        var response = service.explain(TENANT, 7, null);

        assertEquals("EVIDENCE_ONLY", response.source());
        assertNull(response.explanation());
        assertFalse(response.cached());
        assertFalse(response.evidence().isEmpty());
    }

    @Test
    void clickedChristmasEveShowsHistoricalEveSalesAndItsModelledTerm() {
        var forecasts = mock(StoreSalesForecastService.class);
        var gateway = mock(AiGateway.class);
        when(forecasts.forecastForExplanation(TENANT, 7)).thenReturn(bundle(false));
        when(gateway.completeStructured(any(), eq(AiTask.EXPLANATION),
                eq(StoreSalesForecastExplanationService.PROMPT), anyString(),
                eq(StoreSalesForecastExplanationDtos.Explanation.class)))
                .thenThrow(new IllegalStateException("provider unavailable"));
        var service = new StoreSalesForecastExplanationService(forecasts, gateway, new ObjectMapper());

        var response = service.explain(TENANT, 7, LocalDate.of(2026, 12, 24));

        assertEquals("DAY", response.scope());
        assertEquals(LocalDate.of(2026, 12, 24), response.forecastDate());
        var eve = response.evidence().stream().filter(e -> e.label().equals("Christmas Eve retail event"))
                .findFirst().orElseThrow();
        assertTrue(eve.value().contains("explicitly modelled"));
        assertTrue(eve.context().contains("24 Dec 2024 $10,000.00"));
        assertTrue(eve.context().contains("24 Dec 2025 $10,000.00"));
        assertTrue(response.evidence().stream().anyMatch(e -> e.label().equals("Recent same-weekday sales")));
    }

    @Test
    void closedDayIsAnExplicitZeroRuleAndNeverCallsTheModel() {
        var forecasts = mock(StoreSalesForecastService.class);
        var gateway = mock(AiGateway.class);
        when(forecasts.forecastForExplanation(TENANT, 7)).thenReturn(bundle(true));
        var service = new StoreSalesForecastExplanationService(forecasts, gateway, new ObjectMapper());

        var response = service.explain(TENANT, 7, LocalDate.of(2026, 12, 25));

        assertEquals("RULE_BASED", response.source());
        assertEquals("DAY", response.scope());
        assertFalse(response.cached());
        assertNotNull(response.explanation());
        assertEquals("Closed day: the forecast is zero", response.explanation().headline());
        assertEquals(1, response.evidence().size());
        assertEquals("Closed day", response.evidence().getFirst().label());
        assertTrue(response.evidence().getFirst().value().contains("$0.00"));
        verify(gateway, never()).completeStructured(any(), any(), any(), anyString(), any());
    }

    @Test
    void explanationRejectsADateOutsideItsDisplayedForecast() {
        var forecasts = mock(StoreSalesForecastService.class);
        var gateway = mock(AiGateway.class);
        when(forecasts.forecastForExplanation(TENANT, 7)).thenReturn(bundle(false));
        var service = new StoreSalesForecastExplanationService(forecasts, gateway, new ObjectMapper());

        assertThrows(BusinessException.class, () -> service.explain(TENANT, 7, LocalDate.of(2027, 1, 1)));
        verify(gateway, never()).completeStructured(any(), any(), any(), anyString(), any());
    }

    private static StoreSalesForecastExplanationDtos.Explanation goodExplanation() {
        return new StoreSalesForecastExplanationDtos.Explanation(
                "Store-weekly momentum and the calendar shape",
                "Recent trading gives the near-term level support, while the store's usual weekday pattern and the "
                        + "seasonal shape help explain the outlook. These are statistical patterns and the outcome is not guaranteed.",
                List.of(
                        new StoreSalesForecastExplanationDtos.Driver("Recent sales momentum",
                                "The latest completed week is stronger than the earlier comparison week, and recent "
                                        + "sales carry more weight in the forecast.", List.of("e3")),
                        new StoreSalesForecastExplanationDtos.Driver("Weekday shape",
                                "The model gives weight to the usual differences between weekdays at this store.",
                                List.of("e4", "e2")),
                        new StoreSalesForecastExplanationDtos.Driver("Seasonal and calendar pattern",
                                "The annual seasonal shape and the approaching Christmas Eve event are consistent "
                                        + "with a stronger late-year outlook.", List.of("e5", "e6")),
                        new StoreSalesForecastExplanationDtos.Driver("Reliability",
                                "Past rolling checks have been reasonably close but individual periods can differ.",
                                List.of("e7"))));
    }

    private static AiCompletion<StoreSalesForecastExplanationDtos.Explanation> completion(
            StoreSalesForecastExplanationDtos.Explanation value) {
        return new AiCompletion<>(value, "test", "test", 10, 20, Duration.ZERO, false);
    }

    private static StoreSalesForecastService.ForecastBundle bundle(boolean closedChristmas) {
        Map<LocalDate, StoreSalesForecastDtos.DailyHistory> history = new LinkedHashMap<>();
        for (LocalDate day = LocalDate.of(2024, 1, 1); !day.isAfter(THROUGH); day = day.plusDays(1)) {
            double value = 3000d + 140d * day.getDayOfWeek().getValue();
            if (day.getMonthValue() == 12 && day.getDayOfMonth() == 24) value = 10000d;
            history.put(day, new StoreSalesForecastDtos.DailyHistory(day, value, value / 5d));
        }
        List<StoreSalesForecastDtos.ForecastDay> days = new ArrayList<>();
        double total = 0d;
        double units = 0d;
        for (int offset = 0; offset < 7; offset++) {
            LocalDate day = THROUGH.plusDays(1L + offset);
            boolean closed = closedChristmas && day.equals(LocalDate.of(2026, 12, 25));
            double p50 = closed ? 0d : 4112.13d + offset * 31.07d;
            double u = closed ? 0d : 650d + offset * 4d;
            total += p50;
            units += u;
            days.add(new StoreSalesForecastDtos.ForecastDay(day, p50, closed ? 0d : p50 * 1.06d,
                    closed ? 0d : p50 * 1.11d, u, closed ? 0d : u * 1.1d, closed ? 0d : u * 1.16d, closed));
        }
        StoreSalesForecastDtos.ForecastTotals totals = new StoreSalesForecastDtos.ForecastTotals(
                new StoreSalesForecastDtos.MetricTotal(round(total), round(total * 1.05d), round(total * 1.10d)),
                new StoreSalesForecastDtos.MetricTotal(units, units * 1.05d, units * 1.1d));
        StoreSalesForecastDtos.Response response = new StoreSalesForecastDtos.Response(
                "VALID", StoreSalesSeasonalForecastEngine.MODEL, StoreSalesSeasonalForecastEngine.MODEL_VERSION,
                "test-source", "AUD", "Australia/Melbourne", Instant.parse("2026-12-22T09:00:00Z"),
                THROUGH, THROUGH.plusDays(1), THROUGH.plusDays(7), 7, history.size(), "VALID", "MEDIUM",
                history.values().stream().skip(history.size() - 56L).toList(),
                new StoreSalesForecastDtos.TodaySales(THROUGH.plusDays(1), 0d, 0d), days, List.of(), List.of(),
                totals, new StoreSalesForecastDtos.Backtest(88, 365, LocalDate.of(2025, 3, 23),
                LocalDate.of(2026, 11, 22), new StoreSalesForecastDtos.MetricBacktest(0.058187d, -0.000754d),
                new StoreSalesForecastDtos.MetricBacktest(0.06d, 0.01d)),
                noneComparisons(), List.of("test limitation"), StoreSalesForecastDtos.Publication.provisional());
        return new StoreSalesForecastService.ForecastBundle(response, history, Map.of());
    }

    private static StoreSalesForecastDtos.Comparisons noneComparisons() {
        StoreSalesForecastDtos.PeriodComparison none = new StoreSalesForecastDtos.PeriodComparison(
                false, null, null, null, null, null, null);
        return new StoreSalesForecastDtos.Comparisons(none, none);
    }

    private static double round(double value) {
        return Math.round(value * 100d) / 100d;
    }
}
