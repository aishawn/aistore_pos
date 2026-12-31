"use client";

import { Fragment, useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useAuth } from "@/lib/auth";
import {
  AlertCircle,
  ArrowUpRight,
  ChevronDown,
  Download,
  LoaderCircle,
  Lock,
  LockOpen,
  RefreshCw,
  Search,
  Sparkles,
  X,
} from "lucide-react";
import { formatStoreEpoch } from "@/lib/retail-date";
import { friendlyProductName } from "@/lib/product-display-name";
import { cn } from "@/lib/utils";
import {
  applyPriceSuggestionEvidence,
  canBulkEditPriceSuggestion,
  fetchPriceSuggestionCore,
  fetchPriceSuggestionEvidence,
  suggestionGrossProfitGap,
  type PriceSuggestionData,
  type PriceSuggestionProduct,
  type SuggestionStatus,
} from "@/lib/price-suggestions-native";
import { loadStoreCompanyProfile } from "@/lib/store-company-settings";
import { CompetitorSourcesPanel } from "@/components/CompetitorSourcesPanel";
import { CompetitorPriceEditor } from "@/components/CompetitorPriceEditor";
import {
  getPriceSuggestionMetrics,
  getProductPriceLock,
  setProductPriceLock,
  unlockProductPriceLock,
  type PriceSuggestionMetrics,
  type ProductPriceLock,
} from "@/lib/price-policy";
import {
  getCompetitorSources,
  getPriceSuggestionOutcomes,
  logPriceSuggestionInteraction,
  type CompetitorSource,
  type PriceSuggestionOutcomeReport,
} from "@/lib/competitor-prices";

const money = new Intl.NumberFormat("en-AU", { style: "currency", currency: "AUD" });
const moneyRound = new Intl.NumberFormat("en-AU", { style: "currency", currency: "AUD", maximumFractionDigits: 0 });
const number = new Intl.NumberFormat("en-AU", { maximumFractionDigits: 1 });
const whole = new Intl.NumberFormat("en-AU", { maximumFractionDigits: 0 });
const MARGIN_OPTIONS = [0.2, 0.25, 0.3, 0.35, 0.4];

const REVIEW_STATUSES: SuggestionStatus[] = ["raise", "lower", "clearance", "review_stock", "review_cost", "review_tax", "review_market", "review_cooldown", "review_locked", "review_promotion", "missing_cost"];
const NEEDS_REVIEW_STATUSES: SuggestionStatus[] = ["review_stock", "review_cost", "review_tax", "review_market", "review_cooldown", "review_locked", "review_promotion"];
const EXCLUDED_STATUSES: SuggestionStatus[] = ["fixed_price", "unsaleable"];

type FilterId = "review" | "raise" | "reduce" | "needs_review" | "missing_cost" | "excluded" | "all";

const FILTERS: { id: FilterId; label: string }[] = [
  { id: "review", label: "To review" },
  { id: "raise", label: "Below target" },
  { id: "reduce", label: "Price cuts" },
  { id: "needs_review", label: "Needs review" },
  { id: "missing_cost", label: "Missing cost" },
  { id: "excluded", label: "Excluded" },
  { id: "all", label: "All items" },
];

function statusLabel(status: SuggestionStatus) {
  if (status === "raise") return "Below target";
  if (status === "lower") return "Lower price";
  if (status === "clearance") return "Clearance";
  if (status === "review_stock") return "Stock issue";
  if (status === "review_cost") return "Cost review";
  if (status === "review_tax") return "Tax review";
  if (status === "review_market") return "Market review";
  if (status === "review_cooldown") return "Price cooldown";
  if (status === "review_locked") return "Price locked";
  if (status === "review_promotion") return "Promotion review";
  if (status === "fixed_price") return "Fixed price";
  if (status === "missing_cost") return "Missing cost";
  if (status === "unsaleable") return "No shelf price";
  return "On target";
}

function suggestionHint(status: SuggestionStatus) {
  if (status === "lower") return "Lower price";
  if (status === "clearance") return "Clearance";
  if (status === "missing_cost") return "Set cost";
  if (status === "review_stock") return "Fix stock";
  if (status === "review_tax") return "Fix tax";
  if (status === "review_cost") return "Review cost";
  if (status === "review_market") return "Review market";
  if (status === "review_cooldown") return "Cooling down";
  if (status === "review_locked") return "Locked";
  if (status === "review_promotion") return "Review promotion";
  if (status === "fixed_price") return "Fixed price";
  if (status === "unsaleable") return "Set price";
  return "—";
}

function blockedActionText(product: PriceSuggestionProduct, storeTimezone: string) {
  if (product.status === "review_market") return "Review market first";
  if (product.status === "review_stock") return "Fix stock first";
  if (product.status === "review_locked") return "Price lock active";
  if (product.status === "review_promotion") return "Review promotion first";
  if (product.status === "review_cooldown") {
    const until = product.cooldownUntil ? Date.parse(product.cooldownUntil) : Number.NaN;
    return Number.isFinite(until)
      ? `Cooling down until ${formatStoreEpoch(until, storeTimezone)}`
      : "Price change cooldown active";
  }
  return "Review before changing price";
}

function matchesFilter(product: PriceSuggestionProduct, filter: FilterId) {
  if (filter === "all") return true;
  if (filter === "raise") return product.status === "raise";
  if (filter === "reduce") return product.status === "lower" || product.status === "clearance";
  if (filter === "needs_review") return NEEDS_REVIEW_STATUSES.includes(product.status);
  if (filter === "missing_cost") return product.status === "missing_cost";
  if (filter === "excluded") return EXCLUDED_STATUSES.includes(product.status);
  return REVIEW_STATUSES.includes(product.status);
}

function bulkEditHref(product: PriceSuggestionProduct, marginTarget: number) {
  const search = encodeURIComponent(product.sku || product.name);
  const canEdit = product.status === "raise" || product.status === "lower" || product.status === "clearance";
  const suggestion = canEdit && product.suggestedListPrice != null
    ? `&productId=${product.id}&suggestedPrice=${product.suggestedListPrice}&expectedPrice=${product.currentListPrice}&marginTarget=${marginTarget}${product.suggestionId ? `&suggestionId=${encodeURIComponent(product.suggestionId)}` : ""}`
    : "";
  return `/stock/bulk-price-edit?search=${search}${suggestion}`;
}

function csvCell(value: string | number | null) {
  const text = value == null ? "" : String(value);
  return `"${text.replaceAll('"', '""')}"`;
}

function costSourceLabel(source: string | null | undefined) {
  if (!source) return "Unavailable";
  const labels: Record<string, string> = {
    "product_cost.landed_cost": "Landed cost from purchase history",
    "product_cost.average_cost": "Average cost",
    "product_cost.cost": "Product cost",
    "product.cost": "Catalogue cost",
    cost_percentage: "Cost percentage rule (not supported for margin pricing)",
    missing: "Missing",
  };
  return labels[source] ?? source;
}

