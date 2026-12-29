"use client";

import { useCallback, useEffect, useState, type FormEvent } from "react";
import { AlertCircle, Check, ChevronDown, LoaderCircle, Plus, RefreshCw, ShieldCheck } from "lucide-react";
import {
  acceptCompetitorSourceReview,
  addCustomCompetitorSource,
  configureCompetitorSource,
  getCompetitorSources,
  revokeCompetitorSourceReview,
  type CompetitorSource,
} from "@/lib/competitor-prices";

const REVIEW_MODE_COPY: Record<string, string> = {
  MANUAL_ONLY: "Manual collection",
  AUTOMATION_ALLOWED: "Daily automated collection",
  BLOCKED: "Blocked",
};

function isApproved(source: CompetitorSource) {
  return source.accessMode === "MANUAL_ONLY" || source.accessMode === "AUTOMATION_ALLOWED";
}

/** The store accepted the platform review that is currently published. */
function hasCurrentAcceptance(source: CompetitorSource) {
  return source.platformReviewId != null
    && source.acceptedReviewId === source.platformReviewId
    && isApproved(source);
}

function sourceStatus(source: CompetitorSource): { label: string; tone: string } {
  if (source.platformAccessMode === "BLOCKED") {
    return { label: "Blocked by Orithos", tone: "bg-[var(--oh-tile-red-bg)] text-[var(--oh-tile-red-text)]" };
  }
  if (hasCurrentAcceptance(source)) {
    return { label: "Accepted", tone: "bg-[var(--oh-tile-green-bg)] text-[var(--oh-tile-green-text)]" };
  }
  if (isApproved(source)) {
    return { label: "Previously approved", tone: "bg-[var(--oh-tile-orange-bg)] text-[var(--oh-tile-orange-text)]" };
  }
  if (source.platformReviewId != null) {
    return { label: "Review available", tone: "bg-[var(--oh-tile-orange-bg)] text-[var(--oh-tile-orange-text)]" };
  }
  return { label: "Not reviewed", tone: "bg-[var(--oh-surface-muted)] text-[var(--oh-text-secondary)]" };
}

