"use client";

import Link from "next/link";
import { useEffect, useMemo, useState } from "react";
import { AlertCircle, CheckCircle2, TriangleAlert } from "lucide-react";
import { AnalyticsChartGallery } from "@/components/reports/AnalyticsChartGallery";
import { ProductProfitTables } from "@/components/reports/ProductProfitTables";
import { ReportMetricCard } from "@/components/reports/ReportMetricCard";
import { ReportParityNote } from "@/components/reports/ReportParityNote";
import { ReportPeriodToolbar } from "@/components/reports/ReportPeriodToolbar";
import { reportMoney, reportNumber } from "@/components/reports/report-format";
import {
  fetchAnalyticsOutlets,
  fetchAnalyticsProducts,
  type AnalyticsOutletOption,
} from "@/lib/analytics-api";
import type { AnalyticsMetric } from "@/lib/analytics-contract";
import type { AnalyticsProductResult } from "@/lib/analytics-product-contract";
import { productMetricDetail } from "@/lib/analytics-product-presentation";
import { reportPageHref } from "@/lib/analytics-data-quality-presentation";
import { formatStoreDateTime } from "@/lib/retail-date";
import {
  readReportOutletFromSearch,
  readReportRangeFromSearch,
  reportDatePreset,
  syncReportOutletToUrl,
  syncReportRangeToUrl,
  type ReportDatePreset,
} from "@/lib/report-date-selection";

const KPI_METRICS = [
  { key: "netSales", label: "Net sales", definition: "Sales including GST minus recorded GST." },
  { key: "cost", label: "Recorded cost", definition: "Recorded item cost for reportable sales." },
  { key: "grossProfit", label: "Gross profit", definition: "Net sales ex GST minus recorded item cost." },
  { key: "grossMargin", label: "Gross margin", definition: "Gross profit divided by net sales ex GST." },
] as const;

function metricValue(metric: AnalyticsMetric | undefined): string {
  if (!metric || !metric.available || metric.value == null) return "—";
  if (metric.unit === "currency") return reportMoney(metric.value);
  if (metric.unit === "percent") return `${metric.value.toFixed(2)}%`;
  return reportNumber(metric.value);
}

