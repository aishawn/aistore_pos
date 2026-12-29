"use client";

import { CheckCircle2, Clock3, LoaderCircle, RefreshCw } from "lucide-react";
import {
  etaReadyWindowLabel,
  etaWindowLabel,
  historyCoverageLabel,
  salesHistoryEtaLabel,
  shopfrontStage,
  shopfrontSyncSummary,
  snapshotElapsedLabel,
  SNAPSHOT_TYPICAL_DURATION,
  type ShopfrontSyncStage,
  type ShopfrontSyncStatus,
} from "@/lib/shopfront-sync-status";

function stageStatusLabel(stage: ShopfrontSyncStage | null): string {
  switch (stage?.state) {
    case "ready": return "Ready";
    case "running": return "In progress";
    case "retrying": return "Retry scheduled";
    case "queued": return "Queued";
    default: return "Waiting";
  }
}

function StageIcon({ state, size = 18 }: { state?: string | null; size?: number }) {
  if (state === "ready") return <CheckCircle2 size={size} className="text-emerald-600" aria-hidden="true" />;
  if (state === "running") return <LoaderCircle size={size} className="animate-spin text-[var(--oh-primary)]" aria-hidden="true" />;
  if (state === "retrying") return <RefreshCw size={size} className="text-amber-700" aria-hidden="true" />;
  return <Clock3 size={size} className="text-[var(--oh-muted)]" aria-hidden="true" />;
}

function statusBadgeClass(state: string): string {
  if (state === "ready") return "border-emerald-200 bg-emerald-50 text-emerald-700";
  if (state === "running") return "border-[var(--oh-primary)]/25 bg-[var(--oh-primary)]/10 text-[var(--oh-primary)]";
  if (state === "retrying") return "border-amber-200 bg-amber-50 text-amber-800";
  return "border-[var(--oh-border)] bg-[var(--oh-surface-muted)] text-[var(--oh-muted)]";
}

function stageSurface(state: string, focused: boolean): string {
  if (state === "ready") return "border-emerald-200/80 bg-emerald-50/60";
  if (state === "retrying") return "border-amber-200 bg-amber-50/60";
  if (focused) return "border-[var(--oh-primary)]/35 bg-[var(--oh-surface-elevated)] shadow-sm";
  return "border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]/60";
}

function stageIconSurface(state: string): string {
  if (state === "ready") return "bg-emerald-100/80";
  if (state === "running") return "bg-[var(--oh-primary)]/10";
  if (state === "retrying") return "bg-amber-100/80";
  return "bg-[var(--oh-surface-muted)]";
}

function summarySurface(tone: "complete" | "active" | "attention"): string {
  if (tone === "complete") return "border-emerald-200 bg-emerald-50/70";
  if (tone === "attention") return "border-amber-200 bg-amber-50/70";
  return "border-[var(--oh-primary)]/20 bg-[var(--oh-surface-elevated)]";
}

function summaryIconSurface(tone: "complete" | "active" | "attention"): string {
  if (tone === "complete") return "bg-emerald-100 text-emerald-700";
  if (tone === "attention") return "bg-amber-100 text-amber-800";
  return "bg-[var(--oh-primary)]/10 text-[var(--oh-primary)]";
}

function StageRow({
  title,
  detail,
  stage,
  focused,
}: {
  title: string;
  detail: string;
  stage: ShopfrontSyncStage | null;
  focused: boolean;
}) {
  const state = stage?.state ?? "waiting";
  return (
    <li
      className={`rounded-xl border px-3 py-3 transition-colors sm:px-4 ${stageSurface(state, focused)}`}
      data-stage={stage?.key}
      data-stage-state={state}
      aria-current={focused ? "step" : undefined}
    >
      <div className="flex items-start gap-3">
        <span className={`mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-full ${stageIconSurface(state)}`}>
          <StageIcon state={state} />
        </span>
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center justify-between gap-x-2 gap-y-1">
            <p className="text-[15px] font-semibold leading-5 text-[var(--oh-text)]">{title}</p>
            <span className={`inline-flex shrink-0 items-center rounded-full border px-2.5 py-0.5 text-[11px] font-semibold leading-4 ${statusBadgeClass(state)}`}>
              {stageStatusLabel(stage)}
            </span>
          </div>
          <p className="mt-1 text-sm leading-5 text-[var(--oh-text-secondary)]">{detail}</p>
        </div>
      </div>
    </li>
  );
}

/**
 * Only measured waits get a clock or minute range. A running snapshot shows
 * its total window, live remaining range, elapsed time and expected clock
 * window. Past the measured window it says so rather than inventing a number.
 */
