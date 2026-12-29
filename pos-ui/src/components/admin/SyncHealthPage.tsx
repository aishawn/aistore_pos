"use client";

import { useCallback, useEffect, useState } from "react";
import { AlertTriangle, Boxes, CheckCircle2, Database, LoaderCircle, Package, RefreshCw } from "lucide-react";
import { InfoDisclosure } from "@/components/InfoDisclosure";
import { apiFailureMessage, fetchSyncHealth, type SyncHealth, type SyncHealthStatus } from "@/lib/api";
import { useAuth } from "@/lib/auth";

const statusStyles: Record<string, string> = {
  OK: "bg-emerald-50 text-emerald-800 border-emerald-200",
  STALE: "bg-amber-50 text-amber-800 border-amber-200",
  MISSING: "bg-rose-50 text-rose-800 border-rose-200",
  UNKNOWN: "bg-slate-50 text-slate-700 border-slate-200",
};

function statusClass(status: SyncHealthStatus) {
  return statusStyles[status] ?? statusStyles.UNKNOWN;
}

function formatPercent(value: number | null) {
  return value == null ? "—" : `${Math.round(value * 100)}%`;
}

function formatWhen(value: string | null, timeZone: string) {
  if (!value) return "never";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "unknown";
  return new Intl.DateTimeFormat("en-AU", {
    dateStyle: "medium",
    timeStyle: "short",
    timeZone,
  }).format(date);
}

