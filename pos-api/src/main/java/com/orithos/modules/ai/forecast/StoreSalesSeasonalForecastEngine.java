package com.orithos.modules.ai.forecast;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Store-weekly v4 for retail net revenue.
 *
 * <p>A deterministic, recency-weighted ridge regression on
 * {@code log(net revenue)}. It keeps six weekday indicators, VIC
 * public-holiday-type indicators, and a smooth annual Fourier season with
 * one or more harmonics. Higher harmonics are penalised by {@code k^decay};
 * this lets the mostly-annual shape be estimated from all available history
 * without giving noisy short cycles equal freedom. The weekday and annual
 * penalties are separate, so the two kinds of signal can shrink differently.
 * v4 adds a separately regularised fixed-date retail-calendar indicator for
 * Christmas Eve (24 December), a recurring peak omitted by the statutory
 * public-holiday list. Predictions use Duan's smearing factor. Units
 * deliberately remain the transparent four-week weekday baseline.</p>
 *
 * <p>All fits are causal. v4 trains on the full available history window:
 * SKR 1,062 days and SCA 1,004 days at the 2026-12-22 cut (the service loads
 * up to five years). The same recent 88 Sunday-aligned origins are reported
 * for 7d and 28d. Calibration also sees earlier completed weekly origins
 * (SKR has 96 eligible); it never reads an origin whose full target window
 * was not finished before the forecast being corrected.</p>
 *
 * <p>Adding the event changes each store/horizon's residual bias, so v4 keeps
 * a causal correction only where the uncorrected residual bias is material.
 * SKR 28d and SCA 7d use the aggregate actual/predicted ratio over up to 52
 * already-completed weekly origins, raised to a shrinkage exponent (0.10 and
 * 0.50 respectively). SKR 7d and SCA 28d need no correction. A factor never
 * reads an origin whose full target window was not finished at that origin;
 * this is a modest trailing recalibration, not a guarantee against level
 * shifts or a substitute for new leading data.</p>
 */
final class StoreSalesSeasonalForecastEngine {
    static final String MODEL = "store_weekday_harmonic_ridge_v4";
    static final String MODEL_VERSION = "store-weekly-4";
    static final int MIN_SEASONAL_HISTORY_DAYS = 365;
    static final int EVALUATION_HORIZON_DAYS = 28;
    static final int MAX_BACKTEST_FOLDS = 88;
    static final int MAX_CALIBRATION_ORIGINS = 104;
    static final int MIN_ERROR_SAMPLES = 14;
    static final int LONG_HORIZON_MIN_DAYS = 28;
    private static final double LN2 = Math.log(2d);
    private static final double YEAR_DAYS = 365.25d;
    private static final double TWO_PI = 2d * Math.PI;
    private static final double INTERCEPT_RIDGE = 1e-8d;
    private static final double WINSOR_LOW = 0.85d;
    private static final double WINSOR_HIGH = 1.15d;

    /** Holiday dummies are fixed in this order so design columns are stable. */
    static final List<String> HOLIDAY_TYPES = List.of(
            "new_year", "australia_day", "labour_day", "good_friday", "easter_saturday",
            "easter_sunday", "easter_monday", "anzac_day", "kings_birthday",
            "afl_grand_final_friday", "melbourne_cup", "christmas", "boxing_day");

    enum CalibrationMode { NONE, MEDIAN_RATIO, WINSOR_RATIO_SUM, RATIO_SUM }

    /** Causal correction based only on already-completed rolling-origin errors. */
    record BiasCalibration(CalibrationMode mode, int maxCompletedOrigins, double shrink) {
        BiasCalibration {
            if (mode == null) throw new IllegalArgumentException("Calibration mode is required");
            if (mode != CalibrationMode.NONE && (maxCompletedOrigins < 1 || !(shrink > 0d) || shrink > 1d)) {
                throw new IllegalArgumentException("Invalid bias calibration");
            }
        }

        static BiasCalibration none() {
            return new BiasCalibration(CalibrationMode.NONE, 1, 0d);
        }
    }

