"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { AlertTriangle, ArrowRight, CheckCircle2, ShieldCheck } from "lucide-react";
import { InfoDisclosure } from "@/components/InfoDisclosure";
import { api, apiFailureMessage } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { useRequestedReturnPath } from "@/lib/use-auth-return-path";

type ActivationPreflight = {
  canExecute: boolean;
  mappedProducts: number;
  snapshotRows: number;
  openingStockProducts: number;
  inventoryRunId?: number | null;
  inventoryFetchedAt?: string | null;
  externalEpochId?: number | null;
  connectorSourceId?: number | null;
  sellableProducts: number;
  registers: number;
  paymentMethods: number;
  blockers: string[];
  warnings: string[];
};

type Activation = {
  id: number;
  status: string;
  preflight: ActivationPreflight;
  executedAt?: string | null;
  scheduledFor?: string | null;
};

type MigrationGuidance = {
  eligible: boolean;
  recommended: boolean;
  answersReceived: number;
  requiredAnswers: number;
  deepDataReady: boolean;
  coverageDays: number;
  trialStatus: string;
};

export default function ActivatePosPage() {
  const { user, ready } = useAuth();
  const requestedReturnPath = useRequestedReturnPath();
  const returnTo = requestedReturnPath ?? "/dashboard";
  const storeModeHref = requestedReturnPath
    ? `/settings/store-mode?next=${encodeURIComponent(requestedReturnPath)}`
    : "/settings/store-mode";
  const [activation, setActivation] = useState<Activation | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirmed, setConfirmed] = useState(false);
  const [scheduleFor, setScheduleFor] = useState("");
  const [latest, setLatest] = useState<Activation | null>(null);
  const [guidance, setGuidance] = useState<MigrationGuidance | null>(null);
  const [workspaceState, setWorkspaceState] = useState<{ aiOnlyPreview?: boolean } | null>(null);
  const [workspaceStateReady, setWorkspaceStateReady] = useState(false);

  useEffect(() => {
    if (!ready || !user) return;
    let active = true;
    void api.get<{ aiOnlyPreview?: boolean }>("/api/workspace/state")
      .then((value) => { if (active) setWorkspaceState(value); })
      .catch(() => { if (active) setWorkspaceState(null); })
      .finally(() => { if (active) setWorkspaceStateReady(true); });
    return () => { active = false; };
  }, [ready, user]);

  useEffect(() => {
    if (!ready || !user) return;
    let active = true;
    void api.get<Activation | null>("/api/pos-activation/latest")
      .then((value) => {
        if (!active) return;
        setLatest(value);
        if (user.workspaceMode === "AI_ONLY" && value
            && (value.status === "SCHEDULED" || value.status === "PREVIEWED")) {
          setActivation(value);
        }
      })
      .catch(() => { if (active) setLatest(null); });
    return () => { active = false; };
  }, [ready, user]);
  useEffect(() => {
    if (!ready || !user || user.workspaceMode !== "AI_ONLY") return;
    let active = true;
    void api.get<MigrationGuidance>("/api/pos-activation/guidance")
      .then((value) => { if (active) setGuidance(value); })
      .catch(() => { if (active) setGuidance(null); });
    return () => { active = false; };
  }, [ready, user]);

  if (!ready) {
    return <p role="status" className="p-6 text-sm text-[var(--oh-muted)]">Loading…</p>;
  }
  if (user?.workspaceMode !== "AI_ONLY") {
    return (
      <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--oh-surface)] p-6">
        <div className="mx-auto max-w-3xl rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
          <h1 className="text-xl font-semibold">You are already using Orithos POS</h1>
          <p className="mt-2 text-sm text-[var(--oh-text-secondary)]">This outlet already uses the Orithos native ledger.</p>
          {!user?.isAdmin ? (
            <p className="mt-3 text-sm text-[var(--oh-text-secondary)]">
              Only a store administrator can undo the switch or change the store mode.
            </p>
          ) : latest?.status === "LIVE" ? (
            <div className="mt-4 rounded-lg border border-[var(--oh-border)] p-4">
              <h2 className="text-sm font-semibold">Changed your mind before your first sale?</h2>
              <p className="mt-1 text-sm text-[var(--oh-text-secondary)]">
                You can undo this switch only while there are no native sales and stock still equals the opening snapshot.
                Undo returns this outlet to AI-only and makes the existing POS the authority again.
              </p>
              <button
                type="button"
                disabled={busy}
                onClick={() => void undo()}
                className="mt-3 min-h-10 rounded-md border border-[var(--oh-border-strong)] px-3 text-sm font-semibold disabled:opacity-50"
              >
                {busy ? "Checking and undoing…" : "Undo switch (before first native sale)"}
              </button>
            </div>
          ) : latest?.status === "UNDONE" ? (
            <p className="mt-3 text-sm text-[var(--oh-text-secondary)]">The last cutover was undone. The outlet is back on its external POS authority.</p>
          ) : null}
          {error ? <p role="alert" className="mt-3 rounded-md border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-800">{error}</p> : null}
          <Link href="/dashboard" className="mt-4 inline-flex text-sm font-semibold text-[var(--oh-primary)] underline">Go to dashboard</Link>
        </div>
      </main>
    );
  }
  if (!workspaceStateReady) {
    return <p role="status" className="p-6 text-sm text-[var(--oh-muted)]">Loading…</p>;
  }
  if (workspaceState?.aiOnlyPreview) {
    return (
      <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--oh-surface)] p-6">
        <div className="mx-auto max-w-3xl rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
          <h1 className="text-xl font-semibold">AI-only preview is on</h1>
          <p className="mt-2 text-sm leading-6 text-[var(--oh-text-secondary)]">
            This outlet is in a read-only AI-only preview over its Orithos ledger. Checkout is still
            handled by Orithos POS; switching back resumes it immediately on the same ledger.
          </p>
          {user?.isAdmin ? (
            <Link href={storeModeHref} className="mt-4 inline-flex min-h-11 items-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white no-underline">
              Go to Store mode
              <ArrowRight size={16} aria-hidden="true" />
            </Link>
          ) : (
            <p className="mt-3 text-sm text-[var(--oh-muted)]">Only a store administrator can switch back to Orithos POS.</p>
          )}
        </div>
      </main>
    );
  }
  if (!user?.isAdmin) {
    return (
      <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--oh-surface)] p-6">
        <p className="mx-auto max-w-3xl text-sm text-[var(--oh-text-secondary)]">Only a store administrator can review or execute the switch to Orithos POS.</p>
      </main>
    );
  }

  async function createPreview() {
    setBusy(true);
    setError(null);
    setActivation(null);
    setConfirmed(false);
    try {
      setActivation(await api.post<Activation>("/api/pos-activation/preview"));
    } catch (err) {
      setError(apiFailureMessage(err, "We couldn’t prepare the activation preview.", "Session expired"));
    } finally {
      setBusy(false);
    }
  }

  async function execute() {
    if (!activation || !confirmed) return;
    setBusy(true);
    setError(null);
    try {
      await api.post<Activation>(`/api/pos-activation/${activation.id}/execute`);
      // Continue to the page that sent the user here after the mode changed.
      window.location.assign(returnTo);
    } catch (err) {
      setError(apiFailureMessage(err, "The switch did not complete. Your store is still AI-only.", "Session expired"));
    } finally {
      setBusy(false);
    }
  }

  async function cancel() {
    if (!activation) return;
    setBusy(true);
    try {
      await api.post(`/api/pos-activation/${activation.id}/cancel`);
      setActivation(null);
      setConfirmed(false);
    } catch (err) {
      setError(apiFailureMessage(err, "We couldn’t cancel this preview.", "Session expired"));
    } finally {
      setBusy(false);
    }
  }

  async function schedule() {
    if (!activation || !scheduleFor) return;
    setBusy(true);
    setError(null);
    try {
      const scheduledFor = new Date(scheduleFor).toISOString();
      setActivation(await api.post<Activation>(`/api/pos-activation/${activation.id}/schedule`, { scheduledFor }));
      setConfirmed(false);
    } catch (err) {
      setError(apiFailureMessage(err, "We couldn’t schedule this activation.", "Session expired"));
    } finally {
      setBusy(false);
    }
  }

  async function undo() {
    if (!latest || busy) return;
    setBusy(true);
    setError(null);
    try {
      await api.post<Activation>(`/api/pos-activation/${latest.id}/undo`);
      window.location.assign("/ai");
    } catch (err) {
      setError(apiFailureMessage(err, "The switch cannot be undone automatically.", "Session expired"));
    } finally {
      setBusy(false);
    }
  }

  const preflight = activation?.preflight;

  return (
    <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--oh-surface)] px-4 py-5 text-[var(--oh-text)] sm:px-6 sm:py-7">
      <div className="mx-auto w-full max-w-4xl">
        <header className="max-w-3xl">
          <p className="text-[13px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">Switch to Orithos POS</p>
          <h1 className="oh-type-title mt-2">Use Orithos for checkout</h1>
          <p className="mt-2 text-[15px] leading-6 text-[var(--oh-muted)]">
            Move this outlet to Orithos checkout when you&apos;re ready. Your current POS stays active until you confirm.
          </p>
        </header>

        <InfoDisclosure summary="What carries over when you switch" className="mt-4 bg-[var(--oh-surface-elevated)]">
          <ul className="list-disc space-y-1.5 pl-4 text-[13px] leading-5">
            <li>Only this outlet changes. Other outlets stay AI-only.</li>
            <li>Mapped products and AI history continue.</li>
            <li>The final complete stock snapshot becomes opening stock.</li>
            <li>The old POS connection becomes history-only and can no longer update current stock.</li>
          </ul>
        </InfoDisclosure>

        {!activation && guidance?.eligible ? (
          <section aria-labelledby="guidance-title" className="mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
            <h2 id="guidance-title" className="text-base font-semibold">
              {guidance.recommended ? "The AI habit is working — you can review a switch." : "Keep using Orithos AI first."}
            </h2>
            <p className="mt-1 max-w-3xl text-sm leading-6 text-[var(--oh-text-secondary)]">
              {guidance.recommended
                ? "Your data and AI answers are ready. Guidance only — preview when you're ready."
                : "A good time to switch is once your data is ready and the assistant has proved useful. Guidance only."}
            </p>
            <ul className="mt-3 grid gap-2 text-sm sm:grid-cols-3">
              <li className="flex items-start gap-2 rounded-lg border border-[var(--oh-border)] p-3">
                <CheckCircle2 size={17} className={guidance.trialStatus === "TRIAL" ? "mt-0.5 shrink-0 text-emerald-700" : "mt-0.5 shrink-0 text-[var(--oh-muted)]"} aria-hidden="true" />
                <span><span className="font-semibold">Full data picture</span><br />{guidance.trialStatus === "TRIAL" ? "90-day history ready." : "Still loading."}</span>
              </li>
              <li className="flex items-start gap-2 rounded-lg border border-[var(--oh-border)] p-3">
                <CheckCircle2 size={17} className={guidance.deepDataReady ? "mt-0.5 shrink-0 text-emerald-700" : "mt-0.5 shrink-0 text-[var(--oh-muted)]"} aria-hidden="true" />
                <span><span className="font-semibold">Deep advice</span><br />{guidance.deepDataReady ? `Available with ${guidance.coverageDays} days imported.` : "Still being prepared."}</span>
              </li>
              <li className="flex items-start gap-2 rounded-lg border border-[var(--oh-border)] p-3">
                <CheckCircle2 size={17} className={guidance.answersReceived >= guidance.requiredAnswers ? "mt-0.5 shrink-0 text-emerald-700" : "mt-0.5 shrink-0 text-[var(--oh-muted)]"} aria-hidden="true" />
                <span><span className="font-semibold">Real AI value</span><br />{guidance.answersReceived} of {guidance.requiredAnswers} answers received.</span>
              </li>
            </ul>
          </section>
        ) : null}

        {!activation ? (
          <section className="mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
            <h2 className="text-base font-semibold">Preview first — nothing changes yet</h2>
            <p className="mt-1.5 text-sm leading-6 text-[var(--oh-text-secondary)]">
              We check store authority, the latest stock snapshot, mapped products and checkout readiness. You can confirm
              only when nothing is blocking.
            </p>
            <button
              type="button"
              disabled={busy}
              onClick={() => void createPreview()}
              className="mt-4 inline-flex min-h-11 items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white disabled:opacity-50"
            >
              {busy ? "Checking…" : "Prepare activation preview"}
              <ArrowRight size={16} aria-hidden="true" />
            </button>
          </section>
        ) : null}

        {error ? <p role="alert" className="mt-4 rounded-md border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-800">{error}</p> : null}

        {activation && preflight ? (
          <section className="mt-6 space-y-4 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h2 className="text-base font-semibold">Activation preview #{activation.id}</h2>
              <span className={`rounded-full border px-2.5 py-1 text-xs font-semibold ${preflight.canExecute ? "border-amber-200 bg-amber-50 text-amber-800" : "border-rose-200 bg-rose-50 text-rose-800"}`}>
                {activation.status === "SCHEDULED" ? "Scheduled" : preflight.canExecute ? "Ready for your confirmation" : "Blocked"}
              </span>
            </div>

            <dl className="grid grid-cols-2 gap-2 sm:grid-cols-4">
              <div className="rounded-lg border border-[var(--oh-border)] p-3"><dt className="text-xs text-[var(--oh-muted)]">Mapped products</dt><dd className="mt-1 text-lg font-semibold">{preflight.mappedProducts}</dd></div>
              <div className="rounded-lg border border-[var(--oh-border)] p-3"><dt className="text-xs text-[var(--oh-muted)]">Opening stock products</dt><dd className="mt-1 text-lg font-semibold">{preflight.openingStockProducts}</dd></div>
              <div className="rounded-lg border border-[var(--oh-border)] p-3"><dt className="text-xs text-[var(--oh-muted)]">Native sellable now</dt><dd className="mt-1 text-lg font-semibold">{preflight.sellableProducts}</dd></div>
              <div className="rounded-lg border border-[var(--oh-border)] p-3"><dt className="text-xs text-[var(--oh-muted)]">Registers / payments</dt><dd className="mt-1 text-lg font-semibold">{preflight.registers} / {preflight.paymentMethods}</dd></div>
            </dl>
            <p className="text-xs text-[var(--oh-muted)]">
              Final stock snapshot run #{preflight.inventoryRunId ?? "—"}{preflight.inventoryFetchedAt ? ` · captured ${new Date(preflight.inventoryFetchedAt).toLocaleString()}` : ""}
            </p>

            {preflight.blockers.length > 0 ? (
              <div className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">
                <p className="flex items-center gap-2 font-semibold"><AlertTriangle size={16} aria-hidden="true" />Blockers — the switch cannot run yet</p>
                <ul className="mt-2 list-disc space-y-1 pl-5">
                  {preflight.blockers.map((blocker) => <li key={blocker}>{blocker}</li>)}
                </ul>
              </div>
            ) : (
              <p className="flex items-center gap-2 rounded-lg border border-emerald-200 bg-emerald-50 p-3 text-sm text-emerald-800"><CheckCircle2 size={16} aria-hidden="true" />The opening stock baseline is complete and unambiguous.</p>
            )}

            {preflight.warnings.length > 0 ? (
              <div className="rounded-lg border border-amber-200 bg-amber-50 p-3 text-sm text-amber-900">
                <p className="flex items-center gap-2 font-semibold"><AlertTriangle size={16} aria-hidden="true" />After switching you will still need to</p>
                <ul className="mt-2 list-disc space-y-1 pl-5">
                  {preflight.warnings.map((warning) => <li key={warning}>{warning}</li>)}
                </ul>
              </div>
            ) : null}

            <div className="flex flex-wrap gap-2">
              <button type="button" disabled={busy} onClick={() => void createPreview()} className="min-h-10 rounded-md border border-[var(--oh-border-strong)] px-3 text-sm font-semibold disabled:opacity-50">Refresh preview</button>
              <button type="button" disabled={busy} onClick={() => void cancel()} className="min-h-10 rounded-md border border-[var(--oh-border-strong)] px-3 text-sm font-semibold disabled:opacity-50">Cancel preview</button>
            </div>

            {preflight.canExecute && activation.status === "SCHEDULED" ? (
              <div className="space-y-3 rounded-lg border border-amber-200 bg-amber-50 p-4 text-sm text-amber-900">
                <p className="font-semibold">
                  Scheduled for {activation.scheduledFor ? new Date(activation.scheduledFor).toLocaleString() : "the selected time"}.
                </p>
                <p>
                  When due, Orithos re-checks the snapshot and authority, then switches. If either changed, the attempt
                  fails and your store stays AI-only.
                </p>
                <button type="button" disabled={busy} onClick={() => void cancel()} className="min-h-10 rounded-md border border-amber-300 bg-white px-3 text-sm font-semibold disabled:opacity-50">
                  Cancel scheduled activation
                </button>
              </div>
            ) : null}

            {preflight.canExecute && activation.status !== "SCHEDULED" ? (
              <div className="space-y-3 rounded-lg border border-[var(--oh-border)] p-4">
                <label className="flex cursor-pointer items-start gap-3 text-sm">
                  <input type="checkbox" className="mt-1" checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)} />
                  <span>
                    I understand this outlet switches to Orithos POS immediately. The old POS connection becomes
                    history-only, current stock comes from this final snapshot, and automatic undo ends after the first
                    Orithos sale.
                  </span>
                </label>
                <button
                  type="button"
                  disabled={busy || !confirmed}
                  onClick={() => void execute()}
                  className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white disabled:opacity-50"
                >
                  <ShieldCheck size={17} aria-hidden="true" />
                  {busy ? "Switching…" : "Activate Orithos POS"}
                </button>
                <div className="border-t border-[var(--oh-border)] pt-3">
                  <p className="text-sm font-semibold">Or schedule it for after the store closes</p>
                  <div className="mt-2 flex flex-wrap items-end gap-2">
                    <label className="text-sm">
                      <span className="mb-1 block text-xs text-[var(--oh-text-secondary)]">Local date and time</span>
                      <input
                        type="datetime-local"
                        value={scheduleFor}
                        onChange={(e) => setScheduleFor(e.target.value)}
                        className="min-h-10 rounded-md border border-[var(--oh-border-strong)] px-3 text-sm"
                      />
                    </label>
                    <button
                      type="button"
                      disabled={busy || !scheduleFor}
                      onClick={() => void schedule()}
                      className="min-h-10 rounded-md border border-[var(--oh-border-strong)] px-3 text-sm font-semibold disabled:opacity-50"
                    >
                      {busy ? "Scheduling…" : "Schedule activation"}
                    </button>
                  </div>
                  <p className="mt-2 text-xs text-[var(--oh-text-muted,var(--oh-muted))]">
                    If stock or authority changed by then, the activation fails instead of switching on stale data.
                  </p>
                </div>
              </div>
            ) : null}
          </section>
        ) : null}
      </div>
    </main>
  );
}