export function NativeProductsReportPage() {
  const defaults = useMemo(() => reportDatePreset("last_30_days"), []);
  const [period, setPeriod] = useState<ReportDatePreset>("last_30_days");
  const [from, setFrom] = useState(defaults.from);
  const [to, setTo] = useState(defaults.to);
  const [outletId, setOutletId] = useState<number | null>(null);
  const [outlets, setOutlets] = useState<AnalyticsOutletOption[]>([]);
  const [rangeReady, setRangeReady] = useState(false);
  const [result, setResult] = useState<AnalyticsProductResult | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    const selection = readReportRangeFromSearch(window.location.search);
    const selectionOutlet = readReportOutletFromSearch(window.location.search);
    setPeriod(selection.period);
    setFrom(selection.from);
    setTo(selection.to);
    setOutletId(selectionOutlet);
    syncReportRangeToUrl(selection.period, selection.from, selection.to);
    syncReportOutletToUrl(selectionOutlet);
    setRangeReady(true);
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    fetchAnalyticsOutlets(controller.signal)
      .then((rows) => {
        if (!controller.signal.aborted) setOutlets(rows);
      })
      .catch(() => {
        if (!controller.signal.aborted) setOutlets([]);
      });
    return () => controller.abort();
  }, []);

  useEffect(() => {
    if (!rangeReady) return;
    if (!/^\d{4}-\d{2}-\d{2}$/.test(from) || !/^\d{4}-\d{2}-\d{2}$/.test(to) || from > to) {
      setResult(null);
      setError("Choose a valid date range.");
      setLoading(false);
      return;
    }
    const controller = new AbortController();
    setLoading(true);
    setError(null);
    fetchAnalyticsProducts(from, to, outletId, controller.signal)
      .then((data) => {
        if (!controller.signal.aborted) {
          setResult(data);
          setError(null);
        }
      })
      .catch((cause) => {
        if (!controller.signal.aborted) {
          setResult(null);
          setError(cause instanceof Error ? cause.message : "Orithos product intelligence is unavailable.");
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [from, outletId, revision, rangeReady, to]);

  const metrics = useMemo(
    () => new Map((result?.metrics ?? []).map((metric) => [metric.key, metric])),
    [result],
  );
  const quality = result?.rankingQuality ?? null;
  const asOf = result?.rankingDataAsOf
    ? formatStoreDateTime(result.rankingDataAsOf, result.period.timezone)
    : "Unavailable";
  const dataQualityHref = reportPageHref("/reports/data-quality", { period, from, to, outletId });
  const emptyChartMessage = !result
    ? "No product chart data for this store and period."
    : !quality?.complete
      ? "Rankings are withheld until cost and GST coverage is complete."
      : "No eligible inventory-tracked product sales in this period.";
  const showContent = !error || result != null;

  return (
    <main className="flex h-full min-h-0 flex-col overflow-hidden bg-[var(--oh-surface)]">
      <header className="shrink-0 space-y-4 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-4 md:px-6">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <p className="text-xs font-medium text-[var(--oh-muted)]">
              Orithos ledger · {result?.period.timezone ?? "Australia/Melbourne"}
            </p>
            <h1 className="mt-1 text-2xl font-semibold tracking-tight text-[var(--oh-text)]">Product intelligence</h1>
            <p className="mt-1 text-xs text-[var(--oh-muted)]">
              {from === to ? from : `${from} → ${to}`} · Merchandise gross profit, ex GST
            </p>
          </div>
          <ReportPeriodToolbar
            period={period}
            from={from}
            to={to}
            loading={loading}
            outletId={outletId}
            outlets={outlets}
            onOutletChange={(next) => {
              setOutletId(next);
              syncReportOutletToUrl(next);
            }}
            onChange={(next) => {
              setPeriod(next.period);
              setFrom(next.from);
              setTo(next.to);
            }}
            onRefresh={() => setRevision((value) => value + 1)}
          />
        </div>
      </header>

      {error ? (
        <div
          role="alert"
          className="mx-4 mt-3 flex items-start gap-2 rounded-lg border border-[var(--oh-danger)] bg-[var(--oh-surface-elevated)] px-3 py-2 text-sm text-[var(--oh-danger)] md:mx-6"
        >
          <AlertCircle size={16} className="mt-0.5 shrink-0" aria-hidden="true" />
          <span>{error}</span>
        </div>
      ) : null}

      <div className="min-h-0 flex-1 overflow-y-auto">
        {showContent ? (
          <div className="space-y-4 p-4 md:p-6">
            <section
              aria-label="Store product performance"
              className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 md:p-5"
            >
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div className="max-w-2xl">
                  <h2 className="text-base font-semibold text-[var(--oh-text)]">Store merchandising result</h2>
                  <p className="mt-1 text-xs leading-relaxed text-[var(--oh-muted)]">
                    Store totals cover all reportable sales. When cost and GST coverage is complete, rankings include
                    inventory-tracked products whose sale lines are fully recorded; they may not sum to store totals.
                  </p>
                </div>
                {loading || !quality ? (
                  <div className="h-16 w-72 max-w-full animate-pulse rounded-lg bg-[var(--oh-surface)]" aria-hidden="true" />
                ) : (
                  <div className="flex max-w-xl items-start gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-2 text-xs">
                    {quality.complete ? (
                      <CheckCircle2 size={16} className="mt-0.5 shrink-0 text-[var(--oh-success)]" aria-hidden="true" />
                    ) : (
                      <TriangleAlert size={16} className="mt-0.5 shrink-0 text-[var(--oh-warning)]" aria-hidden="true" />
                    )}
                    <div>
                      <p className="font-semibold text-[var(--oh-text)]">
                        {quality.complete ? "Cost & GST coverage complete" : "Incomplete cost & GST coverage"}
                      </p>
                      <p className="mt-0.5 leading-relaxed text-[var(--oh-muted)]">
                        {quality.complete
                          ? `${reportNumber(quality.totalLines)} costed sale line(s) assessed.`
                          : `${reportNumber(quality.missingCostLines)} line(s) missing usable cost; ${reportNumber(quality.missingTaxLines)} missing GST. Rankings and charts are withheld until coverage is complete.`}
                      </p>
                      {!quality.complete ? (
                        <Link
                          href={dataQualityHref}
                          className="mt-1 inline-flex text-xs font-semibold text-[var(--oh-primary)] hover:underline focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                        >
                          Review cost &amp; GST gaps →
                        </Link>
                      ) : null}
                    </div>
                  </div>
                )}
              </div>

              <div className="mt-4 grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
                {KPI_METRICS.map((config) => {
                  const metric = metrics.get(config.key);
                  return (
                    <ReportMetricCard
                      key={config.key}
                      label={metric?.label || config.label}
                      value={metricValue(metric)}
                      detail={loading ? undefined : productMetricDetail(metric, config.definition)}
                      loading={loading}
                    />
                  );
                })}
              </div>

              <p className="mt-3 text-xs text-[var(--oh-muted)]">
                Ranking data as of {loading ? "…" : asOf} · Currency {result?.period.currency ?? "AUD"}
              </p>
            </section>

            <AnalyticsChartGallery
              charts={quality && !quality.complete ? [] : result?.charts ?? []}
              loading={loading}
              emptyMessage={emptyChartMessage}
            />

            <ProductProfitTables
              topByProfit={result?.topByProfit ?? []}
              topByMargin={result?.topByMargin ?? []}
              quality={quality}
              loading={loading}
            />

            {!loading && result && result.limitations.length > 0 ? (
              <section
                aria-label="Methodology and limitations"
                className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 text-sm md:p-5"
              >
                <h2 className="font-semibold text-[var(--oh-text)]">How to read these numbers</h2>
                <ul className="mt-3 list-disc space-y-2 pl-5 text-[var(--oh-text-secondary)]">
                  {result.limitations.map((limitation) => (
                    <li key={limitation}>{limitation}</li>
                  ))}
                </ul>
              </section>
            ) : null}

            <div className="border-t border-[var(--oh-border)] pt-3">
              <ReportParityNote />
            </div>
          </div>
        ) : null}
      </div>
    </main>
  );
}