    /**
     * Model profile. The three-argument constructor keeps the old unit-test
     * shape (one harmonic, no calibration) and is not used for production
     * outlet profiles.
     */
    record Config(double halfLifeDays, double weekdayRidge, double annualRidge,
                  double holidayRidgeMultiplier, int harmonics, double harmonicDecay,
                  double retailEventRidge,
                  BiasCalibration shortBias, BiasCalibration longBias) {
        Config(double halfLifeDays, double weekdayAndSeasonRidge, double holidayRidgeMultiplier) {
            this(halfLifeDays, weekdayAndSeasonRidge, weekdayAndSeasonRidge, holidayRidgeMultiplier,
                    1, 0d, 0d, BiasCalibration.none(), BiasCalibration.none());
        }

        Config(double halfLifeDays, double weekdayRidge, double annualRidge,
               double holidayRidgeMultiplier, int harmonics, double harmonicDecay,
               BiasCalibration shortBias, BiasCalibration longBias) {
            this(halfLifeDays, weekdayRidge, annualRidge, holidayRidgeMultiplier, harmonics, harmonicDecay,
                    0d, shortBias, longBias);
        }

        Config {
            if (!(halfLifeDays > 0d) || !(weekdayRidge > 0d) || !(annualRidge > 0d)
                    || !(holidayRidgeMultiplier >= 0d) || harmonics < 1 || harmonics > 6
                    || !(harmonicDecay >= 0d) || !(retailEventRidge >= 0d)
                    || shortBias == null || longBias == null) {
                throw new IllegalArgumentException("Invalid seasonal forecast profile");
            }
        }

        BiasCalibration biasFor(int horizonDays) {
            return horizonDays >= LONG_HORIZON_MIN_DAYS ? longBias : shortBias;
        }
    }

    /** Production profiles selected offline; unknown outlets use a conservative fallback. */
    static Config configForOutlet(long outletId) {
        return configForOutlet(outletId, 7);
    }

    static Config configForOutlet(long outletId, int horizonDays) {
        if (outletId == 87L) {
            // SKR, Cellarbrations at St Kilda Road. Four harmonics with k^4
            // penalty. With Christmas Eve explicit, only 28d needs a modest
            // aggregate trailing ratio correction.
            return new Config(42d, 2d, 60d, 5d, 4, 4d, 1.0d,
                    BiasCalibration.none(),
                    new BiasCalibration(CalibrationMode.RATIO_SUM, 52, 0.10d));
        }
        if (outletId == 205L) {
            // SCA, Savvy Cellars Altona. Three harmonics. With Christmas Eve
            // explicit, only 7d needs the aggregate trailing ratio correction.
            return new Config(150d, 20d, 20d, 0.2d, 3, 4d, 0.25d,
                    new BiasCalibration(CalibrationMode.RATIO_SUM, 52, 0.5d),
                    BiasCalibration.none());
        }
        return new Config(90d, 10d, 10d, 1d, 1, 0d, 0d, BiasCalibration.none(), BiasCalibration.none());
    }

    private StoreSalesSeasonalForecastEngine() { }

    private record Fit(double[] beta, double smearing) { }

    private record BacktestBases(double[][] baseDaily, double[] factors,
                                 double[] baseTotals, double[] actualTotals) { }

    /**
     * Fits each causal origin and returns its uncalibrated daily P50 path and
     * already-completed-origin calibration factor. Shared by the current
     * outlook backtest and the reconstructed historical curve.
     */
    private static BacktestBases backtestBases(double[][] design, double[] rev, boolean[] closed,
                                               List<LocalDate> dates, List<Integer> origins, int horizon,
                                               Config config, Set<LocalDate> closures) {
        int nOrigins = origins.size();
        double[][] baseDaily = new double[nOrigins][horizon];
        double[] baseTotals = new double[nOrigins];
        double[] actualTotals = new double[nOrigins];
        for (int oi = 0; oi < nOrigins; oi++) {
            int origin = origins.get(oi);
            Fit fit = fit(design, rev, closed, origin, config);
            double total = 0d;
            double actual = 0d;
            for (int offset = 0; offset < horizon; offset++) {
                int targetIndex = origin + offset;
                LocalDate target = dates.get(targetIndex);
                double rp = isClosed(closures, target) ? 0d : prediction(fit, design[targetIndex]);
                baseDaily[oi][offset] = rp;
                total += rp;
                actual += rev[targetIndex];
            }
            baseTotals[oi] = total;
            actualTotals[oi] = actual;
        }
        double[] factors = calibrationFactors(baseTotals, actualTotals, horizon, config.biasFor(horizon));
        return new BacktestBases(baseDaily, factors, baseTotals, actualTotals);
    }

