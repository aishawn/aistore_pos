package com.orithos.modules.ai.forecast;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StoreSalesForecastEngineTest {
    private static final LocalDate START = LocalDate.of(2026, 8, 1);

    @Test
    void forecastIsIndependentWeeklyMeanOfLastFourSameWeekdays() {
        List<LocalDate> dates = dates(100);
        List<Double> revenue = new ArrayList<>();
        List<Double> units = new ArrayList<>();
        for (int index = 0; index < dates.size(); index++) {
            revenue.add(1000d + dates.get(index).getDayOfWeek().getValue() * 100d + index);
            units.add(10d + dates.get(index).getDayOfWeek().getValue());
        }
        StoreSalesForecastEngine.Computation result = StoreSalesForecastEngine.compute(
                dates, revenue, units, Set.of(), 7);

        assertEquals(7, result.forecast().size());
        assertEquals(1, result.weeks().size());
        for (int offset = 0; offset < 7; offset++) {
            LocalDate target = dates.getLast().plusDays(offset + 1L);
            double expectedRevenue = 0d;
            double expectedUnits = 0d;
            int seen = 0;
            for (int index = dates.size() - 1; index >= 0 && seen < 4; index--) {
                if (dates.get(index).getDayOfWeek() == target.getDayOfWeek()) {
                    expectedRevenue += revenue.get(index);
                    expectedUnits += units.get(index);
                    seen++;
                }
            }
            expectedRevenue = Math.round(expectedRevenue / seen * 100d) / 100d;
            expectedUnits = Math.round(expectedUnits / seen * 100d) / 100d;
            StoreSalesForecastDtos.ForecastDay day = result.forecast().get(offset);
            assertEquals(target, day.date());
            assertEquals(expectedRevenue, day.netRevenueP50(), 0.001);
            assertEquals(expectedUnits, day.unitsP50(), 0.001);
            assertTrue(day.netRevenueP90() >= day.netRevenueP80());
            assertTrue(day.netRevenueP80() >= day.netRevenueP50());
            assertTrue(day.unitsP90() >= day.unitsP80());
        }
        double revenueMedian = result.forecast().stream().mapToDouble(StoreSalesForecastDtos.ForecastDay::netRevenueP50).sum();
        assertEquals(Math.round(revenueMedian * 100d) / 100d, result.totals().netRevenue().p50(), 0.01);
        assertEquals(1, result.weeks().getFirst().index());
        assertEquals(result.forecast().getFirst().date(), result.weeks().getFirst().startDate());
        assertEquals(result.forecast().getLast().date(), result.weeks().getFirst().endDate());
        assertTrue(result.totals().netRevenue().p90() >= result.totals().netRevenue().p50());
    }

    @Test
    void pastAndFutureExplicitClosuresAreExcludedOrZeroed() {
        List<LocalDate> dates = dates(70);
        List<Double> revenue = new ArrayList<>();
        for (int index = 0; index < dates.size(); index++) revenue.add(1000d + index % 7 * 100d + (index % 4) * 37d);
        // A huge "closed day" observation must not inflate its weekday mean.
        LocalDate closedPast = dates.get(dates.size() - 2);
        int closedIndex = dates.indexOf(closedPast);
        revenue.set(closedIndex, 999999d);
        Set<LocalDate> closures = new HashSet<>(Set.of(closedPast));
        LocalDate futureClosed = dates.getLast().plusDays(1);
        // Find the first future date with the same weekday as the closed observation.
        while (futureClosed.getDayOfWeek() != closedPast.getDayOfWeek()) futureClosed = futureClosed.plusDays(1);
        closures.add(futureClosed);
        final java.time.DayOfWeek closedWeekday = closedPast.getDayOfWeek();
        final LocalDate closedFuture = futureClosed;

        StoreSalesForecastEngine.Computation result = StoreSalesForecastEngine.compute(
                dates, revenue, new ArrayList<>(revenue), closures, 14);

        StoreSalesForecastDtos.ForecastDay closedDay = result.forecast().stream()
                .filter(day -> day.date().equals(closedFuture)).findFirst().orElseThrow();
        assertTrue(closedDay.closed());
        assertEquals(0d, closedDay.netRevenueP50());
        assertEquals(0d, closedDay.netRevenueP80());
        assertEquals(0d, closedDay.netRevenueP90());
        assertEquals(0d, closedDay.unitsP50());
        assertEquals(0d, closedDay.unitsP80());
        assertEquals(0d, closedDay.unitsP90());
        StoreSalesForecastDtos.ForecastDay openDay = result.forecast().stream()
                .filter(day -> !day.closed()).findFirst().orElseThrow();
        assertTrue(openDay.netRevenueP90() > openDay.netRevenueP50(),
                "a noisy series must produce a non-zero planning band so the closure assertion is meaningful");
        StoreSalesForecastDtos.ForecastDay nextSameWeekday = result.forecast().stream()
                .filter(day -> !day.date().equals(closedFuture)
                        && day.date().getDayOfWeek().equals(closedWeekday)).findFirst().orElseThrow();
        assertTrue(nextSameWeekday.netRevenueP50() < 5000d,
                "the closed day's huge value must not contaminate later same-weekday forecasts");
    }

    @Test
    void predictionOnlyUsesHistoryBeforeItsOrigin() {
        List<LocalDate> dates = dates(40);
        double[] values = new double[dates.size()];
        for (int index = 0; index < values.length; index++) values[index] = 100d + index;
        LocalDate target = dates.get(35);
        double before = StoreSalesForecastEngine.predict(dates, values, 35, target, Set.of());
        for (int index = 35; index < values.length; index++) values[index] = 1_000_000d;
        double after = StoreSalesForecastEngine.predict(dates, values, 35, target, Set.of());
        assertEquals(before, after, 1e-9);
    }

    @Test
    void insufficientHistoryReturnsNoNumericForecastOrBounds() {
        List<LocalDate> dates = dates(27);
        List<Double> values = dates.stream().map(day -> 1000d).toList();
        StoreSalesForecastEngine.Computation result = StoreSalesForecastEngine.compute(
                dates, values, values, Set.of(), 7);

        assertTrue(result.forecast().isEmpty());
        assertTrue(result.weeks().isEmpty());
        assertNull(result.totals());
        assertEquals(0, result.backtest().folds());
        assertNull(result.backtest().netRevenue().wape());
        assertNull(result.backtest().netRevenue().bias());
    }

    @Test
    void rollingBacktestUsesOnlyCompletedOriginsAndReportsAccuracy() {
        List<LocalDate> dates = dates(100);
        List<Double> revenue = new ArrayList<>();
        List<Double> units = new ArrayList<>();
        for (int index = 0; index < dates.size(); index++) {
            revenue.add(700d + dates.get(index).getDayOfWeek().getValue() * 50d);
            units.add(7d + dates.get(index).getDayOfWeek().getValue());
        }
        StoreSalesForecastEngine.Computation result = StoreSalesForecastEngine.compute(
                dates, revenue, units, Set.of(), 7);
        StoreSalesForecastDtos.Backtest backtest = result.backtest();

        assertEquals(6, backtest.folds());
        assertEquals(56, backtest.minimumTrainingDays());
        assertNotNull(backtest.netRevenue().wape());
        assertNotNull(backtest.netRevenue().bias());
        assertTrue(backtest.netRevenue().wape() >= 0d);
        assertEquals(dates.get(56), backtest.firstOrigin());
        assertEquals(dates.get(91), backtest.lastOrigin());
        // Upward bias must have a positive sign; this synthetic pattern is stable.
        assertEquals(0d, backtest.netRevenue().wape(), 1e-9);
        assertEquals(0d, backtest.netRevenue().bias(), 1e-9);
    }

    @Test
    void confidenceStartsLowAndNeverClaimsHighForThisBaseline() {
        StoreSalesForecastDtos.Backtest strong = new StoreSalesForecastDtos.Backtest(
                12, 56, START, START.plusDays(80),
                new StoreSalesForecastDtos.MetricBacktest(0.05, 0.02),
                new StoreSalesForecastDtos.MetricBacktest(0.05, 0.02));
        assertEquals("LOW", StoreSalesForecastEngine.confidence(27, strong));
        assertEquals("MEDIUM", StoreSalesForecastEngine.confidence(140, strong));
        assertEquals("LOW", StoreSalesForecastEngine.confidence(140, new StoreSalesForecastDtos.Backtest(
                2, 56, START, START.plusDays(7),
                new StoreSalesForecastDtos.MetricBacktest(0.05, 0.02),
                new StoreSalesForecastDtos.MetricBacktest(0.05, 0.02))));
        assertEquals("LOW", StoreSalesForecastEngine.confidence(140, new StoreSalesForecastDtos.Backtest(
                12, 56, START, START.plusDays(80),
                new StoreSalesForecastDtos.MetricBacktest(0.20, 0.02),
                new StoreSalesForecastDtos.MetricBacktest(0.05, 0.02))));
    }

    @Test
    void comparisonsUseLikeForLikePreviousPeriodAndWeekdayAlignedYearAgo() {
        List<LocalDate> dates = dates(300);
        Map<LocalDate, StoreSalesForecastDtos.DailyHistory> history = new java.util.LinkedHashMap<>();
        for (LocalDate date : dates) {
            double value = date.getDayOfWeek().getValue() == 6 ? 2000d : 1000d;
            history.put(date, new StoreSalesForecastDtos.DailyHistory(date, value, 100d));
        }
        List<StoreSalesForecastDtos.ForecastDay> forecast = new ArrayList<>();
        for (int offset = 0; offset < 7; offset++) {
            forecast.add(new StoreSalesForecastDtos.ForecastDay(dates.getLast().plusDays(offset + 1L),
                    1200d, 1300d, 1400d, 110d, 120d, 130d, false));
        }
        StoreSalesForecastDtos.ForecastTotals totals = new StoreSalesForecastDtos.ForecastTotals(
                new StoreSalesForecastDtos.MetricTotal(8400d, 9000d, 9500d),
                new StoreSalesForecastDtos.MetricTotal(770d, 800d, 850d));
        StoreSalesForecastDtos.Comparisons comparisons = StoreSalesForecastEngine.comparisons(history, forecast, totals);

        assertTrue(comparisons.previousPeriod().available());
        assertEquals(dates.getLast().minusDays(6), comparisons.previousPeriod().from());
        assertEquals(dates.getLast(), comparisons.previousPeriod().to());
        double actual = 0d;
        for (int offset = 0; offset < 7; offset++) actual += history.get(dates.getLast().minusDays(offset)).netRevenue();
        assertEquals(Math.round(actual * 100d) / 100d, comparisons.previousPeriod().netRevenue(), 0.01);
        assertEquals(Math.round((8400d - actual) / actual * 10000d) / 100d,
                comparisons.previousPeriod().netRevenueChangePct(), 0.01);
        assertFalse(comparisons.yearAgo().available());
        assertNull(comparisons.yearAgo().netRevenue());
        assertEquals(forecast.getFirst().date().minusDays(364), comparisons.yearAgo().from());
        assertTrue(comparisons.yearAgo().from().getDayOfWeek() == forecast.getFirst().date().getDayOfWeek());
    }

    @Test
    void horizonBoundsAreNotBuiltBySummingDailyBounds() {
        List<LocalDate> dates = dates(120);
        List<Double> values = new ArrayList<>();
        for (int index = 0; index < dates.size(); index++) values.add(1000d + (index % 7) * 30d + Math.sin(index) * 200d);
        StoreSalesForecastEngine.Computation result = StoreSalesForecastEngine.compute(dates, values, values, Set.of(), 7);
        double summedDailyP90 = result.forecast().stream().mapToDouble(StoreSalesForecastDtos.ForecastDay::netRevenueP90).sum();
        assertEquals(Math.round(result.totals().netRevenue().p90() * 100d) / 100d, result.totals().netRevenue().p90(), 0.011);
        assertFalse(Math.abs(summedDailyP90 - result.totals().netRevenue().p90()) < 0.001,
                "the horizon bound must come from rolling horizon errors separately from daily bands");
    }

    private static List<LocalDate> dates(int count) {
        List<LocalDate> dates = new ArrayList<>();
        for (int index = 0; index < count; index++) dates.add(START.plusDays(index));
        return dates;
    }
}
