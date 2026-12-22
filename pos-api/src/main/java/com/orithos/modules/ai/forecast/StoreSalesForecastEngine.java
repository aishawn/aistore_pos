package com.orithos.modules.ai.forecast;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Transparent store-level baseline, deliberately independent from the
 * per-product replenishment model.
 *
 * <p>Each target (net revenue and units) is forecast separately. The median is
 * the average of the last four observed values for the same weekday, ignoring
 * explicit closures. This is a deliberately small model: it has no annual,
 * holiday, promotion or trend terms, so it can only be as good as the recent
 * weekly pattern. Accuracy and planning bounds are measured by replaying the
 * same rule at earlier origins with no future observations.</p>
 */
final class StoreSalesForecastEngine {
    static final String MODEL = "weekday_mean_4w_v1";
    static final String MODEL_VERSION = "store-weekly-1";
    static final int MIN_HISTORY_DAYS = 28;
    static final int WEEKDAY_LOOKBACK_WEEKS = 4;
    static final int MIN_BACKTEST_TRAIN_DAYS = 56;
    static final int BACKTEST_STEP_DAYS = 7;
    static final int CHART_HISTORY_DAYS = 56;
    static final int MIN_ERROR_SAMPLES = 14;

    private StoreSalesForecastEngine() { }

    record Computation(
            List<StoreSalesForecastDtos.ForecastDay> forecast,
            List<StoreSalesForecastDtos.WeekSummary> weeks,
            StoreSalesForecastDtos.ForecastTotals totals,
            StoreSalesForecastDtos.Backtest backtest
    ) { }

    static Computation compute(List<LocalDate> dates, List<Double> revenue, List<Double> units,
                               Set<LocalDate> knownClosures, int horizonDays) {
        int horizon = Math.max(1, Math.min(horizonDays, 90));
        if (dates == null || revenue == null || units == null
                || dates.size() != revenue.size() || dates.size() != units.size()) {
            throw new IllegalArgumentException("History series must be aligned");
        }
        if (dates.size() < MIN_HISTORY_DAYS) {
            return new Computation(List.of(), List.of(), null, emptyBacktest(horizon, 0));
        }
        for (int index = 1; index < dates.size(); index++) {
            if (!dates.get(index).equals(dates.get(index - 1).plusDays(1))) {
                throw new IllegalArgumentException("History dates must be consecutive");
            }
        }
        double[] rev = clean(revenue);
        double[] unit = clean(units);
        int historyDays = dates.size();
        LocalDate completeThrough = dates.get(historyDays - 1);
        TargetForecast revenueForecast = forecastTarget(dates, rev, knownClosures, horizon, historyDays, true);
        TargetForecast unitsForecast = forecastTarget(dates, unit, knownClosures, horizon, historyDays, false);
        List<StoreSalesForecastDtos.ForecastDay> forecast = new ArrayList<>(horizon);
        for (int offset = 0; offset < horizon; offset++) {
            LocalDate day = completeThrough.plusDays(offset + 1L);
            forecast.add(new StoreSalesForecastDtos.ForecastDay(
                    day,
                    revenueForecast.p50().get(offset), revenueForecast.p80().get(offset), revenueForecast.p90().get(offset),
                    unitsForecast.p50().get(offset), unitsForecast.p80().get(offset), unitsForecast.p90().get(offset),
                    knownClosures != null && knownClosures.contains(day)));
        }
        return new Computation(
                List.copyOf(forecast),
                weeks(forecast),
                new StoreSalesForecastDtos.ForecastTotals(
                        revenueForecast.total(), unitsForecast.total()),
                backtest(dates, rev, unit, knownClosures, horizon, historyDays));
    }

    private record TargetForecast(
            List<Double> p50,
            List<Double> p80,
            List<Double> p90,
            StoreSalesForecastDtos.MetricTotal total
    ) { }

