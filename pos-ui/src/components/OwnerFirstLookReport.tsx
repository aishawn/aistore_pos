"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { ArrowRight, BarChart3, PackageSearch, ReceiptText, ShieldCheck } from "lucide-react";
import { api } from "@/lib/api";
import { shopfrontStage } from "@/lib/shopfront-sync-status";
import { acknowledgeSalesHistoryReady, salesHistoryReadyToken } from "@/lib/shopfront-ready-signal";
import { useShopfrontSyncStatus } from "@/lib/use-shopfront-sync-status";

type SnapshotProduct = {
  name?: string | null;
  revenue?: number | string | null;
  quantity?: number | string | null;
};

type FirstLook = {
  available: boolean;
  accessLevel?: string | null;
  generatedAt?: string | null;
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

/**
 * A deliberately small, owner-facing first read. It only uses the quick
 * snapshot already in the ledger: no model call, no extrapolated margin, and
 * no implication that one trading day is a full trend.
 */
export function OwnerFirstLookReport() {
  const [data, setData] = useState<FirstLook | null>(null);
  const [failed, setFailed] = useState(false);
  const [showPreparing, setShowPreparing] = useState(false);
  const ready = Boolean(data?.available && data.report);
  const { sync: readinessSync } = useShopfrontSyncStatus();
  const salesReadyToken = salesHistoryReadyToken(shopfrontStage(readinessSync, "sales90d"));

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

  // A quick first snapshot should simply appear in place. Only show the
  // setup card when the check is still unresolved after about a second, so a
  // fast first sync never flashes a "preparing" screen.
  useEffect(() => {
    if (ready || failed) return;
    const timer = window.setTimeout(() => setShowPreparing(true), 1_000);
    return () => window.clearTimeout(timer);
  }, [ready, failed]);

  // One calm setup card while we wait for the first snapshot. It intentionally
  // omits the full stage list and all later-stage ETAs; those belong in the
  // quiet, on-demand data status. The report replaces this card by itself.
  if (!data?.available || !data.report) {
    if (!showPreparing && !failed) return null;
    return (
      <section
        id="first-report"
        aria-busy={!failed}
        aria-labelledby="first-report-preparing-title"
        className="mt-6 scroll-mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[var(--oh-shadow-card)]"
      >
        <p className="text-[13px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">Your first store snapshot</p>
        <h2 id="first-report-preparing-title" className="oh-type-title mt-1.5">
          {failed ? "We couldn't check your snapshot just now." : "Preparing your store snapshot"}
        </h2>
        <p role="status" className="mt-1.5 max-w-2xl text-sm leading-6 text-[var(--oh-text-secondary)]">
          {failed
            ? "Your POS connection can keep syncing in the background. We'll check again automatically — no need to refresh."
            : "First we show products, current stock and the latest completed business day's sales. Your first report will appear here as soon as it's ready."}
        </p>
        <p className="mt-3 text-sm leading-6 text-[var(--oh-text-secondary)]">
          Syncing runs in the background. You can leave this page — there&apos;s no need to wait here.
        </p>
      </section>
    );
  }

  const report = data.report;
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
            A one-day ranking is a starting point. The detailed report uses more history to show what is consistently selling and what that means for stock.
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

      <div className="mt-5 flex flex-wrap items-center justify-end gap-2">
        <Link
          href="/assistant"
          onClick={() => acknowledgeSalesHistoryReady(salesReadyToken)}
          className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white no-underline"
        >
          Ask a question
          <ArrowRight size={16} aria-hidden="true" />
        </Link>
        <Link
          href="/connections"
          className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md border border-[var(--oh-border-strong)] px-4 text-sm font-semibold text-[var(--oh-text)] no-underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
        >
          <ReceiptText size={16} aria-hidden="true" />
          View connection data
        </Link>
      </div>
    </section>
  );
}
