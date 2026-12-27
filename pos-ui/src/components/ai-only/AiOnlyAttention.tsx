"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import {
  ArrowUpRight,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  CircleAlert,
  PackageSearch,
  ReceiptText,
  RefreshCw,
  TrendingUp,
} from "lucide-react";
import { fetchAiManagerDailyBrief, type AiManagerDailyBrief, type AiManagerDailyBriefCard } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import {
  aiOnlyAskHref,
  aiOnlyCoveragePercent,
  attentionAskQuestion,
  attentionLabel,
} from "@/lib/ai-only-dashboard";

const COLLAPSED_COUNT = 6;

function cardIcon(type: string) {
  if (type === "STORE_REVENUE_TREND" || type === "STORE_GROSS_PROFIT") return TrendingUp;
  if (type === "RECENT_SALES_NO_STOCK" || type === "NEGATIVE_STOCK") return PackageSearch;
  if (type === "REFUND_ANOMALY" || type === "EXPIRING_STOCK") return ReceiptText;
  return CircleAlert;
}

function cardTone(type: string): "danger" | "warn" | "info" {
  if (type === "NEGATIVE_STOCK" || type === "RECENT_SALES_NO_STOCK") return "danger";
  if (type === "STORE_REVENUE_TREND" || type === "STORE_GROSS_PROFIT") return "info";
  return "warn";
}

const TONE_CLASS: Record<"danger" | "warn" | "info", string> = {
  danger: "bg-[var(--brand-danger-tint)] text-[var(--brand-danger)]",
  warn: "bg-[var(--brand-warning-tint)] text-[var(--brand-warning)]",
  info: "bg-[var(--brand-info-tint)] text-[var(--brand-info)]",
};

function readableDate(value: string | null | undefined, timezone?: string | null): string | null {
  if (!value) return null;
  const date = new Date(value.length === 10 ? `${value}T12:00:00Z` : value);
  if (!Number.isFinite(date.getTime())) return null;
  return value.length === 10
    ? new Intl.DateTimeFormat("en-AU", { day: "numeric", month: "short", timeZone: "UTC" }).format(date)
    : new Intl.DateTimeFormat("en-AU", {
        day: "numeric",
        month: "short",
        hour: "numeric",
        minute: "2-digit",
        timeZone: timezone ?? undefined,
      }).format(date);
}

function number(value: unknown): number | null {
  if (typeof value !== "number" || !Number.isFinite(value)) return null;
  return value;
}

function evidence(card: AiManagerDailyBriefCard): Array<[string, string]> {
  const data = card.evidence ?? {};
  const pairs: Array<[string, string]> = [];
  const onHand = number(data.onHand);
  const recent = number(data.recentSalesUnits);
  const coverage = number(data.coverage);
  const gapDays = number(data.gapDays);
  const refunds = number(data.refundCount7d);
  if (onHand !== null) pairs.push(["On hand", onHand.toLocaleString("en-AU")]);
  if (recent !== null) pairs.push(["Sold in 30 days", recent.toLocaleString("en-AU")]);
  if (coverage !== null) pairs.push(["Coverage", aiOnlyCoveragePercent(coverage)]);
  if (gapDays !== null && gapDays > 0) pairs.push(["Missing days", gapDays.toLocaleString("en-AU")]);
  if (refunds !== null) pairs.push(["Refunds, 7 days", refunds.toLocaleString("en-AU")]);
  return pairs.slice(0, 3);
}

function qualityText(brief: AiManagerDailyBrief): string {
  const status = brief.dataQuality.status?.toUpperCase();
  if (status === "FRESH") return "Inventory data up to date";
  if (status === "STALE") return "Inventory data is incomplete";
  if (status === "UNAVAILABLE") return "Inventory data unavailable";
  return "Some stock records need review";
}

/**
 * AI-only "needs attention" queue. The numbers and cards are the existing
 * server-generated manager brief; this view only changes the presentation for
 * an AI-only store and replaces POS-only wording/actions with a question that
 * opens the assistant and sends automatically. It never writes to the POS.
 */