    static StoreSalesForecastEngine.Computation compute(List<LocalDate> dates, List<Double> revenue,
                                                         List<Double> units, Set<LocalDate> closures,
                                                         Map<LocalDate, String> holidayTypes,
                                                         int horizonDays, Config config) {
        if (dates == null || revenue == null || units == null
                || dates.size() != revenue.size() || dates.size() != units.size()) {
            throw new IllegalArgumentException("History series must be aligned");
        }
        if (dates.size() < MIN_SEASONAL_HISTORY_DAYS) {
            return StoreSalesForecastEngine.compute(dates, revenue, units, closures, horizonDays);
        }
        for (int index = 1; index < dates.size(); index++) {
            if (!dates.get(index).equals(dates.get(index - 1).plusDays(1))) {
                throw new IllegalArgumentException("History dates must be consecutive");
            }
        }
        int horizon = Math.max(1, Math.min(horizonDays, 90));
        int historyDays = dates.size();
        double[] rev = clean(revenue);
        double[] unit = clean(units);
        boolean[] closed = new boolean[historyDays];
        for (int index = 0; index < historyDays; index++) closed[index] = isClosed(closures, dates.get(index));
        Map<LocalDate, String> holidays = holidayTypes == null ? Map.of() : holidayTypes;
        boolean retailEvents = config.retailEventRidge() > 0d;
        double[][] design = new double[historyDays][];
        for (int index = 0; index < historyDays; index++) {
            design[index] = features(dates.get(index), holidays, config.harmonics(), retailEvents);
        }

        LocalDate completeThrough = dates.get(historyDays - 1);
        int reservedHorizon = Math.max(EVALUATION_HORIZON_DAYS, horizon);
        List<Integer> evalOrigins = backtestOrigins(dates, MAX_BACKTEST_FOLDS, reservedHorizon);
        List<Integer> allOrigins = backtestOrigins(dates, MAX_CALIBRATION_ORIGINS, reservedHorizon);
        if (evalOrigins.size() > allOrigins.size()) {
            throw new IllegalStateException("Evaluation origins must fit in calibration origins");
        }
        int evalOffset = allOrigins.size() - evalOrigins.size();
        for (int index = 0; index < evalOrigins.size(); index++) {
            if (!evalOrigins.get(index).equals(allOrigins.get(evalOffset + index))) {
                throw new IllegalStateException("Calibration and evaluation origins must align");
            }
        }
        BiasCalibration calibration = config.biasFor(horizon);

        Fit lastFit = fit(design, rev, closed, historyDays, config);
        double[] rawLatest = new double[horizon];
        for (int offset = 0; offset < horizon; offset++) {
            LocalDate target = completeThrough.plusDays(offset + 1L);
            rawLatest[offset] = isClosed(closures, target) ? 0d
                    : prediction(lastFit, features(target, holidays, config.harmonics(), retailEvents));
        }

        // Base daily forecast for every calibration origin (all are causal).
        BacktestBases bases = backtestBases(design, rev, closed, dates, allOrigins, horizon, config, closures);
        double[][] baseDaily = bases.baseDaily();
        double[] factors = bases.factors();
        double latestFactor = calibration.mode() == CalibrationMode.NONE ? 1d
                : trailingCorrection(bases.baseTotals(), bases.actualTotals(), allOrigins.size() - 1, horizon, calibration);
        if (!(latestFactor > 0d) || !Double.isFinite(latestFactor)) latestFactor = 1d;

        List<Double> revenueP50 = new ArrayList<>(horizon);
        for (int offset = 0; offset < horizon; offset++) {
            revenueP50.add(isClosed(closures, completeThrough.plusDays(offset + 1L)) ? 0d
                    : StoreSalesForecastEngine.round(rawLatest[offset] * latestFactor, true));
        }
        List<Double> unitsP50 = new ArrayList<>(horizon);
        for (int offset = 0; offset < horizon; offset++) {
            LocalDate target = completeThrough.plusDays(offset + 1L);
            unitsP50.add(isClosed(closures, target) ? 0d
                    : StoreSalesForecastEngine.round(
                    StoreSalesForecastEngine.predict(dates, unit, historyDays, target, closures), false));
        }

        List<Double> revenueOneStep = new ArrayList<>();
        List<Double> unitOneStep = new ArrayList<>();
        double revenueActual = 0d;
        double revenuePredicted = 0d;
        double unitActual = 0d;
        double unitPredicted = 0d;
        List<Double> revenueResiduals = new ArrayList<>();
        List<Double> unitResiduals = new ArrayList<>();
        LocalDate firstOrigin = null;
        LocalDate lastOrigin = null;
        for (int ev = 0; ev < evalOrigins.size(); ev++) {
            int origin = evalOrigins.get(ev);
            int allIndex = evalOffset + ev;
            double rPred = 0d;
            double rActual = 0d;
            double uPred = 0d;
            double uActual = 0d;
            for (int offset = 0; offset < horizon; offset++) {
                int targetIndex = origin + offset;
                LocalDate target = dates.get(targetIndex);
                boolean targetClosed = isClosed(closures, target);
                double rp = baseDaily[allIndex][offset] * factors[allIndex];
                double up = targetClosed ? 0d
                        : StoreSalesForecastEngine.predict(dates, unit, origin, target, closures);
                if (offset == 0 && !targetClosed) revenueOneStep.add(rev[targetIndex] - rp);
                if (offset == 0 && !targetClosed) unitOneStep.add(unit[targetIndex] - up);
                rPred += rp;
                uPred += up;
                rActual += rev[targetIndex];
                uActual += unit[targetIndex];
            }
            revenueResiduals.add(rActual - rPred);
            unitResiduals.add(uActual - uPred);
            revenueActual += rActual;
            revenuePredicted += rPred;
            unitActual += uActual;
            unitPredicted += uPred;
            if (firstOrigin == null) firstOrigin = dates.get(origin);
            lastOrigin = dates.get(origin);
        }
        int folds = evalOrigins.size();
        double revenueErrorSum = 0d;
        double unitErrorSum = 0d;
        for (int index = 0; index < revenueResiduals.size(); index++) {
            revenueErrorSum += Math.abs(revenueResiduals.get(index));
            unitErrorSum += Math.abs(unitResiduals.get(index));
        }

        double revError80 = revenueOneStep.size() < MIN_ERROR_SAMPLES ? 0d
                : positive(StoreSalesForecastEngine.quantile(revenueOneStep, 0.80));
        double revError90 = revenueOneStep.size() < MIN_ERROR_SAMPLES ? 0d
                : positive(StoreSalesForecastEngine.quantile(revenueOneStep, 0.90));
        double unitError80 = unitOneStep.size() < MIN_ERROR_SAMPLES ? 0d
                : positive(StoreSalesForecastEngine.quantile(unitOneStep, 0.80));
        double unitError90 = unitOneStep.size() < MIN_ERROR_SAMPLES ? 0d
                : positive(StoreSalesForecastEngine.quantile(unitOneStep, 0.90));

        List<StoreSalesForecastDtos.ForecastDay> forecast = new ArrayList<>(horizon);
        for (int offset = 0; offset < horizon; offset++) {
            LocalDate target = completeThrough.plusDays(offset + 1L);
            boolean targetClosed = isClosed(closures, target);
            double revenueMedian = revenueP50.get(offset);
            double unitsMedian = unitsP50.get(offset);
            double scale = Math.sqrt(offset + 1d);
            forecast.add(new StoreSalesForecastDtos.ForecastDay(
                    target, revenueMedian,
                    targetClosed ? 0d : StoreSalesForecastEngine.round(revenueMedian + revError80 * scale, true),
                    targetClosed ? 0d : StoreSalesForecastEngine.round(revenueMedian + revError90 * scale, true),
                    unitsMedian,
                    targetClosed ? 0d : StoreSalesForecastEngine.round(unitsMedian + unitError80 * scale, false),
                    targetClosed ? 0d : StoreSalesForecastEngine.round(unitsMedian + unitError90 * scale, false),
                    targetClosed));
        }
        StoreSalesForecastDtos.ForecastTotals totals = new StoreSalesForecastDtos.ForecastTotals(
                total(revenueP50, revenueResiduals, true),
                total(unitsP50, unitResiduals, false));
        StoreSalesForecastDtos.Backtest backtest;
        if (folds == 0) {
            backtest = new StoreSalesForecastDtos.Backtest(0, MIN_SEASONAL_HISTORY_DAYS, null, null,
                    new StoreSalesForecastDtos.MetricBacktest(null, null),
                    new StoreSalesForecastDtos.MetricBacktest(null, null));
        } else {
            backtest = new StoreSalesForecastDtos.Backtest(folds, MIN_SEASONAL_HISTORY_DAYS, firstOrigin, lastOrigin,
                    new StoreSalesForecastDtos.MetricBacktest(
                            ratio(revenueErrorSum, revenueActual),
                            ratio(revenuePredicted - revenueActual, revenueActual)),
                    new StoreSalesForecastDtos.MetricBacktest(
                            ratio(unitErrorSum, unitActual),
                            ratio(unitPredicted - unitActual, unitActual)));
        }
        return new StoreSalesForecastEngine.Computation(forecast, weeks(forecast), totals, backtest);
    }