    private static TargetForecast forecastTarget(List<LocalDate> dates, double[] values,
                                                  Set<LocalDate> closures, int horizon,
                                                  int historyDays, boolean money) {
        LocalDate completeThrough = dates.get(historyDays - 1);
        List<Double> p50 = new ArrayList<>(horizon);
        for (int offset = 0; offset < horizon; offset++) {
            LocalDate target = completeThrough.plusDays(offset + 1L);
            p50.add(isClosed(closures, target) ? 0d
                    : round(predict(dates, values, historyDays, target, closures), money));
        }
        List<Double> oneStepErrors = oneStepErrors(dates, values, closures, historyDays);
        double error80 = oneStepErrors.size() < MIN_ERROR_SAMPLES ? 0d : positive(quantile(oneStepErrors, 0.80));
        double error90 = oneStepErrors.size() < MIN_ERROR_SAMPLES ? 0d : positive(quantile(oneStepErrors, 0.90));
        List<Double> p80 = new ArrayList<>(horizon);
        List<Double> p90 = new ArrayList<>(horizon);
        for (int offset = 0; offset < horizon; offset++) {
            LocalDate target = completeThrough.plusDays(offset + 1L);
            if (isClosed(closures, target)) {
                // A known closure is a deterministic zero day, not a distribution.
                p80.add(0d);
                p90.add(0d);
            } else {
                double scale = Math.sqrt(offset + 1d);
                double median = p50.get(offset);
                p80.add(round(median + error80 * scale, money));
                p90.add(round(median + error90 * scale, money));
            }
        }

        List<Double> totalP50 = List.of(round(sum(p50), money));
        List<Double> totalP80 = new ArrayList<>();
        List<Double> totalP90 = new ArrayList<>();
        List<Double> horizonErrors = horizonErrors(dates, values, closures, horizon, historyDays);
        double totalError80 = horizonErrors.size() < 2 ? 0d : positive(quantile(horizonErrors, 0.80));
        double totalError90 = horizonErrors.size() < 2 ? 0d : positive(quantile(horizonErrors, 0.90));
        double totalMedian = totalP50.getFirst();
        totalP80.add(round(totalMedian + totalError80, money));
        totalP90.add(round(totalMedian + totalError90, money));
        return new TargetForecast(p50, p80, p90, new StoreSalesForecastDtos.MetricTotal(
                totalMedian, totalP80.getFirst(), totalP90.getFirst()));
    }

