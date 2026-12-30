"use client";

import { LoaderCircle, RefreshCw, Scale } from "lucide-react";
import type { ReplenishmentScenarioComparison } from "@/lib/replenishment-scenario";

const units = new Intl.NumberFormat("en-AU", { maximumFractionDigits: 1 });
const currency = new Intl.NumberFormat("en-AU", { style: "currency", currency: "AUD", minimumFractionDigits: 2, maximumFractionDigits: 2 });

function signedUnits(value: number) {
  if (value === 0) return "0";
  return `${value > 0 ? "+" : ""}${units.format(value)}`;
}

function signedCurrency(value: number) {
  if (value === 0) return currency.format(0);
  return `${value > 0 ? "+" : ""}${currency.format(value)}`;
}

function ScenarioMetric({ label, value, detail }: { label: string; value: string; detail: string }) {
  return (
    <div className="rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-2.5">
      <p className="text-[11px] font-semibold uppercase tracking-[.08em] text-[var(--oh-muted)]">{label}</p>
      <p className="mt-1 text-lg font-semibold tabular-nums text-[var(--oh-text)]">{value}</p>
      <p className="mt-0.5 text-xs leading-5 text-[var(--oh-text-secondary)]">{detail}</p>
    </div>
  );
}

export function CoverageScenarioPanel({
  comparison,
  currentCoverageDays,
  baselineCoverageDays,
  loading,
  error,
  onRetry,
}: {
  comparison: ReplenishmentScenarioComparison | null;
  currentCoverageDays: number;
  baselineCoverageDays: number;
  loading: boolean;
  error: string | null;
  onRetry: () => void;
}) {
  if (!comparison && !loading && !error) return null;
  const changedLines = comparison
    ? comparison.increasedCount + comparison.decreasedCount + comparison.newlyOrderedCount + comparison.noLongerOrderedCount
    : 0;
  const costDisplay = !comparison
    ? ""
    : changedLines === 0
      ? currency.format(0)
      : comparison.pricedChangedLines === 0
        ? "Not priced"
        : signedCurrency(comparison.costDelta);
  const costDetail = !comparison
    ? ""
    : changedLines === 0
      ? "No quantity changed between the two targets."
      : comparison.unpricedChangedLines > 0
        ? `${comparison.pricedChangedLines} of ${changedLines} changed lines have a recorded unit cost; excludes ${comparison.unpricedChangedLines} unpriced.`
        : `At recorded unit cost across ${comparison.pricedChangedLines} changed lines.`;

  return (
    <section aria-label="Coverage impact" className="flex shrink-0 flex-col rounded-lg border border-[var(--oh-border)] bg-white px-4 py-3.5 shadow-[var(--oh-shadow-card)] md:px-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex items-start gap-2.5">
          <span className="grid h-8 w-8 shrink-0 place-items-center rounded-lg bg-sky-50 text-sky-800"><Scale size={16} aria-hidden="true" /></span>
          <div>
            <h2 className="text-sm font-semibold text-[var(--oh-text)]">Coverage impact: {currentCoverageDays} days vs {baselineCoverageDays} days</h2>
            <p className="mt-0.5 text-xs leading-5 text-[var(--oh-muted)]">Same store and filters; only the coverage target changes. Cost is an estimate at recorded unit cost, not a supplier quote.</p>
          </div>
        </div>
        {loading ? <span role="status" aria-live="polite" className="inline-flex items-center gap-1.5 text-xs text-[var(--oh-muted)]"><LoaderCircle size={14} className="animate-spin" /> Comparing {baselineCoverageDays}-day plan…</span> : null}
      </div>

      {error ? (
        <div role="alert" className="mt-3 flex flex-wrap items-center justify-between gap-2 rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-950">
          <span>{error} The selected coverage plan above is unaffected.</span>
          <button type="button" onClick={onRetry} className="inline-flex min-h-9 items-center gap-1.5 rounded-md border border-amber-300 bg-white px-2.5 font-semibold text-amber-950 hover:bg-amber-100 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-amber-800"><RefreshCw size={13} aria-hidden="true" /> Retry comparison</button>
        </div>
      ) : null}

      {comparison ? (
        <>
          <div className="mt-3 grid gap-2.5 sm:grid-cols-2 xl:grid-cols-4">
            <ScenarioMetric
              label={`Selected ${currentCoverageDays}-day units`}
              value={`${units.format(comparison.currentUnits)} units`}
              detail={`${comparison.currentSkuCount} SKUs · baseline ${baselineCoverageDays}d: ${units.format(comparison.baselineUnits)} units (${signedUnits(comparison.unitDelta)})`}
            />
            <ScenarioMetric
              label="Newly needed"
              value={`${comparison.newlyOrderedCount} SKUs`}
              detail={`+${units.format(comparison.newlyOrderedUnits)} units · no longer needed: ${comparison.noLongerOrderedCount} SKUs / ${units.format(comparison.noLongerOrderedUnits)} units`}
            />
            <ScenarioMetric
              label="Recorded-cost impact"
              value={costDisplay}
              detail={costDetail}
            />
            <ScenarioMetric
              label="Lead time missing"
              value={`${comparison.currentMissingLeadTimeCount} SKUs`}
              detail={`${units.format(comparison.currentMissingLeadTimeUnits)} units · baseline ${comparison.baselineMissingLeadTimeCount} SKUs / ${units.format(comparison.baselineMissingLeadTimeUnits)} units`}
            />
          </div>
          <p className="mt-2 text-xs leading-5 text-[var(--oh-text-secondary)]">
            Existing SKUs: {comparison.increasedCount} increased (+{units.format(comparison.increasedUnits)} units), {comparison.decreasedCount} decreased (-{units.format(comparison.decreasedUnits)} units).
          </p>
        </>
      ) : null}
    </section>
  );
}
