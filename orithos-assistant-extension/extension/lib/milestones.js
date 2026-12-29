export const MILESTONE_STATE_PREFIX = "orithos.milestones.v1.";

export function milestoneStateKey(store) {
  return `${MILESTONE_STATE_PREFIX}${store}`;
}

/** Deep access is real only when the assistant can actually use it. */
export function deepDataReady(readiness) {
  return Boolean(readiness?.canUseAi)
    && readiness?.state === "ready"
    && readiness?.access?.level === "full";
}

/**
 * The second stage is complete only when the 90-day sales stage itself says so.
 * Full AI entitlement (for example after starting a trial) is not evidence
 * that the initial import has finished.
 */
export function ninetyDayHistoryReady(readiness) {
  const stages = Array.isArray(readiness?.sync?.stages) ? readiness.sync.stages : [];
  const stage = stages.find((item) => item?.key === "sales90d");
  if (stage) return stage.state === "ready";
  if (typeof readiness?.sync?.initialSalesDone === "boolean") return readiness.sync.initialSalesDone;
  return deepDataReady(readiness);
}

/**
 * Background notifications are opt-in only (see reminders.js). This badge is
 * the one passive completion hint: a dot after the 90-day sales stage becomes
 * ready, cleared when the owner opens the panel. Starting a trial or opening
 * the snapshot never sets it, and earlier history never adds another one.
 */
export function badgeForReadiness(readiness, { deepSeen = false } = {}) {
  return !deepSeen && ninetyDayHistoryReady(readiness) ? "•" : "";
}