function downloadSuggestions(products: PriceSuggestionProduct[]) {
  const headers = ["Product", "SKU", "Status", "Unit cost (AUD)", "Cost source", "Current shelf incl tax (AUD)", "Suggested shelf incl tax (AUD)", "Current net margin", "Suggested net margin", "Sold units (28d)", "On hand", "Reason", "Reason codes", "Current net", "Current tax", "Suggested net", "Suggested tax", "Suggestion ID"];
  const rows = products.map((product) => [
    product.name,
    product.sku,
    statusLabel(product.status),
    product.cost == null ? "" : product.cost.toFixed(2),
    product.costSource ?? "",
    product.currentPrice == null ? "" : product.currentPrice.toFixed(2),
    product.suggestedPrice == null ? "" : product.suggestedPrice.toFixed(2),
    product.currentMargin == null ? "" : `${(product.currentMargin * 100).toFixed(1)}%`,
    product.suggestedMargin == null ? "" : `${(product.suggestedMargin * 100).toFixed(1)}%`,
    product.soldUnits,
    product.onHand,
    product.reason,
    (product.reasonCodes ?? []).join("|"),
    product.currentNetPrice ?? null, product.currentGst ?? null, product.suggestedNetPrice ?? null, product.suggestedGst ?? null,
    product.suggestionId ?? "",
  ]);
  const csv = [headers, ...rows].map((row) => row.map((value) => csvCell(value)).join(",")).join("\r\n");
  const blob = new Blob([`\uFEFF${csv}\r\n`], { type: "text/csv;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = `orithos-price-suggestions-${new Date().toISOString().slice(0, 10)}.csv`;
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  URL.revokeObjectURL(url);
}

function percent(value: number | null | undefined) {
  return value == null ? "—" : `${(value * 100).toFixed(1)}%`;
}

function priceChange(value: number) {
  if (!Number.isFinite(value)) return "—";
  if (value === 0) return money.format(0);
  return `${value > 0 ? "+" : "−"}${money.format(Math.abs(value))}`;
}

async function loadQueueHealth(marginTarget: number, search: string): Promise<
  { ok: true; value: PriceSuggestionMetrics } | { ok: false; message: string }
> {
  try {
    return { ok: true, value: await getPriceSuggestionMetrics(marginTarget, search) };
  } catch (cause) {
    return { ok: false, message: cause instanceof Error ? cause.message : "Could not load queue health." };
  }
}

function QueueMetric({ label, value }: { label: string; value: string }) {
  return (
    <div className="bg-[var(--oh-surface-elevated)] px-3 py-2.5">
      <dt className="text-[11px] font-medium text-[var(--oh-muted)]">{label}</dt>
      <dd className="mt-0.5 text-lg font-semibold tabular-nums text-[var(--oh-text)]">{value}</dd>
    </div>
  );
}

function EmptyState({ title, children, action }: { title: string; children: ReactNode; action?: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-2 px-6 py-14 text-center">
      <span className="grid size-10 place-items-center rounded-full bg-[var(--oh-orange-light)] text-[var(--oh-orange-dark)]">
        <Sparkles size={18} aria-hidden="true" />
      </span>
      <h2 className="mt-1 text-[15px] font-semibold text-[var(--oh-text)]">{title}</h2>
      <p className="max-w-md text-sm leading-6 text-[var(--oh-muted)]">{children}</p>
      {action}
    </div>
  );
}

const LOCK_EXPIRY_OPTIONS = [
  { value: "none", label: "No expiry" },
  { value: "7", label: "In 7 days" },
  { value: "30", label: "In 30 days" },
  { value: "90", label: "In 90 days" },
] as const;

type LockExpiry = (typeof LOCK_EXPIRY_OPTIONS)[number]["value"];

function isLockExpired(lock: ProductPriceLock) {
  if (!lock.locked || !lock.lockedUntil) return false;
  const expiresAt = Date.parse(lock.lockedUntil);
  return Number.isFinite(expiresAt) && expiresAt <= Date.now();
}

function PriceLockControl({
  productId,
  storeTimezone,
  onChanged,
}: {
  productId: number;
  storeTimezone: string;
  onChanged: () => void;
}) {
  const [lock, setLock] = useState<ProductPriceLock | null>(null);
  const [lockExpired, setLockExpired] = useState(false);
  const [loading, setLoading] = useState(true);
  const [reloadToken, setReloadToken] = useState(0);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [editing, setEditing] = useState(false);
  const [reason, setReason] = useState("");
  const [expiry, setExpiry] = useState<LockExpiry>("none");

  useEffect(() => {
    let cancelled = false;
    void getProductPriceLock(productId)
      .then((value) => {
        if (!cancelled) {
          setLock(value);
          setLockExpired(isLockExpired(value));
        }
      })
      .catch((cause) => {
        if (!cancelled) setLoadError(cause instanceof Error ? cause.message : "Could not load the price lock.");
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [productId, reloadToken]);

  const expiryTime = lock?.lockedUntil ? Date.parse(lock.lockedUntil) : Number.NaN;
  const expired = lockExpired;
  const active = lock?.locked === true && !expired;

  async function saveLock() {
    setBusy(true);
    setActionError(null);
    setNotice(null);
    const days = expiry === "none" ? 0 : Number(expiry);
    try {
      const updated = await setProductPriceLock(productId, {
        locked: true,
        reason: reason.trim() ? reason.trim() : null,
        lockedUntil: days > 0 ? new Date(Date.now() + days * 86_400_000).toISOString() : null,
      });
      setLock(updated);
      setLockExpired(isLockExpired(updated));
      setEditing(false);
      setReason("");
      setNotice("Price lock saved. Suggestions refreshed.");
      onChanged();
    } catch (cause) {
      setActionError(cause instanceof Error ? cause.message : "Could not save the price lock.");
    } finally {
      setBusy(false);
    }
  }

  async function unlock() {
    setBusy(true);
    setActionError(null);
    setNotice(null);
    try {
      const updated = await unlockProductPriceLock(productId);
      setLock(updated);
      setLockExpired(isLockExpired(updated));
      setEditing(false);
      setNotice("Price lock cleared. Suggestions refreshed.");
      onChanged();
    } catch (cause) {
      setActionError(cause instanceof Error ? cause.message : "Could not clear the price lock.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <section aria-label="Automatic price change lock" className="mt-3 border-t border-[var(--oh-border)] pt-3">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="min-w-0">
          <p className="flex items-center gap-1.5 text-xs font-semibold text-[var(--oh-text-secondary)]">
            <Lock size={13} aria-hidden="true" />
            Automatic price changes
          </p>
          {loading ? (
            <p role="status" className="mt-1 inline-flex items-center gap-1.5 text-xs text-[var(--oh-muted)]">
              <LoaderCircle size={13} className="animate-spin" aria-hidden="true" />
              Checking lock status…
            </p>
          ) : loadError ? (
            <p role="alert" className="mt-1 flex flex-wrap items-center gap-2 text-xs text-[var(--oh-tile-red-text)]">
              <span>{loadError}</span>
              <button
                type="button"
                onClick={() => {
                  setLoading(true);
                  setLoadError(null);
                  setReloadToken((value) => value + 1);
                }}
                className="inline-flex min-h-9 items-center rounded-md border border-[var(--oh-tile-red-border)] px-2.5 font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
              >
                Retry
              </button>
            </p>
          ) : active ? (
            <p className="mt-1 text-xs leading-5 text-[var(--oh-text-secondary)]">
              Locked{lock?.reason ? `: ${lock.reason}` : " with no reason recorded"}
              {" · "}
              {lock?.lockedUntil && Number.isFinite(expiryTime)
                ? `until ${formatStoreEpoch(expiryTime, storeTimezone)}`
                : "no expiry"}
              . AI price changes are paused; direct ledger edits are not blocked.
            </p>
          ) : expired ? (
            <p className="mt-1 text-xs leading-5 text-[var(--oh-text-secondary)]">
              The lock expired {Number.isFinite(expiryTime) ? formatStoreEpoch(expiryTime, storeTimezone) : ""} and no longer blocks suggestions.
            </p>
          ) : (
            <p className="mt-1 text-xs leading-5 text-[var(--oh-muted)]">
              Not locked. A lock pauses AI price changes for this product in this outlet.
            </p>
          )}
        </div>
        {!loading && !loadError && (active || expired) ? (
          <button
            type="button"
            onClick={() => void unlock()}
            disabled={busy}
            className="inline-flex min-h-11 items-center gap-1.5 rounded-lg border border-[var(--oh-border)] px-3 text-xs font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-60"
          >
            {busy ? <LoaderCircle size={13} className="animate-spin" aria-hidden="true" /> : <LockOpen size={13} aria-hidden="true" />}
            {expired ? "Clear expired lock" : "Unlock"}
          </button>
        ) : !loading && !loadError && lock && !editing ? (
          <button
            type="button"
            onClick={() => { setEditing(true); setActionError(null); setNotice(null); }}
            disabled={busy}
            className="inline-flex min-h-11 items-center gap-1.5 rounded-lg border border-[var(--oh-border)] px-3 text-xs font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-60"
          >
            {busy ? <LoaderCircle size={13} className="animate-spin" aria-hidden="true" /> : <Lock size={13} aria-hidden="true" />}
            Lock price
          </button>
        ) : null}
      </div>

      {notice ? (
        <p role="status" className="mt-2 text-xs font-medium text-[var(--oh-text-secondary)]">{notice}</p>
      ) : null}
      {actionError ? (
        <p role="alert" className="mt-2 text-xs text-[var(--oh-tile-red-text)]">{actionError}</p>
      ) : null}

      {editing && !active && !expired && lock ? (
        <div className="mt-3 grid gap-3 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-3 sm:grid-cols-[minmax(0,1fr)_170px_auto] sm:items-end">
          <label className="block text-xs font-medium text-[var(--oh-text-secondary)]">
            Reason (optional)
            <input
              value={reason}
              maxLength={500}
              onChange={(event) => setReason(event.target.value)}
              placeholder="e.g. Supplier promotion until Friday"
              className="mt-1 h-11 w-full rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm text-[var(--oh-text)] outline-none placeholder:text-[var(--oh-placeholder)] focus:border-[var(--oh-primary)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
            />
          </label>
          <label className="block text-xs font-medium text-[var(--oh-text-secondary)]">
            Lock until
            <select
              value={expiry}
              onChange={(event) => setExpiry(event.target.value as LockExpiry)}
              className="mt-1 h-11 w-full rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-2 text-sm text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
            >
              {LOCK_EXPIRY_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>{option.label}</option>
              ))}
            </select>
          </label>
          <div className="flex flex-wrap items-center gap-2 sm:justify-end">
            <button
              type="button"
              onClick={() => void saveLock()}
              disabled={busy}
              className="inline-flex min-h-11 items-center gap-1.5 rounded-lg bg-[var(--oh-primary)] px-3 text-xs font-semibold text-white transition-colors hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-60"
            >
              {busy ? <LoaderCircle size={13} className="animate-spin" aria-hidden="true" /> : null}
              Save lock
            </button>
            <button
              type="button"
              onClick={() => { setEditing(false); setActionError(null); }}
              disabled={busy}
              className="inline-flex min-h-11 items-center rounded-lg border border-[var(--oh-border)] px-3 text-xs font-semibold text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface-elevated)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60"
            >
              Cancel
            </button>
          </div>
        </div>
      ) : null}
    </section>
  );
}

function SuggestionDetail({
  product,
  anchorId,
  storeTimezone,
  sources,
  onChanged,
}: {
  product: PriceSuggestionProduct;
  anchorId: string;
  storeTimezone: string;
  sources: CompetitorSource[];
  onChanged: () => void;
}) {
  return (
    <div
      id={anchorId}
      className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 pb-4 pt-3"
    >
      <p className="text-sm leading-6 text-[var(--oh-text-secondary)]">{product.reason}</p>
      <p className="mt-1 flex flex-wrap gap-x-3 gap-y-1 text-xs text-[var(--oh-muted)]">
        <span>Cost source: <span className="font-medium text-[var(--oh-text-secondary)]">{costSourceLabel(product.costSource)}</span></span>
        {product.reasonCodes?.length ? <span>Reason codes: {product.reasonCodes.join(", ")}</span> : null}
        {product.costBasis ? <span>Cost basis: {product.costBasis}</span> : null}
        {product.costObservedAt ? <span>Cost observed: {product.costObservedAt.slice(0, 10)}</span> : null}
        {product.costSampleUnits != null ? <span>Sample: {product.costSampleUnits} units</span> : null}
        {product.suggestionId ? <span title={product.inputsHash}>Suggestion: {product.suggestionId.slice(0, 18)}…</span> : null}
      </p>
      <PriceLockControl key={`${product.id}-lock`} productId={product.id} storeTimezone={storeTimezone} onChanged={onChanged} />
      <CompetitorPriceEditor
        productId={product.id}
        productName={product.name}
        productSku={product.sku}
        productVolumeMl={product.volumeMl}
        productVintage={product.vintage}
        productAbv={product.abv}
        storeTimezone={storeTimezone}
        sources={sources}
        observations={product.competitorPrices}
        onChanged={onChanged}
      />
    </div>
  );
}

export function OdooPriceSuggestionsPage() {
  const { user } = useAuth();
  const canOpenCompetitorPrices = Boolean(user?.isAdmin);
  const [data, setData] = useState<PriceSuggestionData | null>(null);
  const [marginTarget, setMarginTarget] = useState(0.3);
  const [competitorSources, setCompetitorSources] = useState<CompetitorSource[]>([]);
  const nextOffset = useRef<number | null>(0);
  const requestBusy = useRef(false);
  const failedAppend = useRef(false);
  const scrollRoot = useRef<HTMLElement>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const searchParams = useSearchParams();
  const initialQuery = searchParams?.get("q") ?? "";
  const [query, setQuery] = useState(initialQuery);
  const [serverSearch, setServerSearch] = useState(initialQuery);
  const [filter, setFilter] = useState<FilterId>(initialQuery ? "all" : "review");
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [lastLoadedAt, setLastLoadedAt] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [requestId, setRequestId] = useState<string | null>(null);
  const [needsConnection, setNeedsConnection] = useState(false);
  const [expandedId, setExpandedId] = useState<number | null>(null);
  const [storeTimezone, setStoreTimezone] = useState("Australia/Melbourne");
  const [outcomeReport, setOutcomeReport] = useState<PriceSuggestionOutcomeReport | null>(null);
  const [metrics, setMetrics] = useState<PriceSuggestionMetrics | null>(null);
  const [metricsLoading, setMetricsLoading] = useState(false);
  const [metricsError, setMetricsError] = useState<string | null>(null);
  const [pendingEvidenceIds, setPendingEvidenceIds] = useState<Set<number>>(() => new Set());
  const requestRevision = useRef(0);
  const metricsRevision = useRef(0);

  const load = useCallback(async (refresh = false, append = false) => {
    if (append && (requestBusy.current || nextOffset.current === null)) return;
    requestBusy.current = true;
    const offset = append ? nextOffset.current! : 0;
    if (!append) {
      nextOffset.current = 0;
      metricsRevision.current += 1;
      setLoadingMore(false);
      setMetrics(null);
      setMetricsError(null);
      setMetricsLoading(false);
      setPendingEvidenceIds(new Set());
      scrollRoot.current?.scrollTo({ top: 0 });
    }
    const revision = ++requestRevision.current;
    if (refresh) setRefreshing(true);
    if (append) setLoadingMore(true);
    else if (!refresh) setLoading(true);
    setError(null);
    setRequestId(null);
    try {
      const correlationId = crypto.randomUUID();
      setRequestId(correlationId);
      const payload = await fetchPriceSuggestionCore(marginTarget, offset, serverSearch);
      if (revision !== requestRevision.current) return;
      setNeedsConnection(false);
      if (payload.nextOffset != null && payload.nextOffset <= offset) throw new Error("Suggestions did not advance. Retry to continue.");
      nextOffset.current = payload.nextOffset ?? null;
      setData((previous) => append && previous ? { ...payload, products: [...previous.products, ...payload.products.filter(row => !previous.products.some(item => item.id === row.id))] } : payload);
      const evidenceIds = payload.products.map((product) => Number(product.id));
      if (evidenceIds.length > 0) setPendingEvidenceIds(new Set(evidenceIds));
      void loadStoreCompanyProfile().then((profile) => {
        if (revision !== requestRevision.current) return;
        if (profile.timezone) setStoreTimezone(profile.timezone);
      }).catch(() => undefined);
      setLastLoadedAt(payload.generatedAt ? Date.parse(payload.generatedAt) : Date.now());
      // The review queue is usable now. Competitor evidence is display-only
      // enrichment and must not keep the first paint behind a spinner.
      setLoading(false);
      setLoadingMore(false);
      setRefreshing(false);
      if (evidenceIds.length > 0) {
        try {
          const evidence = await fetchPriceSuggestionEvidence(evidenceIds);
          if (revision !== requestRevision.current) return;
          setData((previous) => previous ? applyPriceSuggestionEvidence(previous, evidence) : previous);
        } catch {
          // Leave the review areas empty rather than making the suggestions unavailable.
        }
      }
    } catch (cause) {
      if (revision !== requestRevision.current) return;
      failedAppend.current = append;
      if (cause && typeof cause === "object" && "needsConnection" in cause && cause.needsConnection) setNeedsConnection(true);
      setError(cause instanceof Error ? cause.message : "Could not load price suggestions.");
    } finally {
      if (revision === requestRevision.current) {
        requestBusy.current = false;
        setLoading(false);
        setLoadingMore(false);
        setRefreshing(false);
        setPendingEvidenceIds(new Set());
      }
    }
  }, [marginTarget, serverSearch]);

  const loadMetrics = useCallback(async () => {
    const revision = ++metricsRevision.current;
    setMetricsLoading(true);
    setMetricsError(null);
    const result = await loadQueueHealth(marginTarget, serverSearch);
    if (revision !== metricsRevision.current) return;
    if (result.ok) {
      setMetrics(result.value);
      setMetricsError(null);
    } else {
      setMetrics(null);
      setMetricsError(result.message);
    }
    setMetricsLoading(false);
  }, [marginTarget, serverSearch]);

  useEffect(() => {
    setData(null);
    void load(false);
    return () => {
      requestRevision.current += 1;
      metricsRevision.current += 1;
      requestBusy.current = false;
    };
  }, [load]);

  useEffect(() => { void getCompetitorSources().then(setCompetitorSources).catch(() => setCompetitorSources([])); }, []);

  useEffect(() => {
    let active = true;
    void getPriceSuggestionOutcomes(30, 10)
      .then((report) => { if (active) setOutcomeReport(report); })
      .catch(() => undefined);
    return () => { active = false; };
  }, [lastLoadedAt]);

  const counts = useMemo(() => {
    const products = data?.products ?? [];
    const count = (statuses: SuggestionStatus[]) => products.filter((product) => statuses.includes(product.status)).length;
    return {
      review: count(REVIEW_STATUSES),
      raise: count(["raise"]),
      reduce: count(["lower", "clearance"]),
      adjustments: count(["raise", "lower", "clearance"]),
      needs_review: count(NEEDS_REVIEW_STATUSES),
      missing_cost: count(["missing_cost"]),
      excluded: count(EXCLUDED_STATUSES),
      all: products.length,
    };
  }, [data]);

  const raiseItems = useMemo(
    () => (data?.products ?? []).filter((product) => product.status === "raise"),
    [data],
  );

  const potentialGrossProfitGap = useMemo(
    () => raiseItems.reduce((sum, product) => sum + suggestionGrossProfitGap(product), 0),
    [raiseItems],
  );

  const visibleItems = useMemo(() => {
    const normalizedQuery = query.trim().toLowerCase();
    return (data?.products ?? [])
      .filter((product) => matchesFilter(product, filter))
      .filter((product) => {
        if (!normalizedQuery) return true;
        return product.name.toLowerCase().includes(normalizedQuery) || product.sku.toLowerCase().includes(normalizedQuery);
      })
      .slice()
      .sort((a, b) => {
        const impact = suggestionGrossProfitGap(b) - suggestionGrossProfitGap(a);
        if (impact !== 0) return impact;
        const volume = (b.soldUnits ?? -1) - (a.soldUnits ?? -1);
        if (volume !== 0) return volume;
        return friendlyProductName(a.name).localeCompare(friendlyProductName(b.name), "en-AU", { numeric: true, sensitivity: "base" });
      });
  }, [data, filter, query]);

  function trackSuggestion(product: PriceSuggestionProduct, eventType: "VIEW" | "OPEN_PRODUCT" | "OPEN_BULK_EDIT") {
    if (!data) return;
    void logPriceSuggestionInteraction({
      productId: product.id,
      eventType,
      currentPrice: product.currentPrice,
      suggestedPrice: product.suggestedPrice,
      marginTarget: data.marginTarget,
      pageGeneratedAt: data.generatedAt,
      suggestionId: product.suggestionId ?? null,
      engineVersion: data.engineVersion ?? null,
    }).catch(() => undefined);
  }

  function toggleSuggestion(product: PriceSuggestionProduct) {
    const closing = expandedId === product.id;
    setExpandedId(closing ? null : product.id);
    if (!closing) trackSuggestion(product, "VIEW");
  }

  if (loading && !data) {
    return (
      <div className="flex h-full flex-col overflow-hidden bg-[var(--oh-surface)]">
        <div className="shrink-0 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-4 md:px-6">
          <div className="h-6 w-48 animate-pulse rounded bg-[var(--oh-border)]" />
          <div className="mt-2 h-4 w-96 max-w-full animate-pulse rounded bg-[var(--oh-border)]" />
        </div>
        <div className="mx-auto flex w-full max-w-6xl flex-col gap-4 p-4 md:p-6">
          <div className="h-16 animate-pulse rounded-xl bg-[var(--oh-border)]" />
          <div className="h-72 animate-pulse rounded-xl bg-[var(--oh-border)]" />
        </div>
      </div>
    );
  }

  if (needsConnection && !data) {
    return (
      <div className="flex h-full items-center justify-center bg-[var(--oh-surface)] px-4 py-10">
        <div className="max-w-md rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-6 shadow-[var(--oh-shadow-card)]">
          <h1 className="text-lg font-semibold text-[var(--oh-text)]">Connect Orithos to review price suggestions</h1>
          <p className="mt-1 text-sm leading-6 text-[var(--oh-muted)]">Suggestions use this store&apos;s Orithos costs and shelf prices. Nothing is written from this page.</p>
          <Link href="/settings/integrations" className="mt-4 inline-flex min-h-11 items-center rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
            Open Integrations
          </Link>
        </div>
      </div>
    );
  }

  return (
    <div className="flex h-full min-h-0 flex-col overflow-hidden bg-[var(--oh-surface)] font-sans">
      <header className="shrink-0 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
        <div className="mx-auto flex w-full max-w-6xl flex-col gap-3 px-4 py-4 md:flex-row md:items-start md:justify-between md:px-6">
          <div className="min-w-0">
            <h1 className="oh-type-title text-[var(--oh-text)]">Price suggestions</h1>
            <p className="mt-1 max-w-2xl text-sm leading-5 text-[var(--oh-muted)]">
              Read-only price review from shelf price, cost, tax and 28-day sales. Apply changes in Bulk price edit.
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            {canOpenCompetitorPrices ? (
              <Link
                href="/stock/competitor-prices"
                className="inline-flex min-h-11 w-full items-center justify-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-semibold text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] sm:w-auto"
              >
                Competitor prices
                <ArrowUpRight size={15} aria-hidden="true" />
              </Link>
            ) : null}
            <label className="inline-flex h-11 items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-2.5 text-xs font-medium text-[var(--oh-muted)]">
              Target margin
              <select
                value={String(marginTarget)}
                onChange={(event) => setMarginTarget(Number(event.target.value))}
                className="rounded bg-transparent text-sm font-semibold text-[var(--oh-text)] outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
              >
                {MARGIN_OPTIONS.map((value) => (
                  <option key={value} value={value}>{(value * 100).toFixed(0)}%</option>
                ))}
              </select>
            </label>
            <button
              type="button"
              onClick={() => void load(true)}
              disabled={refreshing}
              aria-label="Refresh price suggestions"
              title="Refresh price suggestions"
              className="grid size-11 place-items-center rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60"
            >
              {refreshing ? <LoaderCircle size={16} className="animate-spin" /> : <RefreshCw size={16} />}
            </button>
            <Link
              href="/stock/bulk-price-edit"
              className="inline-flex min-h-11 w-full items-center justify-center gap-2 rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white transition-colors hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] sm:w-auto"
            >
              Bulk price edit
              <ArrowUpRight size={15} aria-hidden="true" />
            </Link>
          </div>
        </div>
      </header>

      <main ref={scrollRoot} data-testid="price-suggestions-scroll" className="min-h-0 flex-1 overflow-y-auto pb-[calc(6rem+env(safe-area-inset-bottom))]">
        <div className="mx-auto flex w-full max-w-6xl flex-col gap-4 px-4 py-4 md:px-6">
          <section
            aria-label="Review summary"
            className="flex flex-col gap-2 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3 shadow-[var(--oh-shadow-card)] xl:flex-row xl:items-center xl:justify-between"
          >
            <p className="text-sm leading-6 text-[var(--oh-text-secondary)]">
              {counts.adjustments > 0 ? (
                <>
                  <span className="font-semibold tabular-nums text-[var(--oh-text)]">{whole.format(counts.adjustments)}</span>{" "}
                  {counts.adjustments === 1 ? "product has" : "products have"} a bounded price change at the{" "}
                  <span className="font-semibold text-[var(--oh-text)]">{(marginTarget * 100).toFixed(0)}%</span> target
                  {counts.raise > 0 && potentialGrossProfitGap > 0 ? (
                    <>
                      {" · "}
                      <span
                        className="font-semibold tabular-nums text-[var(--oh-orange-dark)]"
                        title={`${money.format(potentialGrossProfitGap)} if the last 28 days of units had sold at the suggested prices, with unchanged cost. Illustrative only; not a forecast.`}
                      >
                        {potentialGrossProfitGap >= 1000 ? moneyRound.format(potentialGrossProfitGap) : money.format(potentialGrossProfitGap)}
                      </span>{" "}
                      illustrative raise gross-profit gap at 28-day volume
                    </>
                  ) : null}
                </>
              ) : (
                <>No actionable price changes in the {whole.format(data?.products.length ?? 0)} products loaded so far.</>
              )}
            </p>
            <p className="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-[var(--oh-muted)]">
              {lastLoadedAt !== null && <span>Updated {formatStoreEpoch(lastLoadedAt, storeTimezone)}</span>}
              <span className="hidden h-3 w-px bg-[var(--oh-border-strong)] sm:block" aria-hidden="true" />
              <span>
                <span className="font-semibold tabular-nums text-[var(--oh-text-secondary)]">{whole.format(data?.products.length ?? 0)}</span>
                {data ? <> of {whole.format(data.total)} products</> : null} · 28-day sales order
              </span>
            </p>
          </section>

          <section
            aria-label="Price review health"
            aria-busy={metricsLoading}
            className="overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]"
          >
            <div className="flex flex-wrap items-start justify-between gap-2 px-4 py-3">
              <div className="min-w-0">
                <h2 className="flex items-center gap-2 text-sm font-semibold text-[var(--oh-text)]">
                  Queue health
                  {metricsLoading ? <LoaderCircle size={14} className="animate-spin text-[var(--oh-muted)]" aria-label="Refreshing queue health" /> : null}
                </h2>
                <p className="mt-0.5 text-xs leading-5 text-[var(--oh-muted)]">
                  Calculated on request across the whole queue for this margin target and catalogue search, not just the loaded rows.
                </p>
              </div>
              {metrics ? (
                <p className="text-xs text-[var(--oh-muted)]">
                  {metrics.engineVersion}
                  {Number.isFinite(Date.parse(metrics.generatedAt))
                    ? ` · generated ${formatStoreEpoch(Date.parse(metrics.generatedAt), storeTimezone)}`
                    : ""}
                </p>
              ) : null}
            </div>
            {metricsError ? (
              <div role="alert" className="flex flex-wrap items-center justify-between gap-3 border-t border-[var(--oh-tile-red-border)] bg-[var(--oh-tile-red-bg)] px-4 py-3 text-xs text-[var(--oh-tile-red-text)]">
                <span className="flex min-w-0 items-start gap-2">
                  <AlertCircle size={15} className="mt-0.5 shrink-0" aria-hidden="true" />
                  <span>Queue health unavailable: {metricsError}. Price suggestions remain available.</span>
                </span>
                <button
                  type="button"
                  onClick={() => void loadMetrics()}
                  disabled={metricsLoading}
                  className="inline-flex min-h-11 items-center gap-1.5 rounded-lg border border-[var(--oh-tile-red-border)] bg-[var(--oh-surface-elevated)] px-3 font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60"
                >
                  {metricsLoading ? <LoaderCircle size={13} className="animate-spin" aria-hidden="true" /> : <RefreshCw size={13} aria-hidden="true" />}
                  Retry queue health
                </button>
              </div>
            ) : metrics ? (
              <>
                <dl className="grid grid-cols-2 gap-px border-t border-[var(--oh-border)] bg-[var(--oh-border)] sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-6">
                  <QueueMetric label="Total products" value={whole.format(metrics.total)} />
                  <QueueMetric label="Ready to apply" value={whole.format(metrics.actionable)} />
                  <QueueMetric label="On target" value={whole.format(metrics.onTarget)} />
                  <QueueMetric label="Needs review" value={whole.format(metrics.needsReview)} />
                  <QueueMetric label="Excluded" value={whole.format(metrics.excluded)} />
                  <QueueMetric
                    label="Market coverage"
                    value={metrics.marketCoveragePct == null ? "—" : `${metrics.marketCoveragePct.toFixed(1)}%`}
                  />
                  <QueueMetric label="Market checked" value={whole.format(metrics.marketEvaluated)} />
                  <QueueMetric label="Cost evidence holds" value={whole.format(metrics.costEvidenceReviews)} />
                  <QueueMetric label="Cooldown holds" value={whole.format(metrics.cooldownHits)} />
                  <QueueMetric label="Manual locks" value={whole.format(metrics.lockHits)} />
                  <QueueMetric label="Promotion holds" value={whole.format(metrics.promotionReviews)} />
                  <QueueMetric label="Step-limit holds" value={whole.format(metrics.maxStepReviews)} />
                </dl>
                <p className="border-t border-[var(--oh-border)] px-4 py-2.5 text-xs leading-5 text-[var(--oh-muted)]">
                  Market coverage is verified market references divided by rows evaluated by the market guard
                  ({whole.format(metrics.marketVerified)} of {whole.format(metrics.marketEvaluated)}), and stays empty until
                  a row reaches that guard. Review flags can overlap.
                </p>
              </>
            ) : metricsLoading ? (
              <p role="status" className="flex items-center gap-2 border-t border-[var(--oh-border)] px-4 py-3 text-xs text-[var(--oh-muted)]">
                <LoaderCircle size={14} className="animate-spin" aria-hidden="true" />
                Loading queue health…
              </p>
            ) : (
              <div className="flex flex-wrap items-center justify-between gap-3 border-t border-[var(--oh-border)] px-4 py-3">
                <p className="text-xs leading-5 text-[var(--oh-muted)]">
                  Queue-wide guard statistics are calculated only when requested, so they never delay your price suggestions.
                </p>
                <button
                  type="button"
                  onClick={() => void loadMetrics()}
                  disabled={metricsLoading}
                  className="inline-flex min-h-11 items-center gap-1.5 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-xs font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60"
                >
                  <RefreshCw size={13} aria-hidden="true" />
                  Load queue health
                </button>
              </div>
            )}
          </section>

          {error && (
            <div role="alert" className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[var(--oh-tile-red-border)] bg-[var(--oh-tile-red-bg)] px-4 py-3 text-sm text-[var(--oh-tile-red-text)]">
              <span className="flex min-w-0 items-start gap-2">
                <AlertCircle size={17} className="mt-0.5 shrink-0" />
                <span>
                  {error}
                  {requestId ? <span className="mt-1 block break-all font-mono text-xs opacity-80">Request ID: {requestId}</span> : null}
                </span>
              </span>
              <button type="button" onClick={() => void load(true, failedAppend.current)} disabled={refreshing || loadingMore} className="inline-flex min-h-11 items-center gap-1.5 rounded-lg border border-[var(--oh-tile-red-border)] bg-[var(--oh-surface-elevated)] px-3 font-semibold disabled:cursor-wait disabled:opacity-60">
                {refreshing ? <LoaderCircle size={14} className="animate-spin" /> : <RefreshCw size={14} />} Retry
              </button>
            </div>
          )}

          <section aria-busy={refreshing} className="overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]">
            <div className="flex flex-col gap-3 border-b border-[var(--oh-border)] px-3 py-3 xl:flex-row xl:items-center xl:justify-between">
              <div role="group" aria-label="Filter price suggestions" className="-mx-1 flex min-w-0 gap-1 overflow-x-auto px-1 pb-1 xl:mx-0 xl:flex-1 xl:flex-wrap xl:overflow-visible xl:px-0 xl:pb-0">
                {FILTERS.map((option) => {
                  const active = filter === option.id;
                  const count = counts[option.id];
                  return (
                    <button
                      key={option.id}
                      type="button"
                      aria-pressed={active}
                      onClick={() => setFilter(option.id)}
                      disabled={count === 0 && option.id !== "review"}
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
              <div className="flex shrink-0 items-center gap-2">
                <label className="relative min-w-0 flex-1 xl:w-56 xl:flex-none">
                  <span className="sr-only">Search products or SKU</span>
                  <Search size={15} aria-hidden="true" className="pointer-events-none absolute left-2.5 top-1/2 -translate-y-1/2 text-[var(--oh-muted)]" />
                  <input
                    value={query}
                    onChange={(event) => {
                      const next = event.target.value;
                      setQuery(next);
                      if (!next.trim() && serverSearch) setServerSearch("");
                    }}
                    placeholder="Search product or SKU"
                    className="h-11 w-full rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] pl-8 pr-8 text-sm text-[var(--oh-text)] outline-none placeholder:text-[var(--oh-placeholder)] focus:border-[var(--oh-primary)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
                  />
                  {query && (
                    <button type="button" onClick={() => { setQuery(""); if (serverSearch) setServerSearch(""); }} aria-label="Clear product search" className="absolute right-0 top-1/2 grid h-11 w-11 -translate-y-1/2 place-items-center text-[var(--oh-muted)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)]">
                      <X size={14} aria-hidden="true" />
                    </button>
                  )}
                </label>
                <button
                  type="button"
                  onClick={() => downloadSuggestions(visibleItems)}
                  disabled={visibleItems.length === 0}
                  className="inline-flex min-h-11 items-center gap-1.5 rounded-lg border border-[var(--oh-border)] px-3 text-xs font-semibold text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50"
                >
                  <Download size={14} aria-hidden="true" />
                  <span className="hidden sm:inline">Export</span>
                </button>
              </div>
            </div>

            {serverSearch && (
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-2 text-xs text-[var(--oh-muted)]">
                <span className="inline-flex items-center gap-1.5">
                  <Search size={13} aria-hidden="true" />
                  Catalogue search: <span className="font-semibold text-[var(--oh-text)]">“{serverSearch}”</span>
                </span>
                <button
                  type="button"
                  onClick={() => { setServerSearch(""); setQuery(""); }}
                  className="inline-flex min-h-8 items-center gap-1 rounded-md px-2 font-semibold text-[var(--oh-primary)] hover:bg-[var(--oh-orange-light)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                >
                  Clear · show all products
                </button>
              </div>
            )}

            {visibleItems.length === 0 ? (
              <EmptyState
                title={
                  data?.products.length === 0
                    ? "No active products found"
                    : query
                      ? "No match in the loaded products"
                      : filter === "review"
                        ? "No price changes in this batch"
                        : "No items match this view"
                }
                action={
                  <div className="mt-2 flex flex-wrap items-center justify-center gap-2">
                    {filter !== "all" && (
                      <button type="button" onClick={() => setFilter("all")} className="inline-flex min-h-11 items-center rounded-lg border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
                        Show all {counts.all} items
                      </button>
                    )}
                    {data?.nextOffset != null && (
                      <button
                        type="button"
                        onClick={() => void load(false, true)}
                        disabled={loadingMore || pendingEvidenceIds.size > 0}
                        className="inline-flex min-h-11 items-center gap-1.5 rounded-lg bg-[var(--oh-primary)] px-3 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60"
                      >
                        {loadingMore ? <LoaderCircle size={14} className="animate-spin" /> : null}
                        Load more products
                      </button>
                    )}
                  </div>
                }
              >
                {query ? (
                  <>
                    Nothing in the {whole.format(data?.products.length ?? 0)} loaded products matches “{query}”.{" "}
                    <Link href={`/products?q=${encodeURIComponent(query)}`} className="font-semibold text-[var(--oh-primary)] hover:underline">
                      Search the full catalogue
                    </Link>
                    .
                  </>
                ) : filter === "review" ? (
                  <>
                    Showing the top {whole.format(data?.products.length ?? 0)} of {whole.format(data?.total ?? 0)} products by 28-day sales. Load more or change the filter.
                  </>
                ) : (
                  "Adjust the filter or search to see more products."
                )}
              </EmptyState>
            ) : (
              <>
              <div className="hidden overflow-x-auto xl:block">
                <table className="w-full min-w-[840px] table-fixed border-collapse text-sm">
                  <caption className="sr-only">Price suggestions sorted by illustrative gross-profit gap</caption>
                  <thead>
                    <tr className="border-b border-[var(--oh-border)] bg-[var(--oh-surface)] text-left text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--oh-muted)]">
                      <th scope="col" className="px-4 py-2.5 font-semibold">Product</th>
                      <th scope="col" className="w-[88px] px-2 py-2.5 text-right font-semibold">Sold 28d</th>
                      <th scope="col" className="w-[96px] px-2 py-2.5 text-right font-semibold">Cost</th>
                      <th scope="col" className="w-[104px] px-2 py-2.5 text-right font-semibold">Shelf</th>
                      <th scope="col" className="w-[88px] px-2 py-2.5 text-right font-semibold">Margin</th>
                      <th scope="col" className="w-[132px] px-2 py-2.5 text-right font-semibold">Suggested</th>
                      <th scope="col" className="w-[164px] px-4 py-2.5 text-right font-semibold">Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {visibleItems.map((product) => {
                      const expanded = expandedId === product.id;
                      const verified = product.competitorPrices.filter((item) => item.reviewStatus === "VERIFIED").length;
                      const showBadge = product.status !== "raise" && product.status !== "ok";
                      const marketTier = product.market?.tiers.find((tier) => tier.quantity === 1)
                        ?? product.market?.tiers[0] ?? null;
                      const marketGap = marketTier?.gapPct ?? null;
                      return (
                        <Fragment key={product.id}>
                          <tr className={cn("border-b border-[var(--oh-border)] align-middle transition-colors hover:bg-[var(--oh-paper)]", expanded && "bg-[var(--oh-paper)]")}>
                            <td className="min-w-0 px-4 py-2.5">
                              <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
                                <Link
                                  href={`/products/${product.id}/view`}
                                  onClick={() => trackSuggestion(product, "OPEN_PRODUCT")}
                                  title={product.name}
                                  className="min-w-0 truncate text-sm font-semibold text-[var(--oh-text)] hover:text-[var(--oh-primary)] hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                                >
                                  {friendlyProductName(product.name)}
                                </Link>
                                {showBadge && (
                                  <span
                                    className={cn(
                                      "inline-flex shrink-0 items-center rounded border px-1.5 py-0.5 text-[11px] font-semibold",
                                      product.status === "missing_cost"
                                        ? "border-[var(--oh-tile-orange-border)] bg-[var(--oh-tile-orange-bg)] text-[var(--oh-tile-orange-text)]"
                                        : "border-[var(--oh-border)] bg-[var(--oh-surface)] text-[var(--oh-text-secondary)]",
                                    )}
                                  >
                                    {statusLabel(product.status)}
                                  </span>
                                )}
                              </div>
                              <div className="mt-0.5 flex flex-wrap items-center gap-x-2 text-xs text-[var(--oh-muted)]">
                                <span className="truncate">{product.sku || "No SKU"}</span>
                                <span aria-hidden="true">·</span>
                                <span>On hand {number.format(product.onHand)}</span>
                                {pendingEvidenceIds.has(Number(product.id)) && (
                                  <>
                                    <span aria-hidden="true">·</span>
                                    <span>Checking market…</span>
                                  </>
                                )}
                                {verified > 0 && (
                                  <>
                                    <span aria-hidden="true">·</span>
                                    <span className="font-medium text-[var(--oh-text-secondary)]">{verified} competitor ref{verified === 1 ? "" : "s"}</span>
                                  </>
                                )}
                                {marketTier && marketTier.referenceUnitPrice > 0 && marketGap != null && (
                                  <>
                                    <span aria-hidden="true">·</span>
                                    <span
                                      className={cn(
                                        "font-medium",
                                        marketGap > 0.15 ? "text-[var(--oh-tile-orange-text)]"
                                          : marketGap < -0.15 ? "text-green-700" : "text-[var(--oh-text-secondary)]",
                                      )}
                                      title={marketTier.reasons.join(", ")}
                                    >
                                      Market {money.format(marketTier.referenceUnitPrice)}
                                      {" "}{marketGap >= 0 ? "+" : ""}{(marketGap * 100).toFixed(0)}%
                                      {marketTier.sourceCount < 2 ? " (thin)" : ""}
                                    </span>
                                  </>
                                )}
                                {marketTier?.status === "REVIEW_PURCHASE" && (
                                  <>
                                    <span aria-hidden="true">·</span>
                                    <span className="font-semibold text-[var(--oh-tile-orange-text)]">DM below cost</span>
                                  </>
                                )}
                                {marketTier?.onlineBenchmarkUnitPrice != null && marketTier.onlineBenchmarkUnitPrice > 0 && (
                                  <>
                                    <span aria-hidden="true">·</span>
                                    <span
                                      className={cn(
                                        "font-medium",
                                        marketTier.reasons.includes("ONLINE_BELOW_OUR_PRICE_15PCT")
                                          ? "text-[var(--oh-tile-orange-text)]" : "text-[var(--oh-text-secondary)]",
                                      )}
                                      title="Cheapest online-only competitor. Benchmark only; not part of the weighted market price."
                                    >
                                      Online {money.format(marketTier.onlineBenchmarkUnitPrice)}
                                    </span>
                                  </>
                                )}
                              </div>
                            </td>
                            <td className="px-2 py-2.5 text-right text-sm tabular-nums text-[var(--oh-text-secondary)]">
                              {product.soldUnits == null ? <span className="text-[var(--oh-muted)]">—</span> : number.format(product.soldUnits)}
                            </td>
                            <td className="px-2 py-2.5 text-right text-sm tabular-nums text-[var(--oh-text-secondary)]">
                              {product.cost == null ? <span className="text-[var(--oh-muted)]">—</span> : money.format(product.cost)}
                            </td>
                            <td className="px-2 py-2.5 text-right text-sm font-medium tabular-nums text-[var(--oh-text)]">
                              {product.currentPrice == null ? <span className="font-normal text-[var(--oh-muted)]">—</span> : money.format(product.currentPrice)}
                            </td>
                            <td className="px-2 py-2.5 text-right text-sm tabular-nums text-[var(--oh-text-secondary)]">
                              {percent(product.currentMargin)}
                            </td>
                            <td className="px-2 py-2.5 text-right">
                              {product.suggestedPrice == null ? (
                                <span className="text-xs text-[var(--oh-muted)]">{suggestionHint(product.status)}</span>
                              ) : (
                                <span className="flex flex-col items-end">
                                  <span className="text-sm font-semibold tabular-nums text-[var(--oh-text)]">{money.format(product.suggestedPrice)}</span>
                                  <span className="text-xs font-semibold tabular-nums text-[var(--oh-orange-dark)]">
                                    {priceChange(product.suggestedPrice - (product.currentPrice ?? 0))} · {percent(product.suggestedMargin)}
                                  </span>
                                </span>
                              )}
                            </td>
                            <td className="px-4 py-2.5">
                              <div className="flex items-center justify-end gap-1">
                                {canBulkEditPriceSuggestion(product) ? (
                                  <Link
                                    href={bulkEditHref(product, marginTarget)}
                                    onClick={() => trackSuggestion(product, "OPEN_BULK_EDIT")}
                                    className="inline-flex min-h-11 items-center rounded-md px-2 text-xs font-semibold text-[var(--oh-primary)] hover:bg-[var(--oh-orange-light)] hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                                  >
                                    Edit price
                                  </Link>
                                ) : (
                                  <span className="inline-flex min-h-9 items-center px-2 text-xs font-medium text-[var(--oh-muted)]">{blockedActionText(product, storeTimezone)}</span>
                                )}
                                <button
                                  type="button"
                                  onClick={() => toggleSuggestion(product)}
                                  aria-expanded={expanded}
                                  aria-controls={`price-suggestion-explanation-${product.id}-table`}
                                  aria-label={expanded ? `Hide details for ${product.name}` : `Show details for ${product.name}`}
                                  className="grid size-11 place-items-center rounded-lg text-[var(--oh-muted)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                                >
                                  <ChevronDown size={16} aria-hidden="true" className={cn("transition-transform", expanded && "rotate-180")} />
                                </button>
                              </div>
                            </td>
                          </tr>
                          {expanded && (
                            <tr key={`${product.id}-detail`} className="border-b border-[var(--oh-border)] bg-[var(--oh-surface)]">
                              <td colSpan={7} className="px-4 py-3">
                                <SuggestionDetail
                                  product={product}
                                  anchorId={`price-suggestion-explanation-${product.id}-table`}
                                  storeTimezone={storeTimezone}
                                  sources={competitorSources}
                                  onChanged={() => void load(true)}
                                />
                              </td>
                            </tr>
                          )}
                        </Fragment>
                      );
                    })}
                  </tbody>
                </table>
              </div>

              <ul className="divide-y divide-[var(--oh-border)] xl:hidden">
                {visibleItems.map((product) => {
                  const expanded = expandedId === product.id;
                  const showBadge = product.status !== "raise" && product.status !== "ok";
                  return (
                    <li key={product.id} className={cn("px-4 py-3", expanded && "bg-[var(--oh-paper)]")}>
                      <div className="flex items-start justify-between gap-3">
                        <div className="min-w-0">
                          <div className="flex flex-wrap items-center gap-1.5">
                            <Link
                              href={`/products/${product.id}/view`}
                              onClick={() => trackSuggestion(product, "OPEN_PRODUCT")}
                              className="min-w-0 truncate text-sm font-semibold text-[var(--oh-text)] hover:text-[var(--oh-primary)] hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                            >
                              {friendlyProductName(product.name)}
                            </Link>
                            {showBadge && (
                              <span
                                className={cn(
                                  "inline-flex shrink-0 items-center rounded border px-1.5 py-0.5 text-[11px] font-semibold",
                                  product.status === "missing_cost"
                                    ? "border-[var(--oh-tile-orange-border)] bg-[var(--oh-tile-orange-bg)] text-[var(--oh-tile-orange-text)]"
                                    : "border-[var(--oh-border)] bg-[var(--oh-surface)] text-[var(--oh-text-secondary)]",
                                )}
                              >
                                {statusLabel(product.status)}
                              </span>
                            )}
                          </div>
                          <p className="mt-0.5 truncate text-xs text-[var(--oh-muted)]">
                            {product.sku || "No SKU"} · On hand {number.format(product.onHand)}
                            {pendingEvidenceIds.has(Number(product.id)) ? " · Checking market…" : ""}
                          </p>
                        </div>
                        <div className="shrink-0 text-right">
                          {product.suggestedPrice == null ? (
                            <p className="text-xs text-[var(--oh-muted)]">{suggestionHint(product.status)}</p>
                          ) : (
                            <>
                              <p className="text-sm font-semibold tabular-nums text-[var(--oh-text)]">{money.format(product.suggestedPrice)}</p>
                              <p className="text-xs font-semibold tabular-nums text-[var(--oh-orange-dark)]">
                                {priceChange(product.suggestedPrice - (product.currentPrice ?? 0))}
                              </p>
                            </>
                          )}
                        </div>
                      </div>
                      <div className="mt-2 flex flex-wrap items-center justify-between gap-2">
                        <p className="text-xs text-[var(--oh-muted)]">
                          Sold {product.soldUnits == null ? "—" : number.format(product.soldUnits)}
                          {" · "}Shelf {product.currentPrice == null ? "—" : money.format(product.currentPrice)}
                          {" · "}Margin {percent(product.currentMargin)}
                          {product.suggestedMargin != null ? ` → ${percent(product.suggestedMargin)}` : ""}
                        </p>
                        <div className="ml-auto flex items-center gap-1">
                          {canBulkEditPriceSuggestion(product) ? (
                            <Link
                              href={bulkEditHref(product, marginTarget)}
                              onClick={() => trackSuggestion(product, "OPEN_BULK_EDIT")}
                              className="inline-flex min-h-11 items-center rounded-md px-2 text-xs font-semibold text-[var(--oh-primary)] hover:bg-[var(--oh-orange-light)] hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                            >
                              Edit price
                            </Link>
                          ) : (
                            <span className="inline-flex min-h-9 items-center px-2 text-xs font-medium text-[var(--oh-muted)]">{blockedActionText(product, storeTimezone)}</span>
                          )}
                          <button
                            type="button"
                            onClick={() => toggleSuggestion(product)}
                            aria-expanded={expanded}
                            aria-controls={`price-suggestion-explanation-${product.id}-card`}
                            aria-label={expanded ? `Hide details for ${product.name}` : `Show details for ${product.name}`}
                            className="grid size-11 place-items-center rounded-lg text-[var(--oh-muted)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                          >
                            <ChevronDown size={16} aria-hidden="true" className={cn("transition-transform", expanded && "rotate-180")} />
                          </button>
                        </div>
                      </div>
                      {expanded && (
                        <div className="mt-3">
                          <SuggestionDetail
                            product={product}
                            anchorId={`price-suggestion-explanation-${product.id}-card`}
                            storeTimezone={storeTimezone}
                            sources={competitorSources}
                            onChanged={() => void load(true)}
                          />
                        </div>
                      )}
                    </li>
                  );
                })}
              </ul>
              </>
            )}

            <div className="flex flex-col gap-2 border-t border-[var(--oh-border)] px-4 py-3 sm:flex-row sm:items-center sm:justify-between">
              <p className="text-xs leading-5 text-[var(--oh-muted)]">
                Price rises are ranked by illustrative gross-profit gap; other items by 28-day sales. Missing costs are never estimated.
              </p>
              <div className="flex items-center justify-end gap-3 text-xs text-[var(--oh-muted)]" aria-live="polite">
                {loadingMore ? (
                  <span className="inline-flex items-center gap-1.5"><LoaderCircle size={14} className="animate-spin" /> Loading more…</span>
                ) : data?.nextOffset != null ? (
                  <button type="button" disabled={loading || refreshing || loadingMore || pendingEvidenceIds.size > 0} onClick={() => void load(Boolean(error), true)} className="inline-flex min-h-11 items-center rounded-lg border border-[var(--oh-border)] px-3 text-xs font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60">
                    {error ? "Retry loading" : "Load more"}
                  </button>
                ) : (
                  <span>All products loaded</span>
                )}
              </div>
            </div>
          </section>

          {outcomeReport ? (
            <details className="group rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]">
              <summary className="flex cursor-pointer list-none items-center justify-between gap-3 px-4 py-3 focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)] [&::-webkit-details-marker]:hidden">
                <span className="min-w-0">
                  <span className="block text-sm font-semibold text-[var(--oh-text)]">Saved suggestion outcomes</span>
                  <span className="mt-0.5 block text-xs text-[var(--oh-muted)]">
                    {outcomeReport.total === 0
                      ? `No outcomes recorded in the last ${outcomeReport.days} days.`
                      : `${whole.format(outcomeReport.applied)} applied · ${whole.format(outcomeReport.mismatch)} mismatch in the last ${outcomeReport.days} days · server readback, not self-reported.`}
                  </span>
                </span>
                <span className="flex shrink-0 items-center gap-1 text-xs font-semibold text-[var(--oh-text-secondary)]">
                  View
                  <ChevronDown size={15} aria-hidden="true" className="transition-transform group-open:rotate-180" />
                </span>
              </summary>
              {outcomeReport.items.length > 0 ? (
                <div className="border-t border-[var(--oh-border)]">
                  <ul className="divide-y divide-[var(--oh-border)]">
                    {outcomeReport.items.map((row) => (
                      <li key={row.id} className="px-4 py-3 text-xs">
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <Link
                            href={`/products/${row.productId}/view`}
                            className="min-w-0 truncate font-semibold text-[var(--oh-text)] hover:text-[var(--oh-primary)] hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                          >
                            {friendlyProductName(row.productName)}
                          </Link>
                          <span className={cn(
                            "inline-flex shrink-0 items-center rounded border px-1.5 py-0.5 text-[11px] font-semibold",
                            row.outcome === "APPLIED"
                              ? "border-green-200 bg-green-50 text-green-800"
                              : "border-[var(--oh-tile-red-border)] bg-[var(--oh-tile-red-bg)] text-[var(--oh-tile-red-text)]",
                          )}>
                            {row.outcome}
                          </span>
                        </div>
                        <p className="mt-1 flex flex-wrap gap-x-2 gap-y-0.5 text-[var(--oh-text-secondary)]">
                          {row.previousPrice != null ? <span>Previous {money.format(row.previousPrice)}</span> : null}
                          {row.suggestedPrice != null ? <span>Suggested {money.format(row.suggestedPrice)}</span> : null}
                          <span>Applied {money.format(row.appliedPrice)}</span>
                          <span>Readback {row.readbackPrice != null ? money.format(row.readbackPrice) : "unavailable"}</span>
                        </p>
                        <p className="mt-1 break-words text-[var(--oh-muted)]">
                          {formatStoreEpoch(Date.parse(row.createdAt), storeTimezone)} · suggestion {row.suggestionId.slice(0, 18)}…
                          {row.engineVersion ? ` · ${row.engineVersion}` : ""}
                        </p>
                      </li>
                    ))}
                  </ul>
                  <p className="border-t border-[var(--oh-border)] px-4 py-3 text-xs leading-5 text-[var(--oh-muted)]">
                    Readback is the current default shelf price. A mismatch is recorded for review and is not automatically reverted.
                  </p>
                </div>
              ) : null}
            </details>
          ) : null}

          <details className="group rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]">
            <summary className="flex cursor-pointer list-none items-center justify-between gap-3 px-4 py-3 focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)] [&::-webkit-details-marker]:hidden">
              <span className="min-w-0">
                <span className="block text-sm font-semibold text-[var(--oh-text)]">Competitor price sources</span>
                <span className="mt-0.5 block text-xs text-[var(--oh-muted)]">Manage retailers available for competitor price checks.</span>
              </span>
              <span className="flex shrink-0 items-center gap-1 text-xs font-semibold text-[var(--oh-text-secondary)]">
                Manage
                <ChevronDown size={15} aria-hidden="true" className="transition-transform group-open:rotate-180" />
              </span>
            </summary>
            <div className="border-t border-[var(--oh-border)] p-3">
              <CompetitorSourcesPanel />
            </div>
          </details>
        </div>
      </main>
    </div>
  );
}
