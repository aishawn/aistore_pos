import assert from "node:assert/strict";
import test from "node:test";
import {
  SALES_HISTORY_READY_ACK_KEY,
  acknowledgeSalesHistoryReady,
  salesHistoryReadyAcknowledged,
  salesHistoryReadyToken,
  subscribeSalesHistoryReadyAck,
} from "./shopfront-ready-signal.ts";
import type { ShopfrontSyncStage } from "./shopfront-sync-status.ts";

const readyStage: ShopfrontSyncStage = {
  key: "sales90d",
  state: "ready",
  completedAt: "2026-12-29T11:20:00Z",
};

test("only a ready sales-history stage publishes a completion token", () => {
  assert.equal(salesHistoryReadyToken(readyStage), "2026-12-29T11:20:00Z");
  assert.equal(salesHistoryReadyToken({ ...readyStage, state: "running" }), null);
  assert.equal(salesHistoryReadyToken({ ...readyStage, completedAt: null }), "ready");
  assert.equal(salesHistoryReadyToken(null), null);
});

test("a completion dot stays hidden until the owner chooses the AI entry", () => {
  const storage = new Map<string, string>();
  const events = new EventTarget();
  const previous = (globalThis as unknown as { window?: unknown }).window;
  (globalThis as unknown as { window: unknown }).window = {
    localStorage: {
      getItem: (key: string) => storage.get(key) ?? null,
      setItem: (key: string, value: string) => { storage.set(key, value); },
    },
    addEventListener: events.addEventListener.bind(events),
    removeEventListener: events.removeEventListener.bind(events),
    dispatchEvent: events.dispatchEvent.bind(events),
  };
  try {
    const token = salesHistoryReadyToken(readyStage);
    assert.equal(salesHistoryReadyAcknowledged(null), true);
    assert.equal(salesHistoryReadyAcknowledged(token), false);
    let notified = 0;
    const unsubscribe = subscribeSalesHistoryReadyAck(() => { notified += 1; });
    acknowledgeSalesHistoryReady(token);
    assert.equal(storage.get(SALES_HISTORY_READY_ACK_KEY), token);
    assert.equal(salesHistoryReadyAcknowledged(token), true);
    assert.equal(notified, 1);
    unsubscribe();
    acknowledgeSalesHistoryReady("2026-12-30T11:20:00Z");
    assert.equal(notified, 1);
    assert.equal(salesHistoryReadyAcknowledged(token), false);
  } finally {
    (globalThis as unknown as { window?: unknown }).window = previous;
  }
});
