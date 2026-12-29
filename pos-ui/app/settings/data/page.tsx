"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { AlertCircle, Download, FileUp, LoaderCircle, RotateCcw } from "lucide-react";
import { SettingsPage } from "@/components/admin/SettingsPage";
import { InfoDisclosure } from "@/components/InfoDisclosure";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { exportStoreProductsCsv } from "@/lib/product-export";

type SampleCounts = {
  products: number;
  sales: number;
  customers: number;
  suppliers: number;
};

type SampleDataStatus = {
  initialDataMode: "sample" | "import" | "empty" | string;
  state: "active" | "failed" | "not_seeded" | "import_pending" | "empty" | string;
  canReset: boolean;
  confirmPhrase: string;
  outletId?: number;
  datasetKey?: string | null;
  datasetVersion?: string | null;
  sourceStoreKey?: string | null;
  seededAt?: string | null;
  autoRefresh?: boolean;
  autoRefreshLabel?: string | null;
  lastError?: string | null;
  stats?: {
    datasetVersion?: string;
    sourceStoreKey?: string;
    windowDays?: number;
    counts?: Record<string, number>;
  } | null;
  currentCounts?: SampleCounts | null;
};

function modeLabel(mode: string) {
  if (mode === "sample") return "Sample data";
  if (mode === "import") return "Import your POS data";
  return "Start empty";
}