    /**
     * Reconstructs a continuous, strictly causal daily backtest for display.
     * Origins are contiguous horizon-length blocks (weekly for 7d, every four
     * weeks for 28d), so every completed day appears exactly once and its
     * prediction only uses sales available before its block's first day. The
     * older weekly-origin evaluation used for headline WAPE remains unchanged.
     */
    static List<StoreSalesForecastDtos.BacktestPoint> backtestHistory(
            List<LocalDate> dates, List<Double> revenue, List<Double> units, Set<LocalDate> closures,
            Map<LocalDate, String> holidayTypes, int horizonDays, Config config) {
        if (dates == null || revenue == null || units == null
                || dates.size() != revenue.size() || dates.size() != units.size()) {
            throw new IllegalArgumentException("History series must be aligned");
        }
        if (dates.size() < MIN_SEASONAL_HISTORY_DAYS) return List.of();
        for (int index = 1; index < dates.size(); index++) {
            if (!dates.get(index).equals(dates.get(index - 1).plusDays(1))) {
                throw new IllegalArgumentException("History dates must be consecutive");
            }
        }
        int horizon = Math.max(1, Math.min(horizonDays, 90));
        if (horizon % 7 != 0) {
            throw new IllegalArgumentException("Backtest history horizon must be a whole number of weeks");
        }

        int historyDays = dates.size();
        double[] rev = clean(revenue);
        double[] unit = clean(units);
        boolean[] closed = new boolean[historyDays];
        for (int index = 0; index < historyDays; index++) closed[index] = isClosed(closures, dates.get(index));
        Map<LocalDate, String> holidays = holidayTypes == null ? Map.of() : holidayTypes;
        boolean retailEvents = config.retailEventRidge() > 0d;
        double[][] design = new double[historyDays][];
        for (int index = 0; index < historyDays; index++) {
            design[index] = features(dates.get(index), holidays, config.harmonics(), retailEvents);
        }

        List<Integer> allOrigins = backtestOrigins(dates, MAX_CALIBRATION_ORIGINS, horizon);
        List<Integer> evalOrigins = backtestOrigins(dates, MAX_BACKTEST_FOLDS, horizon);
        if (allOrigins.isEmpty() || evalOrigins.isEmpty() || allOrigins.size() < evalOrigins.size()) {
            return List.of();
        }
        int evalOffset = allOrigins.size() - evalOrigins.size();
        for (int index = 0; index < evalOrigins.size(); index++) {
            if (!evalOrigins.get(index).equals(allOrigins.get(evalOffset + index))) {
                throw new IllegalStateException("Calibration and evaluation origins must align");
            }
        }

        BacktestBases bases = backtestBases(design, rev, closed, dates, allOrigins, horizon, config, closures);
        int stride = horizon / 7;
        int firstEval = (evalOrigins.size() - 1) % stride;
        List<StoreSalesForecastDtos.BacktestPoint> points = new ArrayList<>();
        int cycle = 0;
        for (int ev = firstEval; ev < evalOrigins.size(); ev += stride) {
            cycle++;
            int origin = evalOrigins.get(ev);
            int allIndex = evalOffset + ev;
            for (int offset = 0; offset < horizon; offset++) {
                int targetIndex = origin + offset;
                LocalDate target = dates.get(targetIndex);
                boolean targetClosed = isClosed(closures, target);
                double rp = targetClosed ? 0d : bases.baseDaily()[allIndex][offset] * bases.factors()[allIndex];
                double up = targetClosed ? 0d
                        : StoreSalesForecastEngine.predict(dates, unit, origin, target, closures);
                points.add(new StoreSalesForecastDtos.BacktestPoint(target,
                        StoreSalesForecastEngine.round(rev[targetIndex], true),
                        StoreSalesForecastEngine.round(unit[targetIndex], false),
                        StoreSalesForecastEngine.round(rp, true),
                        StoreSalesForecastEngine.round(up, false),
                        offset + 1, cycle, targetClosed));
            }
        }
        return List.copyOf(points);
    }

