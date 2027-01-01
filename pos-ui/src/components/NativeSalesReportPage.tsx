"use client";

import { useEffect, useMemo, useState } from "react";
import { AlertCircle } from "lucide-react";
import { AnalyticsChartGallery } from "@/components/reports/AnalyticsChartGallery";
import { ReportDayLedgerTable } from "@/components/reports/ReportDayLedgerTable";
import { ReportParityNote } from "@/components/reports/ReportParityNote";
import { ReportPeriodSummaryBar } from "@/components/reports/ReportPeriodSummaryBar";
import { ReportPeriodToolbar } from "@/components/reports/ReportPeriodToolbar";
import { ReportProductLeaderboard } from "@/components/reports/ReportProductLeaderboard";
import {
  fetchAnalyticsInsightOverview,
  fetchAnalyticsOutlets,
  type AnalyticsOutletOption,
} from "@/lib/analytics-api";
import { analyticsOverviewToReport } from "@/lib/analytics-contract";
import {
  analyticsInsightToOverview,
  type AnalyticsInsightEnvelope,
} from "@/lib/analytics-insight-contract";
import { topProductShare } from "@/lib/report-insights";
import {
  readReportOutletFromSearch,
  readReportRangeFromSearch,
  reportDatePreset,
  syncReportOutletToUrl,
  syncReportRangeToUrl,
  type ReportDatePreset,
} from "@/lib/report-date-selection";

export function NativeSalesReportPage() {
  const defaults = useMemo(() => reportDatePreset("last_7_days"), []);
  const [period, setPeriod] = useState<ReportDatePreset>("last_7_days");
  const [from, setFrom] = useState(defaults.from);
  const [to, setTo] = useState(defaults.to);
  const [outletId, setOutletId] = useState<number | null>(null);
  const [outlets, setOutlets] = useState<AnalyticsOutletOption[]>([]);
  const [rangeReady, setRangeReady] = useState(false);
  const [insight, setInsight] = useState<AnalyticsInsightEnvelope | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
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
      setInsight(null);
      setError("Choose a valid date range.");
      setLoading(false);
      return;
    }
    const controller = new AbortController();
    setLoading(true);
    setError(null);
    fetchAnalyticsInsightOverview(from, to, "none", outletId, controller.signal)
      .then((data) => {
        if (!analyticsOverviewToReport(analyticsInsightToOverview(data))) {
          throw new Error("Orithos analytics data is incomplete.");
        }
        setInsight(data);
        setError(null);
      })
      .catch((cause) => {
        if (!controller.signal.aborted) {
          setInsight(null);
          setError(cause instanceof Error ? cause.message : "Orithos sales data is unavailable.");
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [from, outletId, to, revision, rangeReady]);

  const overview = useMemo(
    () => (insight ? analyticsInsightToOverview(insight) : null),
    [insight],
  );
  const report = useMemo(() => (overview ? analyticsOverviewToReport(overview) : null), [overview]);

  const topProducts = useMemo(
    () => (report ? topProductShare(report.topProducts, report.revenue) : []),
    [report],
  );

  return (
    <main className="flex h-full min-h-0 flex-col overflow-hidden bg-[var(--oh-surface)]">
      <header className="shrink-0 space-y-4 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-4 md:px-6">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <p className="text-xs font-medium text-[var(--oh-muted)]">Orithos ledger · {overview?.period.timezone ?? "Australia/Melbourne"}</p>
            <h1 className="text-2xl font-semibold tracking-tight text-[var(--oh-text)]">Sales ledger</h1>
            <p className="mt-1 text-xs text-[var(--oh-muted)]">{from === to ? from : `${from} → ${to}`}</p>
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
        <div role="alert" className="mx-4 mt-3 flex items-center gap-2 rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-900 md:mx-6">
          <AlertCircle size={16} />
          {error}
        </div>
      ) : null}

      <div className="min-h-0 flex-1 overflow-y-auto">
        <ReportPeriodSummaryBar data={report} loading={loading} />

        <section className="grid gap-4 p-4 md:px-6 xl:grid-cols-[1.35fr_1fr] xl:items-stretch">
          <AnalyticsChartGallery
            charts={insight?.charts ?? []}
            loading={loading}
            emptyMessage="No Orithos sales in this range for this store."
          />
          <ReportProductLeaderboard
            products={topProducts}
            loading={loading}
            emptyMessage="Product detail unavailable."
            className="xl:min-h-full"
          />
        </section>

        <section
          id="sales-daily-breakdown"
          className="scroll-mt-4 border-t border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]"
        >
          <h2 className="px-4 pt-4 text-sm font-semibold text-[var(--oh-text)] md:px-6">Daily breakdown</h2>
          <div className="p-4 pt-2 md:px-6">
            <ReportDayLedgerTable rows={report?.dailyTrend ?? []} loading={loading} />
          </div>
        </section>

        <div className="border-t border-[var(--oh-border)] px-4 py-3 md:px-6">
          <ReportParityNote />
        </div>
      </div>
    </main>
  );
}
