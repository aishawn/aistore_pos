"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import {
  AlertCircle,
  ArrowDown,
  ArrowUp,
  ArrowUpDown,
  ArrowUpRight,
  ChevronDown,
  ChevronRight,
  Download,
  ExternalLink,
  Info,
  LoaderCircle,
  MoreHorizontal,
  RefreshCw,
  Search,
  Settings2,
  ShieldCheck,
  Store,
  X,
} from "lucide-react";
import { formatStoreDateTime, formatStoreGroupedDate } from "@/lib/retail-date";
import { friendlyProductName } from "@/lib/product-display-name";
import { apiFailureMessage } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { cn } from "@/lib/utils";
import {
  bulkReviewCompetitorObservations,
  getCompetitorPriceOverview,
  type CompetitorPriceItem,
  type CompetitorPriceOverview,
  type CompetitorPriceQuote,
  type CompetitorSourcePrice,
} from "@/lib/competitor-prices";
import {
  GAP_FLAG_PCT,
  COMPETITOR_SOURCE_BLOCKER_LABEL,
  competitorSourceBlocker,
  countShadowEligible,
  gapSeverity,
  isBlockingSource,
  matchesOverviewFilters,
  overviewCsv,
  quoteAgeDays,
  referenceTierFor,
  shadowEligibility,
  sortOverviewItems,
  type GapSeverity,
  type OverviewFilterId,
  type OverviewSortId,
} from "@/lib/competitor-price-overview";

const moneyExact = new Intl.NumberFormat("en-AU", {
  style: "currency",
  currency: "AUD",
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});
const whole = new Intl.NumberFormat("en-AU", { maximumFractionDigits: 0 });

const FLAG_PCT_LABEL = `${Math.round(GAP_FLAG_PCT * 100)}%`;

const FILTERS: { id: OverviewFilterId; label: string; hint: string }[] = [
  { id: "all", label: "All products", hint: "Every matched product in the window." },
  {
    id: "gap",
    label: "Above market",
    hint: `Our unit price is ${FLAG_PCT_LABEL} or more above the cheapest matched competitor.`,
  },
  {
    id: "under",
    label: "Below market",
    hint: `Our unit price is ${FLAG_PCT_LABEL} or more below the cheapest matched competitor — margin you may be leaving on the shelf.`,
  },
  { id: "review", label: "Needs review", hint: "Quotes waiting for approval before they reach the market reference." },
  { id: "auto", label: "Auto-eligible", hint: "Pending quotes that meet the shadow auto-verification rule." },
  { id: "noprice", label: "No prices", hint: "No competitor quote matched this product in the window." },
];

const RUN_TONE: Record<string, string> = {
  OK: "bg-[var(--oh-tile-green-bg)] text-[var(--oh-tile-green-text)]",
  PARTIAL: "bg-[var(--oh-tile-orange-bg)] text-[var(--oh-tile-orange-text)]",
  BLOCKED: "bg-[var(--oh-tile-red-bg)] text-[var(--oh-tile-red-text)]",
  FAILED: "bg-[var(--oh-tile-red-bg)] text-[var(--oh-tile-red-text)]",
  RUNNING: "bg-[var(--oh-tile-blue-bg)] text-[var(--oh-tile-blue-text)]",
};

const RUN_STATUS_LABEL: Record<string, string> = {
  OK: "completed",
  PARTIAL: "partially completed",
  BLOCKED: "blocked",
  FAILED: "failed",
  RUNNING: "running",
};

/**
 * Collector error codes are stored as machine values. Translate the known ones and
 * fall back to plain copy so a raw code never reaches the page; the code stays in the
 * tooltip for support.
 */
const RUN_ERROR_COPY: Record<string, string> = {
  DISABLED: "Source is switched off in the collector",
  BLOCKED: "The retailer blocked the collector",
  PARTIAL_COVERAGE: "Only part of the catalogue was captured",
  RATE_LIMITED: "The retailer rate limited the run",
  TIMEOUT: "The run timed out",
  TIMED_OUT: "The run timed out",
  CAPTCHA: "A CAPTCHA stopped the run",
  NO_MATCH: "No products matched",
  EMPTY_RESULT: "The retailer returned no prices",
  HTTP_403: "The retailer refused the request (403)",
  HTTP_429: "The retailer rate limited the request (429)",
  HTTP_503: "The retailer was unavailable (503)",
};

function runErrorCopy(code: string): string {
  return RUN_ERROR_COPY[code.trim().toUpperCase()] ?? "Collection did not finish";
}

function shortSourceName(name: string): string {
  return name.replace(/^First Choice Liquor$/i, "First Choice").replace(/\s+Liquor$/i, "");
}

function freshnessLabel(iso: string | null, now: number): string {
  if (!iso) return "no capture";
  const age = quoteAgeDays(iso, now);
  return age === 0 ? "captured today" : `captured ${age}d ago`;
}

type SortKey = "product" | "sales" | "market";

/**
 * Header clicks cycle each column between its natural direction and the reverse.
 * The old sort dropdown is gone (UI-022); mobile gets its own compact button row.
 */
function nextSort(current: OverviewSortId, key: SortKey): OverviewSortId {
  if (key === "product") return current === "name" ? "nameDesc" : "name";
  if (key === "sales") return current === "sales" ? "salesAsc" : "sales";
  return current === "gap" ? "gapAsc" : "gap";
}

function sortDirection(current: OverviewSortId, key: SortKey): "ascending" | "descending" | "none" {
  if (key === "product") return current === "name" ? "ascending" : current === "nameDesc" ? "descending" : "none";
  if (key === "sales") return current === "sales" ? "descending" : current === "salesAsc" ? "ascending" : "none";
  return current === "gap" ? "descending" : current === "gapAsc" ? "ascending" : "none";
}

function SortHeader({
  label,
  direction,
  onClick,
  title,
  align = "left",
}: {
  label: string;
  direction: "ascending" | "descending" | "none";
  onClick: () => void;
  title: string;
  align?: "left" | "right";
}) {
  const Icon = direction === "ascending" ? ArrowUp : direction === "descending" ? ArrowDown : ArrowUpDown;
  return (
    <button
      type="button"
      onClick={onClick}
      title={title}
      className={cn(
        "flex min-h-11 w-full items-center gap-1 text-[11px] font-semibold uppercase tracking-wide transition-colors hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)]",
        align === "right" ? "justify-end px-2" : "justify-start px-3",
        direction === "none" ? "text-[var(--oh-muted)]" : "text-[var(--oh-text)]",
      )}
    >
      <span>{label}</span>
      <Icon
        size={12}
        aria-hidden="true"
        className={cn("shrink-0", direction === "none" ? "opacity-60" : "text-[var(--oh-primary)]")}
      />
    </button>
  );
}

function ApprovalBar({
  count,
  approving,
  onClear,
  onApprove,
  className,
}: {
  count: number;
  approving: boolean;
  onClear: () => void;
  onApprove: () => void;
  className?: string;
}) {
  return (
    <div className={cn("flex flex-wrap items-center justify-between gap-3 border-t border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3", className)}>
      <p className="text-sm text-[var(--oh-text-secondary)]">
        <span className="font-semibold tabular-nums text-[var(--oh-text)]">{count}</span> pending quote{count === 1 ? "" : "s"} selected for approval
      </p>
      <div className="flex items-center gap-2">
        <button type="button" onClick={onClear} className="inline-flex min-h-11 items-center rounded-lg border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface)]">
          Clear
        </button>
        <button type="button" onClick={onApprove} disabled={approving} className="inline-flex min-h-11 items-center gap-2 rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60">
          {approving ? <LoaderCircle size={15} className="animate-spin" aria-hidden="true" /> : <ShieldCheck size={15} aria-hidden="true" />}
          Approve {count}
        </button>
      </div>
    </div>
  );
}

