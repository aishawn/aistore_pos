import assert from "node:assert/strict";
import { test } from "node:test";
import {
  AI_ONLY_NOTICE_STORAGE_KEY,
  hasSeenAiOnlyNotice,
  isAiOnlyNoticePath,
  markAiOnlyNoticeSeen,
} from "./ai-only-workspace-notice.ts";

function memoryStorage() {
  const data = new Map<string, string>();
  return {
    getItem: (key: string) => data.get(key) ?? null,
    setItem: (key: string, value: string) => {
      data.set(key, value);
    },
  };
}

test("the AI-only workspace notice is only introduced on advice and report pages", () => {
  for (const path of [
    "/stock/replenishment",
    "/stock/replenishment/",
    "/stock/replenishment/abc",
    "/stock/replenishment?view=ready",
    "/stock/price-suggestions",
    "/stock/price-suggestions/42",
    "/reports/ai",
    "/reports/ai/42",
  ]) {
    assert.equal(isAiOnlyNoticePath(path), true, path);
  }

  for (const path of [
    "/settings/account",
    "/settings/store-mode",
    "/connections",
    "/activate-pos",
    "/assistant",
    "/ai",
    "/dashboard",
    "/stock/replenishment-extra",
    "/reports/ai-extra",
    "/stock/replenishment/../settings/account",
    "//evil.example/reports/ai",
    "https://orithos.example/reports/ai",
  ]) {
    assert.equal(isAiOnlyNoticePath(path), false, path);
  }
});

test("the AI-only workspace notice is remembered after it was shown", () => {
  const storage = memoryStorage();
  assert.equal(hasSeenAiOnlyNotice(storage), false);
  markAiOnlyNoticeSeen(storage, new Date("2026-12-27T12:00:00.000Z"));
  assert.equal(hasSeenAiOnlyNotice(storage), true);
  assert.equal(storage.getItem(AI_ONLY_NOTICE_STORAGE_KEY), "2026-12-27T12:00:00.000Z");
});

test("storage restrictions never leave the AI-only workspace notice stuck on screen", () => {
  const blocked = {
    getItem: () => {
      throw new Error("storage blocked");
    },
    setItem: () => {
      throw new Error("storage blocked");
    },
  };
  assert.equal(hasSeenAiOnlyNotice(null), true);
  assert.equal(hasSeenAiOnlyNotice(blocked), true);
  assert.doesNotThrow(() => markAiOnlyNoticeSeen(blocked));
  assert.doesNotThrow(() => markAiOnlyNoticeSeen(null));
});
