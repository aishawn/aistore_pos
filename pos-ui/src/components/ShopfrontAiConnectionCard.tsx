"use client";

import { useCallback, useEffect, useState } from "react";
import { AlertTriangle, CheckCircle2, Clock3, KeyRound, LoaderCircle, RefreshCw, Store } from "lucide-react";
import { api, apiFailureMessage } from "@/lib/api";
import { pendingSyncScope, syncProgressDisplay, type ShopfrontSyncProgress } from "@/lib/shopfront-sync-progress";

type ConnectionView = {
  connected: boolean;
  exists?: boolean;
  sourceId?: number;
  name?: string;
  crawlerStoreKey?: string;
  shopfrontVendor?: string | null;
  status?: string;
  intervalMinutes?: number;
  lastSuccessAt?: string | null;
  nextRunAt?: string | null;
  lastStatus?: string | null;
  lastErrorCode?: string | null;
  lastError?: string | null;
  pending?: boolean;
  pendingKind?: string | null;
  pendingJobId?: number | null;
  pendingFromDate?: string | null;
  pendingToDate?: string | null;
  progress?: ShopfrontSyncProgress | null;
  initialSalesDone?: boolean;
  lastFullSnapshotAt?: string | null;
  lastCompletedAt?: string | null;
};

function when(value?: string | null): string {
  if (!value) return "—";
  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime()) ? String(value) : parsed.toLocaleString();
}

const INPUT = "min-h-11 w-full rounded-md border border-[var(--oh-border-strong)] bg-white px-3 text-sm text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/20 disabled:opacity-60";
const PRIMARY = "inline-flex min-h-11 items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white disabled:cursor-wait disabled:opacity-50";
const SECONDARY = "inline-flex min-h-10 items-center justify-center gap-2 rounded-md border border-[var(--oh-border-strong)] px-3 text-sm font-semibold text-[var(--oh-text)] disabled:cursor-wait disabled:opacity-50";

/**
 * Reuses the crawler's existing encrypted Shopfront sign-in and scheduler.
 * The browser only talks to Orithos; the password is forwarded once to the
 * crawler and never stored by the POS connector credential store.
 */
