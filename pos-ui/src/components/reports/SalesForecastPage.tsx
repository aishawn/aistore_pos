"use client";

import { useCallback, useEffect, useState } from "react";
import {
  AlertCircle,
  ArrowDownRight,
  ArrowUpRight,
  CalendarRange,
  Clock3,
  Info,
  Minus,
  RefreshCw,
  ShieldCheck,
  Sparkles,
  TrendingUp,
} from "lucide-react";
import {
  ForecastExplanationDialog,
  type ForecastExplanationTarget,
} from "@/components/reports/ForecastExplanationDialog";
import { SalesForecastChart } from "@/components/reports/SalesForecastChart";
import {
  fetchStoreSalesForecast,
  type StoreSalesForecast,
  type StoreSalesPeriodComparison,
} from "@/lib/store-sales-forecast";
import { cn } from "@/lib/utils";

const HORIZONS = [
  { days: 7, label: "Next 7 days" },
  { days: 28, label: "Next 4 weeks" },
] as const;

function dateObject(date: string) {
  return new Date(`${date}T00:00:00Z`);
}

function formatDate(date: string, year = false) {
  return new Intl.DateTimeFormat("en-AU", {
    timeZone: "UTC", weekday: "short", day: "numeric", month: "short",
    ...(year ? { year: "numeric" as const } : {}),
  }).format(dateObject(date));
}

function formatShort(date: string) {
  return new Intl.DateTimeFormat("en-AU", { timeZone: "UTC", day: "numeric", month: "short" }).format(dateObject(date));
}

function formatRange(start: string, end: string) {
  if (!start || !end) return "—";
  return `${formatShort(start)} – ${formatShort(end)}`;
}

function money(value: number, currency = "AUD") {
  return new Intl.NumberFormat("en-AU", {
    style: "currency", currency, maximumFractionDigits: 0, minimumFractionDigits: 0,
  }).format(value);
}

function whole(value: number) {
  return new Intl.NumberFormat("en-AU", { maximumFractionDigits: 0 }).format(value);
}

function percent(value: number | null) {
  if (value == null) return "—";
  return `${value > 0 ? "+" : ""}${value.toFixed(1)}%`;
}

function errorRate(value: number | null | undefined) {
  return value == null ? "—" : `${(value * 100).toFixed(1)}%`;
}

function generatedLabel(value: string, timezone: string) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "—";
  return new Intl.DateTimeFormat("en-AU", {
    timeZone: timezone, day: "numeric", month: "short", hour: "2-digit", minute: "2-digit",
  }).format(date);
}

function ChangeIcon({ value }: { value: number | null }) {
  if (value == null || Math.abs(value) < 0.05) return <Minus size={14} aria-hidden="true" />;
  return value > 0 ? <ArrowUpRight size={14} aria-hidden="true" /> : <ArrowDownRight size={14} aria-hidden="true" />;
}

function ForecastSkeleton() {
  return (
    <div aria-busy="true" aria-label="Loading sales forecast" className="animate-pulse space-y-4">
      <div className="grid gap-4 lg:grid-cols-3">
        {[0, 1, 2].map((item) => (
          <div key={item} className="h-40 rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
            <div className="h-3 w-24 rounded bg-[var(--oh-border)]" />
            <div className="mt-5 h-9 w-36 rounded bg-[var(--oh-border)]" />
            <div className="mt-4 h-3 w-44 rounded bg-[var(--oh-border)]" />
          </div>
        ))}
      </div>
      <div className="h-14 rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]" />
      <div className="h-[390px] rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]" />
      <p className="sr-only" role="status">Loading the sales forecast.</p>
    </div>
  );
}

function ConfidencePill({ confidence }: { confidence: StoreSalesForecast["confidence"] }) {
  return (
    <span
      className={cn(
        "inline-flex items-center rounded-full px-2.5 py-1 text-[11px] font-semibold uppercase tracking-wide",
        confidence === "MEDIUM" && "bg-amber-100 text-amber-900",
        confidence === "LOW" && "bg-slate-100 text-slate-700",
        confidence === "HIGH" && "bg-emerald-100 text-emerald-900",
      )}
    >
      {confidence}
    </span>
  );
}