    private static StoreSalesForecastDtos.Backtest backtest(List<LocalDate> dates, double[] revenue, double[] units,
                                                             Set<LocalDate> closures, int horizon, int historyDays) {
        List<Double> revenueErrors = new ArrayList<>();
        List<Double> unitErrors = new ArrayList<>();
        List<Double> revenueResiduals = new ArrayList<>();
        List<Double> unitResiduals = new ArrayList<>();
        LocalDate firstOrigin = null;
        LocalDate lastOrigin = null;
        double revenueActual = 0d;
        double revenuePredicted = 0d;
        double unitActual = 0d;
        double unitPredicted = 0d;
        if (historyDays > MIN_BACKTEST_TRAIN_DAYS) {
            for (int origin = MIN_BACKTEST_TRAIN_DAYS; origin + horizon <= historyDays; origin += BACKTEST_STEP_DAYS) {
                double rPred = 0d;
                double uPred = 0d;
                double rActual = 0d;
                double uActual = 0d;
                for (int offset = 0; offset < horizon; offset++) {
                    LocalDate target = dates.get(origin + offset);
                    boolean closed = isClosed(closures, target);
                    rPred += closed ? 0d : predict(dates, revenue, origin, target, closures);
                    uPred += closed ? 0d : predict(dates, units, origin, target, closures);
                    rActual += revenue[origin + offset];
                    uActual += units[origin + offset];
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
        }
        int folds = revenueErrors.size();
        StoreSalesForecastDtos.MetricBacktest revenueMetrics = folds == 0 ? new StoreSalesForecastDtos.MetricBacktest(null, null)
                : new StoreSalesForecastDtos.MetricBacktest(
                ratio(sum(revenueErrors), revenueActual), ratio(revenuePredicted - revenueActual, revenueActual));
        StoreSalesForecastDtos.MetricBacktest unitMetrics = folds == 0 ? new StoreSalesForecastDtos.MetricBacktest(null, null)
                : new StoreSalesForecastDtos.MetricBacktest(
                ratio(sum(unitErrors), unitActual), ratio(unitPredicted - unitActual, unitActual));
        return new StoreSalesForecastDtos.Backtest(folds, MIN_BACKTEST_TRAIN_DAYS, firstOrigin, lastOrigin,
                revenueMetrics, unitMetrics);
    }

    /**
     * One completed day ahead at every historical origin, using only data that
     * existed before that day. The upper daily planning band scales these
     * errors by sqrt(lead), a simple uncertainty growth rule rather than a
     * claim of a calibrated statistical distribution.
     */
    private static List<Double> oneStepErrors(List<LocalDate> dates, double[] values,
                                               Set<LocalDate> closures, int historyDays) {
        List<Double> errors = new ArrayList<>();
        for (int index = MIN_HISTORY_DAYS; index < historyDays; index++) {
            LocalDate target = dates.get(index);
            if (isClosed(closures, target)) continue;
            double predicted = predict(dates, values, index, target, closures);
            errors.add(values[index] - predicted);
        }
        return errors;
    }

    private static List<Double> horizonErrors(List<LocalDate> dates, double[] values,
                                               Set<LocalDate> closures, int horizon, int historyDays) {
        List<Double> errors = new ArrayList<>();
        if (historyDays <= MIN_BACKTEST_TRAIN_DAYS) return errors;
        for (int origin = MIN_BACKTEST_TRAIN_DAYS; origin + horizon <= historyDays; origin += BACKTEST_STEP_DAYS) {
            double predicted = 0d;
            double actual = 0d;
            for (int offset = 0; offset < horizon; offset++) {
                LocalDate target = dates.get(origin + offset);
                predicted += isClosed(closures, target) ? 0d : predict(dates, values, origin, target, closures);
                actual += values[origin + offset];
            }
            errors.add(actual - predicted);
        }
        return errors;
    }

    /**
     * Mean of the last four non-closed observations with the target weekday.
     * Values before {@code endExclusive} are the only values considered.
     */
    static double predict(List<LocalDate> dates, double[] values, int endExclusive,
                          LocalDate target, Set<LocalDate> closures) {
        if (isClosed(closures, target)) return 0d;
        int weekday = target.getDayOfWeek().getValue();
        double sum = 0d;
        int used = 0;
        for (int index = endExclusive - 1; index >= 0 && used < WEEKDAY_LOOKBACK_WEEKS; index--) {
            if (dates.get(index).getDayOfWeek().getValue() != weekday || isClosed(closures, dates.get(index))) continue;
            sum += values[index];
            used++;
        }
        if (used > 0) return sum / used;
        double fallback = 0d;
        int observed = 0;
        for (int index = endExclusive - 1; index >= 0 && observed < 28; index--) {
            if (isClosed(closures, dates.get(index))) continue;
            fallback += values[index];
            observed++;
        }
        return observed == 0 ? 0d : fallback / observed;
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
                    forecast.get(end - 1).date(), round(revenue, true), round(units, false)));
        }
        return weeks;
    }

    /**
     * Previous period is the same number of completed days immediately before
     * the forecast. Year-ago uses a 364-day shift so weekdays line up.
     */
    static StoreSalesForecastDtos.Comparisons comparisons(
            Map<LocalDate, StoreSalesForecastDtos.DailyHistory> allCompleted,
            List<StoreSalesForecastDtos.ForecastDay> forecast,
            StoreSalesForecastDtos.ForecastTotals totals) {
        if (forecast.isEmpty() || totals == null) {
            StoreSalesForecastDtos.PeriodComparison none = new StoreSalesForecastDtos.PeriodComparison(
                    false, null, null, null, null, null, null);
            return new StoreSalesForecastDtos.Comparisons(none, none);
        }
        int horizon = forecast.size();
        LocalDate start = forecast.getFirst().date();
        LocalDate end = forecast.getLast().date();
        LocalDate completeThrough = start.minusDays(1);
        LocalDate previousFrom = completeThrough.minusDays(horizon - 1L);
        StoreSalesForecastDtos.PeriodComparison previous = periodComparison(
                allCompleted, previousFrom, completeThrough, totals.netRevenue().p50(), totals.units().p50());
        LocalDate yearFrom = start.minusDays(364);
        LocalDate yearTo = end.minusDays(364);
        StoreSalesForecastDtos.PeriodComparison yearAgo = periodComparison(
                allCompleted, yearFrom, yearTo, totals.netRevenue().p50(), totals.units().p50());
        return new StoreSalesForecastDtos.Comparisons(previous, yearAgo);
    }

    private static StoreSalesForecastDtos.PeriodComparison periodComparison(
            Map<LocalDate, StoreSalesForecastDtos.DailyHistory> allCompleted,
            LocalDate from, LocalDate to, double forecastRevenue, double forecastUnits) {
        double revenue = 0d;
        double units = 0d;
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            StoreSalesForecastDtos.DailyHistory point = allCompleted.get(day);
            if (point == null) {
                return new StoreSalesForecastDtos.PeriodComparison(false, from, to, null, null, null, null);
            }
            revenue += point.netRevenue();
            units += point.units();
        }
        return new StoreSalesForecastDtos.PeriodComparison(true, from, to, round(revenue, true), round(units, false),
                pctChange(forecastRevenue, revenue), pctChange(forecastUnits, units));
    }

    private static Double pctChange(double forecast, double actual) {
        if (actual <= 0d) return null;
        return round((forecast - actual) / actual * 100d, false);
    }

    static String confidence(int historyDays, StoreSalesForecastDtos.Backtest backtest) {
        if (historyDays < MIN_HISTORY_DAYS || backtest == null || backtest.folds() < 2
                || backtest.netRevenue().wape() == null || historyDays < 84 || backtest.folds() < 4) {
            return "LOW";
        }
        // A full year would still be needed before HIGH; this baseline has no
        // annual seasonality term, so it should never imply more certainty.
        if (historyDays >= 364 && backtest.folds() >= 8 && backtest.netRevenue().wape() <= 0.10
                && Math.abs(backtest.netRevenue().bias()) <= 0.05) {
            return "MEDIUM";
        }
        return backtest.netRevenue().wape() <= 0.12 && Math.abs(backtest.netRevenue().bias()) <= 0.08
                ? "MEDIUM" : "LOW";
    }

    private static StoreSalesForecastDtos.Backtest emptyBacktest(int horizon, int folds) {
        return new StoreSalesForecastDtos.Backtest(folds, MIN_BACKTEST_TRAIN_DAYS, null, null,
                new StoreSalesForecastDtos.MetricBacktest(null, null),
                new StoreSalesForecastDtos.MetricBacktest(null, null));
    }

    private static double[] clean(List<Double> values) {
        double[] clean = new double[values.size()];
        for (int index = 0; index < values.size(); index++) {
            Double value = values.get(index);
            double usable = value == null || !Double.isFinite(value) ? 0d : Math.max(0d, value);
            clean[index] = usable;
        }
        return clean;
    }

    private static boolean isClosed(Set<LocalDate> closures, LocalDate day) {
        return closures != null && closures.contains(day);
    }

    private static double positive(double value) {
        return Math.max(0d, value);
    }

    static double quantile(List<Double> values, double probability) {
        if (values == null || values.isEmpty()) return 0d;
        double[] sorted = values.stream().filter(java.util.Objects::nonNull).mapToDouble(Double::doubleValue).sorted().toArray();
        if (sorted.length == 0) return 0d;
        double position = Math.max(0d, Math.min(1d, probability)) * (sorted.length - 1);
        int lower = (int) Math.floor(position);
        int upper = Math.min(sorted.length - 1, lower + 1);
        double weight = position - lower;
        return sorted[lower] * (1d - weight) + sorted[upper] * weight;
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

    static double round(double value, boolean money) {
        double factor = money ? 100d : 100d;
        return Math.round(value * factor) / factor;
    }
}