export function AiOnlyAttention() {
  const { ready, hasPermission, user } = useAuth();
  const allowed = ready && hasPermission("ai.manager.brief.read");
  const [brief, setBrief] = useState<AiManagerDailyBrief | null>(null);
  const [failed, setFailed] = useState(false);
  const [reloadToken, setReloadToken] = useState(0);
  const [expanded, setExpanded] = useState(false);
  const scope = `${user?.vendorId ?? "unknown"}:${user?.outletId ?? "unknown"}`;
  const [briefScope, setBriefScope] = useState<string | null>(null);

  useEffect(() => {
    if (!allowed) return;
    let active = true;
    fetchAiManagerDailyBrief()
      .then((value) => {
        if (!active) return;
        setBrief(value);
        setBriefScope(scope);
        setExpanded(false);
      })
      .catch(() => {
        if (active) setFailed(true);
      });
    return () => { active = false; };
  }, [allowed, scope, reloadToken]);

  if (!allowed) return null;

  const current = brief && briefScope === scope ? brief : null;
  const cards = current?.cards ?? [];
  const shown = expanded ? cards : cards.slice(0, COLLAPSED_COUNT);
  const businessDate = readableDate(current?.businessDate);
  const dataAsOf = readableDate(current?.dataAsOf, current?.timezone);

  return (
    <section aria-labelledby="ai-only-attention-title" className="rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]">
      <header className="flex flex-wrap items-start justify-between gap-3 px-5 py-4">
        <div className="min-w-0">
          <p className="text-[12px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">Needs you today</p>
          <h2 id="ai-only-attention-title" className="mt-1 text-lg font-semibold tracking-[-0.01em]">
            {current
              ? cards.length === 0
                ? "No recorded exceptions to review"
                : `${cards.length} ${cards.length === 1 ? "item" : "items"} to look at${businessDate ? ` · ${businessDate}` : ""}`
              : "Checking today’s store data"}
          </h2>
          {current ? (
            <p className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-0.5 text-[12.5px] text-[var(--oh-muted)]">
              <span>{qualityText(current)}</span>
              {current.dataQuality.productCoverage !== null ? (
                <><span aria-hidden="true">·</span><span>{aiOnlyCoveragePercent(current.dataQuality.productCoverage)} product coverage</span></>
              ) : null}
              {dataAsOf ? <><span aria-hidden="true">·</span><span>Updated {dataAsOf}</span></> : null}
            </p>
          ) : null}
        </div>
        {failed && !current ? (
          <button
            type="button"
            onClick={() => {
              setFailed(false);
              setReloadToken((value) => value + 1);
            }}
            className="inline-flex min-h-10 items-center gap-2 rounded-md border border-[var(--oh-border-strong)] px-3 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            <RefreshCw size={14} aria-hidden="true" />
            Retry
          </button>
        ) : null}
      </header>

      {!current && !failed ? (
        <p role="status" className="px-5 pb-5 text-sm text-[var(--oh-muted)]">Reading the existing daily checks…</p>
      ) : null}
      {failed && !current ? (
        <p role="alert" className="px-5 pb-5 text-sm text-[var(--oh-text-secondary)]">
          Today’s review list could not load. Your imported data is unchanged. Retry, or ask Orithos a question directly.
        </p>
      ) : null}

      {current && cards.length === 0 ? (
        <div className="mx-5 mb-5 flex items-start gap-3 rounded-xl border border-[var(--brand-success)]/25 bg-[var(--brand-success-tint)] p-4">
          <CheckCircle2 size={20} className="mt-0.5 shrink-0 text-[var(--brand-success)]" aria-hidden="true" />
          <p className="text-sm leading-6 text-[var(--oh-text-secondary)]">
            The current snapshot does not show a stock or catalogue exception. That is not a guarantee: coverage and data age are listed above, and items outside this check may still need a look.
          </p>
        </div>
      ) : null}

      {current && cards.length > 0 ? (
        <>
          <ul className="divide-y divide-[var(--oh-border)] border-t border-[var(--oh-border)]">
            {shown.map((card) => {
              const Icon = cardIcon(card.type);
              const tone = cardTone(card.type);
              const facts = evidence(card);
              return (
                <li key={card.id} className="flex flex-col gap-3 px-5 py-4 sm:flex-row sm:items-start">
                  <span className={`mt-0.5 inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-[10px] ${TONE_CLASS[tone]}`} aria-hidden="true">
                    <Icon size={18} />
                  </span>
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
                      <h3 className="text-sm font-semibold text-[var(--oh-text)]">{card.titleEn}{card.productName ? ` · ${card.productName}` : ""}</h3>
                      <span className="text-[11.5px] font-medium text-[var(--oh-muted)]">{attentionLabel(card.type)}</span>
                    </div>
                    <p className="mt-1 text-[13px] leading-5 text-[var(--oh-text-secondary)]">{card.summaryEn}</p>
                    {facts.length > 0 ? (
                      <dl className="mt-1.5 flex flex-wrap gap-x-4 gap-y-1 text-[11.5px] text-[var(--oh-muted)]">
                        {facts.map(([label, value]) => (
                          <div key={label} className="flex gap-1">
                            <dt>{label}:</dt>
                            <dd className="font-medium tabular-nums text-[var(--oh-text-secondary)]">{value}</dd>
                          </div>
                        ))}
                      </dl>
                    ) : null}
                  </div>
                  <Link
                    href={aiOnlyAskHref(attentionAskQuestion(card), card.id)}
                    aria-label={`Ask Orithos about ${card.productName ?? card.titleEn}`}
                    className="inline-flex min-h-10 shrink-0 items-center justify-center gap-1.5 self-start rounded-md border border-[var(--oh-border-strong)] px-3 text-[12.5px] font-semibold text-[var(--oh-text)] no-underline hover:border-[var(--oh-primary)] hover:text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] sm:mt-0"
                  >
                    Ask Orithos
                    <ArrowUpRight size={14} aria-hidden="true" />
                  </Link>
                </li>
              );
            })}
          </ul>
          <footer className="flex flex-wrap items-center justify-between gap-3 border-t border-[var(--oh-border)] px-5 py-3">
            <p className="text-[11.5px] leading-5 text-[var(--oh-muted)]">
              These checks come from imported stock, catalogue and completed-sales data. They do not change your POS or place orders. “Ask Orithos” opens the assistant and sends a question about this item automatically.
            </p>
            {cards.length > COLLAPSED_COUNT ? (
              <button
                type="button"
                onClick={() => setExpanded((value) => !value)}
                aria-expanded={expanded}
                className="inline-flex min-h-10 shrink-0 items-center gap-1 text-[12.5px] font-semibold text-[var(--oh-primary)] underline-offset-2 hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
              >
                {expanded ? "Show fewer" : `Show all ${cards.length}`}
                {expanded ? <ChevronUp size={14} aria-hidden="true" /> : <ChevronDown size={14} aria-hidden="true" />}
              </button>
            ) : null}
          </footer>
        </>
      ) : null}
    </section>
  );
}
