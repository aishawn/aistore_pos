package com.orithos.modules.ai.forecast;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Store-weekly v2 for net revenue.
 *
 * <p>A small, deterministic, recency-weighted ridge regression on
 * {@code log(net revenue)}. Features are an intercept, six weekday indicators,
 * one smooth annual harmonic (sin/cos of day-of-year) and Victoria public
 * holiday-type indicators. The annual harmonic and holiday terms are why this
 * model can extrapolate beyond the last four same-weekday observations. Ridge
 * shrinks noisy terms; the recency half-life lets the local level adapt.
 * Predictions are converted back to dollars with Duan's smearing factor so the
 * median is an estimate of the arithmetic mean. Units deliberately remain the
 * transparent four-week weekday baseline: this iteration targets net revenue
 * only. Explicit closures always produce zero.</p>
 *
 * <p>All computations are causal: a fit for origin {@code endExclusive} uses
 * only observations before that index. The backtest uses at most the most
 * recent 88 Sunday-aligned weekly origins, and both 7d and 28d horizons are
 * scored on the same origins (requiring 28 future days). The two store profiles
 * were selected offline on the same rolling-origin design; see the delivery
 * report for the ablations and gate table.</p>
 */
final class StoreSalesSeasonalForecastEngine {
    static final String MODEL = "store_weekday_seasonal_ridge_v2";
    static final String MODEL_VERSION = "store-weekly-2";
    static final int MIN_SEASONAL_HISTORY_DAYS = 365;
    static final int EVALUATION_HORIZON_DAYS = 28;
    static final int MAX_BACKTEST_FOLDS = 88;
    static final int MIN_ERROR_SAMPLES = 14;
    private static final double LN2 = Math.log(2d);
    private static final double YEAR_DAYS = 365.25d;
    private static final double TWO_PI = 2d * Math.PI;
    private static final double INTERCEPT_RIDGE = 1e-8d;

    /** Holiday dummies are fixed in this order so design columns are stable. */
    static final List<String> HOLIDAY_TYPES = List.of(
            "new_year", "australia_day", "labour_day", "good_friday", "easter_saturday",
            "easter_sunday", "easter_monday", "anzac_day", "kings_birthday",
            "afl_grand_final_friday", "melbourne_cup", "christmas", "boxing_day");

    private static final int HOLIDAY_START = 9;

    record Config(double halfLifeDays, double weekdayAndSeasonRidge, double holidayRidgeMultiplier) {
        Config {
            if (!(halfLifeDays > 0d) || !(weekdayAndSeasonRidge > 0d) || !(holidayRidgeMultiplier >= 0d)) {
                throw new IllegalArgumentException("Invalid seasonal forecast profile");
            }
        }
    }

    /** Store-specific profiles fitted offline; unknown outlets use a conservative default. */
    static Config configForOutlet(long outletId) {
        if (outletId == 87L) return new Config(42d, 1d, 5d);      // SKR, Cellarbrations at St Kilda Road
        if (outletId == 205L) return new Config(180d, 20d, 0.2d); // SCA, Savvy Cellars Altona
        return new Config(90d, 10d, 1d);
    }

    private StoreSalesSeasonalForecastEngine() { }

    private record Fit(double[] beta, double smearing) { }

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
        double[][] design = new double[historyDays][];
        for (int index = 0; index < historyDays; index++) design[index] = features(dates.get(index), holidays);

        LocalDate completeThrough = dates.get(historyDays - 1);
        List<Integer> origins = backtestOrigins(dates);
        Fit lastFit = fit(design, rev, closed, historyDays, config);

