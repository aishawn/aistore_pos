"use client";

import { CheckCircle2, Clock3, LoaderCircle, RefreshCw } from "lucide-react";
import {
  historyCoverageLabel,
  salesHistoryEtaLabel,
  shopfrontStage,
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

function StageIcon({ state }: { state?: string | null }) {
  if (state === "ready") return <CheckCircle2 size={18} className="text-emerald-600" aria-hidden="true" />;
  if (state === "running") return <LoaderCircle size={18} className="animate-spin text-[var(--oh-primary)]" aria-hidden="true" />;
  if (state === "retrying") return <RefreshCw size={18} className="text-amber-700" aria-hidden="true" />;
  return <Clock3 size={18} className="text-[var(--oh-muted)]" aria-hidden="true" />;
}

function StageRow({
  title,
  detail,
  stage,
}: {
  title: string;
  detail: string;
  stage: ShopfrontSyncStage | null;
}) {
  const state = stage?.state ?? "waiting";
  return (
    <li className="flex items-start gap-3 py-3 first:pt-0 last:pb-0" data-stage={stage?.key} data-stage-state={state}>
      <span className="mt-0.5 shrink-0"><StageIcon state={state} /></span>
      <div className="min-w-0 flex-1">
        <div className="flex flex-wrap items-baseline justify-between gap-x-2 gap-y-0.5">
          <p className="text-sm font-semibold text-[var(--oh-text)]">{title}</p>
          <span className={`text-[11px] font-semibold ${state === "ready" ? "text-emerald-700" : state === "retrying" ? "text-amber-700" : "text-[var(--oh-muted)]"}`}>
            {stageStatusLabel(stage)}
          </span>
        </div>
        <p role="status" aria-live="polite" className="mt-0.5 text-sm leading-5 text-[var(--oh-text-secondary)]">{detail}</p>
      </div>
    </li>
  );
}

/**
 * The only three-stage progress list owners need. There is deliberately no
 * overall percentage and no completion estimate for the open-ended history
 * backfill. The API supplies the measured window for the 90-day history.
 */
export function ShopfrontStageList({ sync, lastBusinessDate }: { sync: ShopfrontSyncStatus; lastBusinessDate?: string | null }) {
  const snapshot = shopfrontStage(sync, "snapshot");
  const sales = shopfrontStage(sync, "sales90d");
  const history = shopfrontStage(sync, "fullHistory");
  const snapshotDetail = snapshot?.state === "ready"
    ? `Available · products, current stock and the latest completed business day${lastBusinessDate ? ` (${lastBusinessDate})` : ""}`
    : snapshot?.state === "running"
      ? "Preparing products, current stock and recent sales"
      : snapshot?.state === "retrying"
        ? "Paused — an automatic retry is scheduled"
        : "Waiting to start in the background";
  return (
    <ol aria-label="Store data sync stages" className="divide-y divide-[var(--oh-border)]">
      <StageRow title="Store snapshot" detail={snapshotDetail} stage={snapshot} />
      <StageRow title="90-day sales history" detail={salesHistoryEtaLabel(sales, sync.nextRunAt)} stage={sales} />
      <StageRow title="Earlier sales history" detail={historyCoverageLabel(history)} stage={history} />
    </ol>
  );
}