    private static StoreSalesForecastDtos.MetricTotal total(List<Double> p50, List<Double> residuals, boolean money) {
        double totalMedian = StoreSalesForecastEngine.round(sum(p50), money);
        double error80 = residuals.size() < 2 ? 0d : positive(StoreSalesForecastEngine.quantile(residuals, 0.80));
        double error90 = residuals.size() < 2 ? 0d : positive(StoreSalesForecastEngine.quantile(residuals, 0.90));
        return new StoreSalesForecastDtos.MetricTotal(totalMedian,
                StoreSalesForecastEngine.round(totalMedian + error80, money),
                StoreSalesForecastEngine.round(totalMedian + error90, money));
    }

    /**
     * Sunday-aligned weekly origins. Both horizons share the same origins so
     * each reported cell uses the same dates; an origin is eligible only when
     * the full evaluation horizon (at least 28 days) exists after it.
     */
    static List<Integer> backtestOrigins(List<LocalDate> dates) {
        return backtestOrigins(dates, MAX_BACKTEST_FOLDS, EVALUATION_HORIZON_DAYS);
    }

    static List<Integer> backtestOrigins(List<LocalDate> dates, int maxFolds, int horizonDays) {
        int n = dates.size();
        int reserved = Math.max(1, horizonDays);
        int latestAllowed = n - reserved;
        if (latestAllowed < MIN_SEASONAL_HISTORY_DAYS) return List.of();
        DayOfWeek day = dates.get(latestAllowed).getDayOfWeek();
        int daysSinceSunday = day == DayOfWeek.SUNDAY ? 0 : day.getValue();
        int last = latestAllowed - daysSinceSunday;
        if (last < MIN_SEASONAL_HISTORY_DAYS) return List.of();
        int available = (last - MIN_SEASONAL_HISTORY_DAYS) / 7 + 1;
        int folds = Math.min(maxFolds, available);
        int first = last - (folds - 1) * 7;
        List<Integer> origins = new ArrayList<>(folds);
        for (int origin = first; origin <= last; origin += 7) origins.add(origin);
        return origins;
    }