function ReferenceComparison({ comparison, label, kind }: {
  comparison: StoreSalesPeriodComparison;
  label: string;
  kind: "previous" | "year";
}) {
  return (
    <div className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3">
      <p className="text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">{label}</p>
      {comparison.available ? (
        <>
          <div className="mt-2 flex flex-wrap items-baseline gap-x-3 gap-y-1">
            <span className="text-sm font-semibold text-[var(--oh-text)]">
              Net sales <span className="inline-flex items-center gap-0.5">{percent(comparison.netRevenueChangePct)} <ChangeIcon value={comparison.netRevenueChangePct} /></span>
            </span>
            <span className="text-sm text-[var(--oh-muted)]">
              Units <span className="font-medium text-[var(--oh-text)]">{percent(comparison.unitsChangePct)}</span>
            </span>
          </div>
          <p className="mt-1 text-xs text-[var(--oh-muted)]">
            vs {money(comparison.netRevenue ?? 0)} · {whole(comparison.units ?? 0)} units · {formatShort(comparison.from ?? "")}–{formatShort(comparison.to ?? "")}
          </p>
        </>
      ) : (
        <p className="mt-2 text-sm text-[var(--oh-muted)]">
          {kind === "year"
            ? "Year-ago comparison needs a full year of completed sales history."
            : "Not enough completed history for this comparison."}
        </p>
      )}
    </div>
  );
}

function InsufficientHistory({ data, onRefresh }: { data: StoreSalesForecast; onRefresh: () => void }) {
  return (
    <section aria-labelledby="insufficient-forecast-title" className="rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-5 py-10 text-center md:py-16">
      <span className="mx-auto grid size-12 place-items-center rounded-2xl bg-[var(--oh-surface)] text-[var(--oh-muted)]">
        <CalendarRange size={24} aria-hidden="true" />
      </span>
      <h2 id="insufficient-forecast-title" className="mt-4 text-lg font-semibold text-[var(--oh-text)]">Insufficient history</h2>
      <p className="mx-auto mt-2 max-w-lg text-sm leading-6 text-[var(--oh-muted)]">
        At least 28 completed sales days are needed before this store-level forecast is shown. Only {whole(data.historyDaysUsed)} completed {data.historyDaysUsed === 1 ? "day is" : "days are"} available so far.
      </p>
      <p className="mx-auto mt-1 max-w-lg text-sm leading-6 text-[var(--oh-muted)]">
        The forecast is hidden rather than showing a number with no evidence behind it.
      </p>
      {data.today.netRevenueSoFar > 0 && (
        <p className="mt-4 text-xs text-[var(--oh-muted)]">
          Today so far: {money(data.today.netRevenueSoFar, data.currency)} net sales · {whole(data.today.unitsSoFar)} units (still in progress).
        </p>
      )}
      <button type="button" onClick={onRefresh} className="mt-5 inline-flex min-h-10 items-center gap-2 rounded-lg border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-text)] hover:border-[var(--oh-primary)] hover:text-[var(--oh-primary)]">
        <RefreshCw size={15} aria-hidden="true" /> Check again
      </button>
    </section>
  );
}

