package com.orithos.modules.ai.forecast;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Store-level demand outlook for Reports and the Dashboard card.
 *
 * <p>Revenue is retail trading net sales ex GST in the store currency:
 * configured non-merchandise/accounting ledger lines are excluded. Units are
 * net sold quantity from the same retail lines. Both targets are forecast
 * independently; neither is derived from individual-product forecasts.</p>
 */
public final class StoreSalesForecastDtos {
    private StoreSalesForecastDtos() { }

    public record Response(
            @Schema(description = "VALID when a numeric outlook is available; INSUFFICIENT_HISTORY otherwise.")
            String status,
            @Schema(description = "Transparent store-level model identifier.")
            String model,
            @Schema(description = "Model revision.")
            String modelVersion,
            @Schema(description = "Opaque hash/identifier of the reportable ledger state used as input.")
            String sourceVersion,
            @Schema(description = "Store currency, always AUD in the current Orithos deployment.")
            String currency,
            @Schema(description = "Store IANA timezone.")
            String timezone,
            @Schema(description = "Server generation timestamp in UTC.")
            Instant generatedAt,
            @Schema(description = "Last completed store business day used for training.")
            LocalDate completeThrough,
            @Schema(description = "First forecast date (the day after completeThrough).")
            LocalDate forecastStartDate,
            @Schema(description = "Last forecast date.")
            LocalDate forecastEndDate,
            @Schema(description = "Requested forecast horizon in days.")
            int horizonDays,
            @Schema(description = "Completed calendar days available to the model.")
            int historyDaysUsed,
            @Schema(description = "Model quality label: VALID, INCOMPLETE or INSUFFICIENT_HISTORY.")
            String dataQuality,
            @Schema(description = "LOW, MEDIUM or HIGH; capped by the available history.")
            String confidence,
            @Schema(description = "Recent completed daily observations, oldest first.")
            List<DailyHistory> history,
            @Schema(description = "Today's in-progress sales, excluded from training and comparison.")
            TodaySales today,
            @Schema(description = "Daily net revenue and units forecast.")
            List<ForecastDay> forecast,
            @Schema(description = "Seven-day blocks for the selected horizon; only medians are additive.")
            List<WeekSummary> weeks,
            @Schema(description = "Recent category mix and its indicative contribution to the median outlook.")
            List<CategoryContribution> categories,
            @Schema(description = "Horizon totals. Upper bounds come from rolling forecast errors, not summed daily bounds.")
            ForecastTotals totals,
            @Schema(description = "Retrospective rolling-origin accuracy over completed days.")
            Backtest backtest,
            @Schema(description = "Like-for-like prior-period and year-ago comparisons.")
            Comparisons comparisons,
            @Schema(description = "Known limits of this first store-level baseline.")
            List<String> limitations,
            @Schema(description = "Daily publication state. Null on legacy stored responses; a provisional response is explicitly not a final publication.")
            Publication publication
    ) {
        public Response withPublication(Publication value) {
            return new Response(status, model, modelVersion, sourceVersion, currency, timezone, generatedAt,
                    completeThrough, forecastStartDate, forecastEndDate, horizonDays, historyDaysUsed,
                    dataQuality, confidence, history, today, forecast, weeks, categories, totals, backtest,
                    comparisons, limitations, value);
        }
    }

    /**
     * One immutable daily publication. A revision is a new row; the previous
     * revision remains available for audit. A response computed on demand
     * before the daily publication is explicitly PROVISIONAL and revision 0.
     */
    public record Publication(
            @Schema(description = "True only for a persisted daily final or one of its traceable revisions.")
            boolean finalized,
            @Schema(description = "Store business date on which this daily version was published.")
            LocalDate publicationDate,
            @Schema(description = "One-based immutable revision within publicationDate; 0 for a provisional preview.")
            int revision,
            @Schema(description = "When this revision was frozen.")
            Instant finalizedAt,
            @Schema(description = "DAILY_SCHEDULE, STARTUP_CATCHUP, MANUAL_INITIAL or MANUAL_REVISION; PROVISIONAL for an on-demand preview.")
            String trigger
    ) {
        public static Publication provisional() {
            return new Publication(false, null, 0, null, "PROVISIONAL");
        }
    }

    public record DailyHistory(
            @Schema(description = "Store business date.")
            LocalDate date,
            @Schema(description = "Observed retail trading net sales excluding GST; non-merchandise ledger lines excluded.")
            double netRevenue,
            @Schema(description = "Observed net units sold.")
            double units
    ) { }

    public record TodaySales(
            @Schema(description = "Current store business date.")
            LocalDate date,
            @Schema(description = "Retail trading net sales so far today; not a completed day.")
            double netRevenueSoFar,
            @Schema(description = "Net units so far today; not a completed day.")
            double unitsSoFar
    ) { }

    public record ForecastDay(
            @Schema(description = "Forecast business date.")
            LocalDate date,
            @Schema(description = "Median net revenue forecast.")
            double netRevenueP50,
            @Schema(description = "Upper planning bound for net revenue (80th error percentile scaled by lead time).")
            double netRevenueP80,
            @Schema(description = "Upper planning bound for net revenue (90th error percentile scaled by lead time).")
            double netRevenueP90,
            @Schema(description = "Median units forecast.")
            double unitsP50,
            @Schema(description = "Upper planning bound for units.")
            double unitsP80,
            @Schema(description = "Upper planning bound for units.")
            double unitsP90,
            @Schema(description = "True when the explicit Orithos trading calendar marks this day closed.")
            boolean closed
    ) { }

