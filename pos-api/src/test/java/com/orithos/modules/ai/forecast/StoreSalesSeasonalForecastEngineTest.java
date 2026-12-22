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
import static org.junit.jupiter.api.Assertions.assertTrue;

class StoreSalesSeasonalForecastEngineTest {
    private static final LocalDate START = LocalDate.of(2024, 1, 1);

    @Test
    void backtestUsesTheSameSundayAlignedOriginsForBothHorizons() {
        List<LocalDate> dates = dates(LocalDate.of(2024, 3, 23), 1004);
        List<Integer> origins = StoreSalesSeasonalForecastEngine.backtestOrigins(dates);

        assertEquals(88, origins.size());
        assertEquals(365, origins.getFirst());
        assertEquals(974, origins.getLast());
        assertEquals(LocalDate.of(2025, 3, 23), dates.get(origins.getFirst()));
        assertEquals(LocalDate.of(2026, 11, 22), dates.get(origins.getLast()));
        for (int index = 1; index < origins.size(); index++) {
            assertEquals(7, origins.get(index) - origins.get(index - 1));
            assertEquals(java.time.DayOfWeek.SUNDAY, dates.get(origins.get(index)).getDayOfWeek());
        }
        // Even when a caller asks for 7 days, origin eligibility reserves a full 28-day future.
        assertTrue(origins.getLast() + 28 <= dates.size());
    }

    @Test
    void v2KeepsExplicitClosuresZeroAndProducesFiniteBounds() {
        List<LocalDate> dates = dates(START, 730);
        List<Double> revenue = new ArrayList<>();
        List<Double> units = new ArrayList<>();
        for (int index = 0; index < dates.size(); index++) {
            LocalDate date = dates.get(index);
            double weekday = 0.8d + 0.07d * date.getDayOfWeek().getValue();
            double annual = 1d + 0.20d * Math.cos(2d * Math.PI * (date.getDayOfYear() - 350) / 365.25d);
            revenue.add(1000d * weekday * annual);
            units.add(100d * weekday * annual);
        }
        LocalDate closedPast = dates.get(600);
        LocalDate closedFuture = dates.getLast().plusDays(1);
        revenue.set(dates.indexOf(closedPast), 0d);
        units.set(dates.indexOf(closedPast), 0d);
        Set<LocalDate> closures = new HashSet<>(Set.of(closedPast, closedFuture));

        StoreSalesForecastEngine.Computation result = StoreSalesSeasonalForecastEngine.compute(
                dates, revenue, units, closures, Map.of(), 14, new StoreSalesSeasonalForecastEngine.Config(90d, 10d, 1d));

        StoreSalesForecastDtos.ForecastDay closed = result.forecast().getFirst();
        assertTrue(closed.closed());
        assertEquals(closedFuture, closed.date());
        assertEquals(0d, closed.netRevenueP50());
        assertEquals(0d, closed.netRevenueP80());
        assertEquals(0d, closed.netRevenueP90());
        assertEquals(0d, closed.unitsP50());
        assertEquals(0d, closed.unitsP80());
        assertEquals(0d, closed.unitsP90());
        StoreSalesForecastDtos.ForecastDay open = result.forecast().get(1);
        assertTrue(open.netRevenueP50() > 0d);
        assertTrue(open.netRevenueP90() >= open.netRevenueP80());
        assertTrue(open.netRevenueP80() >= open.netRevenueP50());
        assertTrue(open.unitsP50() > 0d);
        assertTrue(Double.isFinite(open.netRevenueP90()));
        assertEquals(Math.round(result.forecast().stream().mapToDouble(StoreSalesForecastDtos.ForecastDay::netRevenueP50).sum() * 100d) / 100d,
                result.totals().netRevenue().p50(), 0.011);
        assertTrue(result.backtest().folds() > 0);
        assertEquals(365, result.backtest().minimumTrainingDays());
        assertNotNull(result.backtest().netRevenue().wape());
    }

