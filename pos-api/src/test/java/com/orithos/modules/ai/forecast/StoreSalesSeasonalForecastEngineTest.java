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
import static org.junit.jupiter.api.Assertions.assertThrows;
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
    void v4KeepsExplicitClosuresZeroAndProducesFiniteBounds() {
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
        var production = StoreSalesSeasonalForecastEngine.configForOutlet(205L);
        var config = new StoreSalesSeasonalForecastEngine.Config(
                production.halfLifeDays(), production.weekdayRidge(), production.annualRidge(),
                production.holidayRidgeMultiplier(), production.harmonics(), production.harmonicDecay(),
                production.retailEventRidge(),
                StoreSalesSeasonalForecastEngine.BiasCalibration.none(),
                StoreSalesSeasonalForecastEngine.BiasCalibration.none());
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

    @Test
    void v4UsesMoreHistoryForCalibrationButKeepsTheReported88OriginsAligned() {
        List<LocalDate> dates = dates(LocalDate.of(2024, 1, 25), 1062);
        List<Integer> reported = StoreSalesSeasonalForecastEngine.backtestOrigins(dates);
        List<Integer> calibration = StoreSalesSeasonalForecastEngine.backtestOrigins(
                dates, StoreSalesSeasonalForecastEngine.MAX_CALIBRATION_ORIGINS,
                StoreSalesSeasonalForecastEngine.EVALUATION_HORIZON_DAYS);

        assertEquals(88, reported.size());
        assertEquals(96, calibration.size());
        assertEquals(LocalDate.of(2026, 11, 22), dates.get(reported.getLast()));
        assertEquals(reported.getLast(), calibration.getLast());
        int offset = calibration.size() - reported.size();
        for (int index = 0; index < reported.size(); index++) {
            assertEquals(reported.get(index), calibration.get(offset + index));
        }
        // Even a caller asking for a horizon above 28 days reserves its own
        // complete future target window rather than reading truncated folds.
        List<Integer> longOrigins = StoreSalesSeasonalForecastEngine.backtestOrigins(dates, 88, 60);
        assertFalse(longOrigins.isEmpty());
        assertTrue(longOrigins.getLast() + 60 <= dates.size());
    }

    @Test
    void v4BiasCorrectionOnlyUsesAlreadyCompletedOrigins() {
        double[] predicted = new double[12];
        double[] actual = new double[12];
        java.util.Arrays.fill(predicted, 110d);
        java.util.Arrays.fill(actual, 100d);
        var calibration = new StoreSalesSeasonalForecastEngine.BiasCalibration(
                StoreSalesSeasonalForecastEngine.CalibrationMode.MEDIAN_RATIO, 20, 0.16d);
        double[] factors = StoreSalesSeasonalForecastEngine.calibrationFactors(predicted, actual, 7, calibration);

        assertEquals(1d, factors[0], 1e-12);
        double expected = Math.pow(100d / 110d, 0.16d);
        for (int index = 1; index < factors.length; index++) {
            assertEquals(expected, factors[index], 1e-12);
            assertTrue(factors[index] < 1d, "an overpredicting model must be shrunk");
        }
        // A 28-day target is only complete for an origin four weekly folds
        // earlier; t=1..3 must remain uncorrected.
        var longCalibration = new StoreSalesSeasonalForecastEngine.BiasCalibration(
                StoreSalesSeasonalForecastEngine.CalibrationMode.WINSOR_RATIO_SUM, 52, 0.5d);
        double[] longFactors = StoreSalesSeasonalForecastEngine.calibrationFactors(
                predicted, actual, 28, longCalibration);
        for (int index = 0; index < 4; index++) assertEquals(1d, longFactors[index], 1e-12);
        assertTrue(longFactors[4] < 1d);

        // v4's aggregate actual/predicted policy is causal in the same way:
        // no correction for a target that was not complete at its origin.
        var ratioCalibration = new StoreSalesSeasonalForecastEngine.BiasCalibration(
                StoreSalesSeasonalForecastEngine.CalibrationMode.RATIO_SUM, 52, 0.5d);
        double[] shortRatio = StoreSalesSeasonalForecastEngine.calibrationFactors(
                predicted, actual, 7, ratioCalibration);
        assertEquals(1d, shortRatio[0], 1e-12);
        for (int index = 1; index < shortRatio.length; index++) {
            assertEquals(Math.sqrt(100d / 110d), shortRatio[index], 1e-12);
        }
        double[] longRatio = StoreSalesSeasonalForecastEngine.calibrationFactors(
                predicted, actual, 28, ratioCalibration);
        for (int index = 0; index < 4; index++) assertEquals(1d, longRatio[index], 1e-12);
        assertEquals(Math.sqrt(100d / 110d), longRatio[4], 1e-12);
    }

    @Test
    void v4ProductionProfilesExposeCalendarEventAndHorizonPolicies() {
        var skr = StoreSalesSeasonalForecastEngine.configForOutlet(87L, 28);
        assertEquals(4, skr.harmonics());
        assertEquals(4d, skr.harmonicDecay(), 1e-12);
        assertEquals(2d, skr.weekdayRidge(), 1e-12);
        assertEquals(60d, skr.annualRidge(), 1e-12);
        assertEquals(1.0d, skr.retailEventRidge(), 1e-12);
        assertEquals(StoreSalesSeasonalForecastEngine.CalibrationMode.NONE, skr.shortBias().mode());
        assertEquals(StoreSalesSeasonalForecastEngine.CalibrationMode.RATIO_SUM, skr.longBias().mode());
        assertEquals(52, skr.longBias().maxCompletedOrigins());
        assertEquals(0.10d, skr.longBias().shrink(), 1e-12);

        var sca = StoreSalesSeasonalForecastEngine.configForOutlet(205L, 28);
        assertEquals(3, sca.harmonics());
        assertEquals(4d, sca.harmonicDecay(), 1e-12);
        assertEquals(0.25d, sca.retailEventRidge(), 1e-12);
        assertEquals(StoreSalesSeasonalForecastEngine.CalibrationMode.RATIO_SUM, sca.shortBias().mode());
        assertEquals(52, sca.shortBias().maxCompletedOrigins());
        assertEquals(0.50d, sca.shortBias().shrink(), 1e-12);
        assertEquals(StoreSalesSeasonalForecastEngine.CalibrationMode.NONE, sca.longBias().mode());
        assertEquals("store_weekday_harmonic_ridge_v4", StoreSalesSeasonalForecastEngine.MODEL);
        assertEquals("store-weekly-4", StoreSalesSeasonalForecastEngine.MODEL_VERSION);

        var fallback = StoreSalesSeasonalForecastEngine.configForOutlet(999L, 28);
        assertEquals(1, fallback.harmonics());
        assertEquals(0d, fallback.retailEventRidge(), 1e-12);
        assertEquals(StoreSalesSeasonalForecastEngine.CalibrationMode.NONE, fallback.longBias().mode());
    }

    @Test
    void christmasEveTermLiftsTheMatchingDateUsingEarlierCompletedYearsOnly() {
        LocalDate end = LocalDate.of(2026, 12, 1);
        List<LocalDate> dates = dates(START, (int) (end.toEpochDay() - START.toEpochDay() + 1));
        List<Double> revenue = new ArrayList<>();
        List<Double> units = new ArrayList<>();
        for (LocalDate date : dates) {
            double weekday = 0.8d + 0.05d * date.getDayOfWeek().getValue();
            double annual = 1d + 0.10d * Math.cos(2d * Math.PI * (date.getDayOfYear() - 350) / 365.25d);
            double eves = date.getMonthValue() == 12 && date.getDayOfMonth() == 24 ? 2.2d : 1d;
            revenue.add(1000d * weekday * annual * eves);
            units.add(100d * weekday * annual * eves);
        }
        var base = new StoreSalesSeasonalForecastEngine.Config(42d, 2d, 60d, 5d, 4, 4d, 0d,
                StoreSalesSeasonalForecastEngine.BiasCalibration.none(),
                StoreSalesSeasonalForecastEngine.BiasCalibration.none());
        var withEvent = new StoreSalesSeasonalForecastEngine.Config(42d, 2d, 60d, 5d, 4, 4d, 1d,
                StoreSalesSeasonalForecastEngine.BiasCalibration.none(),
                StoreSalesSeasonalForecastEngine.BiasCalibration.none());
        var without = StoreSalesSeasonalForecastEngine.compute(dates, revenue, units, Set.of(), Map.of(), 28, base);
        var learned = StoreSalesSeasonalForecastEngine.compute(dates, revenue, units, Set.of(), Map.of(), 28, withEvent);
        LocalDate target = LocalDate.of(2026, 12, 24);
        int index = (int) (target.toEpochDay() - dates.getLast().toEpochDay() - 1);
        assertTrue(index >= 0 && index < 28);
        double withoutLift = without.forecast().get(index).netRevenueP50();
        double withLift = learned.forecast().get(index).netRevenueP50();
        assertTrue(withLift > withoutLift * 1.03d,
                "Christmas Eve should be lifted from prior completed years: with=" + withLift + " without=" + withoutLift);
        // The event is localised: an adjacent ordinary day is not materially lifted.
        int adjacent = index - 1;
        assertTrue(Math.abs(learned.forecast().get(adjacent).netRevenueP50()
                / without.forecast().get(adjacent).netRevenueP50() - 1d) < 0.10d);
    }

    @Test
    void backtestHistoryIsContinuousAndCompleteForWeeklyAndFourWeeklyCycles() {
        LocalDate end = LocalDate.of(2025, 12, 27);
        List<LocalDate> dates = dates(START, (int) (end.toEpochDay() - START.toEpochDay() + 1));
        List<Double> revenue = new ArrayList<>();
        List<Double> units = new ArrayList<>();
        for (LocalDate date : dates) {
            double weekday = 0.8d + 0.05d * date.getDayOfWeek().getValue();
            double annual = 1d + 0.20d * Math.cos(2d * Math.PI * (date.getDayOfYear() - 350) / 365.25d);
            revenue.add(1000d * weekday * annual);
            units.add(100d * weekday * annual);
        }
        for (int horizon : List.of(7, 28)) {
            var series = StoreSalesSeasonalForecastEngine.backtestHistory(dates, revenue, units, Set.of(), Map.of(),
                    horizon, StoreSalesSeasonalForecastEngine.configForOutlet(205L, horizon));

            assertFalse(series.isEmpty());
            assertEquals(dates.getLast(), series.getLast().date());
            assertEquals(0, series.size() % horizon);
            assertEquals(series.size() / horizon, series.getLast().cycle());
            for (int index = 0; index < series.size(); index++) {
                var point = series.get(index);
                if (index > 0) assertEquals(series.get(index - 1).date().plusDays(1), point.date());
                assertEquals(index / horizon + 1, point.cycle());
                assertEquals(index % horizon + 1, point.leadDays());
                assertEquals(StoreSalesForecastEngine.round(revenue.get(dates.indexOf(point.date())), true),
                        point.actualNetRevenue(), 1e-9);
                assertTrue(Double.isFinite(point.predictedNetRevenueP50()));
                assertTrue(point.predictedNetRevenueP50() >= 0d);
                assertTrue(Double.isFinite(point.predictedUnitsP50()));
                assertTrue(point.predictedUnitsP50() >= 0d);
            }
        }
    }

    @Test
    void backtestHistoryNeverUsesObservationsAfterItsForecastCycleStart() {
        LocalDate end = LocalDate.of(2025, 12, 27);
        List<LocalDate> dates = dates(START, (int) (end.toEpochDay() - START.toEpochDay() + 1));
        List<Double> revenue = new ArrayList<>();
        List<Double> units = new ArrayList<>();
        for (LocalDate date : dates) {
            double weekday = 0.8d + 0.05d * date.getDayOfWeek().getValue();
            double annual = 1d + 0.20d * Math.cos(2d * Math.PI * (date.getDayOfYear() - 350) / 365.25d);
            revenue.add(1000d * weekday * annual);
            units.add(100d * weekday * annual);
        }
        var config = StoreSalesSeasonalForecastEngine.configForOutlet(205L, 7);
        var base = StoreSalesSeasonalForecastEngine.backtestHistory(dates, revenue, units, Set.of(), Map.of(), 7, config);

        List<Double> changedRevenue = new ArrayList<>(revenue);
        List<Double> changedUnits = new ArrayList<>(units);
        int firstChanged = dates.size() - 30;
        for (int index = firstChanged; index < dates.size(); index++) {
            changedRevenue.set(index, revenue.get(index) * 1.8d);
            changedUnits.set(index, units.get(index) * 1.8d);
        }
        var changed = StoreSalesSeasonalForecastEngine.backtestHistory(
                dates, changedRevenue, changedUnits, Set.of(), Map.of(), 7, config);

        for (int index = 0; index < base.size(); index++) {
            if (base.get(index).date().isAfter(dates.get(firstChanged - 1))) break;
            assertEquals(base.get(index).predictedNetRevenueP50(), changed.get(index).predictedNetRevenueP50(), 1e-9,
                    "later actuals must not change an earlier cycle's prediction");
            assertEquals(base.get(index).predictedUnitsP50(), changed.get(index).predictedUnitsP50(), 1e-9);
        }
        assertTrue(Math.abs(base.getLast().predictedNetRevenueP50() - changed.getLast().predictedNetRevenueP50()) > 0.01d,
                "the most recent cycle should react to the altered completed history");
        assertThrows(IllegalArgumentException.class, () -> StoreSalesSeasonalForecastEngine.backtestHistory(
                dates, revenue, units, Set.of(), Map.of(), 10, config));
    }

    @Test
    void backtestHistoryKeepsExplicitClosuresAtZero() {
        LocalDate end = LocalDate.of(2025, 12, 27);
        List<LocalDate> dates = dates(START, (int) (end.toEpochDay() - START.toEpochDay() + 1));
        List<Double> revenue = new ArrayList<>();
        List<Double> units = new ArrayList<>();
        for (LocalDate date : dates) {
            double value = 800d + 20d * date.getDayOfWeek().getValue();
            revenue.add(value);
            units.add(value / 10d);
        }
        LocalDate closed = dates.get(dates.size() - 3);
        revenue.set(dates.indexOf(closed), 0d);
        units.set(dates.indexOf(closed), 0d);
        var series = StoreSalesSeasonalForecastEngine.backtestHistory(
                dates, revenue, units, Set.of(closed), Map.of(), 7,
                StoreSalesSeasonalForecastEngine.configForOutlet(205L, 7));
        var point = series.stream().filter(item -> item.date().equals(closed)).findFirst().orElseThrow();

        assertTrue(point.closed());
        assertEquals(0d, point.actualNetRevenue(), 1e-9);
        assertEquals(0d, point.predictedNetRevenueP50(), 1e-9);
        assertEquals(0d, point.predictedUnitsP50(), 1e-9);
    }

    private static List<LocalDate> dates(LocalDate start, int count) {
        List<LocalDate> dates = new ArrayList<>(count);
        for (int index = 0; index < count; index++) dates.add(start.plusDays(index));
        return dates;
    }
}
