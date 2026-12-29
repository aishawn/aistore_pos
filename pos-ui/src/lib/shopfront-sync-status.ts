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

/**
 * Measured from eight real first snapshots (391–662s). The backend uses the
 * same window to publish the live estimate; this label explains the total.
 */
export const SNAPSHOT_TYPICAL_DURATION = "7–11 minutes";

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
  return date.toLocaleTimeString("en-AU", { hour: "numeric", minute: "2-digit", timeZoneName: "short" });
}

/**
 * A clock window makes the estimate concrete without pretending it is a
 * promise. If the earliest edge of the window has already passed, show only
 * the remaining upper bound.
 */
export function etaReadyWindowLabel(eta: ShopfrontSyncEta | null | undefined): string | null {
  const earliest = timeOf(eta?.earliestReadyAt);
  const latest = timeOf(eta?.latestReadyAt);
  if (earliest && latest && earliest !== latest) return `Expected between ${earliest} and ${latest}`;
  if (latest) return `Expected around ${latest}`;
  return null;
}

/** Elapsed time is derived from the managed run's real start, never a resetting timer. */
export function snapshotElapsedLabel(stage: ShopfrontSyncStage | null, now: Date = new Date()): string | null {
  if (stage?.state !== "running" || !stage.startedAt) return null;
  const started = new Date(stage.startedAt);
  if (Number.isNaN(started.getTime())) return null;
  const minutes = Math.max(0, Math.floor((now.getTime() - started.getTime()) / 60_000));
  if (minutes < 1) return "Started just now";
  if (minutes < 60) return `${minutes} min elapsed`;
  const hours = Math.floor(minutes / 60);
  const remainder = minutes % 60;
  return remainder ? `${hours} hr ${remainder} min elapsed` : `${hours} hr elapsed`;
}

/** The measured window for the 90-day history, or an honest wait/retry note. */
export function salesHistoryEtaLabel(stage: ShopfrontSyncStage | null, nextRunAt?: string | null): string {
  if (!stage) return "Waiting for the store snapshot";
  switch (stage.state) {
    case "ready":
      return "AI answers and detailed reports are ready";
    case "running": {
      const measured = etaWindowLabel(stage.eta, { more: true });
      return measured ?? "Still working in the background — no reliable time estimate right now";
    }
    case "queued": {
      const measured = etaWindowLabel(stage.eta, { more: true });
      return measured ?? "Queued to start automatically — no time estimate until it begins";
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
      if (!earliest) return "Adding earlier sales in the background — coverage is updating";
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

export type ShopfrontSyncSummary = {
  step: number;
  total: number;
  tone: "complete" | "active" | "attention";
  title: string;
  description: string;
};

/**
 * The one-line answer to "what is happening and do I need to do anything?".
 * Detail rows below carry the per-stage state, coverage and estimates.
 */
export function shopfrontSyncSummary(sync: ShopfrontSyncStatus): ShopfrontSyncSummary {
  const stages = [
    shopfrontStage(sync, "snapshot"),
    shopfrontStage(sync, "sales90d"),
    shopfrontStage(sync, "fullHistory"),
  ];
  const total = stages.length;
  const allReady = stages.every((stage) => stage?.state === "ready");
  const firstIncomplete = stages.findIndex((stage) => stage?.state !== "ready");
  const index = allReady ? total - 1 : firstIncomplete >= 0 ? firstIncomplete : total - 1;
  const step = index + 1;
  const focus = stages[index];
  const tone = allReady ? "complete" : focus?.state === "retrying" ? "attention" : "active";

  if (allReady) {
    return {
      step, total, tone,
      title: "Store data is ready",
      description: "Products, current stock and sales history are ready for AI answers and detailed reports.",
    };
  }

  if (index === 0) {
    if (focus?.state === "running") {
      return etaWindowLabel(focus.eta, { more: true })
        ? {
            step, total, tone,
            title: "Preparing your store snapshot",
            description: "Loading products, current stock and recent sales. You can keep working — this page updates by itself.",
          }
        : {
            step, total, tone,
            title: "Still preparing your store snapshot",
            description: "This is taking a little longer than usual, but it is still running in the background. We’ll update this page as soon as the snapshot is ready.",
          };
    }
    if (focus?.state === "retrying") {
      return {
        step, total, tone,
        title: "Store snapshot paused",
        description: "The system will retry automatically. Your connection is saved and you can leave this page.",
      };
    }
    return {
      step, total, tone,
      title: "Store snapshot is queued",
      description: "It starts automatically in the background. A remaining-time estimate appears here once it starts.",
    };
  }

  if (index === 1) {
    if (focus?.state === "retrying") {
      return {
        step, total, tone,
        title: "90-day sales history paused",
        description: salesHistoryEtaLabel(focus, sync.nextRunAt),
      };
    }
    if (focus?.state === "running") {
      return {
        step, total, tone,
        title: "Preparing your 90-day sales history",
        description: "AI answers and detailed reports unlock when this finishes. Your store snapshot is already available.",
      };
    }
    return {
      step, total, tone,
      title: "90-day sales history is next",
      description: "It starts automatically now that the store snapshot is ready. A time estimate appears here once it starts.",
    };
  }

  if (focus?.state === "running") {
    return {
      step, total, tone,
      title: "AI answers are ready",
      description: `${historyCoverageLabel(focus)}. You can ask AI now — no need to wait for this background step.`,
    };
  }
  if (focus?.state === "retrying") {
    return {
      step, total, tone,
      title: "AI answers are ready",
      description: `${historyCoverageLabel(focus)}. Your answers and the 90-day reports stay available.`,
    };
  }
  return {
    step, total, tone,
    title: "AI answers are ready",
    description: "Earlier sales will be added in the background after the 90-day history. You can ask AI now — no need to wait.",
  };
}