export default function SettingsDataPage() {
  const { user } = useAuth();
  const isAdmin = Boolean(user?.isAdmin);
  const [status, setStatus] = useState<SampleDataStatus | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [confirm, setConfirm] = useState("");
  const [resetting, setResetting] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [exportBusy, setExportBusy] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setStatus(await api.get<SampleDataStatus>("/api/tenant/sample-data/status"));
    } catch (cause) {
      setStatus(null);
      setError(cause instanceof ApiError ? cause.message : "Could not load initial data status.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  async function resetSample() {
    if (!status?.canReset || !isAdmin || resetting) return;
    setResetting(true);
    setError(null);
    setNotice(null);
    try {
      const result = await api.post<SampleDataStatus>("/api/tenant/sample-data/reset", {
        confirmation: confirm,
      });
      setStatus(result);
      setConfirm("");
      setNotice("Sample data was restored to the baseline for this outlet.");
    } catch (cause) {
      setError(cause instanceof ApiError ? cause.message : "Could not restore sample data.");
    } finally {
      setResetting(false);
    }
  }

  async function exportProducts() {
    setExportBusy(true);
    setError(null);
    try {
      await exportStoreProductsCsv();
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not export products.");
    } finally {
      setExportBusy(false);
    }
  }

  const counts = status?.currentCounts;
  const phraseMatches = Boolean(status?.confirmPhrase)
    && confirm.trim().toUpperCase() === status?.confirmPhrase.toUpperCase();

  return (
    <SettingsPage title="Data" activeHref="/settings/data">
      <div className="grid gap-6">
        {error && (
          <div role="alert" className="flex flex-wrap items-start justify-between gap-2 rounded-lg border border-red-200 bg-red-50 px-3 py-2.5 text-sm text-red-900">
            <span className="flex items-start gap-2"><AlertCircle size={16} className="mt-0.5 shrink-0" />{error}</span>
            <button type="button" onClick={() => void load()} disabled={loading} className="inline-flex min-h-10 items-center gap-2 rounded-md border border-red-300 bg-white px-3 py-1.5 font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-60">
              {loading ? <LoaderCircle size={14} className="animate-spin" /> : null}
              {loading ? "Retrying…" : "Retry"}
            </button>
          </div>
        )}
        {notice && (
          <div role="status" className="rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2.5 text-sm text-emerald-950">
            {notice}
          </div>
        )}

        <section className="rounded-lg border border-[var(--oh-border)] bg-white p-4 shadow-[var(--oh-shadow-card)]">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-base font-semibold text-[var(--oh-text)]">Starting data</h2>
            {!loading && status ? (
              <span className="inline-flex items-center rounded-full border border-[var(--oh-border)] bg-[var(--oh-surface)] px-2.5 py-1 text-xs font-medium text-[var(--oh-text-secondary)]">
                {modeLabel(status.initialDataMode)}
              </span>
            ) : null}
          </div>
          {loading ? (
            <p role="status" aria-live="polite" aria-busy="true" className="mt-4 inline-flex items-center gap-2 text-sm text-[var(--oh-muted)]">
              <LoaderCircle size={16} className="animate-spin" /> Checking starting data…
            </p>
          ) : status ? (
            <div className="mt-4 space-y-3">
              {status.state === "active" && (
                <>
                  <p className="text-sm text-[var(--oh-text-secondary)]">
                    Sample data is active in your first outlet. It is an anonymous sample snapshot, not linked to a live
                    store or Shopfront sync.
                  </p>
                  {status.autoRefresh ? (
                    <p className="rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-950">
                      Auto-refresh: {status.autoRefreshLabel || "on a daily schedule"}. Changes are temporary.
                    </p>
                  ) : (
                    <p className="text-sm text-[var(--oh-text-secondary)]">
                      Edits are saved. Restore the baseline only when you choose.
                    </p>
                  )}
                  {counts && (
                    <p className="text-sm text-[var(--oh-text-secondary)]">
                      {counts.products.toLocaleString("en-AU")} products · {counts.sales.toLocaleString("en-AU")} sales ·{" "}
                      {counts.customers.toLocaleString("en-AU")} customers · {counts.suppliers.toLocaleString("en-AU")} suppliers
                    </p>
                  )}
                  <InfoDisclosure summary="Dataset details">
                    <dl className="grid gap-x-4 gap-y-1 sm:grid-cols-[7rem_1fr]">
                      <dt className="text-[var(--oh-muted)]">Snapshot</dt>
                      <dd className="break-words">{status.datasetVersion || status.stats?.datasetVersion || "—"}</dd>
                      <dt className="text-[var(--oh-muted)]">Source</dt>
                      <dd className="break-words">{status.sourceStoreKey || status.stats?.sourceStoreKey || "—"}</dd>
                      {status.seededAt ? (
                        <>
                          <dt className="text-[var(--oh-muted)]">Seeded</dt>
                          <dd className="break-words">{status.seededAt}</dd>
                        </>
                      ) : null}
                      {status.stats?.windowDays ? (
                        <>
                          <dt className="text-[var(--oh-muted)]">Sales history</dt>
                          <dd>
                            {status.stats.windowDays} days, shifted to this outlet&rsquo;s setup date. Used for forecasting,
                            pricing and replenishment.
                          </dd>
                        </>
                      ) : null}
                    </dl>
                  </InfoDisclosure>
                </>
              )}

              {(status.state === "queued" || status.state === "running") && (
                <div className="space-y-2 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-2 text-sm text-[var(--oh-text-secondary)]">
                  <p className="inline-flex items-center gap-2 font-medium text-[var(--oh-text)]">
                    <LoaderCircle size={16} className="animate-spin" /> Sample data is being prepared…
                  </p>
                  <p>This usually takes under a minute. Refresh or check the preparation status.</p>
                  <Link href="/onboarding/sample" className="inline-flex font-semibold text-[var(--oh-primary)] underline underline-offset-2">
                    Open preparation status
                  </Link>
                </div>
              )}

              {status.state === "failed" && (
                <div className="rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-950">
                  <p className="font-medium">We could not finish creating the sample data. Your store and sign-in still work.</p>
                  {status.lastError && <p className="mt-1 break-words text-xs opacity-80">{status.lastError}</p>}
                  <p className="mt-1 text-xs">Use &ldquo;Restore sample baseline&rdquo; below to try again, or contact support.</p>
                </div>
              )}

              {status.state === "not_seeded" && (
                <p className="rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-950">
                  Sample data has not been created yet. Contact support if this persists.
                </p>
              )}

              {status.state === "import_pending" && (
                <div className="space-y-2 text-sm text-[var(--oh-text-secondary)]">
                  <p>You chose your own POS data. This store stays empty so real products, stock and sales are not mixed with samples.</p>
                  <Link href="/onboarding/import" className="inline-flex min-h-11 items-center rounded-md bg-[var(--oh-primary)] px-4 font-semibold text-white hover:bg-[var(--oh-primary-hover)]">
                    Continue to import data
                  </Link>
                </div>
              )}

              {status.state === "empty" && (
                <div className="space-y-2 text-sm text-[var(--oh-text-secondary)]">
                  <p>This store started without sample data. You can import your catalogue from a file or connect a data source.</p>
                  <Link href="/onboarding/import" className="font-semibold text-[var(--oh-primary)] underline underline-offset-2">
                    See data import options
                  </Link>
                </div>
              )}

              {status.canReset && (
                <div className="space-y-3 border-t border-[var(--oh-border)] pt-3">
                  <h3 className="text-sm font-semibold text-[var(--oh-text)]">Restore sample baseline</h3>
                  <p className="text-sm text-amber-900">
                    <strong>Permanently deletes</strong> this outlet&rsquo;s catalogue, stock, sales, customers, suppliers,
                    categories and payment methods, then restores the original sample. Other outlets, users and settings are
                    kept.
                  </p>
                  {isAdmin ? (
                    <div className="space-y-2">
                      <label className="block text-sm text-[var(--oh-text)]">
                        Type <span className="font-semibold">{status.confirmPhrase}</span> to confirm
                        <input
                          value={confirm}
                          onChange={(event) => setConfirm(event.target.value)}
                          className="mt-1 h-11 w-full max-w-md rounded-md border border-[var(--oh-border)] px-3 text-sm outline-none focus:border-[var(--oh-primary)]"
                          autoComplete="off"
                          spellCheck={false}
                        />
                      </label>
                      <button
                        type="button"
                        onClick={() => void resetSample()}
                        disabled={resetting || !phraseMatches}
                        className="inline-flex min-h-11 items-center gap-2 rounded-md border border-red-300 bg-red-50 px-4 text-sm font-semibold text-red-900 hover:bg-red-100 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50"
                      >
                        {resetting ? <LoaderCircle size={16} className="animate-spin" /> : <RotateCcw size={16} />}
                        {resetting ? "Restoring…" : "Restore sample baseline"}
                      </button>
                    </div>
                  ) : (
                    <p className="text-sm text-[var(--oh-muted)]">Only a store administrator can restore the sample baseline.</p>
                  )}
                </div>
              )}
            </div>
          ) : null}
        </section>

        <section className="rounded-lg border border-[var(--oh-border)] bg-white p-4 shadow-[var(--oh-shadow-card)]">
          <h2 className="text-base font-semibold text-[var(--oh-text)]">Catalogue</h2>
          <p className="mt-1 text-sm text-[var(--oh-muted)]">
            Import or export products as CSV. Import does not change stock; receive or adjust stock afterward.
          </p>
          <div className="mt-4 flex flex-wrap gap-2">
            <Link
              href="/products?import=1"
              className="inline-flex min-h-11 items-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
            >
              <FileUp size={16} /> Import products
            </Link>
            <button
              type="button"
              onClick={() => void exportProducts()}
              disabled={exportBusy}
              className="inline-flex min-h-11 items-center gap-2 rounded-md border border-[var(--oh-border)] bg-white px-4 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50"
            >
              {exportBusy ? <LoaderCircle size={16} className="animate-spin" /> : <Download size={16} />}
              Export products
            </button>
            <a
              href="/product-import-template.csv"
              download
              className="inline-flex min-h-11 items-center gap-2 rounded-md border border-[var(--oh-border)] bg-white px-4 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
            >
              Download template
            </a>
          </div>
        </section>

        <section className="rounded-lg border border-[var(--oh-border)] bg-white p-4 shadow-[var(--oh-shadow-card)]">
          <h2 className="text-base font-semibold text-[var(--oh-text)]">Next steps</h2>
          <ul className="mt-2 list-disc space-y-1 pl-5 text-sm text-[var(--oh-text-secondary)]">
            <li>After import, set opening stock with a receipt or stock adjustment.</li>
            <li>To sync automatically, connect your current POS in Settings → Integrations.</li>
          </ul>
          <InfoDisclosure summary="Trial teardown" className="mt-3 bg-[var(--oh-surface)]">
            <p>
              Deleting a trial store from the platform console removes the store host. It does not delete the Orithos company
              records.
            </p>
          </InfoDisclosure>
        </section>
      </div>
    </SettingsPage>
  );
}