    /**
     * Correct each origin using only origins whose complete target window is
     * already observed. Weekly spacing means ceil(horizon/7) prior folds are
     * the newest usable ones. A correction is a power-shrunk bias factor.
     */
    static double[] calibrationFactors(double[] predictedTotals, double[] actualTotals,
                                       int horizonDays, BiasCalibration calibration) {
        int n = predictedTotals.length;
        double[] factors = new double[n];
        Arrays.fill(factors, 1d);
        if (calibration.mode() == CalibrationMode.NONE) return factors;
        int leadFolds = (horizonDays + 6) / 7;
        for (int t = 0; t < n; t++) {
            int eligible = t - leadFolds;
            if (eligible < 0) continue;
            double factor = trailingCorrection(predictedTotals, actualTotals, eligible, horizonDays, calibration);
            if (factor > 0d && Double.isFinite(factor)) factors[t] = factor;
        }
        return factors;
    }

    private static double trailingCorrection(double[] predictedTotals, double[] actualTotals,
                                             int eligibleLast, int horizonDays, BiasCalibration calibration) {
        if (eligibleLast < 0 || calibration.mode() == CalibrationMode.NONE) return 1d;
        int first = Math.max(0, eligibleLast - calibration.maxCompletedOrigins() + 1);
        if (calibration.mode() == CalibrationMode.WINSOR_RATIO_SUM) {
            double sum = 0d;
            int count = 0;
            for (int j = first; j <= eligibleLast; j++) {
                if (!(predictedTotals[j] > 0d) || !(actualTotals[j] > 0d)) continue;
                double ratio = predictedTotals[j] / actualTotals[j];
                ratio = Math.max(WINSOR_LOW, Math.min(WINSOR_HIGH, ratio));
                sum += ratio;
                count++;
            }
            if (count == 0 || !(sum > 0d)) return 1d;
            double meanRatio = sum / count;
            return Math.pow(1d / meanRatio, calibration.shrink());
        }
        if (calibration.mode() == CalibrationMode.RATIO_SUM) {
            double actualSum = 0d;
            double predictedSum = 0d;
            for (int j = first; j <= eligibleLast; j++) {
                if (!(predictedTotals[j] > 0d) || !(actualTotals[j] > 0d)) continue;
                actualSum += actualTotals[j];
                predictedSum += predictedTotals[j];
            }
            if (!(actualSum > 0d) || !(predictedSum > 0d)) return 1d;
            return Math.pow(actualSum / predictedSum, calibration.shrink());
        }
        double[] ratios = new double[eligibleLast - first + 1];
        int count = 0;
        for (int j = first; j <= eligibleLast; j++) {
            if (!(predictedTotals[j] > 0d) || !(actualTotals[j] >= 0d)) continue;
            ratios[count++] = actualTotals[j] / predictedTotals[j];
        }
        if (count == 0) return 1d;
        double[] used = Arrays.copyOf(ratios, count);
        Arrays.sort(used);
        double median = count % 2 == 1 ? used[count / 2]
                : (used[count / 2 - 1] + used[count / 2]) / 2d;
        if (!(median > 0d) || !Double.isFinite(median)) return 1d;
        return Math.pow(median, calibration.shrink());
    }