function TimingCallout({ stage, snapshot }: { stage: ShopfrontSyncStage | null; snapshot: boolean }) {
  if (stage?.state !== "running") return null;
  const remaining = etaWindowLabel(stage.eta, { more: true });
  const elapsed = snapshot ? snapshotElapsedLabel(stage) : null;
  const readyWindow = etaReadyWindowLabel(stage.eta);
  if (!remaining && !readyWindow) return null;
  const context = [
    snapshot ? `Typically ${SNAPSHOT_TYPICAL_DURATION} in total` : null,
    elapsed,
  ].filter(Boolean).join(" · ");
  return (
    <div className="mt-3 rounded-xl border border-[var(--oh-primary)]/15 bg-[var(--oh-primary)]/5 px-3 py-2.5">
      {remaining ? (
        <p className="flex items-center gap-1.5 text-sm font-semibold text-[var(--oh-primary)]">
          <Clock3 size={15} className="shrink-0" aria-hidden="true" />
          <span>{remaining}</span>
        </p>
      ) : null}
      {context ? <p className="mt-0.5 text-xs leading-5 text-[var(--oh-text-secondary)]">{context}</p> : null}
      {readyWindow ? <p className="text-xs leading-5 text-[var(--oh-muted)]">{readyWindow}</p> : null}
    </div>
  );
}

/**
 * The one place owners read what is ready, what is happening now and what
 * happens next. No overall percentage or guessed history countdown: every
 * minute or clock range comes from the backend's measured stage window.
 */
export function ShopfrontStageList({ sync, lastBusinessDate }: { sync: ShopfrontSyncStatus; lastBusinessDate?: string | null }) {
  const snapshot = shopfrontStage(sync, "snapshot");
  const sales = shopfrontStage(sync, "sales90d");
  const history = shopfrontStage(sync, "fullHistory");
  const summary = shopfrontSyncSummary(sync);
  const stages = [snapshot, sales, history];
  const focusedStage = stages[summary.step - 1] ?? null;
  const complete = summary.tone === "complete";
  const snapshotDetail = snapshot?.state === "ready"
    ? `Products, current stock and sales for the latest completed business day${lastBusinessDate ? ` (${lastBusinessDate})` : ""} are available.`
    : snapshot?.state === "running"
      ? "Products, current stock and recent sales."
      : snapshot?.state === "retrying"
        ? "Paused — an automatic retry is scheduled."
        : snapshot?.state === "queued"
          ? "Waiting to start automatically."
          : "Waiting to start in the background.";
  return (
    <div className="space-y-3">
      <div className={`rounded-2xl border p-4 sm:p-5 ${summarySurface(summary.tone)}`}>
        <div className="flex items-start gap-3">
          <span className={`flex h-10 w-10 shrink-0 items-center justify-center rounded-full ${summaryIconSurface(summary.tone)}`}>
            {complete ? <CheckCircle2 size={20} aria-hidden="true" /> : <StageIcon state={focusedStage?.state} size={20} />}
          </span>
          <div className="min-w-0 flex-1">
            <p className="text-[11px] font-semibold uppercase tracking-[0.14em] text-[var(--oh-muted)]">
              {complete ? "Setup complete" : `Step ${summary.step} of ${summary.total}`}
            </p>
            <p role="status" aria-live="polite" className="mt-0.5 text-base font-semibold leading-6 text-[var(--oh-text)] sm:text-lg">
              {summary.title}
            </p>
            <p className="mt-1 text-sm leading-6 text-[var(--oh-text-secondary)]">{summary.description}</p>
          </div>
        </div>
        <TimingCallout stage={focusedStage} snapshot={summary.step === 1 && !complete} />
        <div className="mt-4 grid grid-cols-3 gap-1.5" aria-hidden="true">
          {stages.map((stage, index) => {
            const state = stage?.state ?? "waiting";
            const bar = state === "ready"
              ? "bg-emerald-500"
              : state === "retrying"
                ? "bg-amber-500"
                : !complete && index === summary.step - 1
                  ? "bg-[var(--oh-primary)]"
                  : "bg-[var(--oh-border)]";
            return <span key={stage?.key ?? index} className={`h-1.5 rounded-full transition-colors ${bar}`} />;
          })}
        </div>
      </div>
      <ol aria-label="Store data sync stages" className="space-y-2.5">
        <StageRow title="Store snapshot" detail={snapshotDetail} stage={snapshot} focused={!complete && summary.step === 1} />
        <StageRow title="90-day sales history" detail={salesHistoryEtaLabel(sales, sync.nextRunAt)} stage={sales} focused={!complete && summary.step === 2} />
        <StageRow title="Earlier sales history" detail={historyCoverageLabel(history)} stage={history} focused={!complete && summary.step === 3} />
      </ol>
    </div>
  );
}
