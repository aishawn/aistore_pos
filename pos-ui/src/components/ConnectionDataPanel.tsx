"use client";

import { useCallback, useEffect, useState } from "react";
import { api, apiFailureMessage } from "@/lib/api";

type Source = {
  id: number;
  name: string;
  adapterKey: string;
  status: string;
  datasets?: string[] | null;
  lastSuccessAt?: string | number | null;
  lastStatus?: string | null;
  lastErrorCode?: string | null;
};

type Readiness = {
  sourceId: number;
  workspaceMode?: string;
  products: { staged: number; mapped: number; unmapped: number; priced?: number; costed?: number; taxed?: number; active?: number };
  inventory: { imported: boolean; stockRows: number; completeSnapshotAvailable: boolean };
  sales: {
    stagedSales: number;
    stagedLines: number;
    mappedStagedLines: number;
    importedSales: number;
    importedLines: number;
    coverageDays: number;
    firstBusinessDate?: string | null;
    lastBusinessDate?: string | null;
    completeSalesSyncAvailable: boolean;
    lastImportAt?: string | null;
  };
  inventoryAdvice: { level: "READY" | "PARTIAL" | "BLOCKED" | string; ready: boolean; reasons: string[] };
  pricingAdvice: { level: string; ready: boolean; reasons: string[] };
  pricingCoverage?: {
    mapped: number;
    priced: number;
    taxed: number;
    costed: number;
    active: number;
    pricedPercent: number;
    taxedPercent: number;
    costedPercent: number;
  };
  sync?: {
    stage: "starting" | "snapshot" | "backfilling" | "ready" | "checking" | "retrying" | string;
    step: number;
    totalSteps: number;
    initialSnapshotDone: boolean;
    initialSalesDone: boolean;
    salesCoverageDays: number;
    targetCoverageDays: number;
    lastCompletedAt?: string | null;
    nextRunAt?: string | null;
  };
  generatedAt?: string;
};

function formatDate(value?: string | number | null): string {
  if (value === null || value === undefined || value === "") return "—";
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? String(value) : date.toLocaleString();
}

const LEVEL_STYLES: Record<string, string> = {
  READY: "border-emerald-200 bg-emerald-50 text-emerald-800",
  PARTIAL: "border-amber-200 bg-amber-50 text-amber-800",
  BLOCKED: "border-rose-200 bg-rose-50 text-rose-800",
};

/**
 * Owner-readable truth about the newest POS connection: what has been
 * imported into AI facts, what is missing, and (where appropriate) the two
 * connector promotion actions. This does not replace provider onboarding.
 */
