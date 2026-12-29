import assert from "node:assert/strict";
import test from "node:test";
import {
  dataUpdatedLabel,
  etaWindowLabel,
  firstLookWaitEstimateLabel,
  historyCoverageLabel,
  salesHistoryEtaLabel,
  shopfrontStage,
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
  assert.equal(salesHistoryEtaLabel(stage({ state: "queued", eta: null })), "Queued to start in the background — no reliable time estimate right now");
  assert.equal(salesHistoryEtaLabel(stage({ state: "waiting" })), "Waiting for the store snapshot");
  assert.match(salesHistoryEtaLabel(stage({ state: "retrying" }), "2026-12-29T11:30:00Z"), /next automatic retry at \d/);
  assert.equal(salesHistoryEtaLabel(stage({ state: "ready" })), "90-day answers and detailed reports are ready");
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