    public record WeekSummary(
            @Schema(description = "One-based block number from the start of the forecast.")
            int index,
            @Schema(description = "First day in the block.")
            LocalDate startDate,
            @Schema(description = "Last day in the block.")
            LocalDate endDate,
            @Schema(description = "Sum of median daily net revenue.")
            double netRevenueP50,
            @Schema(description = "Sum of median daily units.")
            double unitsP50
    ) { }

    public record CategoryContribution(
            @Schema(description = "Product category name, or Uncategorised.")
            String category,
            @Schema(description = "Share of recent net sales, from 0 to 1.")
            double share,
            @Schema(description = "Tax-exclusive item sales in the recent mix window.")
            double recentNetRevenue,
            @Schema(description = "Indicative median revenue contribution using the recent mix.")
            double forecastNetRevenueP50
    ) { }

    public record MetricTotal(
            @Schema(description = "Median total for the horizon.")
            double p50,
            @Schema(description = "Upper planning bound from rolling-origin horizon errors.")
            double p80,
            @Schema(description = "Upper planning bound from rolling-origin horizon errors.")
            double p90
    ) { }

    public record ForecastTotals(
            @Schema(description = "Net revenue total for the horizon.")
            MetricTotal netRevenue,
            @Schema(description = "Units total for the horizon.")
            MetricTotal units
    ) { }

    public record MetricBacktest(
            @Schema(description = "Weighted absolute percentage error; null when too few origins exist.")
            Double wape,
            @Schema(description = "Sum(forecast-actual)/sum(actual); positive means over-forecast.")
            Double bias
    ) { }

    public record Backtest(
            @Schema(description = "Number of non-overlapping evaluation origins advanced weekly.")
            int folds,
            @Schema(description = "Minimum completed days required before an origin is evaluated.")
            int minimumTrainingDays,
            @Schema(description = "First evaluated origin month or date.")
            LocalDate firstOrigin,
            @Schema(description = "Last evaluated origin date.")
            LocalDate lastOrigin,
            @Schema(description = "Retrospective horizon-total net revenue error.")
            MetricBacktest netRevenue,
            @Schema(description = "Retrospective horizon-total units error.")
            MetricBacktest units
    ) { }

    /**
     * One completed day in a reconstructed walk-forward backtest. Predictions
     * are P50 medians from the production model profile at the cycle's origin;
     * actual values are the same reportable store series used by the outlook.
     */
    public record BacktestPoint(
            @Schema(description = "Completed store business date.")
            LocalDate date,
            @Schema(description = "Observed retail net sales excluding GST.")
            double actualNetRevenue,
            @Schema(description = "Observed net units sold.")
            double actualUnits,
            @Schema(description = "Backtest P50 net sales forecast for this date.")
            double predictedNetRevenueP50,
            @Schema(description = "Backtest P50 units forecast for this date.")
            double predictedUnitsP50,
            @Schema(description = "One-based day ahead within its forecast cycle.")
            int leadDays,
            @Schema(description = "One-based non-overlapping forecast cycle, oldest first.")
            int cycle,
            @Schema(description = "True when the explicit Orithos trading calendar marks this day closed.")
            boolean closed
    ) { }

    /**
     * Reconstructed daily walk-forward history. Each horizon-length block is
     * forecast using only completed sales before that block starts. This is a
     * retrospective evaluation of the current production profile, not a set of
     * archived live forecast publications.
     */
    public record BacktestHistory(
            @Schema(description = "VALID when at least one completed backtest cycle exists; INSUFFICIENT_HISTORY otherwise.")
            String status,
            @Schema(description = "Transparent store-level model identifier evaluated in the backtest.")
            String model,
            @Schema(description = "Model revision.")
            String modelVersion,
            @Schema(description = "Store currency.")
            String currency,
            @Schema(description = "Store IANA timezone.")
            String timezone,
            @Schema(description = "Server generation timestamp in UTC.")
            Instant generatedAt,
            @Schema(description = "Last completed store business day available in the ledger.")
            LocalDate completeThrough,
            @Schema(description = "Last day actually scored in the series; null when no complete cycle exists. Earlier than completeThrough while the current cycle is still open.")
            LocalDate evaluatedThrough,
            @Schema(description = "Length of each non-overlapping forecast cycle and number of days ahead evaluated.")
            int horizonDays,
            @Schema(description = "Number of completed non-overlapping cycles in the series.")
            int cycles,
            @Schema(description = "Daily actual and backtest P50 values, oldest first.")
            List<BacktestPoint> series,
            @Schema(description = "Known limits of this reconstructed backtest.")
            List<String> limitations
    ) { }

    public record PeriodComparison(
            @Schema(description = "Whether both comparison periods are fully observed.")
            boolean available,
            @Schema(description = "First date of the reference period.")
            LocalDate from,
            @Schema(description = "Last date of the reference period.")
            LocalDate to,
            @Schema(description = "Observed net revenue for the reference period.")
            Double netRevenue,
            @Schema(description = "Observed net units for the reference period.")
            Double units,
            @Schema(description = "Median forecast vs reference net revenue, in percent.")
            Double netRevenueChangePct,
            @Schema(description = "Median forecast vs reference units, in percent.")
            Double unitsChangePct
    ) { }

    public record Comparisons(
            @Schema(description = "The immediately preceding period of the same length.")
            PeriodComparison previousPeriod,
            @Schema(description = "The same weekday-aligned period one year earlier (364-day shift).")
            PeriodComparison yearAgo
    ) { }
}