        List<Double> revenueP50 = new ArrayList<>(horizon);
        for (int offset = 0; offset < horizon; offset++) {
            LocalDate target = completeThrough.plusDays(offset + 1L);
            revenueP50.add(isClosed(closures, target) ? 0d
                    : StoreSalesForecastEngine.round(prediction(lastFit, features(target, holidays)), true));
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
        List<Double> revenueErrors = new ArrayList<>();
        List<Double> unitErrors = new ArrayList<>();
        List<Double> revenueResiduals = new ArrayList<>();
        List<Double> unitResiduals = new ArrayList<>();
        double revenueActual = 0d;
        double revenuePredicted = 0d;
        double unitActual = 0d;
        double unitPredicted = 0d;
        LocalDate firstOrigin = null;
        LocalDate lastOrigin = null;
        for (int origin : origins) {
            Fit fit = fit(design, rev, closed, origin, config);
            double rPred = 0d;
            double uPred = 0d;
            double rActual = 0d;
            double uActual = 0d;
            for (int offset = 0; offset < horizon; offset++) {
                int targetIndex = origin + offset;
                LocalDate target = dates.get(targetIndex);
                boolean targetClosed = isClosed(closures, target);
                double rp = targetClosed ? 0d : prediction(fit, design[targetIndex]);
                double up = targetClosed ? 0d
                        : StoreSalesForecastEngine.predict(dates, unit, origin, target, closures);
                if (offset == 0 && !targetClosed) {
                    revenueOneStep.add(rev[targetIndex] - rp);
                    unitOneStep.add(unit[targetIndex] - up);
                }
                rPred += rp;
                uPred += up;
                rActual += rev[targetIndex];
                uActual += unit[targetIndex];
            }
            revenueErrors.add(Math.abs(rPred - rActual));
            unitErrors.add(Math.abs(uPred - uActual));
            revenueResiduals.add(rActual - rPred);
            unitResiduals.add(uActual - uPred);
            revenueActual += rActual;
            revenuePredicted += rPred;
            unitActual += uActual;
            unitPredicted += uPred;
            if (firstOrigin == null) firstOrigin = dates.get(origin);
            lastOrigin = dates.get(origin);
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
        int folds = origins.size();
        StoreSalesForecastDtos.Backtest backtest;
        if (folds == 0) {
            backtest = new StoreSalesForecastDtos.Backtest(0, MIN_SEASONAL_HISTORY_DAYS, null, null,
                    new StoreSalesForecastDtos.MetricBacktest(null, null),
                    new StoreSalesForecastDtos.MetricBacktest(null, null));
        } else {
            backtest = new StoreSalesForecastDtos.Backtest(folds, MIN_SEASONAL_HISTORY_DAYS, firstOrigin, lastOrigin,
                    new StoreSalesForecastDtos.MetricBacktest(
                            ratio(sum(revenueErrors), revenueActual),
                            ratio(revenuePredicted - revenueActual, revenueActual)),
                    new StoreSalesForecastDtos.MetricBacktest(
                            ratio(sum(unitErrors), unitActual),
                            ratio(unitPredicted - unitActual, unitActual)));
        }
        return new StoreSalesForecastEngine.Computation(forecast, weeks(forecast), totals, backtest);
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
     * Sunday-aligned weekly origins, latest first. Both horizons use the same
     * origins, so an origin is eligible only when 28 complete target days exist.
     * Up to 88 folds keep the metric stable and comparable across requests.
     */
    static List<Integer> backtestOrigins(List<LocalDate> dates) {
        int n = dates.size();
        int latestAllowed = n - EVALUATION_HORIZON_DAYS;
        if (latestAllowed < MIN_SEASONAL_HISTORY_DAYS) return List.of();
        DayOfWeek day = dates.get(latestAllowed).getDayOfWeek();
        int daysSinceSunday = day == DayOfWeek.SUNDAY ? 0 : day.getValue();
        int last = latestAllowed - daysSinceSunday;
        if (last < MIN_SEASONAL_HISTORY_DAYS) return List.of();
        int available = (last - MIN_SEASONAL_HISTORY_DAYS) / 7 + 1;
        int folds = Math.min(MAX_BACKTEST_FOLDS, available);
        int first = last - (folds - 1) * 7;
        List<Integer> origins = new ArrayList<>(folds);
        for (int origin = first; origin <= last; origin += 7) origins.add(origin);
        return origins;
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
        for (int a = 0; a < p; a++) {
            for (int b = 0; b < a; b++) gram[a][b] = gram[b][a];
            gram[a][a] += a == 0 ? INTERCEPT_RIDGE
                    : (a >= HOLIDAY_START ? config.weekdayAndSeasonRidge() * config.holidayRidgeMultiplier()
                    : config.weekdayAndSeasonRidge());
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

    private static double[] features(LocalDate date, Map<LocalDate, String> holidayTypes) {
        int p = HOLIDAY_START + HOLIDAY_TYPES.size();
        double[] x = new double[p];
        x[0] = 1d;
        int weekday = date.getDayOfWeek().getValue();
        if (weekday >= 2) x[weekday - 1] = 1d; // Tuesday..Sunday; Monday is the reference.
        double angle = TWO_PI * date.getDayOfYear() / YEAR_DAYS;
        x[7] = Math.sin(angle);
        x[8] = Math.cos(angle);
        String holiday = holidayTypes.get(date);
        if (holiday != null) {
            int holidayIndex = HOLIDAY_TYPES.indexOf(holiday);
            if (holidayIndex >= 0) x[HOLIDAY_START + holidayIndex] = 1d;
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