function reviewPill(status: CompetitorPriceQuote["reviewStatus"]) {
  if (status === "VERIFIED") {
    return <span className="inline-flex rounded-full bg-[var(--oh-tile-green-bg)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-tile-green-text)]">Verified</span>;
  }
  if (status === "PENDING_REVIEW") {
    return <span className="inline-flex rounded-full bg-[var(--oh-tile-orange-bg)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-tile-orange-text)]">Pending</span>;
  }
  return <span className="inline-flex rounded-full bg-[var(--oh-surface-muted)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-text-secondary)]">Rejected</span>;
}

function referencePill(status: string, action: string) {
  if (status === "REVIEW_PURCHASE") {
    return <span className="inline-flex rounded-full bg-[var(--oh-tile-orange-bg)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-tile-orange-text)]">Review purchase</span>;
  }
  if (status === "STALE") {
    return <span className="inline-flex rounded-full bg-[var(--oh-surface-muted)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-text-secondary)]">Stale</span>;
  }
  if (status === "NO_DATA") {
    return <span className="inline-flex rounded-full bg-[var(--oh-surface-muted)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-text-secondary)]">No reference</span>;
  }
  if (status === "PROMOTION_LOCK") {
    return <span className="inline-flex rounded-full bg-[var(--oh-tile-blue-bg)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-tile-blue-text)]">Promotion locked</span>;
  }
  if (action === "RAISE") {
    return <span className="inline-flex rounded-full bg-[var(--oh-tile-green-bg)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-tile-green-text)]">Raise</span>;
  }
  if (action === "LOWER") {
    return <span className="inline-flex rounded-full bg-[var(--oh-tile-orange-bg)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-tile-orange-text)]">Lower</span>;
  }
  return <span className="inline-flex rounded-full bg-[var(--oh-surface-muted)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-text-secondary)]">Hold</span>;
}

const GAP_TONE: Record<GapSeverity, string> = {
  risk: "bg-[var(--oh-tile-orange-bg)] text-[var(--oh-tile-orange-text)]",
  watch: "bg-[var(--oh-surface-muted)] text-[var(--oh-tile-orange-text)]",
  level: "bg-[var(--oh-surface-muted)] text-[var(--oh-text-secondary)]",
  opportunity: "bg-[var(--oh-tile-green-bg)] text-[var(--oh-tile-green-text)]",
};

function gapChip(gapPct: number | null) {
  if (gapPct == null) {
    return <span className="text-sm text-[var(--oh-muted)]">—</span>;
  }
  const severity = gapSeverity(gapPct);
  return (
    <span
      className={cn(
        "inline-flex items-center rounded-full px-2 py-0.5 text-xs font-semibold tabular-nums",
        GAP_TONE[severity === "none" ? "level" : severity],
      )}
    >
      {gapPct > 0 ? "+" : ""}
      {(gapPct * 100).toFixed(1)}%
    </span>
  );
}

function observedLabel(iso: string, timezone: string, now: number): string {
  const age = quoteAgeDays(iso, now);
  const stamp = formatStoreDateTime(iso, timezone, { dateStyle: "short", timeStyle: "short" });
  return age === 0 ? `${stamp} · today` : `${stamp} · ${age}d ago`;
}

/**
 * One competitor price. The cell carries only the two numbers a buyer reads: pack
 * price and unit price. Freshness, review state and capture region live in the
 * tooltip so the header stays one clean label (UX-03).
 */
function SourceCell({ price, timezone, now }: { price?: CompetitorSourcePrice; timezone: string; now: number }) {
  if (!price) {
    return <span className="text-sm text-[var(--oh-muted)]">—</span>;
  }
  const verified = price.reviewStatus === "VERIFIED";
  return (
    <div
      className="flex flex-col items-end gap-0.5"
      title={`${price.competitorProductName} · ${price.packSize} pack · ${verified ? "verified" : "pending review"} · observed ${observedLabel(price.observedAt, timezone, now)}`}
    >
      <span className="flex items-center gap-1 font-semibold tabular-nums text-[var(--oh-text)]">
        {!verified && <span className="size-1.5 rounded-full bg-[var(--oh-tile-orange-text)]" aria-hidden="true" />}
        {moneyExact.format(price.packPrice)}
        {!verified && <span className="sr-only">Pending review</span>}
      </span>
      <span className="text-[11px] tabular-nums text-[var(--oh-muted)]">
        ×{price.packSize} · {moneyExact.format(price.unitPrice)}/u
      </span>
    </div>
  );
}

