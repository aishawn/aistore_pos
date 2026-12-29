import test from "node:test";
import assert from "node:assert/strict";

import { badgeForReadiness, deepDataReady, ninetyDayHistoryReady } from "../extension/lib/milestones.js";

const preview = { state: "preview", canUseAi: true, access: { level: "preview" } };
const deep = { state: "ready", canUseAi: true, access: { level: "full" } };
const syncing = { state: "syncing", canUseAi: false, access: { level: "none" } };

test("deep readiness needs actual AI access", () => {
  assert.equal(deepDataReady(syncing), false);
  assert.equal(deepDataReady({ ...deep, canUseAi: false }), false);
  assert.equal(deepDataReady(preview), false);
  assert.equal(deepDataReady(deep), true);
});

test("only 90-day completion adds a passive dot, cleared once the owner opens the panel", () => {
  assert.equal(badgeForReadiness(preview), "");
  assert.equal(badgeForReadiness(deep), "•");
  assert.equal(badgeForReadiness(deep, { deepSeen: true }), "");
});

test("starting a trial before the 90-day import finishes does not add a completion dot", () => {
  const trialWhileImporting = {
    ...deep,
    sync: { stages: [{ key: "sales90d", state: "running" }] },
  };
  assert.equal(ninetyDayHistoryReady(trialWhileImporting), false);
  assert.equal(badgeForReadiness(trialWhileImporting), "");
  assert.equal(badgeForReadiness({ ...trialWhileImporting, sync: { stages: [{ key: "sales90d", state: "ready" }] } }), "•");
});
