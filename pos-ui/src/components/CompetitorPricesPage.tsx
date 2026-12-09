"use client";

import { Fragment, useCallback, useEffect, useMemo, useState } from "react";
import Link from "next/link";
import {
  AlertCircle,
  ArrowUpRight,
  ChevronDown,
  ChevronRight,
  Download,
  ExternalLink,
  Info,
  LoaderCircle,
  RefreshCw,
  Search,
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
  type CompetitorPriceSourceStatus,
  type CompetitorSourcePrice,
} from "@/lib/competitor-prices";
import {
  GAP_FLAG_PCT,
  countShadowEligible,
  gapSeverity,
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

function sourceState(source: CompetitorPriceSourceStatus): { label: string; tone: string } {
  if (source.accessMode === "UNREVIEWED" || source.accessMode === "BLOCKED") {
    return { label: "Not approved", tone: "bg-[var(--oh-tile-orange-bg)] text-[var(--oh-tile-orange-text)]" };
  }
  if (!source.enabled) {
    return { label: "Disabled", tone: "bg-[var(--oh-surface-muted)] text-[var(--oh-text-secondary)]" };
  }
  if (source.lastRunStatus === "BLOCKED" || source.lastRunStatus === "FAILED") {
    return { label: "Blocked", tone: "bg-[var(--oh-tile-red-bg)] text-[var(--oh-tile-red-text)]" };
  }
  if (source.accessMode === "MANUAL_ONLY") {
    return { label: "Manual only", tone: "bg-[var(--oh-tile-blue-bg)] text-[var(--oh-tile-blue-text)]" };
  }
  if (source.observationCount > 0) {
    return { label: "Reporting", tone: "bg-[var(--oh-tile-green-bg)] text-[var(--oh-tile-green-text)]" };
  }
  return { label: "No data yet", tone: "bg-[var(--oh-surface-muted)] text-[var(--oh-text-secondary)]" };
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
    return <span className="inline-flex rounded-full bg-[var(--oh-tile-red-bg)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-tile-red-text)]">Review purchase</span>;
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
    return <span className="inline-flex rounded-full bg-[var(--oh-tile-blue-bg)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-tile-blue-text)]">Raise</span>;
  }
  if (action === "LOWER") {
    return <span className="inline-flex rounded-full bg-[var(--oh-tile-orange-bg)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-tile-orange-text)]">Lower</span>;
  }
  return <span className="inline-flex rounded-full bg-[var(--oh-tile-green-bg)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-tile-green-text)]">Hold</span>;
}

