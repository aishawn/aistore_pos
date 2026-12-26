"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { ArrowDownRight, ArrowUpRight, Minus, RefreshCw } from "lucide-react";
import { api } from "@/lib/api";
import {
  aiOnlyAskHref,
  buildAiOnlyMetrics,
  comparisonPeriod,
  type AiOnlyMetric,
  type AiOnlyOverviewLike,
  type ComparisonPeriod,
} from "@/lib/ai-only-dashboard";

type Source = { id: number; name: string };
type Readiness = {
  inventoryAdvice: { ready: boolean };
  sales: { lastBusinessDate?: string | null };
};

type Pulse = {
  metrics: AiOnlyMetric[];
  period: ComparisonPeriod;
  dataAsOf?: string | null;
};

function readableDay(value: string): string {
  const date = new Date(`${value}T00:00:00Z`);
  return Number.isFinite(date.getTime())
    ? new Intl.DateTimeFormat("en-AU", { day: "numeric", month: "short", timeZone: "UTC" }).format(date)
    : value;
}

function ChangePill({ metric }: { metric: AiOnlyMetric }) {
  if (metric.changePct === null) {
    return <span className="mt-2 inline-flex items-center gap-1 text-[11.5px] text-[var(--oh-muted)]">No prior comparison</span>;
  }
  const value = metric.changePct;
  const up = value > 0;
  const down = value < 0;
  const Icon = up ? ArrowUpRight : down ? ArrowDownRight : Minus;
  return (
    <span
      className={`mt-2 inline-flex w-fit items-center gap-1 rounded-full px-2 py-0.5 text-[11.5px] font-semibold tabular-nums ${
        up
          ? "bg-[var(--brand-success-tint)] text-[var(--brand-success)]"
          : down
            ? "bg-[var(--brand-danger-tint)] text-[var(--brand-danger)]"
            : "bg-[var(--oh-surface-muted)] text-[var(--oh-text-secondary)]"
      }`}
      aria-label={`${value > 0 ? "Up" : value < 0 ? "Down" : "Unchanged"} ${Math.abs(value).toFixed(1)} percent against the previous period`}
    >
      <Icon size={13} aria-hidden="true" />
      {value > 0 ? "+" : ""}{value.toFixed(1)}%
    </span>
  );
}

/**
 * AI-only "This week" view. It compares the latest recorded seven business
 * days with the immediately preceding seven; it never invents a trend from a
 * missing prior period or cost figure.
 */
export function AiOnlyWeekPulse() {
  const [state, setState] = useState<"loading" | "hidden" | "ready" | "error">("loading");
  const [pulse, setPulse] = useState<Pulse | null>(null);
  const [reloadToken, setReloadToken] = useState(0);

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
        const readiness = await api.get<Readiness>(
          `/api/integrations/connectors/sources/${sources[0].id}/readiness`,
        );
        if (!active) return;
        const period = comparisonPeriod(readiness.sales.lastBusinessDate ?? "", 7);
        if (!period || !readiness.inventoryAdvice.ready) {
          setState("hidden");
          return;
        }
        const [current, prior] = await Promise.all([
          api.get<AiOnlyOverviewLike & { dataAsOf?: string | null }>("/api/reports/native-overview", {
            from: period.from,
            to: period.to,
          }),
          api.get<AiOnlyOverviewLike>("/api/reports/native-overview", {
            from: period.priorFrom,
            to: period.priorTo,
          }),
        ]);
        if (!active) return;
        setPulse({ metrics: buildAiOnlyMetrics(current, prior, 7), period, dataAsOf: current.dataAsOf });
        setState("ready");
      } catch {
        if (active) setState("error");
      }
    })();
    return () => { active = false; };
  }, [reloadToken]);

  if (state === "hidden") return null;

  if (state === "loading") {
    return (
      <section aria-busy="true" aria-label="Loading this week’s store snapshot" className="rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[var(--oh-shadow-card)]">
        <p role="status" className="text-sm text-[var(--oh-muted)]">Reading the latest recorded trading days…</p>
      </section>
    );
  }

  if (state === "error" || !pulse) {
    return (
      <section aria-label="This week’s store snapshot unavailable" className="rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <p role="status" className="text-sm text-[var(--oh-text-secondary)]">
            This week’s snapshot could not load just now. Your existing data is unchanged.
          </p>
          <button
            type="button"
            onClick={() => {
              setState("loading");
              setReloadToken((value) => value + 1);
            }}
            className="inline-flex min-h-11 items-center gap-2 rounded-md border border-[var(--oh-border-strong)] px-3 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            <RefreshCw size={15} aria-hidden="true" />
            Retry
          </button>
        </div>
      </section>
    );
  }

  return (
    <section aria-labelledby="ai-only-week-title" className="rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[var(--oh-shadow-card)]">
      <header className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <p className="text-[12px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">This week</p>
          <h2 id="ai-only-week-title" className="mt-1 text-lg font-semibold tracking-[-0.01em]">What changed in the last 7 recorded days</h2>
          <p className="mt-1 text-sm text-[var(--oh-text-secondary)]">
            {readableDay(pulse.period.from)} – {readableDay(pulse.period.to)} · against {readableDay(pulse.period.priorFrom)} – {readableDay(pulse.period.priorTo)}
          </p>
        </div>
        <span className="inline-flex items-center rounded-full border border-[var(--oh-border)] bg-[var(--oh-surface)] px-2.5 py-1 text-[11.5px] font-semibold text-[var(--oh-text-secondary)]">
          Read-only snapshot
        </span>
      </header>

      <ul className="mt-4 grid gap-3 sm:grid-cols-2 xl:grid-cols-4" aria-label="Headline figures">
        {pulse.metrics.map((metric) => (
          <li key={metric.key} className="flex min-w-0 flex-col rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
            <span className="text-[12.5px] font-medium text-[var(--oh-muted)]">{metric.label}</span>
            <span className="mt-1 text-[26px] font-semibold leading-tight tracking-[-0.025em] tabular-nums text-[var(--oh-text)]">{metric.display}</span>
            {metric.available ? <ChangePill metric={metric} /> : null}
            <span className="mt-1.5 min-h-8 text-[11.5px] leading-4 text-[var(--oh-muted)]">{metric.hint}</span>
            {metric.available ? (
              <Link
                href={aiOnlyAskHref(metric.askQuestion)}
                aria-label={`Ask Orithos why ${metric.label.toLowerCase()} changed`}
                className="mt-auto inline-flex min-h-10 items-center gap-1 pt-2 text-[12.5px] font-semibold text-[var(--oh-primary)] underline-offset-2 hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
              >
                Ask why
                <ArrowUpRight size={13} aria-hidden="true" />
              </Link>
            ) : (
              <span className="mt-auto pt-2 text-[12px] text-[var(--oh-muted)]">No verified figure in this period.</span>
            )}
          </li>
        ))}
      </ul>

      <p className="mt-3 text-[12px] leading-5 text-[var(--oh-muted)]">
        Based on imported completed sales and recorded costs as of {readableDay(pulse.period.to)}. A missing prior figure is shown as unknown, not zero. “Ask why” only fills the assistant question box; you decide whether to send it.
      </p>
    </section>
  );
}
