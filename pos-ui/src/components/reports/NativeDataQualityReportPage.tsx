"use client";

import Link from "next/link";
import { useEffect, useMemo, useState } from "react";
import {
  AlertCircle,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  RefreshCw,
  ShieldAlert,
  TriangleAlert,
} from "lucide-react";
import { DataQualityLinesTable, DataQualityProductsTable } from "@/components/reports/AnalyticsDataQualityTables";
import { ReportMetricCard, type ReportMetricTone } from "@/components/reports/ReportMetricCard";
import { ReportParityNote } from "@/components/reports/ReportParityNote";
import { ReportPeriodToolbar } from "@/components/reports/ReportPeriodToolbar";
import { reportNumber } from "@/components/reports/report-format";
import {
  fetchAnalyticsDataQuality,
  fetchAnalyticsOutlets,
  type AnalyticsOutletOption,
} from "@/lib/analytics-api";
import type {
  AnalyticsDataQualityIssueFilter,
  AnalyticsDataQualityResult,
} from "@/lib/analytics-data-quality-contract";
import {
  dataQualityIssueCount,
  readDataQualityFilterFromSearch,
  reportPageHref,
  syncDataQualityFilterToUrl,
} from "@/lib/analytics-data-quality-presentation";
import { formatStoreDateTime } from "@/lib/retail-date";
import {
  readReportOutletFromSearch,
  readReportRangeFromSearch,
  reportDatePreset,
  syncReportOutletToUrl,
  syncReportRangeToUrl,
  type ReportDatePreset,
} from "@/lib/report-date-selection";
import { cn } from "@/lib/utils";

const PAGE_SIZE = 25;
const ISSUE_TABS: Array<{ value: AnalyticsDataQualityIssueFilter; label: string }> = [
  { value: "all", label: "All gaps" },
  { value: "missingCost", label: "Missing cost" },
  { value: "missingTax", label: "Missing GST" },
];