const GAP_TONE: Record<GapSeverity, string> = {
  risk: "bg-[var(--oh-tile-red-bg)] text-[var(--oh-tile-red-text)]",
  watch: "bg-[var(--oh-tile-orange-bg)] text-[var(--oh-tile-orange-text)]",
  level: "bg-[var(--oh-surface-muted)] text-[var(--oh-text-secondary)]",
  opportunity: "bg-[var(--oh-tile-blue-bg)] text-[var(--oh-tile-blue-text)]",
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
 * One competitor price. Freshness and review state live in the column header now, so
 * the cell carries only the two numbers a buyer reads: pack price and unit price.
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

function ItemDetail({
  item,
  timezone,
  now,
  isAdmin,
  selected,
  onToggleQuote,
}: {
  item: CompetitorPriceItem;
  timezone: string;
  now: number;
  isAdmin: boolean;
  selected: Set<number>;
  onToggleQuote: (id: number) => void;
}) {
  const reference = referenceTierFor(item);
  return (
    <div className="grid gap-4 border-t border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-4 xl:grid-cols-[minmax(0,1fr)_320px]">
      <div className="min-w-0">
        <div className="flex flex-wrap items-baseline justify-between gap-2">
          <h3 className="text-sm font-semibold text-[var(--oh-text)]">Captured quotes</h3>
          <p className="text-xs text-[var(--oh-muted)]">
            Pack prices include GST as published by the retailer. Comparisons use your {item.comparison.ourQuantity > 1 ? `${item.comparison.ourQuantity}-unit case` : "single-unit"} tier.
          </p>
        </div>
        <div className="mt-2 overflow-x-auto">
          <table className="w-full min-w-[720px] border-collapse text-left text-sm">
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
      </div>

      <aside className="flex min-w-0 flex-col gap-3">
        <section className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3">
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
        </section>

        <section className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3">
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
        </section>
      </aside>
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
  const [sourcesOpen, setSourcesOpen] = useState(false);
  const [sourcesTouched, setSourcesTouched] = useState(false);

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
  const healthy = failedSources.length === 0 && unapprovedSources.length === 0;
  const showSources = sourcesTouched ? sourcesOpen : !healthy;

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
        <div className="shrink-0 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-4 md:px-6">
          <div className="h-6 w-52 animate-pulse rounded bg-[var(--oh-border)]" />
          <div className="mt-2 h-4 w-96 max-w-full animate-pulse rounded bg-[var(--oh-border)]" />
        </div>
        <div className="mx-auto flex w-full max-w-[1400px] flex-col gap-4 p-4 md:p-6">
          <div className="h-24 animate-pulse rounded-xl bg-[var(--oh-border)]" />
          <div className="h-14 animate-pulse rounded-xl bg-[var(--oh-border)]" />
          <div className="h-80 animate-pulse rounded-xl bg-[var(--oh-border)]" />
        </div>
      </div>
    );
  }

  const columnCount = 5 + reportingSources.length;
  const reportedCount = reportingSources.length;
  const stripTone = failedSources.length > 0
    ? "border-[var(--oh-tile-red-border)] bg-[var(--oh-tile-red-bg)]"
    : unapprovedSources.length > 0
      ? "border-[var(--oh-tile-orange-border)] bg-[var(--oh-tile-orange-bg)]"
      : "border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]";
  const stripProblems = [
    failedSources.length > 0
      ? `${failedSources.map((source) => shortSourceName(source.name)).join(", ")} did not complete the last run`
      : null,
    unapprovedSources.length > 0
      ? `${whole.format(unapprovedSources.length)} source${unapprovedSources.length === 1 ? "" : "s"} not approved`
      : null,
  ].filter(Boolean) as string[];

  return (
    <div className="flex h-full min-h-0 flex-col overflow-hidden bg-[var(--oh-surface)] font-sans">
      <header className="shrink-0 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
        <div className="mx-auto flex w-full max-w-[1400px] flex-col gap-3 px-4 py-4 md:flex-row md:items-start md:justify-between md:px-6">
          <div className="min-w-0">
            <div className="flex items-center gap-1.5">
              <h1 className="oh-type-title text-[var(--oh-text)]">Competitor prices</h1>
              <details className="relative">
                <summary
                  aria-label="How this page works"
                  className="grid size-6 cursor-pointer list-none place-items-center rounded-full text-[var(--oh-muted)] hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] [&::-webkit-details-marker]:hidden"
                >
                  <Info size={14} aria-hidden="true" />
                </summary>
                <div className="absolute left-0 top-8 z-30 w-80 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3 text-xs leading-5 text-[var(--oh-text-secondary)] shadow-[var(--oh-shadow-card)]">
                  Daily shelf prices from Dan Murphy&apos;s, BWS, Liquorland and First Choice, matched to your 28-day
                  sellers. The market reference weights Dan Murphy&apos;s at 0.40. Captured region and time are shown on
                  each source card — check they match this store before acting on a gap.
                </div>
              </details>
            </div>
            <p className="mt-1 max-w-3xl text-sm leading-5 text-[var(--oh-muted)]">
              Daily shelf prices matched to your 28-day sellers. Read-only — nothing here changes a shelf price.
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <Link
              href="/stock/price-suggestions"
              className="inline-flex min-h-10 items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-semibold text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
            >
              Price suggestions
              <ArrowUpRight size={15} aria-hidden="true" />
            </Link>
            <button
              type="button"
              onClick={() => void load(true)}
              disabled={refreshing}
              aria-label="Refresh competitor prices"
              title="Refresh competitor prices"
              className="grid size-10 place-items-center rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60"
            >
              {refreshing ? <LoaderCircle size={16} className="animate-spin" /> : <RefreshCw size={16} />}
            </button>
            <button
              type="button"
              onClick={downloadCsv}
              disabled={visible.length === 0}
              className="inline-flex min-h-10 items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-semibold text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50"
            >
              <Download size={15} aria-hidden="true" />
              Export
            </button>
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
            <section className={cn("overflow-hidden rounded-xl border shadow-[var(--oh-shadow-card)]", stripTone)}>
              <button
                type="button"
                onClick={() => {
                  setSourcesTouched(true);
                  setSourcesOpen(!showSources);
                }}
                aria-expanded={showSources}
                className="flex w-full items-center gap-2.5 px-4 py-2.5 text-left focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)]"
              >
                <span
                  className={cn(
                    "size-2 shrink-0 rounded-full",
                    failedSources.length > 0
                      ? "bg-[var(--oh-tile-red-text)]"
                      : unapprovedSources.length > 0
                        ? "bg-[var(--oh-tile-orange-text)]"
                        : "bg-[var(--oh-tile-green-text)]",
                  )}
                  aria-hidden="true"
                />
                <span className="min-w-0 flex-1 text-sm text-[var(--oh-text-secondary)]">
                  <span className="font-semibold text-[var(--oh-text)]">
                    {whole.format(reportedCount)} of {whole.format(sources.length)} sources reporting
                  </span>
                  {stripProblems.length > 0 && <> · {stripProblems.join(" · ")}</>}
                </span>
                <span className="shrink-0 text-xs font-semibold text-[var(--oh-text-secondary)]">
                  {showSources ? "Hide" : "Show"} sources
                </span>
                <ChevronDown
                  size={15}
                  aria-hidden="true"
                  className={cn("shrink-0 text-[var(--oh-text-secondary)] transition-transform", showSources && "rotate-180")}
                />
              </button>
              {showSources && (
                <div className="grid gap-2 border-t border-[var(--oh-border)] bg-[var(--oh-surface)] p-3 sm:grid-cols-2 lg:grid-cols-3">
                  {sources.map((source) => {
                    const state = sourceState(source);
                    const region = source.postcode
                      ? `${source.postcode} · ${source.fulfillment?.toLowerCase()} · every ${source.refreshDays}d`
                      : `No region · every ${source.refreshDays}d`;
                    const runLine = source.lastRunDate
                      ? `Last run ${formatStoreGroupedDate(source.lastRunDate, { dateStyle: "medium" })} · ${RUN_STATUS_LABEL[source.lastRunStatus ?? ""] ?? "unknown"} · ${whole.format(source.lastRunInserted)} saved`
                      : source.lastObservedAt
                        ? `Last capture ${formatStoreDateTime(source.lastObservedAt, timezone, { dateStyle: "medium", timeStyle: "short" })}`
                        : "No capture yet";
                    return (
                      <article key={source.id} className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3">
                        <div className="flex items-start justify-between gap-2">
                          <div className="min-w-0">
                            <h2 className="truncate text-sm font-semibold text-[var(--oh-text)]" title={source.name}>{source.name}</h2>
                            <p className="mt-0.5 truncate text-[11px] text-[var(--oh-muted)]" title={`${source.baseUrl} · refresh every ${source.refreshDays} days`}>
                              {region}
                            </p>
                          </div>
                          <span className={cn("shrink-0 rounded-full px-2 py-0.5 text-[11px] font-semibold", state.tone)}>{state.label}</span>
                        </div>
                        {source.observationCount > 0 ? (
                          <dl className="mt-2 grid grid-cols-3 gap-1 text-[11px]">
                            <div>
                              <dt className="text-[var(--oh-muted)]">Quotes</dt>
                              <dd className="tabular-nums font-semibold text-[var(--oh-text)]">{whole.format(source.observationCount)}</dd>
                            </div>
                            <div>
                              <dt className="text-[var(--oh-muted)]">Verified</dt>
                              <dd className="tabular-nums font-semibold text-[var(--oh-text)]">{whole.format(source.verifiedCount)}</dd>
                            </div>
                            <div>
                              <dt className="text-[var(--oh-muted)]">Pending</dt>
                              <dd className="tabular-nums font-semibold text-[var(--oh-text)]">{whole.format(source.pendingCount)}</dd>
                            </div>
                          </dl>
                        ) : (
                          <p className="mt-2 text-[11px] text-[var(--oh-muted)]">No quotes captured yet</p>
                        )}
                        <p className="mt-1.5 text-[11px] text-[var(--oh-text-secondary)]">{runLine}</p>
                        {source.lastRunError && (
                          <p
                            className={cn(
                              "mt-1 text-[11px]",
                              source.lastRunStatus === "FAILED" || source.lastRunStatus === "BLOCKED"
                                ? "text-[var(--oh-tile-red-text)]"
                                : "text-[var(--oh-tile-orange-text)]",
                            )}
                            title={source.lastRunError}
                          >
                            {runErrorCopy(source.lastRunError)}
                          </p>
                        )}
                        {(source.accessMode === "UNREVIEWED" || source.accessMode === "BLOCKED") && (
                          <Link href="/stock/price-suggestions" className="mt-1.5 inline-flex text-[11px] font-semibold text-[var(--oh-primary)] hover:underline">
                            Approve in Price suggestions
                          </Link>
                        )}
                      </article>
                    );
                  })}
                </div>
              )}
            </section>
          )}

          {shadowCount > 0 && (
            <div role="status" className="flex items-start gap-2 rounded-xl border border-[var(--oh-tile-blue-border)] bg-[var(--oh-tile-blue-bg)] px-4 py-3 text-sm text-[var(--oh-tile-blue-text)]">
              <ShieldCheck size={17} className="mt-0.5 shrink-0" aria-hidden="true" />
              <span>
                <span className="font-semibold tabular-nums">{shadowCount}</span> pending quote{shadowCount === 1 ? "" : "s"} meet the
                shadow auto-verification rule: confidence ≥95%, standard price, and the same case pack. Shadow mode only — nothing is approved automatically.
              </span>
            </div>
          )}

          {error && (
            <div role="alert" className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[var(--oh-tile-red-border)] bg-[var(--oh-tile-red-bg)] px-4 py-3 text-sm text-[var(--oh-tile-red-text)]">
              <span className="flex min-w-0 items-start gap-2">
                <AlertCircle size={17} className="mt-0.5 shrink-0" aria-hidden="true" />
                <span>{error}</span>
              </span>
              <button type="button" onClick={() => void load(true)} disabled={refreshing} className="inline-flex min-h-10 items-center gap-1.5 rounded-lg border border-[var(--oh-tile-red-border)] bg-[var(--oh-surface-elevated)] px-3 font-semibold disabled:cursor-wait disabled:opacity-60">
                {refreshing ? <LoaderCircle size={14} className="animate-spin" /> : <RefreshCw size={14} />} Retry
              </button>
            </div>
          )}

          {notice && (
            <div role="status" className="flex items-center gap-2 rounded-xl border border-[var(--oh-tile-green-border)] bg-[var(--oh-tile-green-bg)] px-4 py-3 text-sm text-[var(--oh-tile-green-text)]">
              <ShieldCheck size={17} aria-hidden="true" />
              {notice}
            </div>
          )}

          <section aria-busy={refreshing} className="overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]">
            <div className="flex flex-col gap-3 border-b border-[var(--oh-border)] px-3 py-3 xl:flex-row xl:items-center xl:justify-between">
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
                        "inline-flex h-9 shrink-0 items-center gap-1.5 rounded-full px-3 text-xs font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-40",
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
              <div className="flex flex-wrap items-center gap-2">
                <label className="min-w-0">
                  <span className="sr-only">Filter by competitor source</span>
                  <select
                    value={sourceKey}
                    onChange={(event) => setSourceKey(event.target.value)}
                    className="h-9 max-w-[190px] rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-2 text-sm text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
                  >
                    <option value="all">All sources</option>
                    {reportingSources.map((source) => (
                      <option key={source.id} value={source.sourceKey}>{source.name}</option>
                    ))}
                  </select>
                </label>
                <label className="relative min-w-0 flex-1 sm:flex-none">
                  <span className="sr-only">Search products</span>
                  <Search size={15} aria-hidden="true" className="pointer-events-none absolute left-2.5 top-1/2 -translate-y-1/2 text-[var(--oh-muted)]" />
                  <input
                    value={query}
                    onChange={(event) => setQuery(event.target.value)}
                    placeholder="Search product"
                    className="h-9 w-full rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] pl-8 pr-8 text-sm text-[var(--oh-text)] outline-none placeholder:text-[var(--oh-placeholder)] focus:border-[var(--oh-primary)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] sm:w-52"
                  />
                  {query && (
                    <button type="button" onClick={() => setQuery("")} aria-label="Clear product search" className="absolute right-0 top-1/2 grid h-9 w-9 -translate-y-1/2 place-items-center text-[var(--oh-muted)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)]">
                      <X size={14} aria-hidden="true" />
                    </button>
                  )}
                </label>
                <label className="min-w-0">
                  <span className="sr-only">Sort products</span>
                  <select
                    value={sort}
                    onChange={(event) => setSort(event.target.value as OverviewSortId)}
                    className="h-9 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-2 text-sm text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
                  >
                    <option value="sales">28-day sales</option>
                    <option value="gap">Dearest vs market</option>
                    <option value="gapAsc">Cheapest vs market</option>
                    <option value="name">Name A–Z</option>
                  </select>
                </label>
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
                    ? "The daily collector writes one pending observation per matched pack. Approve the sources, then run the collector for this store."
                    : "Clear the search, source, or status filter to see the other products."}
                </p>
                {items.length === 0 ? (
                  <Link href="/stock/price-suggestions" className="mt-2 inline-flex min-h-10 items-center rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)]">
                    Open price suggestions
                  </Link>
                ) : (
                  <button type="button" onClick={() => { setQuery(""); setSourceKey("all"); setFilter("all"); }} className="mt-2 inline-flex min-h-10 items-center rounded-lg border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-primary)] hover:bg-[var(--oh-surface)]">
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
                        <th scope="col" className="px-3 py-2.5 font-semibold">Product</th>
                        <th scope="col" className="px-2 py-2.5 text-right font-semibold">
                          Sold 28d
                        </th>
                        <th scope="col" className="px-2 py-2.5 text-right font-semibold">
                          <span className="block">Our price</span>
                          <span className="block text-[10px] font-normal normal-case tracking-normal text-[var(--oh-muted)]">per unit</span>
                        </th>
                        {reportingSources.map((source) => (
                          <th key={source.id} scope="col" className="px-2 py-2.5 text-right font-semibold" title={source.name}>
                            <span className="block">{shortSourceName(source.name)}</span>
                            <span className="block text-[10px] font-normal normal-case tracking-normal text-[var(--oh-muted)]">
                              {freshnessLabel(source.lastObservedAt, now)}
                            </span>
                          </th>
                        ))}
                        <th scope="col" className="px-2 py-2.5 text-right font-semibold">vs market</th>
                        <th scope="col" className="w-9 px-2 py-2.5"><span className="sr-only">Details</span></th>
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
                          <Fragment key={item.productId}>
                            <tr className={cn("align-top transition-colors hover:bg-[var(--oh-surface)]", expanded && "bg-[var(--oh-surface)]")}>
                              <td className="px-3 py-3">
                                <button type="button" onClick={() => toggleExpanded(item.productId)} aria-expanded={expanded} className="flex w-full items-start gap-2 text-left focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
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
                                      className="text-[11px] font-semibold text-[var(--oh-tile-red-text)]"
                                      title="Dan Murphy's unit price is below your cost plus the 8% margin floor."
                                    >
                                      DM at your cost floor
                                    </span>
                                  )}
                                </div>
                              </td>
                              <td className="px-2 py-3 text-right">
                                <button type="button" onClick={() => toggleExpanded(item.productId)} aria-label={expanded ? "Hide quote details" : "Show quote details"} aria-expanded={expanded} className="inline-grid size-8 place-items-center rounded-md text-[var(--oh-muted)] hover:bg-[var(--oh-surface-muted)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
                                  {expanded ? <ChevronDown size={16} /> : <ChevronRight size={16} />}
                                </button>
                              </td>
                            </tr>
                            {expanded && (
                              <tr>
                                <td colSpan={columnCount} className="p-0">
                                  <ItemDetail item={item} timezone={timezone} now={now} isAdmin={isAdmin} selected={selected} onToggleQuote={toggleQuote} />
                                </td>
                              </tr>
                            )}
                          </Fragment>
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
                        <button type="button" onClick={() => toggleExpanded(item.productId)} aria-expanded={expanded} className="flex w-full items-start justify-between gap-3 p-3 text-left">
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
                        {expanded && <ItemDetail item={item} timezone={timezone} now={now} isAdmin={isAdmin} selected={selected} onToggleQuote={toggleQuote} />}
                      </article>
                    );
                  })}
                </div>

                {isAdmin && selectedIds.length > 0 && (
                  <div className="sticky bottom-0 flex flex-wrap items-center justify-between gap-3 border-t border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3 shadow-[0_-4px_12px_rgba(15,23,42,0.06)]">
                    <p className="text-sm text-[var(--oh-text-secondary)]">
                      <span className="font-semibold tabular-nums text-[var(--oh-text)]">{selectedIds.length}</span> pending quote{selectedIds.length === 1 ? "" : "s"} selected for approval
                    </p>
                    <div className="flex items-center gap-2">
                      <button type="button" onClick={() => setSelected(new Set())} className="inline-flex min-h-10 items-center rounded-lg border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface)]">
                        Clear
                      </button>
                      <button type="button" onClick={() => void approveSelected()} disabled={approving} className="inline-flex min-h-10 items-center gap-2 rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60">
                        {approving ? <LoaderCircle size={15} className="animate-spin" /> : <ShieldCheck size={15} />}
                        Approve {selectedIds.length}
                      </button>
                    </div>
                  </div>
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
    </div>
  );
}