function ForecastContent({ data, onExplain }: {
  data: StoreSalesForecast;
  onExplain: (target: ForecastExplanationTarget) => void;
}) {
  const totals = data.totals;
  if (!totals) return null;
  const range = formatRange(data.forecastStartDate, data.forecastEndDate);
  const revenueBacktest = data.backtest.netRevenue;
  const unitBacktest = data.backtest.units;
  const hasBacktest = data.backtest.folds > 0 && revenueBacktest.wape != null;
  return (
    <>
      <div className="grid gap-4 lg:grid-cols-3">
        <section aria-labelledby="sales-forecast-title" className="group relative overflow-hidden rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[0_10px_36px_rgba(28,43,69,0.04)] transition-[border-color,box-shadow] hover:border-[var(--oh-primary)] hover:shadow-[0_14px_42px_rgba(28,43,69,0.10)] md:p-6">
          <span aria-hidden="true" className="absolute inset-x-0 top-0 h-1 bg-[var(--oh-primary)]" />
          <button
            type="button"
            aria-haspopup="dialog"
            aria-label={`Explain how the median retail net sales forecast for the next ${data.horizonDays} days was produced`}
            onClick={() => onExplain({ scope: "HORIZON" })}
            className="absolute inset-0 z-10 cursor-pointer rounded-2xl focus-visible:outline-2 focus-visible:outline-offset-[-3px] focus-visible:outline-[var(--oh-primary)]"
          />
          <div className="flex items-center justify-between gap-3">
            <h2 id="sales-forecast-title" className="text-xs font-semibold uppercase tracking-[0.12em] text-[var(--oh-muted)]">Retail net sales forecast</h2>
            <span className="rounded-full bg-[var(--oh-surface)] px-2.5 py-1 text-[11px] font-semibold text-[var(--oh-muted)]">P50 median</span>
          </div>
          <p className="mt-4 text-3xl font-semibold tracking-[-0.04em] text-[var(--oh-text)] tabular-nums md:text-4xl">{money(totals.netRevenue.p50, data.currency)}</p>
          <p className="mt-1.5 text-sm text-[var(--oh-muted)]">Retail trading ex GST · {range}</p>
          <p className="mt-2 inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--oh-primary)]">
            <Sparkles size={14} aria-hidden="true" /> Explain with AI <span className="font-normal text-[var(--oh-muted)]">· click for evidence</span>
          </p>
          <div className="mt-4 flex flex-wrap items-center justify-between gap-2 border-t border-[var(--oh-border)] pt-3 text-xs">
            <span className="text-[var(--oh-muted)]">P90 upper planning bound</span>
            <span className="font-semibold text-[var(--oh-text)] tabular-nums">Up to {money(totals.netRevenue.p90, data.currency)}</span>
          </div>
        </section>

        <section aria-labelledby="units-forecast-title" className="rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[0_10px_36px_rgba(28,43,69,0.04)] md:p-6">
          <div className="flex items-center justify-between gap-3">
            <h2 id="units-forecast-title" className="text-xs font-semibold uppercase tracking-[0.12em] text-[var(--oh-muted)]">Units forecast</h2>
            <span className="rounded-full bg-[var(--oh-surface)] px-2.5 py-1 text-[11px] font-semibold text-[var(--oh-muted)]">P50 median</span>
          </div>
          <p className="mt-4 text-3xl font-semibold tracking-[-0.04em] text-[var(--oh-text)] tabular-nums md:text-4xl">{whole(totals.units.p50)}</p>
          <p className="mt-1.5 text-sm text-[var(--oh-muted)]">Units · {range}</p>
          <div className="mt-4 flex flex-wrap items-center justify-between gap-2 border-t border-[var(--oh-border)] pt-3 text-xs">
            <span className="text-[var(--oh-muted)]">P90 upper planning bound</span>
            <span className="font-semibold text-[var(--oh-text)] tabular-nums">Up to {whole(totals.units.p90)} units</span>
          </div>
        </section>

        <section aria-labelledby="forecast-confidence-title" className="rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[0_10px_36px_rgba(28,43,69,0.04)] md:p-6">
          <div className="flex items-center justify-between gap-3">
            <h2 id="forecast-confidence-title" className="text-xs font-semibold uppercase tracking-[0.12em] text-[var(--oh-muted)]">Forecast confidence</h2>
            <ShieldCheck size={17} aria-hidden="true" className="text-[var(--oh-primary)]" />
          </div>
          <div className="mt-4 flex flex-wrap items-center gap-2">
            <ConfidencePill confidence={data.confidence} />
            <span className="text-sm text-[var(--oh-muted)]">{whole(data.historyDaysUsed)} completed days</span>
          </div>
          <p className="mt-3 text-sm font-medium text-[var(--oh-text)]">
            {hasBacktest ? `Backtest WAPE ${errorRate(revenueBacktest.wape)}` : "Walk-forward backtest not available yet"}
          </p>
          <p className="mt-1 text-xs leading-5 text-[var(--oh-muted)]">
            {hasBacktest
              ? `Bias ${percent(revenueBacktest.bias == null ? null : revenueBacktest.bias * 100)} across ${data.backtest.folds} weekly origins.`
              : "At least 56 completed days and two weekly origins are needed for an accuracy check."}
          </p>
          {data.dataQuality === "INCOMPLETE" && (
            <p className="mt-2 flex items-start gap-1.5 text-xs leading-5 text-amber-800">
              <Info size={14} className="mt-0.5 shrink-0" aria-hidden="true" /> Some completed sales have incomplete tax fields, so confidence is capped.
            </p>
          )}
        </section>
      </div>

      <div className="mt-4 grid gap-3 md:grid-cols-3">
        <ReferenceComparison label={`Previous ${data.horizonDays === 7 ? "7 days" : "28 days"}`} comparison={data.comparisons.previousPeriod} kind="previous" />
        <ReferenceComparison label="Same period last year" comparison={data.comparisons.yearAgo} kind="year" />
        <div className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3">
          <p className="text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Today so far · in progress</p>
          <p className="mt-2 text-sm font-semibold text-[var(--oh-text)]">{money(data.today.netRevenueSoFar, data.currency)} <span className="font-normal text-[var(--oh-muted)]">net · {whole(data.today.unitsSoFar)} units</span></p>
          <p className="mt-1 text-xs text-[var(--oh-muted)]">Partial day. Excluded from training and backtest; today&apos;s forecast estimates the full day.</p>
        </div>
      </div>

      <div className="mt-4">
        <SalesForecastChart
          key={`${data.horizonDays}:${data.generatedAt}:${data.forecastStartDate}`}
          data={data}
          onExplainRevenueDay={(date) => onExplain({ scope: "DAY", date })}
        />
      </div>

      <div className="mt-4 grid gap-4 xl:grid-cols-[minmax(0,1.1fr)_minmax(0,0.9fr)]">
        <section aria-labelledby="week-summary-title" className="min-w-0 rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[0_10px_36px_rgba(28,43,69,0.04)]">
          <header className="px-4 pb-2 pt-4 md:px-6 md:pt-5">
            <h2 id="week-summary-title" className="text-base font-semibold text-[var(--oh-text)]">Week by week</h2>
            <p className="mt-1 text-sm text-[var(--oh-muted)]">Median forecast by seven-day block from the first forecast day</p>
          </header>
          <div className="overflow-x-auto px-4 pb-4 md:px-6 md:pb-5">
            <table className="w-full min-w-[430px] text-left text-sm">
              <thead className="border-b border-[var(--oh-border)] text-xs text-[var(--oh-muted)]">
                <tr>
                  <th scope="col" className="py-2.5 font-medium">Period</th>
                  <th scope="col" className="py-2.5 text-right font-medium">Net sales P50</th>
                  <th scope="col" className="py-2.5 text-right font-medium">Units P50</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--oh-border)]">
                {data.weeks.map((week) => (
                  <tr key={week.index}>
                    <th scope="row" className="py-3 font-medium text-[var(--oh-text)]">
                      <span className="block">Week {week.index}</span>
                      <span className="mt-0.5 block text-xs font-normal text-[var(--oh-muted)]">{formatRange(week.startDate, week.endDate)}</span>
                    </th>
                    <td className="py-3 text-right font-medium tabular-nums text-[var(--oh-text)]">{money(week.netRevenueP50, data.currency)}</td>
                    <td className="py-3 text-right tabular-nums text-[var(--oh-text)]">{whole(week.unitsP50)}</td>
                  </tr>
                ))}
              </tbody>
              <tfoot className="border-t border-[var(--oh-border)]">
                <tr>
                  <th scope="row" className="pt-3 text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Horizon P50</th>
                  <td className="pt-3 text-right font-semibold tabular-nums text-[var(--oh-text)]">{money(totals.netRevenue.p50, data.currency)}</td>
                  <td className="pt-3 text-right font-semibold tabular-nums text-[var(--oh-text)]">{whole(totals.units.p50)}</td>
                </tr>
              </tfoot>
            </table>
          </div>
        </section>

        <section aria-labelledby="category-mix-title" className="min-w-0 rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 shadow-[0_10px_36px_rgba(28,43,69,0.04)] md:p-6">
          <h2 id="category-mix-title" className="text-base font-semibold text-[var(--oh-text)]">Category contribution</h2>
          <p className="mt-1 text-sm text-[var(--oh-muted)]">Indicative share of the median outlook, using the last 28 completed days of category mix</p>
          {data.categories.length === 0 ? (
            <p className="mt-5 text-sm text-[var(--oh-muted)]">Category mix is unavailable for this period.</p>
          ) : (
            <ul className="mt-5 space-y-4">
              {data.categories.map((category, index) => (
                <li key={category.category}>
                  <div className="flex items-baseline justify-between gap-3 text-sm">
                    <span className="truncate font-medium text-[var(--oh-text)]" title={category.category}>{category.category}</span>
                    <span className="shrink-0 tabular-nums text-[var(--oh-muted)]">
                      <span className="font-semibold text-[var(--oh-text)]">{money(category.forecastNetRevenueP50, data.currency)}</span> · {(category.share * 100).toFixed(1)}%
                    </span>
                  </div>
                  <div className="mt-1.5 h-2 overflow-hidden rounded-full bg-[var(--oh-surface)]" aria-hidden="true">
                    <div
                      className="h-full rounded-full"
                      style={{
                        width: `${Math.max(2, Math.min(100, category.share * 100))}%`,
                        background: `color-mix(in srgb, var(--oh-primary) ${Math.max(55, 100 - index * 9)}%, var(--oh-border))`,
                      }}
                    />
                  </div>
                </li>
              ))}
            </ul>
          )}
          <p className="mt-5 border-t border-[var(--oh-border)] pt-3 text-xs leading-5 text-[var(--oh-muted)]">
            Category figures allocate the store P50 by recent sales mix. They are not separately forecast, and category totals are not an independent range.
          </p>
        </section>
      </div>

      <section aria-labelledby="forecast-method-title" className="mt-4 rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 shadow-[0_10px_36px_rgba(28,43,69,0.04)] md:p-6">
        <div className="flex items-start gap-3">
          <span className="grid size-10 shrink-0 place-items-center rounded-xl bg-[var(--oh-surface)] text-[var(--oh-primary)]"><TrendingUp size={20} aria-hidden="true" /></span>
          <div>
            <h2 id="forecast-method-title" className="text-base font-semibold text-[var(--oh-text)]">How this forecast is made</h2>
            <p className="mt-1 max-w-3xl text-sm leading-6 text-[var(--oh-muted)]">
              Net sales uses a recency-weighted seasonal ridge model with weekday, multi-harmonic annual seasonality, store-specific VIC public-holiday effects and a dedicated fixed-date retail event for Christmas Eve. Selected store and horizon profiles apply a small causal correction from previously completed forecast errors only. Units keep the recent four-week same-weekday average. Configured non-merchandise ledger lines are excluded; explicit closed days remain zero. It does not reuse per-product replenishment P50/P90 values.
            </p>
            <p className="mt-2 max-w-3xl text-xs leading-5 text-[var(--oh-muted)]">
              {data.publication.finalized
                ? `Official daily version for ${formatDate(data.publication.publicationDate ?? data.completeThrough, true)}. Reopening the page reuses this frozen revision; corrected inputs are published as a new numbered revision.`
                : "Provisional on-demand preview. Today's daily version has not been published yet; refreshing later may use a newer snapshot."}
            </p>
          </div>
        </div>
        <div className="mt-5 grid gap-5 xl:grid-cols-[1fr_1.05fr]">
          <div>
            <dl className="grid grid-cols-2 gap-x-5 gap-y-4 sm:grid-cols-3">
              <div>
                <dt className="text-xs text-[var(--oh-muted)]">Last completed day</dt>
                <dd className="mt-1 text-sm font-medium text-[var(--oh-text)]">{formatDate(data.completeThrough, true)}</dd>
              </div>
              <div>
                <dt className="text-xs text-[var(--oh-muted)]">History used</dt>
                <dd className="mt-1 text-sm font-medium text-[var(--oh-text)]">{whole(data.historyDaysUsed)} days</dd>
              </div>
              <div>
                <dt className="text-xs text-[var(--oh-muted)]">Data quality</dt>
                <dd className="mt-1 text-sm font-medium text-[var(--oh-text)]">{data.dataQuality === "VALID" ? "Complete tax coverage" : data.dataQuality === "INCOMPLETE" ? "Incomplete tax coverage" : "Insufficient history"}</dd>
              </div>
              <div>
                <dt className="text-xs text-[var(--oh-muted)]">Model</dt>
                <dd className="mt-1 font-mono text-xs font-medium text-[var(--oh-text)]">
                  <span className="block break-words">{data.model}</span>
                  <span className="block text-[var(--oh-muted)]">{data.modelVersion}</span>
                </dd>
              </div>
              <div>
                <dt className="text-xs text-[var(--oh-muted)]">{data.publication.finalized ? "Finalized" : "Provisional generated"}</dt>
                <dd className="mt-1 inline-flex items-center gap-1.5 text-sm font-medium text-[var(--oh-text)]"><Clock3 size={13} aria-hidden="true" /> {generatedLabel(data.publication.finalized ? data.publication.finalizedAt ?? data.generatedAt : data.generatedAt, data.timezone)}</dd>
              </div>
              <div>
                <dt className="text-xs text-[var(--oh-muted)]">Currency & basis</dt>
                <dd className="mt-1 text-sm font-medium text-[var(--oh-text)]">{data.currency} · retail net sales ex GST</dd>
              </div>
            </dl>
            <div className="mt-5 rounded-xl bg-[var(--oh-surface)] p-3.5">
              <h3 className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]"><ShieldCheck size={14} aria-hidden="true" /> Walk-forward check</h3>
              <dl className="mt-3 grid grid-cols-2 gap-x-5 gap-y-2 text-sm sm:grid-cols-4">
                <div><dt className="text-xs text-[var(--oh-muted)]">Net sales WAPE</dt><dd className="mt-0.5 font-semibold tabular-nums">{errorRate(revenueBacktest.wape)}</dd></div>
                <div><dt className="text-xs text-[var(--oh-muted)]">Net sales bias</dt><dd className="mt-0.5 font-semibold tabular-nums">{revenueBacktest.bias == null ? "—" : percent(revenueBacktest.bias * 100)}</dd></div>
                <div><dt className="text-xs text-[var(--oh-muted)]">Units WAPE</dt><dd className="mt-0.5 font-semibold tabular-nums">{errorRate(unitBacktest.wape)}</dd></div>
                <div><dt className="text-xs text-[var(--oh-muted)]">Units bias</dt><dd className="mt-0.5 font-semibold tabular-nums">{unitBacktest.bias == null ? "—" : percent(unitBacktest.bias * 100)}</dd></div>
              </dl>
              <p className="mt-2 text-xs leading-5 text-[var(--oh-muted)]">
                {hasBacktest
                  ? `${data.backtest.folds} weekly origins from ${formatShort(data.backtest.firstOrigin ?? "")} to ${formatShort(data.backtest.lastOrigin ?? "")}, each trained only on earlier completed days. Retrospective accuracy is not a guarantee.`
                  : "There are not yet enough completed days for a rolling-origin accuracy check."}
              </p>
            </div>
          </div>
          <div>
            <h3 className="text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">What is not included yet</h3>
            <ul className="mt-3 space-y-2.5">
              {data.limitations.map((limitation) => (
                <li key={limitation} className="flex items-start gap-2 text-sm leading-6 text-[var(--oh-muted)]">
                  <Info size={15} className="mt-1 shrink-0 text-[var(--oh-primary)]" aria-hidden="true" />
                  <span>{limitation}</span>
                </li>
              ))}
            </ul>
          </div>
        </div>
      </section>
    </>
  );
}

