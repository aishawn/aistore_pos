import assert from "node:assert/strict";
import test from "node:test";
import {
  dataUpdatedLabel,
  etaReadyWindowLabel,
  etaWindowLabel,
  firstLookWaitEstimateLabel,
  historyCoverageLabel,
  salesHistoryEtaLabel,
  shopfrontStage,
  shopfrontSyncSummary,
  snapshotElapsedLabel,
  type ShopfrontSyncStage,
  type ShopfrontSyncStatus,
} from "./shopfront-sync-status.ts";

const stage = (overrides: Partial<ShopfrontSyncStage>): ShopfrontSyncStage => ({
  key: "sales90d",
  state: "waiting",
  ...overrides,
});

test("shows the backend wait window without inventing one when it is absent", () => {
  assert.equal(etaWindowLabel({ minutesMin: 6, minutesMax: 8 }, { more: true }), "About 6–8 more minutes");
  assert.equal(etaWindowLabel({ minutesMin: 1, minutesMax: 1 }), "About 1 minute");
  assert.equal(etaWindowLabel(null), null);
  assert.equal(firstLookWaitEstimateLabel({ minutesMin: null, minutesMax: null }), "Still working in the background — no reliable time estimate right now");
  assert.equal(firstLookWaitEstimateLabel({ minutesMin: 6, minutesMax: 8 }), "About 6–8 more minutes");
  assert.match(
    firstLookWaitEstimateLabel({ stage: "retrying", minutesMin: 6, minutesMax: 8, nextRetryAt: "2026-12-29T11:30:00Z" }),
    /^History import paused — next automatic retry at \d/,
  );
  assert.equal(
    firstLookWaitEstimateLabel({ stage: "retrying", minutesMin: null, minutesMax: null }),
    "History import paused — an automatic retry is scheduled",
  );
  assert.equal(
    salesHistoryEtaLabel(stage({ state: "running", eta: { minutesMin: 6, minutesMax: 8, latestReadyAt: "2026-12-29T11:30:00Z" } })),
    "About 6–8 more minutes",
  );
});

test("a running history beyond its measured window does not reset to one minute", () => {
  assert.equal(
    salesHistoryEtaLabel(stage({ state: "running", eta: null })),
    "Still working in the background — no reliable time estimate right now",
  );
});

test("distinguishes queued, waiting, retrying and ready sales history", () => {
  assert.equal(salesHistoryEtaLabel(stage({ state: "queued", eta: null })), "Queued to start automatically — no time estimate until it begins");
  assert.equal(salesHistoryEtaLabel(stage({ state: "waiting" })), "Waiting for the store snapshot");
  assert.match(salesHistoryEtaLabel(stage({ state: "retrying" }), "2026-12-29T11:30:00Z"), /next automatic retry at \d/);
  assert.equal(salesHistoryEtaLabel(stage({ state: "ready" })), "AI answers and detailed reports are ready");
});

test("earlier history shows covered date and never a fabricated percentage or minute estimate", () => {
  const running = historyCoverageLabel(stage({ key: "fullHistory", state: "running", progress: { earliestDate: "2024-03-01" } }));
  assert.equal(running, "Adding earlier sales in the background — covered through Mar 2024");
  assert.doesNotMatch(running, /%|minute/i);
  assert.equal(historyCoverageLabel(stage({ key: "fullHistory", state: "retrying" })), "Earlier-history import paused — an automatic retry is scheduled");
});

test("finds only server-published stages and uses completion time for the quiet status", () => {
  const sync: ShopfrontSyncStatus = {
    initialSalesDone: true,
    lastCompletedAt: "2026-12-29T11:20:00Z",
    stages: [stage({ state: "ready", completedAt: "2026-12-29T11:20:00Z" })],
  };
  assert.equal(shopfrontStage(sync, "sales90d")?.state, "ready");
  assert.equal(shopfrontStage(sync, "fullHistory"), null);
  assert.match(dataUpdatedLabel(sync), /^Data updated/);
  assert.equal(dataUpdatedLabel({ ...sync, initialSalesDone: false, stages: [stage({ state: "retrying" })] }), "Data sync paused");
  assert.equal(dataUpdatedLabel({ ...sync, initialSalesDone: false, stages: [stage({ state: "running" })] }), "Updating data");
});

