"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { ArrowRight, BarChart3, PackageSearch, ReceiptText, ShieldCheck } from "lucide-react";
import { api } from "@/lib/api";
import { aiOnlyAskHref } from "@/lib/ai-only-dashboard";

type Source = { id: number; name: string };
type Readiness = {
  products: { mapped: number; costed: number };
  inventory: { stockRows: number; imported: boolean };
  sales: { importedSales: number; coverageDays: number; firstBusinessDate?: string | null; lastBusinessDate?: string | null };
  inventoryAdvice: { ready: boolean; level: string };
  pricingAdvice: { ready: boolean; level: string; reasons: string[] };
};
type Overview = {
  revenue?: number | string | null;
  grossProfit?: number | string | null;
  transactions?: number | string | null;
  averageSale?: number | string | null;
  inventoryUnits?: number | string | null;
  inventorySkuCount?: number | string | null;
  inventoryPositiveSkuCount?: number | string | null;
  negativeStockProducts?: number | string | null;
  inventoryStatus?: string | null;
  reportDataStatus?: string | null;
  topProducts?: Array<{ name?: string | null; revenue?: number | string | null; quantity?: number | string | null }>;
  dataAsOf?: string | null;
};

function numeric(value: number | string | null | undefined): number | null {
  if (value === null || value === undefined || value === "") return null;
  const n = Number(value);
  return Number.isFinite(n) ? n : null;
}

function money(value: number | string | null | undefined): string {
  const n = numeric(value);
  if (n === null) return "Not available yet";
  return new Intl.NumberFormat("en-AU", { style: "currency", currency: "AUD" }).format(n);
}

function readableDate(value: string | null | undefined): string {
  if (!value) return "—";
  const parsed = new Date(`${value}T00:00:00Z`);
  return Number.isNaN(parsed.getTime())
    ? value
    : parsed.toLocaleDateString("en-AU", { day: "numeric", month: "short", year: "numeric", timeZone: "UTC" });
}

function dateMinusDays(value: string, days: number): string {
  const date = new Date(`${value}T00:00:00Z`);
  date.setUTCDate(date.getUTCDate() - days);
  return date.toISOString().slice(0, 10);
}

/**
 * The first useful "deep" moment: one readable report assembled from real,
 * imported facts after the background history finishes. Missing costs never
 * become guessed margin: the report states why that section is unavailable.
 */
