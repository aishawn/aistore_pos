"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { ArrowUpRight, TrendingUp } from "lucide-react";
import { fetchStoreSalesForecast, type StoreSalesForecast } from "@/lib/store-sales-forecast";

function money(value: number, currency: string) {
  return new Intl.NumberFormat("en-AU", {
    style: "currency", currency, maximumFractionDigits: 0, minimumFractionDigits: 0,
  }).format(value);
}

function whole(value: number) {
  return new Intl.NumberFormat("en-AU", { maximumFractionDigits: 0 }).format(value);
}

function shortDate(date: string) {
  return new Intl.DateTimeFormat("en-AU", { timeZone: "UTC", day: "numeric", month: "short" })
    .format(new Date(`${date}T00:00:00Z`));
}

/**
 * Small Dashboard readout. It reuses the same store-level endpoint as the
 * report, never the per-SKU replenishment forecast.
 */
export function SalesForecastCard() {
  const [data, setData] = useState<StoreSalesForecast | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    void fetchStoreSalesForecast(7, controller.signal)
      .then((next) => { if (!controller.signal.aborted) setData(next); })
      .catch(() => { if (!controller.signal.aborted) setFailed(true); });
    return () => controller.abort();
  }, []);

  const valid = data?.status === "VALID" ? data : null;
  const totals = valid?.totals;
  return (
    <section
      aria-labelledby="ov-sales-forecast-title"
      className="rounded-[20px] border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 shadow-[0_8px_28px_rgba(37,53,80,0.04)]"
    >
      <header className="flex items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <span className="grid size-8 place-items-center rounded-[10px] bg-[var(--oh-surface)] text-[var(--oh-primary)]">
            <TrendingUp size={17} aria-hidden="true" />
          </span>
          <h2 id="ov-sales-forecast-title" className="text-[16px] font-semibold tracking-[-0.02em] text-[var(--oh-text)]">Sales forecast</h2>
        </div>
        <span className="rounded-full bg-[var(--oh-surface)] px-2.5 py-1 text-[11px] font-semibold text-[var(--oh-muted)]">Next 7 days</span>
      </header>

      {!data && !failed && (
        <div aria-busy="true" aria-label="Loading sales forecast" className="mt-4 animate-pulse space-y-3">
          <div className="h-7 w-32 rounded bg-[var(--oh-border)]" />
          <div className="h-3 w-44 rounded bg-[var(--oh-border)]" />
          <div className="h-3 w-36 rounded bg-[var(--oh-border)]" />
        </div>
      )}
      {failed && <p role="status" className="mt-4 text-sm leading-5 text-[var(--oh-muted)]">Sales outlook is unavailable right now.</p>}
      {data?.status === "INSUFFICIENT_HISTORY" && (
        <p role="status" className="mt-4 text-sm leading-5 text-[var(--oh-muted)]">Not enough completed sales history yet. At least 28 days are needed.</p>
      )}
      {valid && totals && (
        <>
          <p className="mt-4 text-[12px] text-[var(--oh-muted)]">{shortDate(valid.forecastStartDate)} – {shortDate(valid.forecastEndDate)} · net sales ex GST</p>
          <p className="mt-1 text-[28px] font-semibold leading-tight tracking-[-0.04em] text-[var(--oh-text)] tabular-nums">{money(totals.netRevenue.p50, valid.currency)}</p>
          <dl className="mt-2 space-y-1 text-sm">
            <div className="flex flex-wrap items-baseline justify-between gap-x-3">
              <dt className="text-[var(--oh-muted)]">Units · P50 median</dt>
              <dd className="font-medium text-[var(--oh-text)]">{whole(totals.units.p50)} units</dd>
            </div>
            <div className="flex flex-wrap items-baseline justify-between gap-x-3 text-xs">
              <dt className="text-[var(--oh-muted)]">P90 planning bound</dt>
              <dd className="text-[var(--oh-muted)]">{money(totals.netRevenue.p90, valid.currency)}</dd>
            </div>
          </dl>
        </>
      )}
      <Link
        href="/reports/sales-forecast"
        className="mt-3 flex min-h-11 items-center justify-between gap-3 border-t border-[var(--oh-border)] text-[13px] font-medium text-[var(--oh-muted)] hover:text-[var(--oh-primary)]"
      >
        View full forecast <ArrowUpRight size={16} aria-hidden="true" />
      </Link>
    </section>
  );
}