    private static Fit fit(double[][] design, double[] values, boolean[] closed, int origin, Config config) {
        int trainable = 0;
        double weightSum = 0d;
        for (int index = 0; index < origin; index++) {
            if (closed[index] || !(values[index] > 0d) || !Double.isFinite(values[index])) continue;
            trainable++;
            weightSum += Math.exp(-(origin - 1 - index) * LN2 / config.halfLifeDays());
        }
        if (trainable == 0 || !(weightSum > 0d)) return new Fit(new double[design[0].length], 1d);
        double meanWeight = weightSum / trainable;
        int p = design[0].length;
        double[][] gram = new double[p][p];
        double[] rhs = new double[p];
        for (int index = 0; index < origin; index++) {
            if (closed[index] || !(values[index] > 0d) || !Double.isFinite(values[index])) continue;
            double weight = Math.exp(-(origin - 1 - index) * LN2 / config.halfLifeDays()) / meanWeight;
            double[] row = design[index];
            double y = Math.log(values[index]);
            for (int a = 0; a < p; a++) {
                if (row[a] == 0d) continue;
                rhs[a] += weight * row[a] * y;
                for (int b = a; b < p; b++) {
                    if (row[b] == 0d) continue;
                    gram[a][b] += weight * row[a] * row[b];
                }
            }
        }
        int holidayStart = 7 + 2 * config.harmonics();
        for (int a = 0; a < p; a++) {
            for (int b = 0; b < a; b++) gram[a][b] = gram[b][a];
            if (a == 0) {
                gram[a][a] += INTERCEPT_RIDGE;
            } else if (a < 7) {
                gram[a][a] += config.weekdayRidge();
            } else if (a < holidayStart) {
                int harmonic = (a - 7) / 2 + 1;
                gram[a][a] += config.annualRidge() * Math.pow(harmonic, config.harmonicDecay());
            } else if (a < holidayStart + HOLIDAY_TYPES.size()) {
                gram[a][a] += config.annualRidge() * config.holidayRidgeMultiplier();
            } else {
                // One fixed-date retail-calendar event: Christmas Eve.  Its
                // shrinkage is independent of the rare statutory holiday
                // types so a recurring two-store peak is not erased.
                gram[a][a] += config.retailEventRidge();
            }
        }
        double[] beta = solve(gram, rhs);
        double numerator = 0d;
        double denominator = 0d;
        for (int index = 0; index < origin; index++) {
            if (closed[index] || !(values[index] > 0d) || !Double.isFinite(values[index])) continue;
            double weight = Math.exp(-(origin - 1 - index) * LN2 / config.halfLifeDays()) / meanWeight;
            double residual = Math.log(values[index]) - dot(beta, design[index]);
            numerator += weight * Math.exp(Math.min(50d, Math.max(-50d, residual)));
            denominator += weight;
        }
        double smearing = numerator > 0d && Double.isFinite(numerator / denominator) ? numerator / denominator : 1d;
        return new Fit(beta, smearing);
    }

