import test from "node:test";
import assert from "node:assert/strict";

import { snapshotTimingView, stageView, syncStagesFromApi } from "../extension/lib/sync-stages.js";

const raw = {
  stages: [
    { key: "snapshot", state: "ready", eta: { minutesMin: 1, minutesMax: 2 } },
    { key: "sales90d", state: "running", eta: { minutesMin: 8, minutesMax: 15 } },
    { key: "fullHistory", state: "running", progress: { earliestDate: "2026-06-01", targetStart: "2010-01-01" } },
  ],
};

test("normalizes the three stages and never invents missing state or progress", () => {
  const stages = syncStagesFromApi({ stages: [{ key: "sales90d" }] });
  assert.deepEqual(stages.map((stage) => stage.key), ["snapshot", "sales90d", "fullHistory"]);
  assert.deepEqual(stages.map((stage) => stage.state), ["waiting", "waiting", "waiting"]);
  assert.equal(stages[1].eta.minutesMin, null);
  assert.equal(stages[2].progress.earliestDate, null);
});

test("snapshot is available without claiming the history stages finished", () => {
  const stages = syncStagesFromApi(raw);
  const snapshot = stageView(stages[0], { lastBusinessDate: "2026-12-27" });
  assert.equal(snapshot.state, "ready");
  assert.equal(snapshot.detailKey, "syncStageSnapshotReadyDated");
  assert.equal(stageView(stages[1]).state, "running");
});

test("90-day stage uses only the measured window, exact or range", () => {
  const stages = syncStagesFromApi(raw);
  assert.deepEqual(stageView(stages[1]), {
    key: "sales90d",
    state: "running",
    statusKey: "syncStageRunning",
    detailKey: "syncStageSalesEtaRange",
    vars: { min: 8, max: 15 },
  });
  const exact = syncStagesFromApi({ stages: [{ key: "sales90d", state: "running", eta: { minutesMin: 4, minutesMax: 4 } }] });
  assert.equal(stageView(exact[1]).detailKey, "syncStageSalesEtaExact");
  assert.deepEqual(stageView(exact[1]).vars, { minutes: 4 });
});

test("earlier history shows a coverage anchor and no fabricated minutes", () => {
  const stages = syncStagesFromApi(raw);
  const history = stageView(stages[2]);
  assert.equal(history.detailKey, "syncStageHistoryRunningDated");
  assert.deepEqual(history.vars, { date: "2026-06-01" });
  assert.equal(Object.hasOwn(history.vars, "minutes"), false);
});

const snapshotRun = {
  key: "snapshot",
  state: "running",
  startedAt: "2026-12-29T10:00:00Z",
  eta: {
    minutesMin: 6,
    minutesMax: 10,
    earliestReadyAt: "2026-12-29T10:06:30Z",
    latestReadyAt: "2026-12-29T10:11:00Z",
  },
};

test("snapshot timing keeps the measured window, elapsed minutes and ready timestamps", () => {
  const [snapshot] = syncStagesFromApi({ stages: [snapshotRun] });
  assert.equal(snapshot.startedAt, snapshotRun.startedAt);
  assert.equal(snapshot.eta.earliestReadyAt, snapshotRun.eta.earliestReadyAt);
  assert.equal(snapshot.eta.latestReadyAt, snapshotRun.eta.latestReadyAt);
  assert.deepEqual(snapshotTimingView(snapshot, { now: Date.parse("2026-12-29T10:01:20Z") }), {
    estimateKey: "snapshotWaitRange",
    vars: { min: 6, max: 10 },
    elapsedKey: "snapshotWaitElapsed",
    elapsedVars: { minutes: 1 },
    elapsedMinutes: 1,
    earliestReadyAt: "2026-12-29T10:06:30Z",
    latestReadyAt: "2026-12-29T10:11:00Z",
  });
});

test("snapshot timing is honest about exact, overdue, queued and just-started states", () => {
  const started = Date.parse("2026-12-29T10:00:00Z");
  const exact = syncStagesFromApi({ stages: [{ ...snapshotRun, eta: { minutesMin: 4, minutesMax: 4 } }] })[0];
  assert.equal(snapshotTimingView(exact, { now: started }).estimateKey, "snapshotWaitExact");
  assert.deepEqual(snapshotTimingView(exact, { now: started }).vars, { minutes: 4 });
  assert.equal(snapshotTimingView(exact, { now: started }).elapsedKey, "snapshotWaitElapsedLess");
  const overdue = syncStagesFromApi({ stages: [{ ...snapshotRun, eta: null }] })[0];
  const late = snapshotTimingView(overdue, { now: started + 12 * 60_000 });
  assert.equal(late.estimateKey, "snapshotWaitOverdue");
  assert.deepEqual(late.vars, {});
  assert.equal(late.elapsedMinutes, 12);
  assert.equal(snapshotTimingView({ ...snapshotRun, startedAt: null, eta: null }, { now: started }).estimateKey, "snapshotWaitNoEstimate");
  assert.equal(snapshotTimingView({ ...snapshotRun, state: "queued" }, { now: started }), null);
  assert.equal(snapshotTimingView({ ...snapshotRun, state: "ready" }, { now: started }), null);
});
