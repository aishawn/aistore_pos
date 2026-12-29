/**
 * The three owner-facing sync stages. The backend owns their meaning; this
 * module only gives every surface one honest rendering contract. In
 * particular there is no overall percentage and no ETA for earlier history —
 * that range is open-ended, so showing a countdown would be a guess.
 */
export const SYNC_STAGE_KEYS = ["snapshot", "sales90d", "fullHistory"];

const STATES = new Set(["ready", "running", "retrying", "queued", "waiting", "limited"]);

function positive(value) {
  const n = Number(value);
  return Number.isFinite(n) && n > 0 ? Math.round(n) : null;
}

function timestamp(value) {
  if (typeof value !== "string" && typeof value !== "number") return null;
  return Number.isFinite(Date.parse(value)) ? String(value) : null;
}

/** Normalize only the fields the panel renders; never invent a missing state. */
export function syncStagesFromApi(raw) {
  const input = Array.isArray(raw?.stages) ? raw.stages : [];
  return SYNC_STAGE_KEYS.map((key) => {
    const stage = input.find((item) => item && item.key === key) || {};
    const state = STATES.has(stage.state) ? stage.state : "waiting";
    const eta = stage.eta && typeof stage.eta === "object" ? stage.eta : null;
    const progress = stage.progress && typeof stage.progress === "object" ? stage.progress : null;
    return {
      key,
      state,
      startedAt: timestamp(stage.startedAt),
      completedAt: timestamp(stage.completedAt),
      eta: {
        minutesMin: positive(eta?.minutesMin),
        minutesMax: positive(eta?.minutesMax),
        earliestReadyAt: timestamp(eta?.earliestReadyAt),
        latestReadyAt: timestamp(eta?.latestReadyAt),
      },
      progress: {
        earliestDate: typeof progress?.earliestDate === "string" ? progress.earliestDate : null,
        targetStart: typeof progress?.targetStart === "string" ? progress.targetStart : null,
      },
    };
  });
}

const STATUS_KEYS = {
  ready: "syncStageReady",
  running: "syncStageRunning",
  retrying: "syncStageRetry",
  queued: "syncStageQueued",
  limited: "syncStageLimited",
  waiting: "syncStageWaiting",
};

/**
 * Returns translation keys + variables for one stage. `t()` stays in the UI,
 * which keeps this contract reusable and testable outside the DOM.
 */
export function stageView(stage, { lastBusinessDate = null } = {}) {
  const state = STATES.has(stage?.state) ? stage.state : "waiting";
  const key = stage?.key || "snapshot";
  let detailKey;
  let vars = {};
  if (key === "snapshot") {
    if (state === "ready") {
      detailKey = lastBusinessDate ? "syncStageSnapshotReadyDated" : "syncStageSnapshotReady";
      vars = { date: lastBusinessDate || "" };
    } else if (state === "running") detailKey = "syncStageSnapshotRunning";
    else if (state === "retrying") detailKey = "syncStageSnapshotRetry";
    else detailKey = "syncStageSnapshotWaiting";
  } else if (key === "sales90d") {
    const min = positive(stage?.eta?.minutesMin);
    const max = positive(stage?.eta?.minutesMax);
    if (state === "ready") detailKey = "syncStageSalesReady";
    else if (state === "running" && min && max && min === max) {
      detailKey = "syncStageSalesEtaExact";
      vars = { minutes: min };
    } else if (state === "running" && min && max) {
      detailKey = "syncStageSalesEtaRange";
      vars = { min, max };
    } else if (state === "running") detailKey = "syncStageSalesRunning";
    else if (state === "retrying") detailKey = "syncStageSalesRetry";
    else if (state === "limited") detailKey = "syncStageSalesLimited";
    else detailKey = "syncStageSalesWaiting";
  } else {
    const earliest = stage?.progress?.earliestDate;
    const target = stage?.progress?.targetStart;
    if (state === "ready") {
      detailKey = earliest ? "syncStageHistoryReadyDated" : "syncStageHistoryReady";
      vars = { date: earliest || target || "" };
    } else if (state === "running" && earliest) {
      detailKey = "syncStageHistoryRunningDated";
      vars = { date: earliest };
    } else if (state === "running") detailKey = "syncStageHistoryRunning";
    else if (state === "retrying") detailKey = "syncStageHistoryRetry";
    else if (state === "limited") detailKey = "syncStageHistoryLimited";
    else detailKey = "syncStageHistoryWaiting";
  }
  return { key, state, statusKey: STATUS_KEYS[state] || STATUS_KEYS.waiting, detailKey, vars };
}

/**
 * Owner-facing countdown for the first snapshot. It is deliberately derived
 * only from the managed run's start and the backend's measured window: no
 * elapsed time, no ETA, or a stale ETA never turns into a made-up percentage.
 */
export function snapshotTimingView(stage, { now = Date.now() } = {}) {
  if (stage?.key !== "snapshot" || stage.state !== "running") return null;
  const started = typeof stage.startedAt === "string" || typeof stage.startedAt === "number"
    ? Date.parse(stage.startedAt) : NaN;
  const current = typeof now === "number" ? now : Date.parse(now);
  const elapsedMinutes = Number.isFinite(started) && Number.isFinite(current)
    ? Math.max(0, Math.floor((current - started) / 60_000)) : null;
  const min = positive(stage.eta?.minutesMin);
  const max = positive(stage.eta?.minutesMax);
  let estimateKey = "snapshotWaitNoEstimate";
  let vars = {};
  if (min && max && max >= min) {
    if (min === max) {
      estimateKey = "snapshotWaitExact";
      vars = { minutes: min };
    } else {
      estimateKey = "snapshotWaitRange";
      vars = { min, max };
    }
  } else if (elapsedMinutes !== null) {
    estimateKey = "snapshotWaitOverdue";
  }
  return {
    estimateKey,
    vars,
    elapsedKey: elapsedMinutes === null ? null
      : elapsedMinutes < 1 ? "snapshotWaitElapsedLess" : "snapshotWaitElapsed",
    elapsedVars: elapsedMinutes && elapsedMinutes >= 1 ? { minutes: elapsedMinutes } : {},
    elapsedMinutes,
    earliestReadyAt: timestamp(stage.eta?.earliestReadyAt),
    latestReadyAt: timestamp(stage.eta?.latestReadyAt),
  };
}