export function NativeDataQualityReportPage() {
  const defaults = useMemo(() => reportDatePreset("last_30_days"), []);
  const [period, setPeriod] = useState<ReportDatePreset>("last_30_days");
  const [from, setFrom] = useState(defaults.from);
  const [to, setTo] = useState(defaults.to);
  const [outletId, setOutletId] = useState<number | null>(null);
  const [outlets, setOutlets] = useState<AnalyticsOutletOption[]>([]);
  const [issue, setIssue] = useState<AnalyticsDataQualityIssueFilter>("all");
  const [productId, setProductId] = useState<number | null>(null);
  const [page, setPage] = useState(0);
  const [rangeReady, setRangeReady] = useState(false);
  const [result, setResult] = useState<AnalyticsDataQualityResult | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    const search = window.location.search;
    const params = new URLSearchParams(search);
    const hasExplicitRange = params.has("period") || params.has("from") || params.has("to");
    const selection = hasExplicitRange
      ? readReportRangeFromSearch(search)
      : { period: "last_30_days" as ReportDatePreset, ...defaults };
    const selectionOutlet = readReportOutletFromSearch(search);
    const selectionFilter = readDataQualityFilterFromSearch(search);
    setPeriod(selection.period);
    setFrom(selection.from);
    setTo(selection.to);
    setOutletId(selectionOutlet);
    setIssue(selectionFilter.issue);
    setProductId(selectionFilter.productId);
    setPage(selectionFilter.page);
    syncReportRangeToUrl(selection.period, selection.from, selection.to);
    syncReportOutletToUrl(selectionOutlet);
    syncDataQualityFilterToUrl(selectionFilter);
    setRangeReady(true);
  }, [defaults]);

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
    fetchAnalyticsDataQuality(from, to, outletId, controller.signal, {
      issue,
      productId,
      page,
      pageSize: PAGE_SIZE,
    })
      .then((data) => {
        if (!controller.signal.aborted) {
          setResult(data);
          setError(null);
        }
      })
      .catch((cause) => {
        if (!controller.signal.aborted) {
          setResult(null);
          setError(cause instanceof Error ? cause.message : "Orithos data quality audit is unavailable.");
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [from, issue, outletId, page, productId, rangeReady, revision, to]);

  const summary = result?.summary ?? null;
  const coverage = !summary
    ? "loading"
    : summary.totalLines === 0
      ? "empty"
      : summary.complete
        ? "complete"
        : "incomplete";
  const CoverageIcon = coverage === "complete"
    ? CheckCircle2
    : coverage === "incomplete"
      ? TriangleAlert
      : ShieldAlert;
  const timezone = result?.period.timezone ?? "Australia/Melbourne";
  const asOf = result?.dataAsOf ? formatStoreDateTime(result.dataAsOf, timezone) : "Unavailable";
  const generatedAt = result ? formatStoreDateTime(result.generatedAt, timezone) : "";
  const productSelection = { period, from, to, outletId };
  const summaryCards: Array<{ label: string; value: string; detail: string; tone: ReportMetricTone }> = summary
    ? [
        {
          label: "Reportable lines",
          value: reportNumber(summary.totalLines),
          detail: "Inventory-tracked product sale lines in this period.",
          tone: "neutral",
        },
        {
          label: "Lines with gaps",
          value: reportNumber(summary.affectedLines),
          detail: "At least one recorded cost or GST gap.",
          tone: summary.affectedLines > 0 ? "warning" : "positive",
        },
        {
          label: "Missing usable cost",
          value: reportNumber(summary.missingCostLines),
          detail: "Null or non-positive recorded item cost.",
          tone: summary.missingCostLines > 0 ? "warning" : "positive",
        },
        {
          label: "Missing GST",
          value: reportNumber(summary.missingTaxLines),
          detail: "No GST recorded on the sale line.",
          tone: summary.missingTaxLines > 0 ? "warning" : "positive",
        },
        {
          label: "Affected products",
          value: reportNumber(summary.affectedProducts),
          detail: "Products with at least one affected line.",
          tone: summary.affectedProducts > 0 ? "warning" : "positive",
        },
      ]
    : [];

  function applyFilter(next: { issue: AnalyticsDataQualityIssueFilter; productId: number | null; page: number }) {
    setIssue(next.issue);
    setProductId(next.productId);
    setPage(Math.max(0, next.page));
    syncDataQualityFilterToUrl(next);
  }

  function changeIssue(next: AnalyticsDataQualityIssueFilter) {
    applyFilter({ issue: next, productId: null, page: 0 });
  }

  function changeProduct(next: number | null) {
    applyFilter({ issue, productId: next, page: 0 });
  }

  function changePage(next: number) {
    applyFilter({ issue, productId, page: Math.max(0, next) });
  }

  const pageInfo = result?.page ?? null;
  const pageCount = pageInfo ? Math.max(1, Math.ceil(pageInfo.totalRows / pageInfo.pageSize)) : 1;
  const firstRow = pageInfo && result && result.lines.length > 0 ? pageInfo.page * pageInfo.pageSize + 1 : 0;
  const lastRow = pageInfo && result && result.lines.length > 0
    ? pageInfo.page * pageInfo.pageSize + result.lines.length
    : 0;

  return (
    <main className="flex h-full min-h-0 flex-col overflow-hidden bg-[var(--oh-surface)]">
      <header className="shrink-0 space-y-4 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-4 md:px-6">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <Link
              href={reportPageHref("/reports/products", productSelection)}
              className="inline-flex text-xs font-semibold text-[var(--oh-primary)] hover:underline focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
            >
              ← Product intelligence
            </Link>
            <p className="mt-2 text-xs font-medium text-[var(--oh-muted)]">Orithos ledger · {timezone}</p>
            <h1 className="mt-1 text-2xl font-semibold tracking-tight text-[var(--oh-text)]">Data quality</h1>
            <p className="mt-1 text-xs text-[var(--oh-muted)]">
              {from === to ? from : `${from} → ${to}`} · Cost &amp; GST coverage audit
            </p>
          </div>
          <ReportPeriodToolbar
            period={period}
            from={from}
            to={to}
            loading={loading}
            timezone={timezone}
            outletId={outletId}
            outlets={outlets}
            onOutletChange={(next) => {
              setOutletId(next);
              syncReportOutletToUrl(next);
              applyFilter({ issue, productId: null, page: 0 });
            }}
            onChange={(next) => {
              setPeriod(next.period);
              setFrom(next.from);
              setTo(next.to);
              applyFilter({ issue, productId: null, page: 0 });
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
        {result && summary && pageInfo ? (
          <div
            aria-busy={loading}
            className={cn("space-y-4 p-4 transition-opacity md:p-6", loading && "opacity-70")}
          >
            <section
              aria-label="Cost and GST coverage summary"
              className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 md:p-5"
            >
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div className="max-w-2xl">
                  <h2 className="text-base font-semibold text-[var(--oh-text)]">Coverage audit</h2>
                  <p className="mt-1 text-xs leading-relaxed text-[var(--oh-muted)]">
                    This audit covers reportable sale lines for inventory-tracked products. The summary always covers
                    the whole period; the gap type and product filters only narrow the product and sale-line tables.
                  </p>
                </div>
                <div className="flex max-w-md flex-wrap items-start justify-end gap-2">
                  {loading ? (
                    <span role="status" className="inline-flex items-center gap-1.5 pt-2 text-xs text-[var(--oh-muted)]">
                      <RefreshCw size={13} className="animate-spin motion-reduce:animate-none" aria-hidden="true" />
                      Refreshing…
                    </span>
                  ) : null}
                  <div className="flex items-start gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-2 text-xs">
                    <CoverageIcon
                      size={16}
                      aria-hidden="true"
                      className={cn(
                        "mt-0.5 shrink-0",
                        coverage === "complete"
                          ? "text-[var(--oh-success)]"
                          : coverage === "incomplete"
                            ? "text-[var(--oh-warning)]"
                            : "text-[var(--oh-muted)]",
                      )}
                    />
                    <div>
                      <p className="font-semibold text-[var(--oh-text)]">
                        {coverage === "complete"
                          ? "Cost & GST coverage complete"
                          : coverage === "incomplete"
                            ? "Coverage gaps detected"
                            : "No reportable lines"}
                      </p>
                      <p className="mt-0.5 leading-relaxed text-[var(--oh-muted)]">
                        {coverage === "complete"
                          ? "Every reportable line has a usable recorded cost and GST."
                          : coverage === "incomplete"
                            ? "Product rankings stay hidden in Product intelligence until cost and GST coverage is complete."
                            : "There are no reportable sale lines for inventory-tracked products in this period."}
                      </p>
                    </div>
                  </div>
                </div>
              </div>

              <div className="mt-4 grid gap-3 sm:grid-cols-2 xl:grid-cols-5">
                {summaryCards.map((card) => (
                  <ReportMetricCard
                    key={card.label}
                    label={card.label}
                    value={card.value}
                    detail={card.detail}
                    tone={card.tone}
                    size="secondary"
                  />
                ))}
              </div>

              <p className="mt-3 text-xs text-[var(--oh-muted)]">
                Ledger data as of {asOf} · Audit generated {generatedAt} · Query ID{" "}
                <code className="break-all font-mono text-[11px]">{result.queryId}</code>
              </p>
            </section>

            <section
              aria-label="Audit filters"
              className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 md:p-5"
            >
              <div className="flex flex-wrap items-end gap-x-5 gap-y-3">
                <div role="group" aria-label="Gap type" className="min-w-0">
                  <p className="mb-1.5 text-xs font-semibold text-[var(--oh-muted)]">Gap type</p>
                  <div className="flex flex-wrap rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-0.5">
                    {ISSUE_TABS.map((tab) => {
                      const selected = issue === tab.value;
                      return (
                        <button
                          key={tab.value}
                          type="button"
                          aria-pressed={selected}
                          onClick={() => changeIssue(tab.value)}
                          className={cn(
                            "min-h-9 rounded-md px-3 text-xs font-semibold transition-colors",
                            selected
                              ? "bg-[var(--oh-primary)] text-white"
                              : "text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface-elevated)] hover:text-[var(--oh-text)]",
                          )}
                        >
                          {tab.label}{" "}
                          <span className={selected ? "text-white/80" : "text-[var(--oh-muted)]"}>
                            ({reportNumber(dataQualityIssueCount(summary, tab.value))})
                          </span>
                        </button>
                      );
                    })}
                  </div>
                </div>
                <label htmlFor="data-quality-product" className="flex min-w-0 max-w-full flex-col gap-1.5 text-xs font-semibold text-[var(--oh-muted)]">
                  Product
                  <select
                    id="data-quality-product"
                    value={productId == null ? "" : String(productId)}
                    disabled={loading || (result.products.length === 0 && productId == null)}
                    onChange={(event) => {
                      const value = event.target.value;
                      changeProduct(value ? Number(value) : null);
                    }}
                    className="min-h-10 w-72 max-w-full rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-2.5 text-sm font-medium text-[var(--oh-text)] disabled:opacity-60"
                  >
                    <option value="">All affected products ({reportNumber(summary.affectedProducts)})</option>
                    {result.products.map((row) => (
                      <option key={row.productId} value={row.productId}>
                        {row.name} · {reportNumber(row.affectedLines)} affected line(s)
                      </option>
                    ))}
                    {productId != null && !result.products.some((row) => row.productId === productId) ? (
                      <option value={productId}>Selected product #{productId}</option>
                    ) : null}
                  </select>
                </label>
              </div>
              <p className="mt-3 text-xs leading-relaxed text-[var(--oh-muted)]">
                Select a product name in the table below (or this list) to inspect its affected sale lines. Missing
                values are shown as “Not recorded”; they are never treated as zero.
              </p>
            </section>

            <section
              aria-label="Products with coverage gaps"
              className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 md:p-5"
            >
              <div className="mb-3">
                <h2 className="text-base font-semibold text-[var(--oh-text)]">Products with gaps</h2>
                <p className="mt-1 text-xs leading-relaxed text-[var(--oh-muted)]">
                  Ranked by affected line count. Select a product name to filter the sale lines below; select it again
                  to clear the product filter.
                </p>
              </div>
              <DataQualityProductsTable
                products={result.products}
                selectedProductId={productId}
                onSelectProduct={(next) => changeProduct(productId === next ? null : next)}
              />
            </section>

            <section
              aria-label="Affected sale lines"
              className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 md:p-5"
            >
              <div className="mb-3">
                <h2 className="text-base font-semibold text-[var(--oh-text)]">Affected sale lines</h2>
                <p className="mt-1 text-xs leading-relaxed text-[var(--oh-muted)]">
                  One row per matching reportable sale line, with the recorded values and source identifiers available
                  in the Orithos ledger. The table shows usable-cost gaps, GST gaps, or either, according to the
                  selected gap type.
                </p>
              </div>

              <DataQualityLinesTable lines={result.lines} />

              <div className="mt-3 flex flex-wrap items-center justify-between gap-2" aria-label="Audit line pagination">
                <p className="text-xs text-[var(--oh-muted)]">
                  {pageInfo.totalRows === 0
                    ? "No matching sale lines."
                    : result.lines.length === 0
                      ? `No lines on page ${pageInfo.page + 1} · ${reportNumber(pageInfo.totalRows)} matching line(s) in total.`
                      : `Showing ${reportNumber(firstRow)}–${reportNumber(lastRow)} of ${reportNumber(pageInfo.totalRows)} matching line(s) · Page ${pageInfo.page + 1} of ${reportNumber(pageCount)}`}
                </p>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    disabled={loading || pageInfo.page <= 0}
                    onClick={() => changePage(pageInfo.page - 1)}
                    className="inline-flex min-h-9 items-center gap-1 rounded-md border border-[var(--oh-border)] px-3 text-xs font-semibold text-[var(--oh-text)] hover:border-[var(--oh-primary)] hover:text-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-40 disabled:hover:border-[var(--oh-border)] disabled:hover:text-[var(--oh-text)]"
                  >
                    <ChevronLeft size={14} aria-hidden="true" />
                    Previous
                  </button>
                  <button
                    type="button"
                    disabled={loading || !pageInfo.hasMore}
                    onClick={() => changePage(pageInfo.page + 1)}
                    className="inline-flex min-h-9 items-center gap-1 rounded-md border border-[var(--oh-border)] px-3 text-xs font-semibold text-[var(--oh-text)] hover:border-[var(--oh-primary)] hover:text-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-40 disabled:hover:border-[var(--oh-border)] disabled:hover:text-[var(--oh-text)]"
                  >
                    Next
                    <ChevronRight size={14} aria-hidden="true" />
                  </button>
                </div>
              </div>
            </section>

            {result.limitations.length > 0 ? (
              <section
                aria-label="Methodology and limitations"
                className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 text-sm md:p-5"
              >
                <h2 className="font-semibold text-[var(--oh-text)]">How to read this audit</h2>
                <ul className="mt-3 list-disc space-y-2 pl-5 text-[var(--oh-text-secondary)]">
                  {result.limitations.map((limitation, index) => (
                    <li key={`${index}-${limitation}`}>{limitation}</li>
                  ))}
                </ul>
              </section>
            ) : null}

            <div className="border-t border-[var(--oh-border)] pt-3">
              <ReportParityNote />
            </div>
          </div>
        ) : loading ? (
          <div className="p-4 md:p-6">
            <div
              role="status"
              className="flex items-center gap-2 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-5 text-sm text-[var(--oh-muted)]"
            >
              <RefreshCw size={16} className="animate-spin motion-reduce:animate-none" aria-hidden="true" />
              Loading cost &amp; GST coverage audit…
            </div>
          </div>
        ) : null}
      </div>
    </main>
  );
}