    @Test
    void smoothAnnualModelBeatsLegacyWeekdayBaselineOnSeasonalPattern() {
        List<LocalDate> dates = dates(START, 730);
        List<Double> revenue = new ArrayList<>();
        List<Double> units = new ArrayList<>();
        for (LocalDate date : dates) {
            double weekday = 0.75d + 0.06d * date.getDayOfWeek().getValue();
            double annual = 1d + 0.28d * Math.cos(2d * Math.PI * (date.getDayOfYear() - 350) / 365.25d);
            revenue.add(1000d * weekday * annual);
            units.add(100d * weekday * annual);
        }
        var config = new StoreSalesSeasonalForecastEngine.Config(90d, 10d, 1d);
        var seasonal = StoreSalesSeasonalForecastEngine.compute(dates, revenue, units, Set.of(), Map.of(), 28, config);
        var legacy = StoreSalesForecastEngine.compute(dates, revenue, units, Set.of(), 28);

        assertTrue(seasonal.backtest().netRevenue().wape() < legacy.backtest().netRevenue().wape(),
                "annual harmonic should reduce error on a smooth recurring seasonal pattern");
        assertEquals(seasonal.forecast().size(), 28);
        assertEquals(110d, seasonal.forecast().getFirst().unitsP50(), 15d);
    }

    @Test
    void holidayTypeLiftsTheMatchingStoreHolidayForecast() {
        LocalDate historyEnd = LocalDate.of(2026, 10, 20);
        List<LocalDate> dates = dates(START, (int) (historyEnd.toEpochDay() - START.toEpochDay() + 1));
        List<Double> revenue = new ArrayList<>();
        List<Double> units = new ArrayList<>();
        Map<LocalDate, String> holidays = new java.util.HashMap<>();
        Set<LocalDate> cups = Set.of(LocalDate.of(2024, 11, 5), LocalDate.of(2025, 11, 4), LocalDate.of(2026, 11, 3));
        for (LocalDate date : dates) {
            double weekday = 0.8d + 0.05d * date.getDayOfWeek().getValue();
            double annual = 1d + 0.12d * Math.cos(2d * Math.PI * (date.getDayOfYear() - 350) / 365.25d);
            double cup = cups.contains(date) ? 1.40d : 1d;
            revenue.add(1000d * weekday * annual * cup);
            units.add(100d * weekday * annual * cup);
            if (date.getMonthValue() == 11 && date.getDayOfWeek() == java.time.DayOfWeek.TUESDAY && date.getDayOfMonth() <= 7) {
                holidays.put(date, "melbourne_cup");
            }
        }
        LocalDate cupTarget = LocalDate.of(2026, 11, 3);
        holidays.put(cupTarget, "melbourne_cup");
        var config = StoreSalesSeasonalForecastEngine.configForOutlet(205L);
        var withHoliday = StoreSalesSeasonalForecastEngine.compute(dates, revenue, units, Set.of(), holidays, 28, config);
        var withoutHoliday = StoreSalesSeasonalForecastEngine.compute(dates, revenue, units, Set.of(), Map.of(), 28, config);
        int index = (int) (cupTarget.toEpochDay() - dates.getLast().toEpochDay() - 1);
        assertTrue(index >= 0 && index < 28);
        double withLift = withHoliday.forecast().get(index).netRevenueP50();
        double withoutLift = withoutHoliday.forecast().get(index).netRevenueP50();
        assertTrue(withLift > withoutLift,
                "a learned recurring holiday lift must affect the matching future holiday type: with=" + withLift + " without=" + withoutLift);
        for (int other = 0; other < 28; other++) {
            if (other == index) continue;
            // Only the named holiday has a dummy; other days may differ slightly via shared fit, not via an arbitrary holiday shift.
            assertFalse(Double.isNaN(withHoliday.forecast().get(other).netRevenueP50()));
        }
    }

    private static List<LocalDate> dates(LocalDate start, int count) {
        List<LocalDate> dates = new ArrayList<>(count);
        for (int index = 0; index < count; index++) dates.add(start.plusDays(index));
        return dates;
    }
}
