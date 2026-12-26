"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { ArrowRight, BarChart3, Clock3, PackageSearch, ReceiptText, RefreshCw, ShieldCheck } from "lucide-react";
import { api } from "@/lib/api";

type WaitInfo = {
  active: boolean;
  stage?: string | null;
  minutesMin?: number | null;
  minutesMax?: number | null;
  earliestReadyAt?: string | null;
  latestReadyAt?: string | null;
  coverageDays?: number | null;
  targetCoverageDays?: number | null;
};

type SnapshotProduct = {
  name?: string | null;
  revenue?: number | string | null;
  quantity?: number | string | null;
};

type FirstLook = {
  available: boolean;
  accessLevel?: string | null;
  generatedAt?: string | null;
  wait?: WaitInfo | null;
  report?: {
    businessDate?: string | null;
    timeZone?: string | null;
    currency?: string | null;
    revenue?: number | string | null;
    grossSales?: number | string | null;
    refunds?: number | string | null;
    refundTransactions?: number | string | null;
    transactions?: number | string | null;
    averageSale?: number | string | null;
    topProducts?: SnapshotProduct[] | null;
    inventory?: {
      unitsOnHand?: number | string | null;
      activeSkus?: number | string | null;
      inStockSkus?: number | string | null;
      negativeStockSkus?: number | string | null;
      zeroStockSkus?: number | string | null;
      available?: boolean | null;
      status?: string | null;
    } | null;
    costCoverage?: { mappedSkus?: number | string | null; costedSkus?: number | string | null } | null;
    dataStatus?: string | null;
    dataAsOf?: string | null;
  } | null;
};

function numeric(value: number | string | null | undefined): number | null {
  if (value === null || value === undefined || value === "") return null;
  const n = Number(value);
  return Number.isFinite(n) ? n : null;
}

function money(value: number | string | null | undefined): string {
  const n = numeric(value);
  if (n === null) return "Not available";
  return new Intl.NumberFormat("en-AU", { style: "currency", currency: "AUD" }).format(n);
}

function integer(value: number | string | null | undefined): string {
  const n = numeric(value);
  return n === null ? "—" : new Intl.NumberFormat("en-AU", { maximumFractionDigits: 0 }).format(n);
}

function snapshotDate(value: string | null | undefined): string {
  if (!value) return "latest snapshot";
  const parsed = new Date(`${value}T00:00:00Z`);
  return Number.isNaN(parsed.getTime())
    ? value
    : parsed.toLocaleDateString("en-AU", { weekday: "short", day: "numeric", month: "short", year: "numeric", timeZone: "UTC" });
}

function waitLabel(wait: WaitInfo | null | undefined): string {
  const min = numeric(wait?.minutesMin);
  const max = numeric(wait?.minutesMax);
  if (min === null || max === null) return "Still finishing — no reliable minute estimate";
  if (min === max) return `About ${min} more minute${min === 1 ? "" : "s"}`;
  return `About ${min}–${max} more minutes`;
}

/**
 * A deliberately small, owner-facing first read. It only uses the quick
 * snapshot already in the ledger: no model call, no extrapolated margin, and
 * no implication that one trading day is a full trend.
 */