    private static double[] features(LocalDate date, Map<LocalDate, String> holidayTypes, int harmonics,
                                     boolean retailEvents) {
        int p = 7 + 2 * harmonics + HOLIDAY_TYPES.size() + (retailEvents ? 1 : 0);
        double[] x = new double[p];
        x[0] = 1d;
        int weekday = date.getDayOfWeek().getValue();
        if (weekday >= 2) x[weekday - 1] = 1d; // Tuesday..Sunday; Monday is the reference.
        double angle = TWO_PI * date.getDayOfYear() / YEAR_DAYS;
        for (int k = 1; k <= harmonics; k++) {
            x[7 + 2 * (k - 1)] = Math.sin(k * angle);
            x[8 + 2 * (k - 1)] = Math.cos(k * angle);
        }
        String holiday = holidayTypes.get(date);
        if (holiday != null) {
            int holidayIndex = HOLIDAY_TYPES.indexOf(holiday);
            if (holidayIndex >= 0) x[7 + 2 * harmonics + holidayIndex] = 1d;
        }
        if (retailEvents && date.getMonthValue() == 12 && date.getDayOfMonth() == 24) {
            x[p - 1] = 1d;
        }
        return x;
    }

    private static double prediction(Fit fit, double[] row) {
        return Math.exp(dot(fit.beta, row)) * fit.smearing;
    }

    private static double dot(double[] a, double[] b) {
        double sum = 0d;
        for (int index = 0; index < a.length; index++) sum += a[index] * b[index];
        return sum;
    }

    /** Gaussian elimination with partial pivoting on a small symmetric positive-definite system. */
    private static double[] solve(double[][] matrix, double[] rhs) {
        int n = rhs.length;
        double[][] a = new double[n][n];
        for (int i = 0; i < n; i++) a[i] = Arrays.copyOf(matrix[i], n);
        double[] b = Arrays.copyOf(rhs, n);
        for (int col = 0; col < n; col++) {
            int pivot = col;
            for (int row = col + 1; row < n; row++) {
                if (Math.abs(a[row][col]) > Math.abs(a[pivot][col])) pivot = row;
            }
            if (Math.abs(a[pivot][col]) < 1e-14d) throw new IllegalStateException("Singular seasonal forecast design");
            if (pivot != col) {
                double[] swapRow = a[pivot]; a[pivot] = a[col]; a[col] = swapRow;
                double swap = b[pivot]; b[pivot] = b[col]; b[col] = swap;
            }
            double diagonal = a[col][col];
            for (int row = col + 1; row < n; row++) {
                double factor = a[row][col] / diagonal;
                if (factor == 0d) continue;
                a[row][col] = 0d;
                for (int k = col + 1; k < n; k++) a[row][k] -= factor * a[col][k];
                b[row] -= factor * b[col];
            }
        }
        double[] x = new double[n];
        for (int row = n - 1; row >= 0; row--) {
            double value = b[row];
            for (int k = row + 1; k < n; k++) value -= a[row][k] * x[k];
            x[row] = value / a[row][row];
        }
        return x;
    }

    private static List<StoreSalesForecastDtos.WeekSummary> weeks(List<StoreSalesForecastDtos.ForecastDay> forecast) {
        List<StoreSalesForecastDtos.WeekSummary> weeks = new ArrayList<>();
        for (int start = 0, number = 1; start < forecast.size(); start += 7, number++) {
            int end = Math.min(start + 7, forecast.size());
            double revenue = 0d;
            double units = 0d;
            for (int index = start; index < end; index++) {
                revenue += forecast.get(index).netRevenueP50();
                units += forecast.get(index).unitsP50();
            }
            weeks.add(new StoreSalesForecastDtos.WeekSummary(number, forecast.get(start).date(),
                    forecast.get(end - 1).date(), StoreSalesForecastEngine.round(revenue, true),
                    StoreSalesForecastEngine.round(units, false)));
        }
        return weeks;
    }

    private static boolean isClosed(Set<LocalDate> closures, LocalDate day) {
        return closures != null && closures.contains(day);
    }

    private static double[] clean(List<Double> values) {
        double[] clean = new double[values.size()];
        for (int index = 0; index < values.size(); index++) {
            Double value = values.get(index);
            clean[index] = value == null || !Double.isFinite(value) ? 0d : Math.max(0d, value);
        }
        return clean;
    }

    private static double positive(double value) {
        return Math.max(0d, value);
    }

    private static double sum(List<Double> values) {
        double total = 0d;
        for (Double value : values) total += value;
        return total;
    }

    private static Double ratio(double numerator, double denominator) {
        if (!(denominator > 0d) || !Double.isFinite(numerator) || !Double.isFinite(denominator)) return null;
        return Math.round(numerator / denominator * 10000d) / 10000d;
    }
}