export function SyncHealthPage() {
  const { ready, hasPermission } = useAuth();
  const allowed = ready && hasPermission("reports.dashboard");
  const [data, setData] = useState<SyncHealth | null>(null);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async (refresh = false) => {
    if (refresh) setRefreshing(true);
    else setLoading(true);
    setError(null);
    try {
      setData(await fetchSyncHealth());
    } catch (cause) {
      setError(apiFailureMessage(cause, "Could not load sync health.", "Please sign in again."));
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, []);

  useEffect(() => {
    if (!ready) return;
    if (!allowed) {
      setLoading(false);
      return;
    }
    void load();
  }, [allowed, load, ready]);

  if (!ready || (loading && !data)) {
    return (
      <main aria-label="Loading sync health" className="grid h-full place-items-center bg-[var(--oh-surface)]">
        <LoaderCircle className="animate-spin text-[var(--oh-primary)]" aria-hidden="true" />
      </main>
    );
  }

  if (!allowed) {
    return (
      <main className="grid h-full place-items-center bg-[var(--oh-surface)] p-6">
        <div className="max-w-md rounded-lg border border-[var(--brand-warning)] bg-[var(--brand-warning-tint)] px-4 py-3 text-sm text-[var(--brand-warning)]">
          Only store administrators can view sync health.
        </div>
      </main>
    );
  }

  const timeZone = data?.timezone ?? "Australia/Melbourne";
  const warnings = data?.warnings ?? [];

  return (
    <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--oh-surface)] p-4 sm:p-6">
      <div className="mx-auto w-full max-w-[1100px] space-y-5">
        <header className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h1 className="text-xl font-semibold text-[var(--oh-text)]">Sync health</h1>
            <p className="mt-1 text-sm text-[var(--oh-text-secondary)]">
              What Shopfront delivered, and how much is usable.
            </p>
            {data ? (
              <p className="mt-1 text-xs text-[var(--oh-muted)]">
                Outlet {data.outletId} · {timeZone} · checked {formatWhen(data.generatedAt, timeZone)}
              </p>
            ) : null}
          </div>
          <button
            type="button"
            onClick={() => void load(true)}
            disabled={refreshing || loading}
            className="inline-flex h-11 items-center gap-2 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-medium text-[var(--oh-text)] hover:bg-[var(--oh-surface)] disabled:cursor-wait disabled:opacity-60"
          >
            <RefreshCw size={15} className={refreshing ? "animate-spin" : ""} aria-hidden="true" />
            Refresh
          </button>
        </header>

        {error ? (
          <p role="alert" className="rounded-md border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-800">
            {error}
          </p>
        ) : null}

        {data ? (
          <>
            <section aria-label="Key numbers" className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
              <Stat
                icon={<Package size={18} aria-hidden="true" />}
                label="Products"
                value={data.products.toLocaleString("en-AU")}
                detail={`${data.unmappedProducts.toLocaleString("en-AU")} without Shopfront mapping`}
              />
              <Stat
                icon={<Boxes size={18} aria-hidden="true" />}
                label="Inventory coverage"
                value={formatPercent(data.inventory.coverage)}
                detail={`${(data.inventory.eligibleProducts - data.inventory.missingProducts).toLocaleString("en-AU")} of ${data.inventory.eligibleProducts.toLocaleString("en-AU")} sellable products · updated ${formatWhen(data.inventory.syncedAt, timeZone)}`}
              />
              <Stat
                icon={<Database size={18} aria-hidden="true" />}
                label="Verified cost"
                value={formatPercent(data.cost.landedShare)}
                detail={`${data.cost.landedProducts.toLocaleString("en-AU")} from purchase lines · ${data.cost.catalogueProducts.toLocaleString("en-AU")} from catalogue`}
              />
              <Stat
                icon={data.inventory.negativeRows === 0 ? <CheckCircle2 size={18} aria-hidden="true" /> : <AlertTriangle size={18} aria-hidden="true" />}
                label="Negative on hand"
                value={data.inventory.negativeRows.toLocaleString("en-AU")}
                detail={
                  data.inventory.normalisedRows > 0
                    ? `${data.inventory.normalisedRows.toLocaleString("en-AU")} source negatives kept in the audit trail`
                    : "No source negatives recorded"
                }
              />
            </section>

            <section aria-label="Entity parity" className="overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
              <div className="border-b border-[var(--oh-border)] px-4 py-3">
                <h2 className="text-sm font-semibold text-[var(--oh-text)]">Per-entity parity</h2>
                <p className="mt-0.5 text-xs text-[var(--oh-muted)]">
                  Counts from Orithos records. Missing dates show as unknown.
                </p>
              </div>
              <div className="overflow-x-auto">
                <table className="w-full text-sm">
                  <thead className="bg-[var(--oh-surface)] text-left text-xs uppercase tracking-wide text-[var(--oh-muted)]">
                    <tr>
                      <th scope="col" className="px-4 py-2 font-medium">Entity</th>
                      <th scope="col" className="px-4 py-2 font-medium">Rows in POS</th>
                      <th scope="col" className="px-4 py-2 font-medium">Matched</th>
                      <th scope="col" className="px-4 py-2 font-medium">Last sync</th>
                      <th scope="col" className="px-4 py-2 font-medium">Status</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[var(--oh-border)]">
                    {data.entities.map((entity) => (
                      <tr key={entity.key}>
                        <th scope="row" className="px-4 py-3 text-left font-medium text-[var(--oh-text)]">{entity.label}</th>
                        <td className="px-4 py-3 tabular-nums text-[var(--oh-text-secondary)]">{entity.posCount.toLocaleString("en-AU")}</td>
                        <td className="px-4 py-3 tabular-nums text-[var(--oh-text-secondary)]">
                          {entity.matchedCount.toLocaleString("en-AU")}
                          <span className="ml-1 text-xs text-[var(--oh-muted)]">{entity.matchedLabel}</span>
                        </td>
                        <td className="px-4 py-3 text-[var(--oh-text-secondary)]">
                          {entity.lastSyncAt ? formatWhen(entity.lastSyncAt, timeZone) : "Not recorded"}
                        </td>
                        <td className="px-4 py-3">
                          <span className={`inline-flex items-center rounded-full border px-2 py-0.5 text-xs font-medium ${statusClass(entity.status)}`}>
                            {entity.status}
                          </span>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </section>

            <section aria-label="Warnings" className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4">
              <h2 className="text-sm font-semibold text-[var(--oh-text)]">Needs attention</h2>
              {warnings.length === 0 ? (
                <p className="mt-2 flex items-center gap-2 text-sm text-[var(--oh-text-secondary)]">
                  <CheckCircle2 size={16} className="text-emerald-600" aria-hidden="true" />
                  No sync warnings.
                </p>
              ) : (
                <ul className="mt-2 space-y-1.5">
                  {warnings.map((warning) => (
                    <li key={warning.code} className="flex items-start gap-2 text-sm text-[var(--oh-text-secondary)]">
                      <AlertTriangle size={16} className="mt-0.5 shrink-0 text-amber-600" aria-hidden="true" />
                      <span>{warning.message}</span>
                    </li>
                  ))}
                </ul>
              )}
            </section>

            <InfoDisclosure summary="About sync health" className="bg-[var(--oh-surface-elevated)]">
              <p>
                This page shows what Shopfront delivered and how much of it Orithos can use. It is not a full source
                reconciliation; crawler job history and source counts are checked separately.
              </p>
            </InfoDisclosure>
          </>
        ) : null}
      </div>
    </main>
  );
}

function Stat({ icon, label, value, detail }: { icon: React.ReactNode; label: string; value: string; detail: string }) {
  return (
    <div className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4">
      <div className="flex items-center gap-2 text-[var(--oh-muted)]">
        {icon}
        <span className="text-xs font-medium uppercase tracking-wide">{label}</span>
      </div>
      <p className="mt-2 text-2xl font-semibold tabular-nums text-[var(--oh-text)]">{value}</p>
      <p className="mt-1 text-xs text-[var(--oh-muted)]">{detail}</p>
    </div>
  );
}
