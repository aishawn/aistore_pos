"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { AlertTriangle, CheckCircle2, Clock3, KeyRound, LoaderCircle, RefreshCw, Store } from "lucide-react";
import { api, apiFailureMessage } from "@/lib/api";
import { InfoDisclosure } from "@/components/InfoDisclosure";
import { ShopfrontStageList } from "@/components/ShopfrontStageList";
import type { ShopfrontSyncStatus } from "@/lib/shopfront-sync-status";
import {
  markSnapshotReadyNotice,
  shouldHandoffSnapshotReady,
  snapshotReady,
} from "@/lib/shopfront-snapshot-handoff";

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
  sync?: ShopfrontSyncStatus | null;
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
  const router = useRouter();
  const [view, setView] = useState<ConnectionView | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState<"save" | "test" | "sync" | null>(null);
  const [editing, setEditing] = useState(false);
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [vendor, setVendor] = useState("");
  const previousSnapshotReady = useRef<boolean | null>(null);
  const handoffStarted = useRef(false);
  const load = useCallback(async (silent = false) => {
    try {
      const next = await api.get<ConnectionView>("/api/integrations/shopfront-ai");
      const nextSnapshotReady = snapshotReady(next.sync);
      if (!handoffStarted.current) {
        if (shouldHandoffSnapshotReady(previousSnapshotReady.current, nextSnapshotReady)) {
          handoffStarted.current = true;
          markSnapshotReadyNotice();
          setView(next);
          router.replace("/ai");
          return;
        }
        previousSnapshotReady.current = nextSnapshotReady;
      }
      setView(next);
      if (next.shopfrontVendor) setVendor(next.shopfrontVendor);
      if (!silent) setLoadError(null);
    } catch (cause) {
      if (!silent) {
        setLoadError(apiFailureMessage(cause, "Shopfront connection status is unavailable right now.",
          "Your session expired. Sign in again."));
      }
    }
  }, [router]);

  useEffect(() => { void load(); }, [load]);
  useEffect(() => {
    if (!view?.connected) return;
    const timer = window.setInterval(() => void load(true), view.pending ? 4000 : 8000);
    return () => window.clearInterval(timer);
  }, [view?.connected, view?.pending, load]);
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
              Read-only sync for products, stock and sales. Nothing is written back to Shopfront.
            </p>
            {view.shopfrontVendor ? (
              <p className="mt-1 text-xs text-[var(--oh-muted)]">
                Store: {view.shopfrontVendor}.onshopfront.com.au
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
          <dl className="mt-4 grid gap-2 sm:grid-cols-3">
            <div className="rounded-lg border border-[var(--oh-border)] px-3 py-2.5">
              <dt className="text-xs text-[var(--oh-muted)]">Last successful sync</dt>
              <dd className="mt-1 text-sm font-semibold">{when(view.lastSuccessAt)}</dd>
            </div>
            <div className="rounded-lg border border-[var(--oh-border)] px-3 py-2.5">
              <dt className="text-xs text-[var(--oh-muted)]">Next automatic sync</dt>
              <dd className="mt-1 text-sm font-semibold">{when(view.nextRunAt)}</dd>
            </div>
            <div className="rounded-lg border border-[var(--oh-border)] px-3 py-2.5">
              <dt className="text-xs text-[var(--oh-muted)]">Schedule</dt>
              <dd className="mt-1 text-sm font-semibold">Every {view.intervalMinutes ?? 60} minutes</dd>
            </div>
          </dl>
          {snapshotReady(view.sync) ? (
            <div className="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-emerald-200 bg-emerald-50/70 p-4">
              <div className="min-w-0">
                <p className="text-sm font-semibold text-emerald-900">Snapshot ready</p>
                <p className="mt-0.5 text-sm leading-5 text-emerald-800">
                  Your first snapshot report is ready on AI Today. The 90-day sales history and earlier
                  sales keep syncing in the background.
                </p>
              </div>
              <Link href="/ai" className={PRIMARY}>Open AI Today</Link>
            </div>
          ) : null}
          {view.sync?.stages?.length ? (
            <div className="mt-4 rounded-xl border border-[var(--oh-primary)]/25 bg-[var(--oh-primary)]/5 p-4 sm:p-5" aria-label="Store data sync">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="text-base font-semibold text-[var(--oh-text)]">Store data</h3>
                <span className="text-xs text-[var(--oh-muted)]">Updates automatically</span>
              </div>
              <div className="mt-1.5">
                <ShopfrontStageList sync={view.sync} />
              </div>
              <p className="mt-2 flex items-start gap-1.5 border-t border-[var(--oh-border)] pt-2.5 text-xs leading-5 text-[var(--oh-muted)]">
                <Clock3 size={14} className="mt-0.5 shrink-0" aria-hidden="true" />
                <span>Sync continues if you leave this page.</span>
              </p>
            </div>
          ) : view.pending ? (
            <div role="status" className="mt-4 flex items-center gap-2 rounded-xl border border-[var(--oh-primary)]/25 bg-[var(--oh-primary)]/5 p-4 text-sm text-[var(--oh-text-secondary)]">
              <LoaderCircle size={16} className="animate-spin text-[var(--oh-primary)]" aria-hidden="true" />
              Syncing in the background. You can leave this page; status updates automatically.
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
            </div>
          ) : null}
        </>
      ) : null}

      {showForm ? (
        <form onSubmit={(event) => void saveAndTest(event)} className="mt-5 grid gap-4 rounded-lg border border-[var(--oh-border)] p-4">
          <div>
            <h3 className="text-sm font-semibold text-[var(--oh-text)]">
              {view.connected ? "Update Shopfront sign-in" : "Connect Shopfront"}
            </h3>
            <p className="mt-1 text-sm leading-6 text-[var(--oh-text-secondary)]">
              Use this store&apos;s Shopfront sign-in. The password is encrypted, never shown again and never sent to the AI model.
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
            We test the sign-in, then start a read-only sync automatically.
          </p>
        </form>
      ) : null}

      <InfoDisclosure summary="What gets imported, and when?" className="mt-4 bg-[var(--oh-surface)]">
        <ul className="list-disc space-y-1.5 pl-4 text-[13px] leading-5">
          <li>First snapshot: the full product catalogue, current stock and the last completed business day of sales.</li>
          <li>When the snapshot is ready, Orithos opens AI Today and you can view the first report in the Orithos Assistant sidebar.</li>
          <li>The 90-day sales history and earlier sales keep syncing in the background. AI answers and detailed reports unlock when 90-day sales history is ready.</li>
        </ul>
      </InfoDisclosure>
    </section>
  );
}
