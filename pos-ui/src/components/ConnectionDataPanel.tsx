"use client";

import { useCallback, useEffect, useState } from "react";
import { api, apiFailureMessage } from "@/lib/api";
import { InfoDisclosure } from "@/components/InfoDisclosure";
import { ShopfrontStageList } from "@/components/ShopfrontStageList";
import type { ShopfrontSyncStatus } from "@/lib/shopfront-sync-status";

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
  sync?: ShopfrontSyncStatus;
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

function levelLabel(level: string): string {
  return level ? `${level.charAt(0).toUpperCase()}${level.slice(1).toLowerCase()}` : "Status unknown";
}

/**
 * Owner-readable truth about the newest POS connection: what has been
 * imported into AI facts, what is missing, and (where appropriate) the two
 * connector promotion actions. This does not replace provider onboarding.
 */
export function ConnectionDataPanel({ allowActions = true, showSync = true }: { allowActions?: boolean; showSync?: boolean }) {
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
          Connect a supported POS through <strong className="font-semibold text-[var(--oh-text)]">Setup → Connect a POS</strong> to import products, stock and sales.
        </p>
      </div>
    );
  }

  const source = sources[0];
  return (
    <div className="space-y-4">
      <div>
        <p className="text-sm font-semibold text-[var(--oh-text)]">{source.name}</p>
        <p className="mt-0.5 text-xs text-[var(--oh-muted)]">
          {levelLabel(source.status)} · Last successful sync {formatDate(source.lastSuccessAt)}
        </p>
      </div>

      {error ? <p role="alert" className="rounded-md border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-800">{error}</p> : null}
      {message ? <p role="status" className="rounded-md border border-emerald-200 bg-emerald-50 px-3 py-2 text-sm text-emerald-800">{message}</p> : null}

      {readiness ? (
        <>
          {showSync && readiness.sync?.stages?.length ? (
            <div role="status" className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
              <p className="text-sm font-semibold text-[var(--oh-text)]">Store data</p>
              <p className="mb-3 mt-0.5 text-sm text-[var(--oh-text-secondary)]">Syncing in the background. Data that is ready stays available.</p>
              <ShopfrontStageList sync={readiness.sync} lastBusinessDate={readiness.sales.lastBusinessDate} />
              {readiness.sync.lastCompletedAt ? (
                <p className="mt-3 border-t border-[var(--oh-border)] pt-2 text-xs text-[var(--oh-muted)]">
                  Last completed {formatDate(readiness.sync.lastCompletedAt)}
                </p>
              ) : null}
            </div>
          ) : null}

          <div>
            <h3 className="text-sm font-semibold text-[var(--oh-text)]">Imported so far</h3>
            <dl className="mt-2 grid grid-cols-2 gap-2 sm:grid-cols-4">
              <div className="rounded-lg border border-[var(--oh-border)] p-3">
                <dt className="text-xs text-[var(--oh-muted)]">Mapped products</dt>
                <dd className="mt-1 text-base font-semibold">{readiness.products.mapped} <span className="text-xs font-normal text-[var(--oh-muted)]">/ {readiness.products.staged} found</span></dd>
              </div>
              <div className="rounded-lg border border-[var(--oh-border)] p-3">
                <dt className="text-xs text-[var(--oh-muted)]">Stock balances</dt>
                <dd className="mt-1 text-base font-semibold">{readiness.inventory.stockRows}</dd>
              </div>
              <div className="rounded-lg border border-[var(--oh-border)] p-3">
                <dt className="text-xs text-[var(--oh-muted)]">Sales imported</dt>
                <dd className="mt-1 text-base font-semibold">{readiness.sales.importedSales} <span className="text-xs font-normal text-[var(--oh-muted)]">/ {readiness.sales.stagedSales} found</span></dd>
              </div>
              <div className="rounded-lg border border-[var(--oh-border)] p-3">
                <dt className="text-xs text-[var(--oh-muted)]">Sales history</dt>
                <dd className="mt-1 text-base font-semibold">{readiness.sales.coverageDays} <span className="text-xs font-normal text-[var(--oh-muted)]">days</span></dd>
              </div>
            </dl>
          </div>

          <div className="grid gap-3 md:grid-cols-2">
            <div className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="text-sm font-semibold text-[var(--oh-text)]">Inventory advice</h3>
                <span className={`rounded-full border px-2.5 py-0.5 text-xs font-semibold ${LEVEL_STYLES[readiness.inventoryAdvice.level] ?? "border-[var(--oh-border)] text-[var(--oh-text-secondary)]"}`}>
                  {levelLabel(readiness.inventoryAdvice.level)}
                </span>
              </div>
              {readiness.inventoryAdvice.reasons.length > 0 ? (
                <>
                  <p className="mt-3 text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Needed first</p>
                  <ul className="mt-1.5 list-disc space-y-1 pl-4 text-[13px] leading-5 text-[var(--oh-text-secondary)]">
                    {readiness.inventoryAdvice.reasons.map((reason) => <li key={reason}>{reason}</li>)}
                  </ul>
                </>
              ) : (
                <p className="mt-2 text-[13px] leading-5 text-[var(--oh-text-secondary)]">
                  Ready. Mapped products, imported stock and at least 56 days of sales history are available.
                </p>
              )}
            </div>

            <div className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="text-sm font-semibold text-[var(--oh-text)]">Pricing advice</h3>
                <span className={`rounded-full border px-2.5 py-0.5 text-xs font-semibold ${LEVEL_STYLES[readiness.pricingAdvice.level] ?? "border-[var(--oh-border)] text-[var(--oh-text-secondary)]"}`}>
                  {levelLabel(readiness.pricingAdvice.level)}
                </span>
              </div>
              {readiness.pricingCoverage ? (
                <p className="mt-2 text-xs leading-5 text-[var(--oh-muted)]">
                  Shelf price {readiness.pricingCoverage.pricedPercent}% · Tax {readiness.pricingCoverage.taxedPercent}% · Cost {readiness.pricingCoverage.costedPercent}%
                </p>
              ) : null}
              {readiness.pricingAdvice.reasons.length > 0 ? (
                <>
                  <p className="mt-3 text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Needed first</p>
                  <ul className="mt-1.5 list-disc space-y-1 pl-4 text-[13px] leading-5 text-[var(--oh-text-secondary)]">
                    {readiness.pricingAdvice.reasons.map((reason) => <li key={reason}>{reason}</li>)}
                  </ul>
                </>
              ) : (
                <p className="mt-2 text-[13px] leading-5 text-[var(--oh-text-secondary)]">No pricing blockers reported.</p>
              )}
            </div>
          </div>

          {allowActions ? (
            <InfoDisclosure summary="Manual import options" className="bg-[var(--oh-surface)]">
              <p className="text-[13px] leading-5">Use these only if automatic sync has not brought your data in.</p>
              <div className="mt-3 flex flex-wrap items-center gap-2">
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
              </div>
              <p className="mt-2 text-xs leading-5 text-[var(--oh-muted)]">
                Imported sales are read-only history: no payment, register or stock movement is created.
              </p>
            </InfoDisclosure>
          ) : null}
        </>
      ) : null}
    </div>
  );
}