test("turns a measured snapshot ETA into a date window and keeps elapsed time anchored to its real start", () => {
  const eta = {
    minutesMin: 5,
    minutesMax: 9,
    earliestReadyAt: "2026-12-29T11:25:00Z",
    latestReadyAt: "2026-12-29T11:29:00Z",
  };
  assert.match(etaReadyWindowLabel(eta) ?? "", /^Expected between .+ and .+$/);
  assert.match(etaReadyWindowLabel({ latestReadyAt: eta.latestReadyAt }) ?? "", /^Expected around /);
  assert.equal(etaReadyWindowLabel(null), null);

  const snapshot = (state: string, startedAt = "2026-12-29T11:00:00Z") => stage({ key: "snapshot", state, startedAt });
  const now = new Date("2026-12-29T11:02:10Z");
  assert.equal(snapshotElapsedLabel(snapshot("running"), now), "2 min elapsed");
  assert.equal(snapshotElapsedLabel(snapshot("running"), new Date("2026-12-29T11:00:20Z")), "Started just now");
  assert.equal(snapshotElapsedLabel(snapshot("running"), new Date("2026-12-29T12:05:00Z")), "1 hr 5 min elapsed");
  assert.equal(snapshotElapsedLabel(snapshot("queued"), now), null);
  assert.equal(snapshotElapsedLabel(snapshot("running", "not-a-date"), now), null);
});

test("summarises the current step in capability language without fabricating a wait", () => {
  const measured: ShopfrontSyncStatus = {
    stages: [stage({ key: "snapshot", state: "running", startedAt: "2026-12-29T11:00:00Z", eta: { minutesMin: 5, minutesMax: 9 } })],
  };
  assert.deepEqual(shopfrontSyncSummary(measured), {
    step: 1,
    total: 3,
    tone: "active",
    title: "Preparing your store snapshot",
    description: "Loading products, current stock and recent sales. You can keep working — this page updates by itself.",
  });
  assert.equal(
    shopfrontSyncSummary({ stages: [stage({ key: "snapshot", state: "running", startedAt: "2026-12-29T11:00:00Z" })] }).title,
    "Still preparing your store snapshot",
  );
  assert.equal(shopfrontSyncSummary({ stages: [] }).title, "Store snapshot is queued");
  assert.equal(
    shopfrontSyncSummary({ stages: [stage({ key: "snapshot", state: "retrying" })] }).title,
    "Store snapshot paused",
  );
});

test("keeps the snapshot available while 90-day history or earlier history is still running", () => {
  const snapshot = stage({ key: "snapshot", state: "ready", completedAt: "2026-12-29T11:10:00Z" });
  const salesNext = shopfrontSyncSummary({ stages: [snapshot, stage({ key: "sales90d", state: "waiting" })] });
  assert.equal(salesNext.step, 2);
  assert.equal(salesNext.title, "90-day sales history is next");
  assert.match(salesNext.description, /starts automatically.*estimate appears.*once it starts/i);

  const salesRunning = shopfrontSyncSummary({ stages: [snapshot, stage({ key: "sales90d", state: "running" })] });
  assert.equal(salesRunning.title, "Preparing your 90-day sales history");
  assert.match(salesRunning.description, /snapshot is already available/i);
  assert.equal(salesRunning.tone, "active");

  const salesRetrying = shopfrontSyncSummary({ stages: [snapshot, stage({ key: "sales90d", state: "retrying" })] });
  assert.equal(salesRetrying.tone, "attention");
  assert.equal(salesRetrying.title, "90-day sales history paused");
});

test("puts AI readiness ahead of the background earlier-history import", () => {
  const ready90: ShopfrontSyncStatus = {
    stages: [
      stage({ key: "snapshot", state: "ready" }),
      stage({ key: "sales90d", state: "ready" }),
      stage({ key: "fullHistory", state: "running", progress: { earliestDate: "2024-03-01" } }),
    ],
  };
  const running = shopfrontSyncSummary(ready90);
  assert.equal(running.step, 3);
  assert.equal(running.tone, "active");
  assert.equal(running.title, "AI answers are ready");
  assert.match(running.description, /covered through Mar 2024.*You can ask AI now/i);

  const queued = shopfrontSyncSummary({ stages: ready90.stages!.slice(0, 2).concat([stage({ key: "fullHistory", state: "queued" })]) });
  assert.equal(queued.title, "AI answers are ready");
  assert.match(queued.description, /You can ask AI now — no need to wait/i);

  const done = shopfrontSyncSummary({
    stages: [stage({ key: "snapshot", state: "ready" }), stage({ key: "sales90d", state: "ready" }), stage({ key: "fullHistory", state: "ready" })],
  });
  assert.equal(done.tone, "complete");
  assert.equal(done.title, "Store data is ready");
  assert.match(done.description, /Products, current stock and sales history are ready/i);
});
