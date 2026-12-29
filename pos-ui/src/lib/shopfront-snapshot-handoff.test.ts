import assert from "node:assert/strict";
import test from "node:test";
import {
  SNAPSHOT_READY_NOTICE_KEY,
  consumeSnapshotReadyNotice,
  markSnapshotReadyNotice,
  shouldHandoffSnapshotReady,
  snapshotReady,
} from "./shopfront-snapshot-handoff.ts";
import type { ShopfrontSyncStatus } from "./shopfront-sync-status.ts";

const snapshotStage = (state: string) => ({ key: "snapshot", state });

test("snapshot readiness only follows the snapshot stage", () => {
  const sync = (snapshotState: string, salesState = "running"): ShopfrontSyncStatus => ({
    stages: [snapshotStage(snapshotState), { key: "sales90d", state: salesState }],
  });
  assert.equal(snapshotReady(sync("ready")), true);
  assert.equal(snapshotReady(sync("ready", "running")), true);
  assert.equal(snapshotReady(sync("running", "ready")), false);
  assert.equal(snapshotReady({ stages: [] }), false);
  assert.equal(snapshotReady(null), false);
});

test("handoff only fires when the open page sees the snapshot finish", () => {
  assert.equal(shouldHandoffSnapshotReady(false, true), true);
  assert.equal(shouldHandoffSnapshotReady(null, true), false);
  assert.equal(shouldHandoffSnapshotReady(true, true), false);
  assert.equal(shouldHandoffSnapshotReady(false, false), false);
  assert.equal(shouldHandoffSnapshotReady(null, false), false);
});

test("completion notice survives one route change and is consumed once", () => {
  const storage = new Map<string, string>();
  const previous = (globalThis as unknown as { window?: unknown }).window;
  (globalThis as unknown as { window: unknown }).window = {
    sessionStorage: {
      getItem: (key: string) => storage.get(key) ?? null,
      setItem: (key: string, value: string) => { storage.set(key, value); },
      removeItem: (key: string) => { storage.delete(key); },
    },
  };
  try {
    assert.equal(consumeSnapshotReadyNotice(), false);
    markSnapshotReadyNotice();
    assert.equal(storage.get(SNAPSHOT_READY_NOTICE_KEY), "1");
    assert.equal(consumeSnapshotReadyNotice(), true);
    assert.equal(consumeSnapshotReadyNotice(), false);
    assert.equal(storage.has(SNAPSHOT_READY_NOTICE_KEY), false);
  } finally {
    (globalThis as unknown as { window?: unknown }).window = previous;
  }
});