export function FirstInsightReport() {
  const [state, setState] = useState<"loading" | "hidden" | "ready" | "error">("loading");
  const [readiness, setReadiness] = useState<Readiness | null>(null);
  const [overview, setOverview] = useState<Overview | null>(null);
  const [period, setPeriod] = useState<{ from: string; to: string } | null>(null);

  useEffect(() => {
    let active = true;
    void (async () => {
      try {
        const sources = await api.get<Source[]>("/api/integrations/connectors/sources");
        if (!active) return;
        if (!sources.length) {
          setState("hidden");
          return;
        }
        const nextReadiness = await api.get<Readiness>(
          `/api/integrations/connectors/sources/${sources[0].id}/readiness`,
        );
        if (!active) return;
        setReadiness(nextReadiness);
        if (!nextReadiness.inventoryAdvice.ready || !nextReadiness.sales.lastBusinessDate) {
          setState("hidden");
          return;
        }
        const to = nextReadiness.sales.lastBusinessDate;
        const from = dateMinusDays(to, 29);
        const nextOverview = await api.get<Overview>("/api/reports/native-overview", { from, to });
        if (!active) return;
        setPeriod({ from, to });
        setOverview(nextOverview);
        setState("ready");
      } catch {
        if (active) setState("error");
      }
    })();
    return () => { active = false; };
  }, []);

  if (state === "hidden") return null;
  if (state === "loading") {
    return (
      <section id="first-report" aria-busy="true" className="mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
        <p role="status" className="text-sm text-[var(--oh-muted)]">Preparing your first 30-day store report…</p>
      </section>
    );
  }
  if (state === "error" || !overview || !readiness || !period) {
    return (
      <section id="first-report" className="mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
        <h2 className="text-base font-semibold">Your first 30-day store report</h2>
        <p role="status" className="mt-1 text-sm text-[var(--oh-text-secondary)]">
          The report could not load just now. Ask Orithos about this week, or refresh the page to try again.
        </p>
      </section>
    );
  }

  const top = (overview.topProducts || []).filter((item) => item && item.name).slice(0, 5);
  const grossProfit = numeric(overview.grossProfit);
  const inventorySkuCount = numeric(overview.inventorySkuCount);
  const inventoryPositive = numeric(overview.inventoryPositiveSkuCount);
  const negativeStock = numeric(overview.negativeStockProducts);
  const costReason = readiness.pricingAdvice.reasons.find((reason) => /cost/i.test(reason));

  return (
    <section
      id="first-report"
      aria-labelledby="first-report-title"
      className="mt-6 scroll-mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[var(--oh-shadow-card)]"
    >
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="max-w-2xl">
          <p className="text-[13px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">First 30-day store report</p>
          <h2 id="first-report-title" className="oh-type-title mt-1.5">What your store did in the last 30 days</h2>
          <p className="mt-1.5 text-sm leading-6 text-[var(--oh-text-secondary)]">
            {readableDate(period.from)} – {readableDate(period.to)} · based on imported facts as of {readableDate(period.to)}.
            {" "}{readiness.sales.coverageDays} days of sales history are available in total.
          </p>
        </div>
        <span className="inline-flex items-center gap-1.5 rounded-full border border-emerald-200 bg-emerald-50 px-2.5 py-1 text-xs font-semibold text-emerald-800">
          <ShieldCheck size={14} aria-hidden="true" />
          Deep data ready
        </span>
      </div>

      <dl className="mt-5 grid grid-cols-2 gap-2 sm:grid-cols-4">
        <div className="rounded-lg border border-[var(--oh-border)] p-3">
          <dt className="text-xs text-[var(--oh-muted)]">Revenue (incl. GST)</dt>
          <dd className="mt-1 text-lg font-semibold tabular-nums">{money(overview.revenue)}</dd>
        </div>
        <div className="rounded-lg border border-[var(--oh-border)] p-3">
          <dt className="text-xs text-[var(--oh-muted)]">Sales transactions</dt>
          <dd className="mt-1 text-lg font-semibold tabular-nums">{numeric(overview.transactions) ?? 0}</dd>
        </div>
        <div className="rounded-lg border border-[var(--oh-border)] p-3">
          <dt className="text-xs text-[var(--oh-muted)]">Average sale</dt>
          <dd className="mt-1 text-lg font-semibold tabular-nums">{money(overview.averageSale)}</dd>
        </div>
        <div className="rounded-lg border border-[var(--oh-border)] p-3">
          <dt className="text-xs text-[var(--oh-muted)]">Stock units on hand</dt>
          <dd className="mt-1 text-lg font-semibold tabular-nums">{numeric(overview.inventoryUnits) ?? "—"}</dd>
        </div>
      </dl>

      <div className="mt-4 grid gap-4 md:grid-cols-[1.15fr_1fr]">
        <div className="rounded-lg border border-[var(--oh-border)] p-4">
          <h3 className="flex items-center gap-2 text-sm font-semibold"><BarChart3 size={17} aria-hidden="true" />Top sellers by sales value</h3>
          {top.length ? (
            <ol className="mt-3 space-y-2">
              {top.map((item, index) => (
                <li key={`${item.name}-${index}`} className="flex items-baseline justify-between gap-3 text-sm">
                  <span className="min-w-0">
                    <span className="mr-1.5 text-xs font-semibold text-[var(--oh-muted)]">{index + 1}.</span>
                    {item.name}
                  </span>
                  <span className="shrink-0 font-semibold tabular-nums">{money(item.revenue)}</span>
                </li>
              ))}
            </ol>
          ) : (
            <p className="mt-2 text-sm text-[var(--oh-text-secondary)]">No product-level sales were imported for this period.</p>
          )}
        </div>

        <div className="rounded-lg border border-[var(--oh-border)] p-4">
          <h3 className="flex items-center gap-2 text-sm font-semibold"><ReceiptText size={17} aria-hidden="true" />What deserves attention</h3>
          <ul className="mt-2 list-disc space-y-1.5 pl-5 text-sm leading-6 text-[var(--oh-text-secondary)]">
            {top[0]?.name ? (
              <li><span className="font-medium text-[var(--oh-text)]">{top[0].name}</span> led product sales value. It is a sales-value ranking, not a profit ranking.</li>
            ) : null}
            {negativeStock !== null && negativeStock > 0 ? (
              <li><span className="font-semibold text-amber-800">{negativeStock} product(s) have negative stock</span> in the current snapshot. Check these before relying on availability.</li>
            ) : inventorySkuCount !== null && inventoryPositive !== null ? (
              <li>{inventoryPositive} of {inventorySkuCount} active products have stock on hand. {readiness.inventory.stockRows} mapped products were imported with stock data.</li>
            ) : null}
            {grossProfit !== null ? (
              <li>Gross profit for this period is {money(grossProfit)} before operating costs such as rent and wages.</li>
            ) : (
              <li>Gross profit is not calculated yet because cost or tax data is incomplete. Orithos has not estimated a margin.</li>
            )}
          </ul>
        </div>
      </div>

      {grossProfit === null ? (
        <p className="mt-4 rounded-lg border border-amber-200 bg-amber-50 p-3 text-sm leading-6 text-amber-900">
          <span className="font-semibold">Margin report needs better cost data.</span>{" "}
          {costReason || "Some mapped products are missing a recorded cost."} You can still ask about sales and stock; fix costs in your current POS or the connection data before relying on margin advice.
        </p>
      ) : null}

      <div className="mt-4 flex flex-wrap gap-2">
        <Link
          href={aiOnlyAskHref("Help me understand my last 30-day store report. What changed, what deserves attention, and what are the limits of this data?")}
          className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white no-underline hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
        >
          Ask a follow-up
          <ArrowRight size={16} aria-hidden="true" />
        </Link>
        {readiness.inventoryAdvice.ready ? (
          <Link
            href="/stock/replenishment"
            className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md border border-[var(--oh-border-strong)] px-4 text-sm font-semibold text-[var(--oh-text)] no-underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            <PackageSearch size={16} aria-hidden="true" />
            Review inventory advice
          </Link>
        ) : null}
      </div>
    </section>
  );
}
