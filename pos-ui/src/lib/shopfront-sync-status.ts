/**
 * Owner-facing Shopfront sync status. The backend owns readiness and ETA
 * measurements; this module only turns them into capability language. It
 * deliberately never derives a completion estimate from a percentage.
 */

export type ShopfrontSyncStageState = "ready" | "running" | "queued" | "waiting" | "retrying" | string;

export type ShopfrontSyncEta = {
  minutesMin?: number | null;
  minutesMax?: number | null;
  earliestReadyAt?: string | null;
  latestReadyAt?: string | null;
};

export type ShopfrontSyncStage = {
  key: "snapshot" | "sales90d" | "fullHistory" | string;
  state?: ShopfrontSyncStageState | null;
  startedAt?: string | null;
  completedAt?: string | null;
  eta?: ShopfrontSyncEta | null;
  progress?: {
    earliestDate?: string | null;
    targetStart?: string | null;
  } | null;
};

export type ShopfrontSyncCapabilities = {
  basicSnapshot?: string | null;
  sales90d?: string | null;
  fullHistory?: string | null;
};

export type ShopfrontSyncStatus = {
  stage?: string | null;
  pendingKind?: string | null;
  initialSnapshotDone?: boolean;
  initialSalesDone?: boolean;
  salesCoverageDays?: number | null;
  targetCoverageDays?: number | null;
  lastCompletedAt?: string | null;
  nextRunAt?: string | null;
  backfillStartedAt?: string | null;
  lastErrorCode?: string | null;
  capabilities?: ShopfrontSyncCapabilities | null;
  stages?: ShopfrontSyncStage[] | null;
};

export type ShopfrontSyncReadiness = {
  sourceId: number;
  sync?: ShopfrontSyncStatus | null;
  sales?: { lastBusinessDate?: string | null } | null;
};

export function shopfrontStage(
  sync: ShopfrontSyncStatus | null | undefined,
  key: "snapshot" | "sales90d" | "fullHistory",
): ShopfrontSyncStage | null {
  return sync?.stages?.find((stage) => stage.key === key) ?? null;
}

/** Returns null when there is no measured estimate yet — never a guess. */
export function etaWindowLabel(eta: ShopfrontSyncEta | null | undefined, options: { more?: boolean } = {}): string | null {
  const min = Number(eta?.minutesMin);
  const max = Number(eta?.minutesMax);
  if (!Number.isFinite(min) || !Number.isFinite(max) || min <= 0 || max <= 0) return null;
  const tail = options.more ? "more " : "";
  if (min === max) return `About ${min} ${tail}minute${min === 1 ? "" : "s"}`;
  return `About ${min}–${max} ${tail}minutes`;
}

function timeOf(value: string | null | undefined): string | null {
  if (!value) return null;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return null;
  return date.toLocaleTimeString("en-AU", { hour: "numeric", minute: "2-digit" });
}

/** The measured window for the 90-day history, or an honest wait/retry note. */
export function salesHistoryEtaLabel(stage: ShopfrontSyncStage | null, nextRunAt?: string | null): string {
  if (!stage) return "Waiting for the store snapshot";
  switch (stage.state) {
    case "ready":
      return "90-day answers and detailed reports are ready";
    case "running": {
      const measured = etaWindowLabel(stage.eta, { more: true });
      return measured ?? "Still working in the background — no reliable time estimate right now";
    }
    case "queued": {
      const measured = etaWindowLabel(stage.eta, { more: true });
      return measured ?? "Queued to start in the background — no reliable time estimate right now";
    }
    case "retrying": {
      const at = timeOf(nextRunAt ?? stage.eta?.latestReadyAt);
      return at
        ? `History import paused — next automatic retry at ${at}`
        : "History import paused — an automatic retry is scheduled";
    }
    default:
      return "Waiting for the store snapshot";
  }
}

/** The earlier-history backfill has no published ETA; show covered period only. */
export function historyCoverageLabel(stage: ShopfrontSyncStage | null): string {
  if (!stage) return "Waiting for the 90-day history";
  const earliest = stage.progress?.earliestDate;
  switch (stage.state) {
    case "ready":
      return "Earlier sales history is available";
    case "running": {
      if (!earliest) return "Adding earlier sales in the background — covered period is updating";
      const date = new Date(`${earliest}T00:00:00Z`);
      if (Number.isNaN(date.getTime())) return `Adding earlier sales in the background — covered through ${earliest}`;
      const month = date.toLocaleDateString("en-AU", { month: "short", year: "numeric", timeZone: "UTC" });
      return `Adding earlier sales in the background — covered through ${month}`;
    }
    case "retrying":
      return "Earlier-history import paused — an automatic retry is scheduled";
    case "queued":
      return "Queued to continue in the background after 90-day history";
    default:
      return "Starts after the 90-day sales history is ready";
  }
}

/** Quiet header label. The elapsed timing comes from real completion, not a timer. */
export function dataUpdatedLabel(sync: ShopfrontSyncStatus | null | undefined): string {
  const sales = shopfrontStage(sync, "sales90d");
  if (sales?.state === "ready" || (!sales && sync?.initialSalesDone)) {
    const at = timeOf(sales?.completedAt ?? sync?.lastCompletedAt);
    if (!at) return "Data updated";
    const completed = new Date(sales?.completedAt ?? sync?.lastCompletedAt ?? "");
    const today = new Date();
    const sameDay = !Number.isNaN(completed.getTime()) && completed.toDateString() === today.toDateString();
    return sameDay ? `Data updated to ${at}` : `Data updated ${completed.toLocaleDateString("en-AU", { day: "numeric", month: "short" })}`;
  }
  if (sales?.state === "retrying") return "Data sync paused";
  return "Updating data";
}

export function historyPeriodLabel(earliestDate: string | null | undefined): string | null {
  if (!earliestDate) return null;
  const parsed = new Date(`${earliestDate}T00:00:00Z`);
  if (Number.isNaN(parsed.getTime())) return earliestDate;
  return parsed.toLocaleDateString("en-AU", { month: "long", year: "numeric", timeZone: "UTC" });
}

/**
 * Chat uses the backend's measured wait, never a fresh countdown from zero.
 * A paused/retrying sync or a worker past its window gets an honest status.
 */
export function firstLookWaitEstimateLabel(wait: {
  stage?: string | null;
  minutesMin?: number | null;
  minutesMax?: number | null;
  nextRetryAt?: string | null;
}): string {
  if (wait.stage === "retrying") {
    const at = timeOf(wait.nextRetryAt);
    return at
      ? `History import paused — next automatic retry at ${at}`
      : "History import paused — an automatic retry is scheduled";
  }
  return etaWindowLabel(wait, { more: true })
    ?? "Still working in the background — no reliable time estimate right now";
}
