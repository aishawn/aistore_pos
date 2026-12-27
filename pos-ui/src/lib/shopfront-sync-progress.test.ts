import assert from "node:assert/strict";
import test from "node:test";
import { pendingSyncScope, syncProgressDisplay } from "./shopfront-sync-progress.ts";

test("stock progress uses the real count, stage clock and current rate", () => {
  const view = syncProgressDisplay({
    stage: "inventory",
    processed: 250,
    total: 1000,
    stageStartedAt: "2026-12-27T09:00:00Z",
  }, Date.parse("2026-12-27T09:00:50Z"));

  assert.equal(view.percent, 25);
  assert.equal(view.detail, "250 of 1,000 stock records checked");
  assert.match(view.etaText ?? "", /3 min remaining/);
  assert.equal(view.elapsedText, "50s elapsed");
  assert.equal(view.needsAttention, false);
});

test("sales and catalogue progress never invent a percentage or ETA", () => {
  const sales = syncProgressDisplay({ stage: "sales", processed: 1200, stageStartedAt: "2026-12-27T09:00:00Z" },
    Date.parse("2026-12-27T09:00:30Z"));
  assert.equal(sales.percent, null);
  assert.equal(sales.etaText, null);
  assert.equal(sales.detail, "1,200 sales fetched so far");
  assert.equal(sales.elapsedText, "30s elapsed");

  const catalog = syncProgressDisplay({ stage: "products", processed: 320 });
  assert.equal(catalog.percent, null);
  assert.equal(catalog.etaText, null);
  assert.equal(catalog.detail, "320 products fetched so far");
});

test("source totals add real bars and estimates to sales and catalogue stages", () => {
  const sales = syncProgressDisplay({
    stage: "sales",
    processed: 120,
    total: 480,
    stageStartedAt: "2026-12-27T09:00:00Z",
  }, Date.parse("2026-12-27T09:00:30Z"));
  assert.equal(sales.percent, 25);
  assert.equal(sales.detail, "120 of 480 sales fetched");
  assert.match(sales.etaText ?? "", /2 min remaining/);

  const catalog = syncProgressDisplay({
    stage: "catalog",
    processed: 320,
    total: 600,
    stageStartedAt: "2026-12-27T09:00:00Z",
  }, Date.parse("2026-12-27T09:00:30Z"));
  assert.equal(catalog.percent, 53);
  assert.equal(catalog.detail, "320 of 600 products fetched");
  assert.match(catalog.etaText ?? "", /30 seconds remaining/);

  const details = syncProgressDisplay({
    stage: "catalog_details",
    processed: 100,
    total: 1000,
    stageStartedAt: "2026-12-27T09:00:00Z",
  }, Date.parse("2026-12-27T09:01:00Z"));
  assert.equal(details.percent, 10);
  assert.equal(details.detail, "100 of 1,000 product details checked");
  assert.match(details.etaText ?? "", /9 min remaining/);
});

test("a stock total with no elapsed sample does not claim an estimate", () => {
  const view = syncProgressDisplay({ stage: "inventory", processed: 100, total: 1000 });
  assert.equal(view.percent, 10);
  assert.equal(view.etaText, null);
  assert.equal(view.elapsedText, null);
});

test("completed crawler reads stay visibly active while Orithos imports", () => {
  const view = syncProgressDisplay({ stage: "pos_import", stageStartedAt: "2026-12-27T09:04:00Z" },
    Date.parse("2026-12-27T09:05:01Z"));
  assert.equal(view.percent, null);
  assert.equal(view.label, "Saving the snapshot into Orithos");
  assert.match(view.detail ?? "", /Shopfront read complete/);
  assert.equal(view.elapsedText, "1m 1s elapsed");
});

test("the first snapshot describes its actual fast scope and the 90-day follow-up", () => {
  const scope = pendingSyncScope("INITIAL_SNAPSHOT", "2026-12-26", "2026-12-26");
  assert.match(scope.summary, /full product catalogue, current stock/);
  assert.match(scope.summary, /26 Dec 2026/);
  assert.match(scope.next ?? "", /90 days/);
  assert.match(pendingSyncScope("INITIAL_SALES", "2026-09-29", "2026-12-27").summary, /29 Sep 2026 – 27 Dec 2026/);
});

test("missing progress falls back to a readable active stage", () => {
  const view = syncProgressDisplay(null);
  assert.equal(view.label, "Starting the read-only sync");
  assert.equal(view.percent, null);
  assert.equal(view.etaText, null);
});