export function ShopfrontAiConnectionCard({ onChanged }: { onChanged?: () => void }) {
  const [view, setView] = useState<ConnectionView | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState<"save" | "test" | "sync" | null>(null);
  const [editing, setEditing] = useState(false);
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [vendor, setVendor] = useState("");
  const [clock, setClock] = useState<number | null>(null);

  const load = useCallback(async (silent = false) => {
    try {
      const next = await api.get<ConnectionView>("/api/integrations/shopfront-ai");
      setView(next);
      setClock(Date.now());
      if (next.shopfrontVendor) setVendor(next.shopfrontVendor);
      if (!silent) setLoadError(null);
    } catch (cause) {
      if (!silent) {
        setLoadError(apiFailureMessage(cause, "Shopfront connection status is unavailable right now.",
          "Your session expired. Sign in again."));
      }
    }
  }, []);

  useEffect(() => { void load(); }, [load]);
  useEffect(() => {
    if (!view?.connected) return;
    const timer = window.setInterval(() => void load(true), view.pending ? 4000 : 8000);
    return () => window.clearInterval(timer);
  }, [view?.connected, view?.pending, load]);
  useEffect(() => {
    if (!view?.pending) return;
    const timer = window.setInterval(() => setClock(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [view?.pending]);

  async function saveAndTest(event: React.FormEvent) {
    event.preventDefault();
    if (busy || !vendor.trim() || !username.trim() || !password) {
      setActionError("Enter the Shopfront store subdomain, username and password.");
      return;
    }
    setBusy("save");
    setActionError(null);
    setNotice(null);
    try {
      const next = await api.put<ConnectionView>("/api/integrations/shopfront-ai/credentials", {
        username: username.trim(),
        password,
        vendor: vendor.trim(),
      });
      setView(next);
      setClock(Date.now());
      setUsername("");
      setPassword("");
      setEditing(false);
      setNotice("Connection verified. The first read-only sync has been queued.");
      onChanged?.();
    } catch (cause) {
      setActionError(apiFailureMessage(cause, "Shopfront did not accept the connection. Try again.", "Session expired"));
      setPassword("");
      await load(true);
    } finally {
      setBusy(null);
    }
  }

  async function testConnection() {
    setBusy("test");
    setActionError(null);
    setNotice(null);
    try {
      setView(await api.post<ConnectionView>("/api/integrations/shopfront-ai/test"));
      setNotice("Connection verified.");
    } catch (cause) {
      setActionError(apiFailureMessage(cause, "The connection test failed. Try again.", "Session expired"));
      await load(true);
    } finally {
      setBusy(null);
    }
  }

  async function syncNow() {
    setBusy("sync");
    setActionError(null);
    setNotice(null);
    try {
      setView(await api.post<ConnectionView>("/api/integrations/shopfront-ai/sync-now"));
      setClock(Date.now());
      setNotice("Sync queued. This card and the imported-data status will update automatically.");
    } catch (cause) {
      setActionError(apiFailureMessage(cause, "The sync could not be started. Try again.", "Session expired"));
    } finally {
      setBusy(null);
    }
  }

  if (view === null) {
    return (
      <section className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
        <p role="status" className="text-sm text-[var(--oh-muted)]">Loading Shopfront connection…</p>
      </section>
    );
  }

  const showForm = !view.connected || editing;
  const pendingScope = view.pending
    ? pendingSyncScope(view.pendingKind, view.pendingFromDate, view.pendingToDate) : null;
  const progress = view.pending ? syncProgressDisplay(view.progress, clock) : null;

  return (
    <section className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex min-w-0 items-start gap-3">
          <div className="grid size-11 shrink-0 place-items-center rounded-xl bg-[var(--oh-primary)]/10 text-[var(--oh-primary)]">
            <Store size={21} aria-hidden="true" />
          </div>
          <div className="min-w-0">
            <h2 className="text-lg font-semibold text-[var(--oh-text)]">Shopfront SCA</h2>
            <p className="mt-1 max-w-2xl text-sm leading-6 text-[var(--oh-text-secondary)]">
              Connect the Shopfront account for this store. Orithos reads products, stock and sales on a schedule and never
              writes back to Shopfront. Your first snapshot loads the full product catalogue, current stock and the last
              completed business day of sales. Orithos then backfills the latest 90 days of sales, so you can try AI while
              history catches up.
            </p>
            {view.shopfrontVendor ? (
              <p className="mt-1 text-xs text-[var(--oh-muted)]">
                Shopfront store: {view.shopfrontVendor}.onshopfront.com.au
              </p>
            ) : null}
          </div>
        </div>
        <span className={`rounded-full border px-2.5 py-1 text-xs font-semibold ${view.connected
          ? "border-emerald-200 bg-emerald-50 text-emerald-800"
          : "border-amber-200 bg-amber-50 text-amber-800"}`}>
          {view.connected ? "Connected" : "Not connected"}
        </span>
      </div>

      {loadError ? <p role="alert" className="mt-4 rounded-md border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-800">{loadError}</p> : null}
      {actionError ? <p role="alert" className="mt-4 rounded-md border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-800">{actionError}</p> : null}
      {notice ? <p role="status" className="mt-4 rounded-md border border-emerald-200 bg-emerald-50 px-3 py-2 text-sm text-emerald-800">{notice}</p> : null}
      {view.lastError && !actionError ? (
        <p role="alert" className="mt-4 flex items-start gap-2 rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-900">
          <AlertTriangle size={16} className="mt-0.5 shrink-0" aria-hidden="true" />
          <span><strong>Sync needs attention.</strong> {view.lastError}</span>
        </p>
      ) : null}

      {view.connected ? (
        <>
          <dl className="mt-5 grid gap-3 sm:grid-cols-3">
            <div className="rounded-lg border border-[var(--oh-border)] p-3">
              <dt className="text-xs text-[var(--oh-muted)]">Last successful sync</dt>
              <dd className="mt-1 text-sm font-semibold">{when(view.lastSuccessAt)}</dd>
            </div>
            <div className="rounded-lg border border-[var(--oh-border)] p-3">
              <dt className="text-xs text-[var(--oh-muted)]">Next automatic sync</dt>
              <dd className="mt-1 text-sm font-semibold">{pendingScope?.title ?? when(view.nextRunAt)}</dd>
            </div>
            <div className="rounded-lg border border-[var(--oh-border)] p-3">
              <dt className="text-xs text-[var(--oh-muted)]">Schedule</dt>
              <dd className="mt-1 text-sm font-semibold">Every {view.intervalMinutes ?? 60} minutes</dd>
            </div>
          </dl>
          {view.pending && pendingScope && progress ? (
            <div className="mt-4 rounded-xl border border-[var(--oh-primary)]/25 bg-[var(--oh-primary)]/5 p-4 sm:p-5" aria-label="Shopfront sync progress">
              <div className="flex items-start gap-3">
                <div className={`grid size-9 shrink-0 place-items-center rounded-lg ${progress.needsAttention
                  ? "bg-amber-100 text-amber-800"
                  : "bg-[var(--oh-primary)]/10 text-[var(--oh-primary)]"}`}>
                  {progress.needsAttention
                    ? <AlertTriangle size={18} aria-hidden="true" />
                    : <LoaderCircle size={18} className="animate-spin" aria-hidden="true" />}
                </div>
                <div className="min-w-0 flex-1">
                  <p className="text-[11px] font-semibold uppercase tracking-[0.12em] text-[var(--oh-primary)]">
                    {progress.needsAttention ? "Sync needs attention" : "Sync in progress"}
                  </p>
                  <h3 className="mt-0.5 text-base font-semibold text-[var(--oh-text)]">{pendingScope.title}</h3>
                  <p className="mt-1 text-sm leading-6 text-[var(--oh-text-secondary)]">{pendingScope.summary}</p>
                </div>
              </div>
              <div className="mt-4">
                <div className="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
                  <p role="status" aria-live="polite" className="text-sm font-semibold text-[var(--oh-text)]">
                    {progress.label}{progress.needsAttention ? "" : "…"}
                  </p>
                  {progress.percent !== null ? (
                    <span className="text-sm font-semibold tabular-nums text-[var(--oh-primary)]">{progress.percent}%</span>
                  ) : null}
                </div>
                {progress.percent !== null ? (
                  <div role="progressbar" aria-valuemin={0} aria-valuemax={100} aria-valuenow={progress.percent}
                    aria-valuetext={`${progress.label}: ${progress.percent}%${progress.detail ? `. ${progress.detail}` : ""}`}
                    className="mt-2 h-2.5 w-full overflow-hidden rounded-full bg-[var(--oh-primary)]/15">
                    <div className="h-full rounded-full bg-[var(--oh-primary)] transition-[width] duration-500 ease-out"
                      style={{ width: `${progress.percent}%` }} />
                  </div>
                ) : (
                  <div role="progressbar" aria-label={progress.label} aria-valuetext={progress.detail ?? "Sync is running"}
                    className="relative mt-2 h-2.5 w-full overflow-hidden rounded-full bg-[var(--oh-primary)]/15">
                    <div className="shopfront-sync-indeterminate absolute inset-y-0 left-0 w-2/5 rounded-full bg-[var(--oh-primary)]" />
                  </div>
                )}
                {(progress.detail || progress.elapsedText) ? (
                  <div className="mt-2 flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-[var(--oh-text-secondary)]">
                    {progress.detail ? <span>{progress.detail}</span> : null}
                    {progress.etaText ? (
                      <span className="inline-flex items-center gap-1.5 font-medium text-[var(--oh-text)]">
                        <Clock3 size={14} aria-hidden="true" /> {progress.etaText}
                      </span>
                    ) : progress.percent !== null && !progress.needsAttention ? (
                      <span className="inline-flex items-center gap-1.5">
                        <Clock3 size={14} aria-hidden="true" /> Calculating time remaining…
                      </span>
                    ) : null}
                    {progress.elapsedText ? <span className="tabular-nums">{progress.elapsedText}</span> : null}
                  </div>
                ) : null}
                {progress.percent !== null && progress.etaText ? (
                  <p className="mt-1 text-[11px] leading-5 text-[var(--oh-muted)]">
                    Estimated from the average speed of the current stage; it adjusts as the sync continues.
                  </p>
                ) : null}
              </div>
              {pendingScope.next ? (
                <p className="mt-3 rounded-lg border border-[var(--oh-border)] bg-white/60 px-3 py-2 text-xs leading-5 text-[var(--oh-text-secondary)]">
                  {pendingScope.next}
                </p>
              ) : null}
              <p className="mt-3 flex items-start gap-1.5 text-xs leading-5 text-[var(--oh-muted)]">
                <Clock3 size={14} className="mt-0.5 shrink-0" aria-hidden="true" />
                <span>Read-only. This card refreshes automatically; you can leave this page and syncing will continue.</span>
              </p>
            </div>
          ) : null}
          {!view.pending && !editing ? (
            <div className="mt-4 flex flex-wrap items-center gap-2">
              <button type="button" className={PRIMARY} disabled={busy !== null} onClick={() => void syncNow()}>
                {busy === "sync" ? <LoaderCircle size={16} className="animate-spin" aria-hidden="true" /> : <RefreshCw size={16} aria-hidden="true" />}
                {busy === "sync" ? "Starting…" : "Sync now"}
              </button>
              <button type="button" className={SECONDARY} disabled={busy !== null} onClick={() => void testConnection()}>
                {busy === "test" ? <LoaderCircle size={16} className="animate-spin" aria-hidden="true" /> : <CheckCircle2 size={16} aria-hidden="true" />}
                {busy === "test" ? "Testing…" : "Test connection"}
              </button>
              <button type="button" className={SECONDARY} disabled={busy !== null || view.pending} onClick={() => setEditing(true)}>
                <KeyRound size={16} aria-hidden="true" />
                Update sign-in
              </button>
              <span className="inline-flex items-center gap-1.5 text-xs text-[var(--oh-muted)]">
                <Clock3 size={14} aria-hidden="true" /> Scheduled by Orithos
              </span>
            </div>
          ) : null}
        </>
      ) : null}

      {showForm ? (
        <form onSubmit={(event) => void saveAndTest(event)} className="mt-5 grid gap-4 rounded-lg border border-[var(--oh-border)] p-4">
          <div>
            <h3 className="text-sm font-semibold text-[var(--oh-text)]">
              {view.connected || view.exists ? "Shopfront connection" : "Connect Shopfront"}
            </h3>
            <p className="mt-1 text-sm leading-6 text-[var(--oh-text-secondary)]">
              Use the Shopfront username and password for this store. The password is stored encrypted by the Shopfront
              crawler and is never shown again or sent to the AI model.
            </p>
          </div>
          <div className="grid gap-3 sm:grid-cols-2">
            <label className="grid gap-1.5 text-sm sm:col-span-2">
              <span className="font-medium">Shopfront store subdomain</span>
              <div className="flex items-center overflow-hidden rounded-md border border-[var(--oh-border-strong)] bg-white focus-within:border-[var(--oh-primary)] focus-within:ring-2 focus-within:ring-[var(--oh-primary)]/20">
                <input className="min-h-11 min-w-0 flex-1 bg-transparent px-3 text-sm text-[var(--oh-text)] outline-none disabled:opacity-60"
                  value={vendor} onChange={(event) => setVendor(event.target.value.toLowerCase().replace(/[^a-z0-9-]/g, ""))}
                  placeholder="sca" autoCapitalize="none" spellCheck={false} disabled={busy !== null} />
                <span className="shrink-0 border-l border-[var(--oh-border)] px-3 py-2 text-xs text-[var(--oh-muted)]">.onshopfront.com.au</span>
              </div>
            </label>
            <label className="grid gap-1.5 text-sm">
              <span className="font-medium">Shopfront username</span>
              <input className={INPUT} value={username} onChange={(event) => setUsername(event.target.value)}
                autoComplete="username" disabled={busy !== null} />
            </label>
            <label className="grid gap-1.5 text-sm">
              <span className="font-medium">Shopfront password</span>
              <input className={INPUT} type="password" value={password} onChange={(event) => setPassword(event.target.value)}
                autoComplete="current-password" disabled={busy !== null} />
            </label>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button type="submit" className={PRIMARY} disabled={busy !== null || !vendor.trim() || !username.trim() || !password}>
              {busy === "save" ? <LoaderCircle size={16} className="animate-spin" aria-hidden="true" /> : <KeyRound size={16} aria-hidden="true" />}
              {busy === "save" ? "Saving and testing…" : "Save and test"}
            </button>
            {view.connected ? (
              <button type="button" className={SECONDARY} disabled={busy !== null} onClick={() => {
                setEditing(false); setUsername(""); setPassword(""); setActionError(null);
              }}>Cancel</button>
            ) : null}
          </div>
          <p className="text-xs leading-5 text-[var(--oh-muted)]">
            A successful test verifies Shopfront access. A verified connection queues the first read-only sync automatically;
            later syncs continue in the background on the crawler schedule.
          </p>
        </form>
      ) : null}
    </section>
  );
}