export function ConnectionDataPanel({ allowActions = true }: { allowActions?: boolean }) {
  const [sources, setSources] = useState<Source[] | null>(null);
  const [readiness, setReadiness] = useState<Readiness | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  const refresh = useCallback(async () => {
    try {
      const nextSources = await api.get<Source[]>("/api/integrations/connectors/sources");
      setSources(nextSources);
      if (nextSources.length === 0) {
        setReadiness(null);
        setError(null);
        return;
      }
      const newest = nextSources[0];
      const nextReadiness = await api.get<Readiness>(`/api/integrations/connectors/sources/${newest.id}/readiness`);
      setReadiness(nextReadiness);
      setError(null);
    } catch (err) {
      setError(apiFailureMessage(err, "We couldn’t load the data connection status.", "Session expired"));
    }
  }, []);

  useEffect(() => {
    void refresh();
    const timer = window.setInterval(() => void refresh(), 15000);
    return () => window.clearInterval(timer);
  }, [refresh]);

  async function act(kind: "inventory" | "sales" | "products") {
    if (!sources?.length || busy) return;
    const source = sources[0];
    setBusy(kind);
    setMessage(null);
    setError(null);
    try {
      const result = await api.post<{ applied?: number; unmatched?: number; skipped?: number; created?: number; updated?: number; activated?: number }>(
        `/api/integrations/connectors/sources/${source.id}/import/${kind}`,
      );
      if (kind === "inventory") {
        setMessage(`Stock snapshot imported: ${result.applied ?? 0} product balances applied${result.unmatched ? `, ${result.unmatched} unmatched` : ""}.`);
      } else if (kind === "products") {
        setMessage(`Product prices, costs and tax updated: ${result.applied ?? 0} products processed, ${result.activated ?? 0} now have both a tax rate and a shelf price${result.skipped ? `, ${result.skipped} skipped as unusable or non-AUD` : ""}.`);
      } else {
        setMessage(`Sales imported into AI facts: ${result.created ?? 0} new, ${result.updated ?? 0} updated${result.unmatched ? `, ${result.unmatched} excluded because lines were not fully mapped` : ""}${result.skipped ? `, ${result.skipped} skipped as unusable` : ""}.`);
      }
      await refresh();
    } catch (err) {
      setError(apiFailureMessage(err, "The import could not run. Check the connection and try again.", "Session expired"));
    } finally {
      setBusy(null);
    }
  }

  if (sources === null) {
    return <p role="status" className="text-sm text-[var(--oh-muted)]">Checking imported data…</p>;
  }

  if (sources.length === 0) {
    return (
      <div className="rounded-lg border border-dashed border-[var(--oh-border-strong)] p-4 text-sm text-[var(--oh-text-secondary)]">
        <p className="font-semibold text-[var(--oh-text)]">No POS source is connected yet.</p>
        <p className="mt-1">
          Use the connector setup on this page to add a supported read-only source. A connection only becomes useful after
          its products are mapped and real stock and sales have been imported.
        </p>
      </div>
    );
  }

  const source = sources[0];
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <p className="text-sm font-semibold text-[var(--oh-text)]">{source.name}</p>
          <p className="mt-0.5 text-xs text-[var(--oh-muted)]">
            {source.adapterKey} · {source.status} · last successful sync {formatDate(source.lastSuccessAt)}
          </p>
        </div>
        {readiness ? (
          <span className={`rounded-full border px-2.5 py-1 text-xs font-semibold ${LEVEL_STYLES[readiness.inventoryAdvice.level] ?? "border-[var(--oh-border)] text-[var(--oh-text-secondary)]"}`}>
            Inventory advice: {readiness.inventoryAdvice.level}
          </span>
        ) : null}
      </div>

      {error ? <p role="alert" className="rounded-md border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-800">{error}</p> : null}
      {message ? <p role="status" className="rounded-md border border-emerald-200 bg-emerald-50 px-3 py-2 text-sm text-emerald-800">{message}</p> : null}

      {readiness ? (
        <>
          {readiness.sync && !readiness.inventoryAdvice.ready ? (
            <div role="status" className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <p className="text-sm font-semibold">
                  {readiness.sync.stage === "snapshot"
                    ? "Step 1 of 2 · Preparing your store snapshot"
                    : readiness.sync.stage === "backfilling"
                      ? "Step 2 of 2 · Reading your deeper sales history"
                      : readiness.sync.stage === "retrying"
                        ? "Background sync will retry automatically"
                        : "Background sync is getting started"}
                </p>
                <span className="rounded-full border border-[var(--oh-border)] px-2 py-0.5 text-xs font-semibold text-[var(--oh-text-secondary)]">
                  {readiness.sync.salesCoverageDays} / {readiness.sync.targetCoverageDays} days
                </span>
              </div>
              <progress
                className="mt-3 h-2 w-full accent-[var(--oh-primary)]"
                max={100}
                value={readiness.sync.stage === "snapshot" || readiness.sync.stage === "starting"
                  ? undefined
                  : Math.min(100, Math.round(
                    (readiness.sync.salesCoverageDays / Math.max(1, readiness.sync.targetCoverageDays)) * 100
                  ))}
                aria-label="Deep sales history sync progress"
              />
              <p className="mt-2 text-sm text-[var(--oh-text-secondary)]">
                {readiness.sync.stage === "snapshot" || readiness.sync.stage === "starting"
                  ? "Products, current stock and recent sales are being prepared first. You can close this page — syncing continues in the background."
                  : readiness.sync.stage === "retrying"
                    ? "The next retry is automatic. Data already imported stays available for basic questions."
                    : "Products, stock and recent sales are already available for basic AI questions. The rest of the 90-day history is being added in the background — you can close this page."}
              </p>
              {readiness.sync.lastCompletedAt ? (
                <p className="mt-1 text-xs text-[var(--oh-muted)]">Last completed step: {formatDate(readiness.sync.lastCompletedAt)}</p>
              ) : null}
            </div>
          ) : null}

          <dl className="grid grid-cols-2 gap-2 sm:grid-cols-4">
            <div className="rounded-lg border border-[var(--oh-border)] p-3">
              <dt className="text-xs text-[var(--oh-muted)]">Products mapped</dt>
              <dd className="mt-1 text-base font-semibold">{readiness.products.mapped} <span className="text-xs font-normal text-[var(--oh-muted)]">/ {readiness.products.staged} staged</span></dd>
            </div>
            <div className="rounded-lg border border-[var(--oh-border)] p-3">
              <dt className="text-xs text-[var(--oh-muted)]">Imported stock rows</dt>
              <dd className="mt-1 text-base font-semibold">{readiness.inventory.stockRows}</dd>
            </div>
            <div className="rounded-lg border border-[var(--oh-border)] p-3">
              <dt className="text-xs text-[var(--oh-muted)]">Sales in AI facts</dt>
              <dd className="mt-1 text-base font-semibold">{readiness.sales.importedSales} <span className="text-xs font-normal text-[var(--oh-muted)]">/ {readiness.sales.stagedSales} staged</span></dd>
            </div>
            <div className="rounded-lg border border-[var(--oh-border)] p-3">
              <dt className="text-xs text-[var(--oh-muted)]">Sales coverage</dt>
              <dd className="mt-1 text-base font-semibold">{readiness.sales.coverageDays} <span className="text-xs font-normal text-[var(--oh-muted)]">days</span></dd>
            </div>
          </dl>

          {readiness.inventoryAdvice.reasons.length > 0 ? (
            <div className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-3">
              <p className="text-sm font-semibold">What is still limiting inventory advice</p>
              <ul className="mt-1.5 list-disc space-y-1 pl-5 text-sm text-[var(--oh-text-secondary)]">
                {readiness.inventoryAdvice.reasons.map((reason) => <li key={reason}>{reason}</li>)}
              </ul>
            </div>
          ) : (
            <p className="rounded-lg border border-emerald-200 bg-emerald-50 p-3 text-sm text-emerald-800">
              Inventory advice has the mapped products, imported stock and at least {56} days of sales history it needs.
            </p>
          )}

          <div className="rounded-lg border border-[var(--oh-border)] p-3 text-sm text-[var(--oh-text-secondary)]">
            <p className="font-semibold text-[var(--oh-text)]">Pricing advice: {readiness.pricingAdvice.level}</p>
            {readiness.pricingCoverage ? (
              <p className="mt-1 text-xs text-[var(--oh-muted)]">
                Coverage: shelf price {readiness.pricingCoverage.pricedPercent}% · tax {readiness.pricingCoverage.taxedPercent}% · cost {readiness.pricingCoverage.costedPercent}%
              </p>
            ) : null}
            {readiness.pricingAdvice.reasons.map((reason) => <p key={reason} className="mt-1">{reason}</p>)}
          </div>

          {allowActions ? (
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                disabled={busy !== null}
                onClick={() => void act("inventory")}
                className="min-h-10 rounded-md border border-[var(--oh-border-strong)] px-3 text-sm font-semibold disabled:opacity-50"
              >
                {busy === "inventory" ? "Importing stock…" : "Import current stock snapshot"}
              </button>
              <button
                type="button"
                disabled={busy !== null}
                onClick={() => void act("products")}
                className="min-h-10 rounded-md border border-[var(--oh-border-strong)] px-3 text-sm font-semibold disabled:opacity-50"
              >
                {busy === "products" ? "Importing prices & costs…" : "Import prices, costs & tax"}
              </button>
              <button
                type="button"
                disabled={busy !== null}
                onClick={() => void act("sales")}
                className="min-h-10 rounded-md bg-[var(--oh-primary)] px-3 text-sm font-semibold text-white disabled:opacity-50"
              >
                {busy === "sales" ? "Importing sales…" : "Import sales into AI facts"}
              </button>
              <p className="text-xs text-[var(--oh-muted)]">
                Imported sales are read-only history: no payment, register or stock movement is created.
              </p>
            </div>
          ) : null}
        </>
      ) : null}
    </div>
  );
}
