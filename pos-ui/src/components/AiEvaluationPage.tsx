"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { AlertTriangle, ClipboardCheck, RefreshCw } from "lucide-react";
import { api, apiFailureMessage } from "@/lib/api";
import { useAuth } from "@/lib/auth";

type DecisionType = "REPLENISHMENT" | "PRICING";
type FeedbackAction = "ACCEPTED" | "ADJUSTED" | "REJECTED";
type Snapshot = {
  id: string;
  type: DecisionType;
  dataAsOf: string;
  computedAt: string;
  configVersion: string;
  status: string;
  decision: unknown;
  dataQuality: unknown;
};

const labels: Record<DecisionType, string> = {
  REPLENISHMENT: "Replenishment",
  PRICING: "Pricing",
};

export function AiEvaluationPage() {
  const { ready, hasPermission } = useAuth();
  const [type, setType] = useState<DecisionType>("REPLENISHMENT");
  const [snapshots, setSnapshots] = useState<Snapshot[]>([]);
  const [loading, setLoading] = useState(true);
  const [running, setRunning] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const canReplenish = hasPermission("stock.replenishment");
  const canPrice = hasPermission("ai.price_suggestions");
  const visibleTypes = useMemo(() => ([
    ...(canReplenish ? ["REPLENISHMENT" as const] : []),
    ...(canPrice ? ["PRICING" as const] : []),
  ]), [canPrice, canReplenish]);
  const selectedType = visibleTypes.includes(type) ? type : visibleTypes[0] ?? "REPLENISHMENT";

  const load = useCallback(async (selected: DecisionType) => {
    setLoading(true);
    setError(null);
    try {
      const rows = await api.get<Snapshot[]>("/api/ai/decisions", { type: selected, limit: 30 });
      setSnapshots(rows);
    } catch (cause) {
      setError(apiFailureMessage(cause, "Could not load decision history.", "Please sign in again."));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (!ready || visibleTypes.length === 0) return;
    let active = true;
    api.get<Snapshot[]>("/api/ai/decisions", { type: selectedType, limit: 30 })
      .then((rows) => { if (active) { setSnapshots(rows); setError(null); } })
      .catch((cause) => { if (active) setError(apiFailureMessage(cause, "Could not load decision history.", "Please sign in again.")); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [ready, selectedType, visibleTypes.length]);

  async function runPreview() {
    setRunning(true);
    setError(null);
    setNotice(null);
    try {
      await api.post(`/api/ai/decisions/${selectedType.toLowerCase()}/preview`);
      setNotice("Read-only preview saved to the decision audit history.");
      await load(selectedType);
    } catch (cause) {
      setError(apiFailureMessage(cause, "Could not create a preview.", "Please sign in again."));
    } finally {
      setRunning(false);
    }
  }

  if (!ready) return <p role="status" className="p-6 text-sm text-[var(--oh-muted)]">Loading evaluation lab…</p>;
  if (visibleTypes.length === 0) return <p className="p-6 text-sm text-[var(--oh-muted)]">You do not have access to store decision reviews.</p>;

  return (
    <main className="oh-workspace-main min-h-full bg-[var(--oh-surface)] px-4 py-5 text-[var(--oh-text)] sm:px-6 sm:py-7">
      <div className="mx-auto w-full max-w-6xl">
        <header className="flex flex-wrap items-end justify-between gap-4">
          <div className="max-w-2xl">
            <p className="text-[13px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">Retail AI Evaluation Lab</p>
            <h1 className="oh-type-title mt-2">Shadow decisions & audit</h1>
            <p className="mt-2 text-sm leading-6 text-[var(--oh-muted)]">
              Review store-scoped previews, their data quality, and human feedback. These records never create purchase orders or change prices.
            </p>
          </div>
          <button type="button" onClick={() => void runPreview()} disabled={running}
            className="inline-flex min-h-11 items-center gap-2 rounded-lg bg-[var(--oh-primary)] px-4 py-2 text-sm font-semibold text-white disabled:opacity-60">
            <ClipboardCheck size={17} aria-hidden="true" />
            {running ? "Saving preview…" : `Run ${labels[selectedType]} preview`}
          </button>
        </header>

        <div className="mt-6 flex flex-wrap items-center gap-2" role="tablist" aria-label="Decision type">
          {visibleTypes.map((option) => (
            <button key={option} role="tab" aria-selected={selectedType === option} type="button"
              onClick={() => { setLoading(true); setType(option); }}
              className={`rounded-full border px-4 py-2 text-sm font-medium ${selectedType === option ? "border-[var(--oh-primary)] bg-[var(--oh-orange-light)] text-[var(--oh-primary)]" : "border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]"}`}>
              {labels[option]}
            </button>
          ))}
          <button type="button" onClick={() => void load(selectedType)} disabled={loading}
            className="ml-auto inline-flex items-center gap-2 rounded-lg border border-[var(--oh-border)] px-3 py-2 text-sm disabled:opacity-50">
            <RefreshCw size={15} aria-hidden="true" /> Refresh
          </button>
        </div>

        {notice && <p role="status" className="mt-4 rounded-lg border border-emerald-300 bg-emerald-50 p-3 text-sm text-emerald-900">{notice}</p>}
        {error && <p role="alert" className="mt-4 rounded-lg border border-red-300 bg-red-50 p-3 text-sm text-red-900">{error}</p>}
        {loading ? <p role="status" className="mt-6 text-sm text-[var(--oh-muted)]">Loading decision history…</p> : snapshots.length === 0 ? (
          <p className="mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 text-sm text-[var(--oh-muted)]">No saved previews for this store yet.</p>
        ) : (
          <section aria-label={`${labels[selectedType]} decision history`} className="mt-5 grid gap-4">
            {snapshots.map((snapshot) => <DecisionCard key={snapshot.id} snapshot={snapshot} onFeedback={async () => load(selectedType)} />)}
          </section>
        )}
        <p className="mt-6 flex items-start gap-2 text-xs leading-5 text-[var(--oh-muted)]">
          <AlertTriangle size={15} className="mt-0.5 shrink-0" aria-hidden="true" />
          Preview values require human review. Feedback is audit data only and does not apply a price or place an order.
        </p>
      </div>
    </main>
  );
}

function DecisionCard({ snapshot, onFeedback }: { snapshot: Snapshot; onFeedback: () => Promise<void> }) {
  const [action, setAction] = useState<FeedbackAction>("ACCEPTED");
  const [note, setNote] = useState("");
  const [adjusted, setAdjusted] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submitFeedback() {
    setSaving(true);
    setError(null);
    try {
      const after = action === "ADJUSTED" ? JSON.parse(adjusted) : null;
      await api.post(`/api/ai/decisions/${snapshot.id}/feedback`, {
        action, before: snapshot.decision, after, note: note.trim() || null,
      });
      await onFeedback();
    } catch (cause) {
      setError(cause instanceof SyntaxError ? "Enter the adjusted value as valid JSON." : apiFailureMessage(cause, "Could not save feedback.", "Please sign in again."));
    } finally {
      setSaving(false);
    }
  }

  return (
    <article className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 shadow-[var(--oh-shadow-card)] sm:p-5">
      <div className="flex flex-wrap justify-between gap-2">
        <div>
          <h2 className="text-sm font-semibold">{labels[snapshot.type]} · {snapshot.status}</h2>
          <p className="mt-1 text-xs text-[var(--oh-muted)]">As of {formatDate(snapshot.dataAsOf)} · generated {formatDate(snapshot.computedAt)} · {snapshot.configVersion}</p>
        </div>
        <code className="max-w-48 truncate text-xs text-[var(--oh-muted)]" title={snapshot.id}>{snapshot.id}</code>
      </div>
      <div className="mt-4 grid gap-3 lg:grid-cols-2">
        <JsonBlock title="Decision" value={snapshot.decision} />
        <JsonBlock title="Data quality" value={snapshot.dataQuality} />
      </div>
      <div className="mt-4 grid gap-3 border-t border-[var(--oh-border)] pt-4 md:grid-cols-[180px_1fr_auto]">
        <label className="text-xs font-medium">Feedback
          <select value={action} onChange={(event) => setAction(event.target.value as FeedbackAction)} className="mt-1 block min-h-10 w-full rounded-md border border-[var(--oh-border)] bg-white px-2 text-sm">
            <option value="ACCEPTED">Accept</option><option value="ADJUSTED">Adjust</option><option value="REJECTED">Reject</option>
          </select>
        </label>
        <label className="text-xs font-medium">Reason or note
          <input value={note} onChange={(event) => setNote(event.target.value)} maxLength={2000} className="mt-1 block min-h-10 w-full rounded-md border border-[var(--oh-border)] bg-white px-3 text-sm" placeholder="Optional review note" />
        </label>
        <button type="button" disabled={saving} onClick={() => void submitFeedback()} className="self-end rounded-lg border border-[var(--oh-border)] px-4 py-2 text-sm font-semibold disabled:opacity-50">{saving ? "Saving…" : "Save feedback"}</button>
      </div>
      {action === "ADJUSTED" && <label className="mt-3 block text-xs font-medium">Adjusted value (JSON)
        <textarea value={adjusted} onChange={(event) => setAdjusted(event.target.value)} rows={3} className="mt-1 block w-full rounded-md border border-[var(--oh-border)] bg-white p-3 font-mono text-xs" placeholder='{"items": []}' />
      </label>}
      {error && <p role="alert" className="mt-3 text-sm text-red-700">{error}</p>}
    </article>
  );
}

function JsonBlock({ title, value }: { title: string; value: unknown }) {
  return <details className="min-w-0 rounded-lg border border-[var(--oh-border)] p-3" open={title === "Data quality"}>
    <summary className="cursor-pointer text-xs font-semibold">{title}</summary>
    <pre className="mt-2 max-h-80 overflow-auto whitespace-pre-wrap break-words text-xs leading-5">{JSON.stringify(value, null, 2)}</pre>
  </details>;
}

function formatDate(value: string) {
  const parsed = new Date(value);
  return Number.isNaN(parsed.valueOf()) ? value : parsed.toLocaleString();
}