export function OwnerFirstLookReport() {
  const [data, setData] = useState<FirstLook | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let alive = true;
    const load = async (showFailure = false) => {
      try {
        const next = await api.get<FirstLook>("/api/ai/first-look");
        if (!alive) return;
        setData(next);
        setFailed(false);
      } catch {
        if (alive && showFailure) setFailed(true);
      }
    };
    void load(true);
    const timer = window.setInterval(() => { void load(false); }, 20_000);
    return () => {
      alive = false;
      window.clearInterval(timer);
    };
  }, []);

  if (!data) {
    return (
      <section
        id="first-report"
        aria-busy={!failed}
        className="mt-6 scroll-mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[var(--oh-shadow-card)]"
      >
        {failed ? (
          <>
            <h2 className="text-base font-semibold">Your first store snapshot</h2>
            <p role="status" className="mt-1 text-sm text-[var(--oh-text-secondary)]">
              The snapshot report could not load just now. Your POS connection can keep syncing in the background.
            </p>
            <button
              type="button"
              className="mt-3 inline-flex min-h-11 items-center gap-2 rounded-md border border-[var(--oh-border-strong)] px-4 text-sm font-semibold"
              onClick={() => window.location.reload()}
            >
              <RefreshCw size={16} aria-hidden="true" />
              Refresh
            </button>
          </>
        ) : (
          <p role="status" className="text-sm text-[var(--oh-muted)]">Preparing your first store snapshot…</p>
        )}
      </section>
    );
  }

  if (!data.available || !data.report) {
    return (
      <section id="first-report" className="mt-6 scroll-mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
        <h2 className="text-base font-semibold">Your first store snapshot is still being prepared</h2>
        <p role="status" className="mt-1 text-sm text-[var(--oh-text-secondary)]">
          Once the first products, stock and sales arrive, your short owner report will appear here automatically. Keep your current POS connected while Orithos finishes the first sync.
        </p>
      </section>
    );
  }

  const report = data.report;
  const wait = data.wait;
  const top = (report.topProducts || []).filter((item) => item && item.name).slice(0, 3);
  const inventory = report.inventory;
  const negative = numeric(inventory?.negativeStockSkus) ?? 0;
  const zeroStock = numeric(inventory?.zeroStockSkus);
  const activeSkus = numeric(inventory?.activeSkus);
  const inStockSkus = numeric(inventory?.inStockSkus);
  const mappedSkus = numeric(report.costCoverage?.mappedSkus) ?? 0;
  const costedSkus = numeric(report.costCoverage?.costedSkus) ?? 0;
  const costsMissing = mappedSkus > 0 && costedSkus < mappedSkus;
  const refundTransactions = numeric(report.refundTransactions) ?? 0;
  const refunds = numeric(report.refunds) ?? 0;
  const waiting = Boolean(wait?.active);

  return (
    <section
      id="first-report"
      aria-labelledby="first-report-title"
      className="mt-6 scroll-mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[var(--oh-shadow-card)]"
    >
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="max-w-2xl">
          <p className="text-[13px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">Your first store snapshot</p>
          <h2 id="first-report-title" className="oh-type-title mt-1.5">The first things to know about your store</h2>
          <p className="mt-1.5 text-sm leading-6 text-[var(--oh-text-secondary)]">
            Latest imported business day: {snapshotDate(report.businessDate)}. Amounts in AUD and include GST where recorded.
          </p>
        </div>
        <span className="inline-flex items-center gap-1.5 rounded-full border border-[var(--oh-border)] bg-[var(--oh-surface)] px-2.5 py-1 text-xs font-semibold text-[var(--oh-text-secondary)]">
          <ShieldCheck size={14} aria-hidden="true" />
          First snapshot · real imported data
        </span>
      </div>

      <p className="mt-3 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-3 text-sm leading-6 text-[var(--oh-text-secondary)]">
        <span className="font-semibold text-[var(--oh-text)]">This is an early read, not a final end-of-day close.</span>{" "}
        It uses the latest imported business day and the current stock snapshot. It is enough for a quick pulse, not for judging a weekly trend or ordering stock.
      </p>

      <dl className="mt-4 grid grid-cols-2 gap-2 sm:grid-cols-4">
        <div className="rounded-lg border border-[var(--oh-border)] p-3">
          <dt className="text-xs text-[var(--oh-muted)]">Takings (incl. GST)</dt>
          <dd className="mt-1 text-xl font-semibold tabular-nums">{money(report.revenue)}</dd>
        </div>
        <div className="rounded-lg border border-[var(--oh-border)] p-3">
          <dt className="text-xs text-[var(--oh-muted)]">Sales recorded</dt>
          <dd className="mt-1 text-xl font-semibold tabular-nums">{integer(report.transactions)}</dd>
        </div>
        <div className="rounded-lg border border-[var(--oh-border)] p-3">
          <dt className="text-xs text-[var(--oh-muted)]">Average sale</dt>
          <dd className="mt-1 text-xl font-semibold tabular-nums">{money(report.averageSale)}</dd>
        </div>
        <div className="rounded-lg border border-[var(--oh-border)] p-3">
          <dt className="text-xs text-[var(--oh-muted)]">Stock units on record</dt>
          <dd className="mt-1 text-xl font-semibold tabular-nums">{integer(inventory?.unitsOnHand)}</dd>
        </div>
      </dl>
      {refundTransactions > 0 ? (
        <p className="mt-2 text-xs leading-5 text-[var(--oh-muted)]">
          This snapshot also includes {integer(refundTransactions)} refund transaction{refundTransactions === 1 ? "" : "s"} totalling {money(refunds)}.
        </p>
      ) : null}

      <div className="mt-4 grid gap-4 md:grid-cols-[1.05fr_1fr]">
        <div className="rounded-lg border border-[var(--oh-border)] p-4">
          <h3 className="flex items-center gap-2 text-sm font-semibold"><BarChart3 size={17} aria-hidden="true" />What sold best in this snapshot</h3>
          {top.length ? (
            <ol className="mt-3 space-y-3">
              {top.map((item, index) => (
                <li key={`${item.name}-${index}`}>
                  <div className="flex items-baseline justify-between gap-3 text-sm">
                    <span className="min-w-0">
                      <span className="mr-1.5 text-xs font-semibold text-[var(--oh-muted)]">{index + 1}.</span>
                      {item.name}
                    </span>
                    <span className="shrink-0 font-semibold tabular-nums">{money(item.revenue)}</span>
                  </div>
                  <p className="mt-0.5 pl-5 text-xs text-[var(--oh-muted)]">{integer(item.quantity)} units · ranked by sales value, not profit</p>
                </li>
              ))}
            </ol>
          ) : (
            <p className="mt-2 text-sm text-[var(--oh-text-secondary)]">No product-level sales were recorded in this snapshot.</p>
          )}
          <p className="mt-3 text-xs leading-5 text-[var(--oh-muted)]">
            A one-day ranking is a starting point. The 30-day report will show what is consistently selling and what that means for stock.
          </p>
        </div>

        <div className="rounded-lg border border-[var(--oh-border)] p-4">
          <h3 className="flex items-center gap-2 text-sm font-semibold"><PackageSearch size={17} aria-hidden="true" />What to check in stock</h3>
          <p className="mt-2 text-sm leading-6 text-[var(--oh-text-secondary)]">
            {inStockSkus !== null && activeSkus !== null
              ? <><span className="font-semibold text-[var(--oh-text)]">{integer(inStockSkus)} of {integer(activeSkus)}</span> active products have stock on record in the current snapshot.</>
              : "The current stock snapshot is not available in this report."}
          </p>
          {negative > 0 ? (
            <p className="mt-2 rounded-md border border-amber-200 bg-amber-50 p-2.5 text-sm leading-5 text-amber-900">
              <span className="font-semibold">{integer(negative)} product{negative === 1 ? "" : "s"} show negative stock.</span>{" "}
              Treat that as a stock record to check, not proof of a shortage or a reason to order yet.
            </p>
          ) : null}
          {zeroStock !== null ? (
            <p className="mt-2 text-xs leading-5 text-[var(--oh-muted)]">
              {integer(zeroStock)} active product{zeroStock === 1 ? "" : "s"} show zero on hand. Reorder and slow-stock guidance needs the full history before it can be trusted.
            </p>
          ) : null}
        </div>
      </div>

      {costsMissing ? (
        <p className="mt-4 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-3 text-xs leading-5 text-[var(--oh-text-secondary)]">
          <span className="font-semibold text-[var(--oh-text)]">Profit is not in this first look.</span>{" "}
          {integer(costedSkus)} of {integer(mappedSkus)} mapped products currently have a cost recorded. Orithos will not estimate gross profit or margin from incomplete costs.
        </p>
      ) : null}

      <div className="mt-5 rounded-lg border border-[var(--oh-primary)]/35 bg-[var(--oh-orange-light)] p-4" aria-live="polite">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="max-w-3xl">
            <p className="flex items-center gap-2 text-sm font-semibold text-[var(--oh-text)]">
              <Clock3 size={17} aria-hidden="true" />
              {waiting ? "Your detailed report and follow-up answers are next" : "Your full data is ready"}
            </p>
            {waiting ? (
              <>
                <p className="mt-1 text-xl font-semibold tabular-nums" role="status">{waitLabel(wait)}</p>
                <p className="mt-1 text-sm leading-6 text-[var(--oh-text-secondary)]">
                  Orithos is importing the rest of your 90-day sales history in the background
                  {numeric(wait?.coverageDays) !== null && numeric(wait?.targetCoverageDays) !== null
                    ? ` (${integer(wait?.coverageDays)} of ${integer(wait?.targetCoverageDays)} days available so far)`
                    : ""}.
                  This estimate starts when the background job starts and can move if the POS source is slow.
                </p>
                <p className="mt-2 text-sm leading-6 text-[var(--oh-text-secondary)]">
                  Questions asked now get the wait time above, not a guess from one day. When the full report is ready you will have 30-day analysis and follow-up answers.
                </p>
                <p className="mt-2 text-xs text-[var(--oh-muted)]">
                  You can leave this page; the import keeps running in the background.
                </p>
              </>
            ) : (
              <p className="mt-1 text-sm leading-6 text-[var(--oh-text-secondary)]">
                Refresh once to load your 30-day report and full assistant.
              </p>
            )}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            {waiting ? (
              <Link
                href="/assistant"
                className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white no-underline hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
              >
                Ask a question now
                <ArrowRight size={16} aria-hidden="true" />
              </Link>
            ) : (
              <button
                type="button"
                onClick={() => window.location.reload()}
                className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white"
              >
                <RefreshCw size={16} aria-hidden="true" />
                Refresh status
              </button>
            )}
            <Link
              href="/connections"
              className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md border border-[var(--oh-border-strong)] px-4 text-sm font-semibold text-[var(--oh-text)] no-underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
            >
              <ReceiptText size={16} aria-hidden="true" />
              View connection data
            </Link>
          </div>
        </div>
      </div>
    </section>
  );
}