export function SalesForecastPage({ initialHorizon = 7 }: { initialHorizon?: 7 | 28 }) {
  const [horizon, setHorizon] = useState<7 | 28>(initialHorizon);
  const [data, setData] = useState<StoreSalesForecast | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [refreshKey, setRefreshKey] = useState(0);
  const [explanationTarget, setExplanationTarget] = useState<ForecastExplanationTarget | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    void fetchStoreSalesForecast(horizon, controller.signal)
      .then((next) => {
        if (!controller.signal.aborted) setData(next);
      })
      .catch((cause) => {
        if (controller.signal.aborted) return;
        setData(null);
        setError(cause instanceof Error ? cause.message : "The store sales outlook is unavailable.");
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [horizon, refreshKey]);

  const chooseHorizon = useCallback((next: 7 | 28) => {
    if (next === horizon) return;
    setData(null);
    setError(null);
    setLoading(true);
    setExplanationTarget(null);
    setHorizon(next);
    const url = new URL(window.location.href);
    url.searchParams.set("horizon", String(next));
    window.history.replaceState(null, "", url);
  }, [horizon]);

  const refresh = useCallback(() => {
    setError(null);
    setLoading(true);
    setExplanationTarget(null);
    setRefreshKey((value) => value + 1);
  }, []);

  const activeData = data?.horizonDays === horizon ? data : null;
  return (
    <main className="flex h-full min-h-0 flex-col overflow-hidden bg-[var(--oh-surface)]">
      <header className="shrink-0 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3 md:px-6 md:py-3.5">
        <div className="mx-auto flex w-full max-w-[1480px] flex-wrap items-end justify-between gap-3">
          <div>
            <div className="flex items-center gap-2">
              <h1 className="text-xl font-semibold text-[var(--oh-text)]">Sales forecast</h1>
              <span className="rounded-full border border-[var(--oh-border)] px-2 py-0.5 text-[10px] font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Store outlook</span>
              {activeData && (
                <span
                  data-testid="forecast-publication-status"
                  className={cn(
                    "rounded-full border px-2 py-0.5 text-[10px] font-semibold uppercase tracking-wide",
                    activeData.publication.finalized
                      ? "border-emerald-200 bg-emerald-50 text-emerald-900"
                      : "border-amber-200 bg-amber-50 text-amber-900",
                  )}
                >
                  {activeData.publication.finalized ? `Daily final · rev ${activeData.publication.revision}` : "Provisional preview"}
                </span>
              )}
            </div>
            <p className="mt-1 text-sm text-[var(--oh-muted)]">Whole-store net sales and units, forecast separately from replenishment</p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <div role="group" aria-label="Forecast horizon" className="flex rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface)] p-1">
              {HORIZONS.map((option) => (
                <button
                  key={option.days}
                  type="button"
                  aria-pressed={horizon === option.days}
                  onClick={() => chooseHorizon(option.days)}
                  className={cn(
                    "min-h-11 rounded-lg px-3 text-xs font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]",
                    horizon === option.days
                      ? "bg-[var(--oh-surface-elevated)] text-[var(--oh-primary)] shadow-sm"
                      : "text-[var(--oh-muted)] hover:text-[var(--oh-text)]",
                  )}
                >
                  {option.label}
                </button>
              ))}
            </div>
            <button
              type="button"
              onClick={refresh}
              disabled={loading}
              aria-label="Refresh sales forecast"
              title="Refresh forecast"
              className="grid size-11 place-items-center rounded-xl border border-[var(--oh-border)] text-[var(--oh-muted)] hover:border-[var(--oh-primary)] hover:text-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-50"
            >
              <RefreshCw size={16} aria-hidden="true" className={loading ? "animate-spin" : undefined} />
            </button>
          </div>
        </div>
      </header>

      <div className="min-h-0 flex-1 overflow-y-auto">
        <div className="mx-auto w-full max-w-[1480px] px-4 pb-8 pt-4 md:px-6">
          {error && (
            <div role="alert" className="mb-4 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-900">
              <span className="inline-flex items-start gap-2"><AlertCircle size={17} className="mt-0.5 shrink-0" aria-hidden="true" /> {error}</span>
              <button type="button" onClick={refresh} className="min-h-11 rounded-lg border border-red-300 px-3 text-xs font-semibold hover:bg-red-100">Retry</button>
            </div>
          )}
          {!activeData && !error && <ForecastSkeleton />}
          {activeData?.status === "INSUFFICIENT_HISTORY" && <InsufficientHistory data={activeData} onRefresh={refresh} />}
          {activeData?.status === "VALID" && <ForecastContent data={activeData} onExplain={setExplanationTarget} />}
          {loading && activeData && <span className="sr-only" role="status">Refreshing the sales forecast.</span>}
        </div>
      </div>
      {activeData?.status === "VALID" && explanationTarget && (
        <ForecastExplanationDialog
          key={`${activeData.horizonDays}:${activeData.generatedAt}:${explanationTarget.scope}:${explanationTarget.scope === "DAY" ? explanationTarget.date : "horizon"}`}
          data={activeData}
          target={explanationTarget}
          onClose={() => setExplanationTarget(null)}
        />
      )}
    </main>
  );
}