function ItemDrawer({
  item,
  timezone,
  now,
  isAdmin,
  selected,
  approving,
  selectedCount,
  onToggleQuote,
  onClearSelection,
  onApproveSelected,
  onClose,
}: {
  item: CompetitorPriceItem;
  timezone: string;
  now: number;
  isAdmin: boolean;
  selected: Set<number>;
  approving: boolean;
  selectedCount: number;
  onToggleQuote: (id: number) => void;
  onClearSelection: () => void;
  onApproveSelected: () => void;
  onClose: () => void;
}) {
  const reference = referenceTierFor(item);
  const dialogRef = useRef<HTMLElement>(null);
  const closeRef = useRef<HTMLButtonElement>(null);
  const titleId = `competitor-item-title-${item.productId}`;

  useEffect(() => {
    closeRef.current?.focus();
  }, []);

  useEffect(() => {
    function onKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape") {
        onClose();
        return;
      }
      if (event.key !== "Tab") return;
      const root = dialogRef.current;
      if (!root) return;
      const focusable = [...root.querySelectorAll<HTMLElement>("a[href], button, input, select, textarea, [tabindex]")]
        .filter((element) => element.tabIndex >= 0 && !element.hasAttribute("disabled"));
      if (focusable.length === 0) return;
      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      const active = document.activeElement;
      if (event.shiftKey && active === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && active === last) {
        event.preventDefault();
        first.focus();
      }
    }
    document.addEventListener("keydown", onKeyDown);
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.removeEventListener("keydown", onKeyDown);
      document.body.style.overflow = previousOverflow;
    };
  }, [onClose]);

  return (
    <div className="fixed inset-0 z-50 flex justify-end" role="presentation">
      <button
        type="button"
        aria-label="Close quote details"
        onClick={onClose}
        tabIndex={-1}
        className="absolute inset-0 cursor-default bg-[rgba(15,23,42,0.42)]"
      />
      <section
        ref={dialogRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        className="relative flex h-full w-full max-w-[780px] flex-col border-l border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-2xl"
      >
        <header className="flex shrink-0 items-start justify-between gap-3 border-b border-[var(--oh-border)] px-4 py-3 md:px-5">
          <div className="min-w-0">
            <p className="text-[11px] font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Quote details</p>
            <h2 id={titleId} className="truncate text-base font-semibold text-[var(--oh-text)]" title={item.name}>{friendlyProductName(item.name)}</h2>
            <p className="mt-0.5 text-xs text-[var(--oh-muted)]">
              {item.volumeMl ? `${item.volumeMl}mL` : "Volume not set"} · {whole.format(item.units28d)} sold (28d) · {item.caseQuantity > 1 ? `${item.caseQuantity} per case` : "each"}
            </p>
          </div>
          <button
            ref={closeRef}
            type="button"
            onClick={onClose}
            aria-label="Close quote details"
            className="grid size-11 shrink-0 place-items-center rounded-lg border border-[var(--oh-border)] text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            <X size={18} aria-hidden="true" />
          </button>
        </header>

        <div className="flex min-h-0 flex-1 flex-col gap-4 overflow-y-auto px-4 py-4 md:px-5">
          <section aria-label="Pricing context" className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface)] p-3 md:p-4">
            <div className="grid gap-4 md:grid-cols-2 md:gap-6">
              <div className="min-w-0">
                <h3 className="text-sm font-semibold text-[var(--oh-text)]">Your tiers</h3>
                <dl className="mt-2 flex flex-col gap-1.5 text-sm">
                  {item.tiers.map((tier) => (
                    <div key={tier.quantity} className="flex items-baseline justify-between gap-2">
                      <dt className="text-[var(--oh-text-secondary)]">
                        {tier.quantity <= 1.01 ? "Single" : `${tier.quantity} pack`}
                      </dt>
                      <dd className="tabular-nums text-[var(--oh-text)]">
                        {moneyExact.format(tier.unitPrice)}/u
                        {tier.quantity > 1.01 && (
                          <span className="ml-1 text-xs text-[var(--oh-muted)]">({moneyExact.format(tier.packPrice)} pack)</span>
                        )}
                      </dd>
                    </div>
                  ))}
                  {item.tiers.length === 0 && <p className="text-sm text-[var(--oh-muted)]">No shelf price on file.</p>}
                </dl>
              </div>
              <div className="min-w-0 border-t border-[var(--oh-border)] pt-4 md:border-l md:border-t-0 md:pl-6 md:pt-0">
                <div className="flex items-center justify-between gap-2">
                  <h3 className="text-sm font-semibold text-[var(--oh-text)]">Verified market reference</h3>
                  {referencePill(reference?.status ?? "NO_DATA", reference?.action ?? "HOLD")}
                </div>
                {reference && reference.status !== "NO_DATA" ? (
                  <dl className="mt-2 flex flex-col gap-1.5 text-sm">
                    <div className="flex items-baseline justify-between gap-2">
                      <dt className="text-[var(--oh-text-secondary)]">Reference per unit</dt>
                      <dd className="tabular-nums text-[var(--oh-text)]">{moneyExact.format(reference.referenceUnitPrice)}</dd>
                    </div>
                    <div className="flex items-baseline justify-between gap-2">
                      <dt className="text-[var(--oh-text-secondary)]">Reference per litre</dt>
                      <dd className="tabular-nums text-[var(--oh-text)]">{moneyExact.format(reference.referencePerLitre)}/L</dd>
                    </div>
                    <div className="flex items-baseline justify-between gap-2">
                      <dt className="text-[var(--oh-text-secondary)]">Sources</dt>
                      <dd className="tabular-nums text-[var(--oh-text)]">{reference.sourceCount}</dd>
                    </div>
                    {reference.suggestedUnitPrice != null && (
                      <div className="flex items-baseline justify-between gap-2">
                        <dt className="text-[var(--oh-text-secondary)]">Suggested shelf</dt>
                        <dd className="font-semibold tabular-nums text-[var(--oh-text)]">{moneyExact.format(reference.suggestedUnitPrice)}</dd>
                      </div>
                    )}
                  </dl>
                ) : (
                  <p className="mt-2 text-sm leading-5 text-[var(--oh-muted)]">
                    Verified quotes drive the weighted reference (Dan Murphy&apos;s 0.40). Approve pending quotes below to enable it.
                  </p>
                )}
                {reference && reference.reasons.length > 0 && (
                  <ul className="mt-2 flex flex-wrap gap-1">
                    {reference.reasons.map((reason) => (
                      <li key={reason} className="rounded bg-[var(--oh-surface-muted)] px-1.5 py-0.5 text-[11px] font-medium text-[var(--oh-text-secondary)]">
                        {reason.replaceAll("_", " ").toLowerCase()}
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            </div>
          </section>

          <section aria-label="Captured quotes" className="min-w-0">
            <div className="flex flex-wrap items-baseline justify-between gap-2">
              <h3 className="text-sm font-semibold text-[var(--oh-text)]">Captured quotes</h3>
              <p className="text-xs text-[var(--oh-muted)]">
                Pack prices include GST as published by the retailer. Comparisons use your {item.comparison.ourQuantity > 1 ? `${item.comparison.ourQuantity}-unit case` : "single-unit"} tier.
              </p>
            </div>
            <div className="mt-2 overflow-x-auto">
              <table className="w-full min-w-[680px] border-collapse text-left text-sm">
                <thead>
                  <tr className="text-[11px] uppercase tracking-wide text-[var(--oh-muted)]">
                    {isAdmin && <th className="w-9 px-2 py-2"><span className="sr-only">Select</span></th>}
                    <th className="px-2 py-2">Source</th>
                    <th className="px-2 py-2">Matched product</th>
                    <th className="px-2 py-2 text-right">Pack</th>
                    <th className="px-2 py-2 text-right">Pack price</th>
                    <th className="px-2 py-2 text-right">Per unit</th>
                    <th className="px-2 py-2 text-right">Per litre</th>
                    <th className="px-2 py-2">Type</th>
                    <th className="px-2 py-2"><span className="sr-only">Evidence</span></th>
                  </tr>
                </thead>
                <tbody>
                  {item.quotes.map((quote) => (
                    <tr key={quote.id} className="border-t border-[var(--oh-border)]">
                      {isAdmin && (
                        <td className="px-2 py-2">
                          {quote.reviewStatus === "PENDING_REVIEW" ? (
                            <input
                              type="checkbox"
                              checked={selected.has(quote.id)}
                              onChange={() => onToggleQuote(quote.id)}
                              aria-label={`Select ${quote.sourceName} quote for approval`}
                              className="size-4 rounded border-[var(--oh-border-strong)] text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                            />
                          ) : null}
                        </td>
                      )}
                      <td className="px-2 py-2">
                        <span className="block font-medium text-[var(--oh-text)]">{quote.sourceName}</span>
                        <span className="mt-0.5 flex flex-wrap items-center gap-1.5 text-[11px] text-[var(--oh-muted)]">
                          {reviewPill(quote.reviewStatus)}
                          <span>{observedLabel(quote.observedAt, timezone, now)}</span>
                          {shadowEligibility(item, quote).eligible && (
                            <span
                              className="inline-flex rounded-full bg-[var(--oh-tile-blue-bg)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-tile-blue-text)]"
                              title="Shadow rule: confidence ≥95%, standard price, same case pack"
                            >
                              Auto-eligible
                            </span>
                          )}
                        </span>
                      </td>
                      <td className="max-w-[220px] px-2 py-2">
                        <span className="block truncate text-[var(--oh-text-secondary)]" title={quote.competitorProductName}>
                          {quote.competitorProductName}
                        </span>
                      </td>
                      <td className="whitespace-nowrap px-2 py-2 text-right tabular-nums text-[var(--oh-text-secondary)]">
                        {quote.packSize} × {quote.volumeMl ?? "?"}mL
                      </td>
                      <td className="whitespace-nowrap px-2 py-2 text-right font-semibold tabular-nums text-[var(--oh-text)]">{moneyExact.format(quote.observedPrice)}</td>
                      <td className="whitespace-nowrap px-2 py-2 text-right tabular-nums text-[var(--oh-text)]">{moneyExact.format(quote.observedPrice / quote.packSize)}</td>
                      <td className="whitespace-nowrap px-2 py-2 text-right tabular-nums text-[var(--oh-text-secondary)]">
                        {quote.perLitre == null ? "—" : `${moneyExact.format(quote.perLitre)}/L`}
                      </td>
                      <td className="whitespace-nowrap px-2 py-2 text-xs text-[var(--oh-text-secondary)]">{quote.priceType.toLowerCase()}</td>
                      <td className="px-2 py-2">
                        <a
                          href={quote.sourceUrl}
                          target="_blank"
                          rel="noreferrer"
                          aria-label={`Open the ${quote.sourceName} price for ${item.name}`}
                          className="inline-flex items-center gap-1 text-xs font-semibold text-[var(--oh-primary)] hover:underline"
                        >
                          Open <ExternalLink size={12} aria-hidden="true" />
                        </a>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {item.quotes.length === 0 && (
              <p className="mt-2 text-sm text-[var(--oh-muted)]">No quote was matched to this product in the window.</p>
            )}
          </section>
        </div>

        {isAdmin && selectedCount > 0 && (
          <footer className="shrink-0">
            <ApprovalBar count={selectedCount} approving={approving} onClear={onClearSelection} onApprove={onApproveSelected} />
          </footer>
        )}
      </section>
    </div>
  );
}

export function CompetitorPricesPage() {
  const { user } = useAuth();
  const isAdmin = Boolean(user?.isAdmin);
  const [data, setData] = useState<CompetitorPriceOverview | null>(null);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [query, setQuery] = useState("");
  const [filter, setFilter] = useState<OverviewFilterId>("all");
  const [sourceKey, setSourceKey] = useState("all");
  const [sort, setSort] = useState<OverviewSortId>("sales");
  const [expandedId, setExpandedId] = useState<number | null>(null);
  const [selected, setSelected] = useState<Set<number>>(() => new Set());
  const [approving, setApproving] = useState(false);
  const moreMenuRef = useRef<HTMLDetailsElement>(null);
  const closeDrawer = useCallback(() => setExpandedId(null), []);

  const load = useCallback(async (quiet = false) => {
    if (quiet) setRefreshing(true);
    else setLoading(true);
    setError(null);
    try {
      const next = await getCompetitorPriceOverview({ topN: 40, days: 30, includePending: true });
      setData(next);
    } catch (failure) {
      setError(apiFailureMessage(failure, "Could not load competitor prices.", "Your session expired. Sign in again."));
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  useEffect(() => {
    function onPointerDown(event: PointerEvent) {
      const menu = moreMenuRef.current;
      if (menu?.open && event.target instanceof Node && !menu.contains(event.target)) menu.open = false;
    }
    function onKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape" && moreMenuRef.current?.open) moreMenuRef.current.open = false;
    }
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, []);

  const items = useMemo(() => data?.items ?? [], [data]);
  const timezone = data?.timezone ?? "Australia/Melbourne";
  const now = (data?.asOfEpochSeconds ?? 0) * 1000;
  const summary = data?.summary;
  const shadowCount = countShadowEligible(items);

  const sources = useMemo(() => data?.sources ?? [], [data]);
  const sourceNameByKey = useMemo(
    () => new Map(sources.map((source) => [source.sourceKey, source.name])),
    [sources],
  );
  // A source with no observations cannot fill a column; showing it would add a
  // permanent column of dashes and squeeze the sources that do report.
  const reportingSources = useMemo(
    () => sources.filter((source) => source.observationCount > 0),
    [sources],
  );
  const failedSources = useMemo(
    () => sources.filter((source) => source.lastRunStatus === "BLOCKED" || source.lastRunStatus === "FAILED"),
    [sources],
  );
  const unapprovedSources = useMemo(
    () => sources.filter((source) => source.accessMode === "UNREVIEWED" || source.accessMode === "BLOCKED"),
    [sources],
  );
  // The page is a reference, not a settings screen: sources that need attention are
  // summarised here and configured on the settings page that owns them.
  const attentionSources = useMemo(
    () => sources.filter((source) => competitorSourceBlocker(source) !== "OK" && competitorSourceBlocker(source) !== "MANUAL_ONLY" && competitorSourceBlocker(source) !== "NO_DATA"),
    [sources],
  );

  const baseRows = useMemo(
    () => items.filter((item) => matchesOverviewFilters(item, { filter: "all", query, sourceKey })),
    [items, query, sourceKey],
  );
  const counts = useMemo(() => ({
    all: baseRows.length,
    gap: baseRows.filter((item) => gapSeverity(item.comparison.gapPct) === "risk").length,
    under: baseRows.filter((item) => gapSeverity(item.comparison.gapPct) === "opportunity").length,
    review: baseRows.filter((item) => item.quotes.some((quote) => quote.reviewStatus === "PENDING_REVIEW")).length,
    auto: baseRows.filter((item) => item.quotes.some((quote) => shadowEligibility(item, quote).eligible)).length,
    noprice: baseRows.filter((item) => item.comparison.sources.length === 0).length,
  }), [baseRows]);

  const visible = useMemo(() => {
    const filtered = filter === "all"
      ? baseRows
      : baseRows.filter((item) => matchesOverviewFilters(item, { filter, query: "", sourceKey: "all" }));
    return sortOverviewItems(filtered, sort);
  }, [baseRows, filter, sort]);
  const drawerItem = expandedId == null ? null : items.find((item) => item.productId === expandedId) ?? null;

  const selectedIds = useMemo(() => [...selected], [selected]);

  function applyFilter(next: OverviewFilterId) {
    setFilter(next);
    // The two gap filters point in opposite directions, so follow the direction that
    // matches the filter instead of leaving the list ordered the wrong way round.
    if (next === "under" && sort !== "gapAsc") setSort("gapAsc");
    if (next === "gap" && sort !== "gap") setSort("gap");
  }

  function toggleExpanded(productId: number) {
    setExpandedId((current) => (current === productId ? null : productId));
  }

  function toggleQuote(id: number) {
    setSelected((current) => {
      const next = new Set(current);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }

  async function approveSelected() {
    if (selectedIds.length === 0 || approving) return;
    setApproving(true);
    setError(null);
    try {
      const result = await bulkReviewCompetitorObservations(
        selectedIds,
        "Approved from the competitor prices page",
      );
      setNotice(`Approved ${result.reviewed} quote${result.reviewed === 1 ? "" : "s"}${result.skipped > 0 ? `, skipped ${result.skipped}` : ""}.`);
      setSelected(new Set());
      setExpandedId(null);
      await load(true);
    } catch (failure) {
      setError(apiFailureMessage(failure, "Could not approve the selected quotes.", "Your session expired. Sign in again."));
    } finally {
      setApproving(false);
    }
  }

  function downloadCsv() {
    const blob = new Blob([`\uFEFF${overviewCsv(visible)}\r\n`], { type: "text/csv;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement("a");
    anchor.href = url;
    anchor.download = `orithos-competitor-prices-${new Date().toISOString().slice(0, 10)}.csv`;
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
    URL.revokeObjectURL(url);
  }

  if (loading && !data) {
    return (
      <div className="flex h-full flex-col overflow-hidden bg-[var(--oh-surface)]">
        <div className="shrink-0 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3 md:px-6">
          <div className="h-6 w-52 animate-pulse rounded bg-[var(--oh-border)]" />
        </div>
        <div className="mx-auto flex w-full max-w-[1400px] flex-col gap-3 p-4 md:p-6">
          <div className="h-24 animate-pulse rounded-xl bg-[var(--oh-border)]" />
          <div className="h-11 animate-pulse rounded-xl bg-[var(--oh-border)]" />
          <div className="h-80 animate-pulse rounded-xl bg-[var(--oh-border)]" />
        </div>
      </div>
    );
  }

  const reportedCount = reportingSources.length;
  const blockerCount = (id: "BLOCKED" | "NOT_REVIEWED" | "DISABLED" | "NO_REGION" | "FAILED") =>
    sources.filter((source) => competitorSourceBlocker(source) === id).length;
  const strippedBlockers = blockerCount("BLOCKED");
  const noRegionSources = blockerCount("NO_REGION");
  const disabledSources = blockerCount("DISABLED");
  const statusDotTone = failedSources.length > 0 || strippedBlockers > 0
    ? "bg-[var(--oh-tile-red-text)]"
    : attentionSources.length > 0
      ? "bg-[var(--oh-tile-orange-text)]"
      : "bg-[var(--oh-tile-green-text)]";
  const stripProblems = [
    failedSources.length > 0
      ? `${failedSources.map((source) => shortSourceName(source.name)).join(", ")} did not complete the last run`
      : null,
    unapprovedSources.length > 0
      ? `${whole.format(unapprovedSources.length)} source${unapprovedSources.length === 1 ? "" : "s"} not approved`
      : null,
    noRegionSources > 0
      ? `${whole.format(noRegionSources)} source${noRegionSources === 1 ? "" : "s"} without a region`
      : null,
    disabledSources > 0
      ? `${whole.format(disabledSources)} source${disabledSources === 1 ? "" : "s"} disabled`
      : null,
  ].filter(Boolean) as string[];

  return (
    <div className="flex h-full min-h-0 flex-col overflow-hidden bg-[var(--oh-surface)] font-sans">
      <header className="shrink-0 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
        <div className="mx-auto flex w-full max-w-[1400px] flex-col gap-2 px-4 py-3 sm:flex-row sm:items-center sm:justify-between md:px-6">
          <div className="flex min-w-0 items-center gap-1.5">
            <h1 className="oh-type-title text-[var(--oh-text)]">Competitor prices</h1>
            <details className="relative">
              <summary
                aria-label="How this page works"
                className="grid size-6 cursor-pointer list-none place-items-center rounded-full text-[var(--oh-muted)] hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] [&::-webkit-details-marker]:hidden"
              >
                <Info size={14} aria-hidden="true" />
              </summary>
              <div className="absolute left-0 top-8 z-30 w-80 max-w-[calc(100vw-2rem)] rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3 text-xs leading-5 text-[var(--oh-text-secondary)] shadow-[var(--oh-shadow-card)]">
                <p className="font-semibold text-[var(--oh-text)]">How to read this page</p>
                <p className="mt-1">
                  Daily shelf prices from Dan Murphy&apos;s, BWS, Liquorland and First Choice, matched to your 28-day
                  sellers. The market reference weights Dan Murphy&apos;s at 0.40.
                </p>
                <p className="mt-1.5">
                  Our price is per unit in AUD including GST; single and case-pack prices sit below each unit price.
                  Competitor pack prices include GST as published. Captured region and time are in each source
                  tooltip — check they match this store before acting on a gap.
                </p>
                <p className="mt-1.5">Read-only — nothing here changes a shelf price.</p>
              </div>
            </details>
          </div>
          <div className="flex shrink-0 items-center gap-2">
            <button
              type="button"
              onClick={() => void load(true)}
              disabled={refreshing}
              aria-label="Refresh competitor prices"
              title="Refresh competitor prices"
              className="inline-flex min-h-11 items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-2.5 text-sm font-semibold text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60 sm:px-3"
            >
              {refreshing ? <LoaderCircle size={16} className="animate-spin" aria-hidden="true" /> : <RefreshCw size={16} aria-hidden="true" />}
              <span className="hidden sm:inline">Refresh</span>
            </button>
            <details ref={moreMenuRef} className="relative">
              <summary
                className="inline-flex min-h-11 cursor-pointer list-none items-center gap-1.5 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-semibold text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] [&::-webkit-details-marker]:hidden"
              >
                <MoreHorizontal size={16} aria-hidden="true" />
                More
                <ChevronDown size={14} aria-hidden="true" />
              </summary>
              <div className="absolute right-0 top-12 z-40 w-56 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-1 shadow-[var(--oh-shadow-card)]">
                <Link
                  href="/stock/price-suggestions"
                  onClick={() => { if (moreMenuRef.current) moreMenuRef.current.open = false; }}
                  className="flex min-h-11 items-center justify-between gap-2 rounded-lg px-3 text-sm font-medium text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)]"
                >
                  Price suggestions
                  <ArrowUpRight size={14} aria-hidden="true" />
                </Link>
                <button
                  type="button"
                  onClick={() => {
                    downloadCsv();
                    if (moreMenuRef.current) moreMenuRef.current.open = false;
                  }}
                  disabled={visible.length === 0}
                  className="flex min-h-11 w-full items-center justify-between gap-2 rounded-lg px-3 text-left text-sm font-medium text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50"
                >
                  Export CSV
                  <Download size={14} aria-hidden="true" />
                </button>
              </div>
            </details>
          </div>
        </div>
      </header>

      <main className="min-h-0 flex-1 overflow-y-auto pb-[calc(6rem+env(safe-area-inset-bottom))]">
        <div className="mx-auto flex w-full max-w-[1400px] flex-col gap-3 px-4 py-4 md:px-6">
          <section
            aria-label="Competitor price summary"
            className="grid grid-cols-2 gap-px overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-border)] shadow-[var(--oh-shadow-card)] xl:grid-cols-4"
          >
            <div className="bg-[var(--oh-surface-elevated)] px-4 py-3">
              <p className="text-[11px] font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Products covered</p>
              <p className="mt-1 text-2xl font-bold tabular-nums text-[var(--oh-text)]">
                {whole.format(summary?.productsWithQuotes ?? 0)}
                <span className="text-base font-semibold text-[var(--oh-muted)]"> / {whole.format(summary?.products ?? 0)}</span>
              </p>
              <p className="text-[11px] text-[var(--oh-text-secondary)]">Matched to at least one competitor</p>
            </div>
            <div className="bg-[var(--oh-surface-elevated)] px-4 py-3">
              <p className="text-[11px] font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Quotes in window</p>
              <p className="mt-1 text-2xl font-bold tabular-nums text-[var(--oh-text)]">{whole.format(summary?.quotes ?? 0)}</p>
              <p className="text-[11px] text-[var(--oh-text-secondary)]">
                {whole.format(summary?.verifiedQuotes ?? 0)} verified · {whole.format(summary?.pendingQuotes ?? 0)} pending
                {shadowCount > 0 ? ` · ${whole.format(shadowCount)} auto-eligible` : ""}
              </p>
            </div>
            <div className="bg-[var(--oh-surface-elevated)] px-4 py-3">
              <p className="text-[11px] font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Sources reporting</p>
              <p className="mt-1 text-2xl font-bold tabular-nums text-[var(--oh-text)]">
                {whole.format(summary?.sourcesReporting ?? 0)}
                <span className="text-base font-semibold text-[var(--oh-muted)]"> / {whole.format(sources.length)}</span>
              </p>
              <p className="text-[11px] text-[var(--oh-text-secondary)]">
                {summary?.dmBelowCost
                  ? `${whole.format(summary.dmBelowCost)} at your cost floor`
                  : "No quotes at your cost floor"}
              </p>
            </div>
            <div className="bg-[var(--oh-surface-elevated)] px-4 py-3">
              <p className="text-[11px] font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Last capture</p>
              <p className="mt-1 text-2xl font-bold tabular-nums text-[var(--oh-text)]">
                {summary?.lastObservedAt ? formatStoreDateTime(summary.lastObservedAt, timezone, { timeStyle: "short" }) : "—"}
              </p>
              <p className="text-[11px] text-[var(--oh-text-secondary)]">
                {summary?.lastObservedAt
                  ? formatStoreDateTime(summary.lastObservedAt, timezone, { dateStyle: "medium" })
                  : "No capture yet"}
              </p>
            </div>
          </section>

          {sources.length > 0 && (
            <details
              aria-label="Competitor source status"
              className="group overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]"
            >
              <summary className="flex min-h-11 cursor-pointer list-none flex-wrap items-center gap-x-2 gap-y-0.5 px-4 py-2.5 text-sm text-[var(--oh-text-secondary)] focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)] [&::-webkit-details-marker]:hidden">
                <span className={cn("size-2 shrink-0 rounded-full", statusDotTone)} aria-hidden="true" />
                <span className="min-w-0 font-semibold text-[var(--oh-text)]">
                  {whole.format(reportedCount)} of {whole.format(sources.length)} sources reporting
                </span>
                {stripProblems.length > 0 && (
                  <span>· {stripProblems.length} {stripProblems.length === 1 ? "issue" : "issues"}</span>
                )}
                {(summary?.pendingQuotes ?? 0) > 0 && (
                  <span>
                    · {whole.format(summary?.pendingQuotes ?? 0)} pending
                    {shadowCount > 0 ? `, ${whole.format(shadowCount)} auto-eligible` : ""}
                  </span>
                )}
                <span className="ml-auto inline-flex shrink-0 items-center gap-1 pl-2 text-xs font-medium text-[var(--oh-muted)]">
                  Details
                  <ChevronDown size={15} aria-hidden="true" className="transition-transform group-open:rotate-180" />
                </span>
              </summary>
              <div className="border-t border-[var(--oh-border)] px-4 py-3">
                <ul className="flex flex-wrap gap-x-4 gap-y-1.5 text-xs text-[var(--oh-text-secondary)]">
                  {sources.map((source) => {
                    const blocker = competitorSourceBlocker(source);
                    return (
                      <li key={source.id} className="inline-flex items-center gap-1.5">
                        <span
                          className={cn(
                            "size-1.5 shrink-0 rounded-full",
                            blocker === "OK"
                              ? "bg-[var(--oh-tile-green-text)]"
                              : isBlockingSource(blocker)
                                ? "bg-[var(--oh-tile-orange-text)]"
                                : "bg-[var(--oh-muted)]",
                          )}
                          aria-hidden="true"
                        />
                        <span className="font-medium text-[var(--oh-text)]">{shortSourceName(source.name)}</span>
                        <span>{COMPETITOR_SOURCE_BLOCKER_LABEL[blocker]}</span>
                      </li>
                    );
                  })}
                </ul>
                {stripProblems.length > 0 && (
                  <p className="mt-3 flex items-start gap-2 rounded-lg bg-[var(--oh-surface)] px-3 py-2 text-sm text-[var(--oh-text-secondary)]">
                    <AlertCircle size={16} className="mt-0.5 shrink-0 text-[var(--oh-tile-orange-text)]" aria-hidden="true" />
                    <span>{stripProblems.join(" · ")}</span>
                  </p>
                )}
                <p className="mt-3 flex items-start gap-2 text-xs leading-5 text-[var(--oh-text-secondary)]">
                  <ShieldCheck size={15} className="mt-0.5 shrink-0 text-[var(--oh-muted)]" aria-hidden="true" />
                  <span>
                    {shadowCount > 0
                      ? `${whole.format(shadowCount)} pending quote${shadowCount === 1 ? "" : "s"} meet the shadow auto-verification rule: confidence ≥95%, standard price, and the same case pack. `
                      : ""}
                    Shadow mode only — nothing is approved automatically.
                  </span>
                </p>
              </div>
            </details>
          )}

          {error && (
            <div role="alert" className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[var(--oh-tile-red-border)] bg-[var(--oh-tile-red-bg)] px-4 py-3 text-sm text-[var(--oh-tile-red-text)]">
              <span className="flex min-w-0 items-start gap-2">
                <AlertCircle size={17} className="mt-0.5 shrink-0" aria-hidden="true" />
                <span>{error}</span>
              </span>
              <button type="button" onClick={() => void load(true)} disabled={refreshing} className="inline-flex min-h-11 items-center gap-1.5 rounded-lg border border-[var(--oh-tile-red-border)] bg-[var(--oh-surface-elevated)] px-3 font-semibold disabled:cursor-wait disabled:opacity-60">
                {refreshing ? <LoaderCircle size={14} className="animate-spin" /> : <RefreshCw size={14} />} Retry
              </button>
            </div>
          )}

          {notice && (
            <div role="status" className="flex items-center gap-2 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-2.5 text-sm text-[var(--oh-text)]">
              <ShieldCheck size={16} className="shrink-0 text-[var(--oh-tile-green-text)]" aria-hidden="true" />
              {notice}
            </div>
          )}

          <section aria-busy={refreshing} className="overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]">
            <div className="flex flex-col gap-3 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-3">
              <div role="group" aria-label="Filter competitor prices" className="-mx-1 flex min-w-0 gap-1 overflow-x-auto px-1 pb-1 xl:mx-0 xl:flex-1 xl:flex-wrap xl:overflow-visible xl:px-0 xl:pb-0">
                {FILTERS.map((option) => {
                  const active = filter === option.id;
                  const count = counts[option.id];
                  return (
                    <button
                      key={option.id}
                      type="button"
                      aria-pressed={active}
                      title={option.hint}
                      onClick={() => applyFilter(option.id)}
                      disabled={count === 0 && option.id !== "all"}
                      className={cn(
                        "inline-flex min-h-11 shrink-0 items-center gap-1.5 rounded-full px-3 text-xs font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-40",
                        active
                          ? "bg-[var(--oh-orange-light)] text-[var(--oh-orange-dark)]"
                          : "text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface)]",
                      )}
                    >
                      {option.label}
                      <span className={cn("tabular-nums", active ? "text-[var(--oh-orange-dark)]" : "text-[var(--oh-muted)]")}>{count}</span>
                    </button>
                  );
                })}
              </div>
              {/* On phones the sort control is a row of buttons and the search
               * field takes the full width, so nothing can squeeze or
               * overpaint the source select. Desktop sorting lives in the
               * table headers; no separate sort <select> is rendered. */}
              <div className="flex flex-col gap-2 sm:flex-row sm:flex-wrap sm:items-center">
                <label className="relative min-w-0 sm:w-52 sm:flex-none">
                  <span className="sr-only">Search products</span>
                  <Search size={15} aria-hidden="true" className="pointer-events-none absolute left-2.5 top-1/2 -translate-y-1/2 text-[var(--oh-muted)]" />
                  <input
                    value={query}
                    onChange={(event) => setQuery(event.target.value)}
                    placeholder="Search product"
                    className="h-11 w-full rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] pl-8 pr-8 text-sm text-[var(--oh-text)] outline-none placeholder:text-[var(--oh-placeholder)] focus:border-[var(--oh-primary)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
                  />
                  {query && (
                    <button type="button" onClick={() => setQuery("")} aria-label="Clear product search" className="absolute right-0 top-1/2 grid h-11 w-11 -translate-y-1/2 place-items-center text-[var(--oh-muted)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)]">
                      <X size={14} aria-hidden="true" />
                    </button>
                  )}
                </label>
                <div className="flex min-w-0 items-center gap-2">
                  <label className="min-w-0 flex-1 sm:flex-none">
                    <span className="sr-only">Filter by competitor source</span>
                    <select
                      value={sourceKey}
                      onChange={(event) => setSourceKey(event.target.value)}
                      className="h-11 w-full rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-2 text-sm text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] sm:w-auto sm:max-w-[190px]"
                    >
                      <option value="all">All sources</option>
                      {reportingSources.map((source) => (
                        <option key={source.id} value={source.sourceKey}>{source.name}</option>
                      ))}
                    </select>
                  </label>
                  <Link
                    href="/settings/price-intelligence/sources"
                    aria-label="Manage competitor sources"
                    title="Manage competitor sources"
                    className="inline-flex min-h-11 shrink-0 items-center gap-1.5 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-2.5 text-sm font-semibold text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                  >
                    <Settings2 size={15} aria-hidden="true" />
                    <span className="hidden xl:inline">Manage sources</span>
                  </Link>
                </div>
                <div role="group" aria-label="Sort products" className="flex min-w-0 flex-1 items-center gap-1 lg:hidden">
                  {([
                    { key: "sales", label: "Sold 28d" },
                    { key: "product", label: "Name" },
                    { key: "market", label: "vs market" },
                  ] as const).map((option) => {
                    const direction = sortDirection(sort, option.key);
                    return (
                      <button
                        key={option.key}
                        type="button"
                        aria-pressed={direction !== "none"}
                        onClick={() => setSort(nextSort(sort, option.key))}
                        className={cn(
                          "inline-flex min-h-11 flex-1 items-center justify-center gap-1 rounded-lg border px-2.5 text-xs font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]",
                          direction !== "none"
                            ? "border-transparent bg-[var(--oh-orange-light)] text-[var(--oh-orange-dark)]"
                            : "border-[var(--oh-border)] bg-[var(--oh-surface)] text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)]",
                        )}
                      >
                        {option.label}
                        {direction === "ascending" ? (
                          <ArrowUp size={13} aria-hidden="true" />
                        ) : direction === "descending" ? (
                          <ArrowDown size={13} aria-hidden="true" />
                        ) : (
                          <ArrowUpDown size={13} aria-hidden="true" className="opacity-60" />
                        )}
                      </button>
                    );
                  })}
                </div>
              </div>
            </div>

            {visible.length === 0 ? (
              <div className="flex flex-col items-center gap-2 px-6 py-14 text-center">
                <span className="grid size-10 place-items-center rounded-full bg-[var(--oh-orange-light)] text-[var(--oh-orange-dark)]">
                  <Store size={18} aria-hidden="true" />
                </span>
                <h2 className="mt-1 text-[15px] font-semibold text-[var(--oh-text)]">
                  {items.length === 0 ? "No competitor prices collected yet" : "No products match these filters"}
                </h2>
                <p className="max-w-lg text-sm leading-6 text-[var(--oh-muted)]">
                  {items.length === 0
                    ? "The daily collector writes one pending observation per matched pack. Set up the sources for this store, then run the collector."
                    : "Clear the search, source, or status filter to see the other products."}
                </p>
                {items.length === 0 ? (
                  <Link href="/settings/price-intelligence/sources" className="mt-2 inline-flex min-h-11 items-center rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)]">
                    Set up sources
                  </Link>
                ) : (
                  <button type="button" onClick={() => { setQuery(""); setSourceKey("all"); setFilter("all"); }} className="mt-2 inline-flex min-h-11 items-center rounded-lg border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-primary)] hover:bg-[var(--oh-surface)]">
                    Clear filters
                  </button>
                )}
              </div>
            ) : (
              <>
                <div className="hidden overflow-x-auto lg:block">
                  <table className="w-full min-w-[920px] border-collapse text-left text-sm">
                    <thead>
                      <tr className="bg-[var(--oh-surface)] text-[11px] uppercase tracking-wide text-[var(--oh-muted)]">
                        <th
                          scope="col"
                          aria-sort={sortDirection(sort, "product")}
                          className="p-0"
                        >
                          <SortHeader
                            label="Product"
                            direction={sortDirection(sort, "product")}
                            title="Sort by product name (A–Z / Z–A)"
                            onClick={() => setSort(nextSort(sort, "product"))}
                          />
                        </th>
                        <th
                          scope="col"
                          aria-sort={sortDirection(sort, "sales")}
                          className="w-28 p-0"
                        >
                          <SortHeader
                            label="Sold 28d"
                            direction={sortDirection(sort, "sales")}
                            title="Sort by units sold in the last 28 days (most / least)"
                            align="right"
                            onClick={() => setSort(nextSort(sort, "sales"))}
                          />
                        </th>
                        <th
                          scope="col"
                          className="px-2 py-2.5 text-right font-semibold"
                          title="Our shelf price per unit in AUD including GST. Single and case-pack prices sit below each unit price."
                        >
                          <span className="block">Our price</span>
                          <span className="block text-[10px] font-normal normal-case tracking-normal text-[var(--oh-muted)]">per unit, incl. GST</span>
                        </th>
                        {reportingSources.map((source) => (
                          <th
                            key={source.id}
                            scope="col"
                            className="px-2 py-2.5 text-right font-semibold"
                            title={`${source.name} — ${freshnessLabel(source.lastObservedAt, now)}. Capture region and time are in each price tooltip.`}
                          >
                            {shortSourceName(source.name)}
                          </th>
                        ))}
                        <th scope="col" aria-sort={sortDirection(sort, "market")} className="w-32 p-0">
                          <SortHeader
                            label="vs market"
                            direction={sortDirection(sort, "market")}
                            title="Sort by gap vs the market reference (dearest / cheapest)"
                            align="right"
                            onClick={() => setSort(nextSort(sort, "market"))}
                          />
                        </th>
                        <th scope="col" className="w-12 p-0"><span className="sr-only">Details</span></th>
                      </tr>
                    </thead>
                    <tbody>
                      {visible.map((item) => {
                        const expanded = expandedId === item.productId;
                        const single = item.tiers.find((tier) => tier.quantity <= 1.01);
                        const reference = referenceTierFor(item);
                        const lowestName = item.comparison.lowestSource
                          ? shortSourceName(sourceNameByKey.get(item.comparison.lowestSource) ?? item.comparison.lowestSource)
                          : null;
                        return (
                          <tr
                            key={item.productId}
                            className={cn("align-top transition-colors hover:bg-[var(--oh-surface)]", expanded && "bg-[var(--oh-surface)]")}
                          >
                              <td className="px-3 py-3">
                                <button type="button" onClick={() => toggleExpanded(item.productId)} aria-haspopup="dialog" aria-expanded={expanded} className="flex w-full items-start gap-2 text-left focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
                                  <span className="min-w-0">
                                    <span className="block truncate font-semibold text-[var(--oh-text)]" title={item.name}>{friendlyProductName(item.name)}</span>
                                    <span className="mt-0.5 block text-xs text-[var(--oh-muted)]">
                                      {item.volumeMl ? `${item.volumeMl}mL` : "Volume not set"} · {item.caseQuantity > 1 ? `${item.caseQuantity} per case` : "each"}
                                      {item.unitCost != null ? ` · cost ${moneyExact.format(item.unitCost)}` : " · cost not set"}
                                    </span>
                                  </span>
                                </button>
                              </td>
                              <td className="px-2 py-3 text-right tabular-nums text-[var(--oh-text-secondary)]">{whole.format(item.units28d)}</td>
                              <td className="whitespace-nowrap px-2 py-3 text-right">
                                <span className="tabular-nums font-semibold text-[var(--oh-text)]">
                                  {item.comparison.ourUnitPrice > 0 ? moneyExact.format(item.comparison.ourUnitPrice) : "—"}
                                  <span className="text-[11px] font-normal text-[var(--oh-muted)]">/u</span>
                                </span>
                                <span className="block text-[11px] tabular-nums text-[var(--oh-muted)]">
                                  {single ? `${moneyExact.format(single.unitPrice)} single` : "no single price"} · {moneyExact.format(item.comparison.ourPackPrice)} case
                                </span>
                              </td>
                              {reportingSources.map((source) => (
                                <td key={source.id} className="px-2 py-3 text-right">
                                  <SourceCell price={item.comparison.sources.find((price) => price.sourceKey === source.sourceKey)} timezone={timezone} now={now} />
                                </td>
                              ))}
                              <td className="px-2 py-3 text-right">
                                <div className="flex flex-col items-end gap-1">
                                  {gapChip(item.comparison.gapPct)}
                                  {lowestName && item.comparison.lowestUnitPrice != null && (
                                    <span className="text-[11px] text-[var(--oh-muted)]">
                                      vs {lowestName} {moneyExact.format(item.comparison.lowestUnitPrice)}/u
                                    </span>
                                  )}
                                  {reference?.action && reference.action !== "HOLD" && reference.suggestedUnitPrice != null && (
                                    <span className="text-[11px] font-medium text-[var(--oh-text-secondary)]">
                                      {reference.action === "LOWER" ? "Lower to" : "Raise to"} {moneyExact.format(reference.suggestedUnitPrice)}
                                    </span>
                                  )}
                                  {reference?.status === "REVIEW_PURCHASE" && (
                                    <span
                                      className="text-[11px] font-semibold text-[var(--oh-tile-orange-text)]"
                                      title="Dan Murphy's unit price is below your cost plus the 8% margin floor."
                                    >
                                      DM at your cost floor — review purchase
                                    </span>
                                  )}
                                </div>
                              </td>
                              <td className="px-2 py-3 text-right">
                                <button type="button" onClick={() => toggleExpanded(item.productId)} aria-label={expanded ? "Hide quote details" : "Show quote details"} aria-haspopup="dialog" aria-expanded={expanded} className="inline-grid size-9 place-items-center rounded-md text-[var(--oh-muted)] hover:bg-[var(--oh-surface-muted)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
                                  {expanded ? <ChevronDown size={16} /> : <ChevronRight size={16} />}
                                </button>
                              </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>

                <div className="flex flex-col gap-2 p-3 lg:hidden" role="list" aria-label="Competitor prices">
                  {visible.map((item) => {
                    const expanded = expandedId === item.productId;
                    const single = item.tiers.find((tier) => tier.quantity <= 1.01);
                    const lowestName = item.comparison.lowestSource
                      ? shortSourceName(sourceNameByKey.get(item.comparison.lowestSource) ?? item.comparison.lowestSource)
                      : null;
                    return (
                      <article key={item.productId} role="listitem" className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
                        <button type="button" onClick={() => toggleExpanded(item.productId)} aria-haspopup="dialog" aria-expanded={expanded} className="flex w-full items-start justify-between gap-3 p-3 text-left focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)]">
                          <span className="min-w-0">
                            <span className="block truncate font-semibold text-[var(--oh-text)]" title={item.name}>{friendlyProductName(item.name)}</span>
                            <span className="mt-0.5 block text-xs text-[var(--oh-muted)]">
                              {item.volumeMl ? `${item.volumeMl}mL` : "Volume not set"} · {whole.format(item.units28d)} sold (28d)
                            </span>
                            <span className="mt-1 block text-xs text-[var(--oh-text-secondary)]">
                              Ours {moneyExact.format(item.comparison.ourUnitPrice)}/u
                              {single ? ` · ${moneyExact.format(single.unitPrice)} single` : ""}
                            </span>
                          </span>
                          <span className="flex shrink-0 flex-col items-end gap-1">
                            {gapChip(item.comparison.gapPct)}
                            {lowestName && item.comparison.lowestUnitPrice != null && (
                              <span className="text-[11px] text-[var(--oh-muted)]">vs {lowestName}</span>
                            )}
                            {expanded ? <ChevronDown size={16} className="text-[var(--oh-muted)]" /> : <ChevronRight size={16} className="text-[var(--oh-muted)]" />}
                          </span>
                        </button>
                        <dl className="grid grid-cols-2 gap-2 border-t border-[var(--oh-border)] px-3 py-2 sm:grid-cols-4">
                          {reportingSources.map((source) => {
                            const price = item.comparison.sources.find((entry) => entry.sourceKey === source.sourceKey);
                            return (
                              <div key={source.id} className="min-w-0">
                                <dt className="truncate text-[11px] text-[var(--oh-muted)]">{shortSourceName(source.name)}</dt>
                                <dd className="mt-0.5 truncate text-sm tabular-nums text-[var(--oh-text)]">
                                  {price ? moneyExact.format(price.packPrice) : "—"}
                                </dd>
                                {price && <dd className="text-[11px] tabular-nums text-[var(--oh-muted)]">×{price.packSize} · {moneyExact.format(price.unitPrice)}/u</dd>}
                              </div>
                            );
                          })}
                        </dl>
                      </article>
                    );
                  })}
                </div>

                {isAdmin && selectedIds.length > 0 && !drawerItem && (
                  <ApprovalBar
                    className="sticky bottom-0 z-10 shadow-[0_-4px_12px_rgba(15,23,42,0.06)]"
                    count={selectedIds.length}
                    approving={approving}
                    onClear={() => setSelected(new Set())}
                    onApprove={() => void approveSelected()}
                  />
                )}
              </>
            )}
          </section>

          {data && data.runs.length > 0 && (
            <details className="overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]">
              <summary className="flex cursor-pointer items-center justify-between gap-3 px-4 py-3 text-sm font-semibold text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)]">
                <span>Collection runs</span>
                <span className="text-xs font-medium text-[var(--oh-muted)]">Last {data.runs.length}</span>
              </summary>
              <div className="overflow-x-auto border-t border-[var(--oh-border)]">
                <table className="w-full min-w-[760px] border-collapse text-left text-sm">
                  <thead>
                    <tr className="bg-[var(--oh-surface)] text-[11px] uppercase tracking-wide text-[var(--oh-muted)]">
                      <th className="px-3 py-2 font-semibold">Source</th>
                      <th className="px-2 py-2 font-semibold">Run date</th>
                      <th className="px-2 py-2 font-semibold">Status</th>
                      <th className="px-2 py-2 text-right font-semibold">Targeted</th>
                      <th className="px-2 py-2 text-right font-semibold">Saved</th>
                      <th className="px-2 py-2 text-right font-semibold">Skipped</th>
                      <th className="px-2 py-2 font-semibold">Notes</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.runs.map((run) => (
                      <tr key={run.id} className="border-t border-[var(--oh-border)]">
                        <td className="px-3 py-2 font-medium text-[var(--oh-text)]">{run.sourceName}</td>
                        <td className="whitespace-nowrap px-2 py-2 text-[var(--oh-text-secondary)]">
                          {formatStoreGroupedDate(run.runDate, { dateStyle: "medium" })}
                        </td>
                        <td className="px-2 py-2">
                          <span className={cn("inline-flex rounded-full px-2 py-0.5 text-[11px] font-semibold", RUN_TONE[run.status] ?? "bg-[var(--oh-surface-muted)] text-[var(--oh-text-secondary)]")}>
                            {RUN_STATUS_LABEL[run.status] ?? run.status.toLowerCase()}
                          </span>
                        </td>
                        <td className="px-2 py-2 text-right tabular-nums text-[var(--oh-text-secondary)]">{run.productsTargeted}</td>
                        <td className="px-2 py-2 text-right tabular-nums text-[var(--oh-text)]">{run.observationsInserted}</td>
                        <td className="px-2 py-2 text-right tabular-nums text-[var(--oh-text-secondary)]">{run.observationsSkipped}</td>
                        <td className="max-w-[320px] px-2 py-2">
                          <span className="block truncate text-xs text-[var(--oh-text-secondary)]" title={run.errorCode ?? run.notes ?? ""}>
                            {run.errorCode ? runErrorCopy(run.errorCode) : run.notes ?? "—"}
                          </span>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </details>
          )}
        </div>
      </main>

      {drawerItem && (
        <ItemDrawer
          item={drawerItem}
          timezone={timezone}
          now={now}
          isAdmin={isAdmin}
          selected={selected}
          approving={approving}
          selectedCount={selectedIds.length}
          onToggleQuote={toggleQuote}
          onClearSelection={() => setSelected(new Set())}
          onApproveSelected={() => void approveSelected()}
          onClose={closeDrawer}
        />
      )}
    </div>
  );
}