export function CompetitorSourcesPanel() {
  const [sources, setSources] = useState<CompetitorSource[]>([]);
  const [loading, setLoading] = useState(true);
  const [savingId, setSavingId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [customName, setCustomName] = useState("");
  const [customUrl, setCustomUrl] = useState("");
  const [customType, setCustomType] = useState<CompetitorSource["sourceType"]>("RETAILER");

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setSources(await getCompetitorSources());
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not load competitor sources.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    let cancelled = false;
    void getCompetitorSources().then((result) => {
      if (!cancelled) setSources(result);
    }).catch((cause) => {
      if (!cancelled) setError(cause instanceof Error ? cause.message : "Could not load competitor sources.");
    }).finally(() => {
      if (!cancelled) setLoading(false);
    });
    return () => { cancelled = true; };
  }, []);

  async function run(id: number, work: () => Promise<CompetitorSource[]>, failure: string) {
    setSavingId(id);
    setError(null);
    try {
      setSources(await work());
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : failure);
    } finally {
      setSavingId(null);
    }
  }

  function save(source: CompetitorSource, patch: Partial<Pick<CompetitorSource, "postcode" | "fulfillment" | "enabled" | "refreshDays">>) {
    void run(source.id, () => configureCompetitorSource(source.id, {
      postcode: patch.postcode ?? source.postcode ?? "",
      fulfillment: patch.fulfillment ?? source.fulfillment ?? "DELIVERY",
      enabled: patch.enabled ?? source.enabled,
      refreshDays: patch.refreshDays ?? source.refreshDays ?? 7,
    }), "Could not save competitor settings.");
  }

  function acceptReview(source: CompetitorSource) {
    void run(source.id, () => acceptCompetitorSourceReview(source.id), "Could not accept the terms review.");
  }

  function revokeReview(source: CompetitorSource) {
    void run(source.id, () => revokeCompetitorSourceReview(source.id), "Could not withdraw the acceptance.");
  }

  async function addSource(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setSavingId(-1);
    setError(null);
    try {
      setSources(await addCustomCompetitorSource(customName.trim(), customType, customUrl.trim()));
      setCustomName(""); setCustomUrl("");
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not add this competitor.");
    } finally { setSavingId(null); }
  }

  return (
    <section className="rounded-lg border border-[var(--oh-border)] bg-white">
      <div className="flex items-center justify-between gap-3 border-b border-[var(--oh-border)] px-4 py-3">
        <div>
          <h2 className="text-sm font-semibold text-[var(--oh-text)]">Competitor price sources</h2>
          <p className="mt-1 text-xs text-[var(--oh-muted)]">
            Review each source&apos;s terms, then choose which prices to include.
          </p>
        </div>
        <button type="button" onClick={() => void load()} disabled={loading} aria-label="Refresh competitor sources" title="Refresh competitor sources" className="grid size-10 shrink-0 place-items-center rounded-md border border-[var(--oh-border)] text-[var(--oh-text)] disabled:opacity-50">
          {loading ? <LoaderCircle size={16} className="animate-spin" /> : <RefreshCw size={16} />}
        </button>
      </div>
      {error && <p role="alert" className="m-3 flex gap-2 rounded-md border border-red-200 bg-red-50 p-2 text-sm text-red-900"><AlertCircle size={16} />{error}</p>}
      {loading && !sources.length ? <p className="px-4 py-5 text-sm text-[var(--oh-muted)]">Loading sources…</p> : (
        <ul className="divide-y divide-[var(--oh-border)]">
          {sources.map((source) => {
            const status = sourceStatus(source);
            const accepted = hasCurrentAcceptance(source);
            const approved = isApproved(source);
            const reviewReady = source.platformReviewId != null
              && (source.platformAccessMode === "MANUAL_ONLY" || source.platformAccessMode === "AUTOMATION_ALLOWED");
            const canAccept = reviewReady && !accepted;
            return (
              <li key={source.id} className="grid gap-3 px-4 py-3 sm:grid-cols-[minmax(0,1fr)_auto] sm:items-start">
                <div className="min-w-0">
                  <div className="flex flex-wrap items-center gap-2">
                    <a href={source.baseUrl} target="_blank" rel="noreferrer" className="font-medium text-[var(--oh-primary)] underline underline-offset-2">{source.name}</a>
                    <span className={`rounded-full px-2 py-0.5 text-[11px] font-semibold ${status.tone}`}>{status.label}</span>
                  </div>
                  <p className="mt-0.5 text-xs text-[var(--oh-muted)]">
                    <span className="font-semibold">{source.sourceType === "MANUFACTURER" ? "Manufacturer" : "Retailer"}</span>
                    {source.sourceClass === "ONLINE_SHIP"
                      ? " · Online-only benchmark (not in the weighted market price)"
                      : source.sourceClass === "LOCAL_STORE" ? " · Local store price (weighted)" : ""}
                    {source.collectionMode === "CATALOG_FEED" ? " · Whole-catalogue feed" : ""}
                    {source.dailyRequestBudget ? ` · ${source.dailyRequestBudget} requests/day` : ""}
                  </p>

                  {source.platformReviewId != null ? (
                    <details className="group mt-2 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface)] text-xs text-[var(--oh-text-secondary)]">
                      <summary className="flex min-h-9 cursor-pointer list-none flex-wrap items-center gap-x-2 gap-y-1 px-2.5 py-2 focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)] [&::-webkit-details-marker]:hidden">
                        <ShieldCheck size={14} aria-hidden="true" className="text-[var(--oh-primary)]" />
                        <span className="font-semibold text-[var(--oh-text)]">
                          Platform terms review v{source.platformReviewVersion ?? 1}
                        </span>
                        <span className="text-[var(--oh-muted)]">
                          · {REVIEW_MODE_COPY[source.platformAccessMode ?? ""] ?? source.platformAccessMode}
                          {source.platformReviewedAt
                            ? ` · reviewed ${new Date(source.platformReviewedAt).toLocaleDateString("en-AU")}`
                            : ""}
                        </span>
                        <ChevronDown size={14} aria-hidden="true" className="ml-auto shrink-0 transition-transform group-open:rotate-180" />
                      </summary>
                      <div className="border-t border-[var(--oh-border)] p-2.5">
                        {source.platformReviewSummary && <p>{source.platformReviewSummary}</p>}
                        <dl className="mt-1.5 grid gap-x-4 gap-y-1 sm:grid-cols-2">
                          {source.platformPermittedFields && (<div><dt className="font-semibold text-[var(--oh-text)]">Fields</dt><dd>{source.platformPermittedFields}</dd></div>)}
                          {source.platformRetentionTerms && (<div><dt className="font-semibold text-[var(--oh-text)]">Retention</dt><dd>{source.platformRetentionTerms}</dd></div>)}
                          {source.platformRateLimitTerms && (<div><dt className="font-semibold text-[var(--oh-text)]">Rate limits</dt><dd>{source.platformRateLimitTerms}</dd></div>)}
                        </dl>
                        {source.platformTermsUrl && (
                          <a href={source.platformTermsUrl} target="_blank" rel="noreferrer" className="mt-1.5 inline-block text-[var(--oh-primary)] underline">Reviewed terms</a>
                        )}
                      </div>
                    </details>
                  ) : (
                    <p className="mt-2 text-xs text-[var(--oh-muted)]">
                      Terms not reviewed yet. Collection stays off.
                    </p>
                  )}

                  {source.platformAccessMode === "BLOCKED" && (
                    <p className="mt-1.5 flex items-center gap-1.5 text-xs text-[var(--oh-tile-red-text)]">
                      <AlertCircle size={14} aria-hidden="true" /> This source is blocked and cannot be collected.
                    </p>
                  )}
                  {canAccept && (
                    <div className="mt-2 flex flex-wrap items-center gap-2">
                      <button type="button" disabled={savingId === source.id} onClick={() => acceptReview(source)} className="inline-flex min-h-9 items-center gap-1.5 rounded-md border border-[var(--oh-primary)] px-2 text-xs font-semibold text-[var(--oh-primary)] disabled:opacity-50">
                        {savingId === source.id ? <LoaderCircle size={14} className="animate-spin" /> : <Check size={14} />}
                        Accept review v{source.platformReviewVersion ?? 1}
                      </button>
                      <span className="text-[11px] text-[var(--oh-muted)]">Records your consent for this store. Shelf prices are unchanged.</span>
                    </div>
                  )}
                  {accepted && (
                    <p className="mt-1.5 flex flex-wrap items-center gap-2 text-[11px] text-[var(--oh-muted)]">
                      <Check size={13} aria-hidden="true" /> Accepted for this store.
                      <button type="button" disabled={savingId === source.id} onClick={() => revokeReview(source)} className="font-semibold text-[var(--oh-text-secondary)] underline underline-offset-2 disabled:opacity-50">
                        Withdraw acceptance
                      </button>
                    </p>
                  )}
                </div>

                <div className="flex flex-wrap items-start gap-2 sm:justify-end">
                  <label className="flex min-h-10 items-center gap-2 text-sm text-[var(--oh-text)]">
                    <input
                      type="checkbox"
                      checked={source.enabled}
                      disabled={savingId === source.id || (!approved && !source.enabled)}
                      onChange={(event) => save(source, { enabled: event.target.checked })}
                      className="size-4 accent-[var(--oh-primary)]"
                    />
                    Include
                  </label>
                  <label className="sr-only" htmlFor={`competitor-postcode-${source.id}`}>Postcode for {source.name}</label>
                  <input id={`competitor-postcode-${source.id}`} defaultValue={source.postcode ?? ""} placeholder="Postcode" inputMode="numeric" maxLength={12} onBlur={(event) => {
                    const postcode = event.currentTarget.value.trim();
                    if (postcode && postcode !== source.postcode) save(source, { postcode });
                  }} className="h-10 w-28 rounded-md border border-[var(--oh-border)] px-2 text-sm outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]" />
                  <label className="sr-only" htmlFor={`competitor-fulfillment-${source.id}`}>Fulfilment for {source.name}</label>
                  <select id={`competitor-fulfillment-${source.id}`} value={source.fulfillment ?? "DELIVERY"} onChange={(event) => save(source, { fulfillment: event.target.value as CompetitorSource["fulfillment"] })} className="h-10 rounded-md border border-[var(--oh-border)] bg-white px-2 text-sm">
                    <option value="DELIVERY">Delivery</option><option value="PICKUP">Pickup</option><option value="IN_STORE">In store</option>
                  </select>
                  <label className="sr-only" htmlFor={`competitor-refresh-${source.id}`}>Refresh every N days for {source.name}</label>
                  <select id={`competitor-refresh-${source.id}`} value={source.refreshDays} onChange={(event) => save(source, { refreshDays: Number(event.target.value) })} className="h-10 rounded-md border border-[var(--oh-border)] bg-white px-2 text-sm" title="Refresh cadence">
                    {[...new Set([1, 7, 14, 30, source.refreshDays])].sort((a, b) => a - b).map((days) => <option key={days} value={days}>Every {days}d</option>)}
                  </select>
                  {savingId === source.id && <LoaderCircle size={15} className="animate-spin text-[var(--oh-muted)]" aria-label="Saving" />}
                </div>
              </li>
            );
          })}
        </ul>
      )}
      <form onSubmit={(event) => void addSource(event)} className="grid gap-2 border-t border-[var(--oh-border)] p-3 sm:grid-cols-[minmax(0,1fr)_auto_minmax(0,1fr)_auto]">
        <label className="grid gap-1 text-xs font-medium text-[var(--oh-text-secondary)]">Source name
          <input required value={customName} onChange={(event) => setCustomName(event.target.value)} maxLength={160} placeholder="Independent bottle shop" className="h-10 rounded-md border border-[var(--oh-border)] px-2 text-sm" />
        </label>
        <label className="grid gap-1 text-xs font-medium text-[var(--oh-text-secondary)]">Price source type
          <select value={customType} onChange={(event) => setCustomType(event.target.value as CompetitorSource["sourceType"])} className="h-10 rounded-md border border-[var(--oh-border)] bg-white px-2 text-sm">
            <option value="RETAILER">Retailer</option><option value="MANUFACTURER">Manufacturer</option>
          </select>
        </label>
        <label className="grid gap-1 text-xs font-medium text-[var(--oh-text-secondary)]">Official website
          <input required type="url" value={customUrl} onChange={(event) => setCustomUrl(event.target.value)} placeholder="https://example.com.au" className="h-10 rounded-md border border-[var(--oh-border)] px-2 text-sm" />
        </label>
        <button type="submit" disabled={savingId === -1} className="inline-flex min-h-10 items-center justify-center gap-1.5 self-end rounded-md border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-text)] disabled:opacity-50">
          {savingId === -1 ? <LoaderCircle size={15} className="animate-spin" /> : <Plus size={15} />} Add source
        </button>
      </form>
      {sources.some((source) => source.enabled && source.postcode) && <p className="flex items-center gap-1.5 border-t border-[var(--oh-border)] px-4 py-2 text-xs text-[var(--oh-muted)]"><Check size={14} />Competitor comparisons use each source&apos;s configured postcode and fulfilment.</p>}
    </section>
  );
}
