import test from "node:test";
import assert from "node:assert/strict";

import {
  newTurnId,
  retryRequestForMessage,
  sanitizePendingTurn,
  sanitizeTurnRequest,
} from "../extension/lib/turns.js";
import {
  chatLockName,
  withChatLock,
} from "../extension/lib/chat-lock.js";

const session = { store: "skr", user: { id: 7 } };

test("a turn id is generated once and fits the backend contract", () => {
  const id = newTurnId({ randomUUID: () => "12345678-1234-4234-8234-123456789abc" });
  assert.equal(id, "turn-12345678-1234-4234-8234-123456789abc");
  assert.match(id, /^[A-Za-z0-9._:-]{8,128}$/);
  assert.match(newTurnId(null), /^[A-Za-z0-9._:-]{8,128}$/);
  assert.notEqual(newTurnId(), newTurnId());
});

test("a stored request is validated and only its original options survive", () => {
  assert.deepEqual(sanitizeTurnRequest({
    question: "  What were today's sales?  ",
    threadId: "77",
    clientTurnId: "turn-test-0001",
    responseLanguage: "zh",
    responseLength: "concise",
    surface: "tampered",
    userId: 99,
  }), {
    question: "What were today's sales?",
    threadId: "77",
    clientTurnId: "turn-test-0001",
    responseLanguage: "zh",
    responseLength: "concise",
  });
  assert.equal(sanitizeTurnRequest({
    question: "Today's sales?",
    threadId: null,
    clientTurnId: "a valid id",
    responseLanguage: "auto",
    responseLength: "standard",
  }), null);
  assert.equal(sanitizeTurnRequest({
    question: "Today's sales?",
    threadId: null,
    clientTurnId: "turn-test-0001",
    responseLanguage: "fr",
    responseLength: "huge",
  }), null);
  assert.equal(sanitizeTurnRequest({
    question: "x".repeat(4001),
    threadId: null,
    clientTurnId: "turn-test-0001",
    responseLanguage: "en",
    responseLength: "standard",
  }), null);
});

test("a pending turn belongs to one signed-in account", () => {
  const pending = sanitizePendingTurn({
    question: "Today's sales?",
    threadId: null,
    clientTurnId: "turn-test-0001",
    responseLanguage: "en",
    responseLength: "detailed",
    userId: 7,
    startedAt: 1700000000000,
  }, session);
  assert.equal(pending.userId, 7);
  assert.equal(pending.startedAt, 1700000000000);
  assert.equal(sanitizePendingTurn({ ...pending, userId: 8 }, session), null);
});

test("retry reuses the original id and options, while legacy errors get a new id", () => {
  const stored = {
    question: "Today's sales?",
    threadId: "77",
    clientTurnId: "turn-test-0001",
    responseLanguage: "zh",
    responseLength: "concise",
  };
  assert.deepEqual(retryRequestForMessage({ retryRequest: stored }, {
    newId: () => "turn-test-new",
    responseLanguage: "en",
    responseLength: "detailed",
  }), stored);
  assert.deepEqual(retryRequestForMessage({
    retryQuestion: "Legacy question",
    retryThreadId: "44",
    retryResponseLanguage: "en",
    retryResponseLength: "detailed",
  }, { newId: () => "turn-test-legacy" }), {
    question: "Legacy question",
    threadId: "44",
    clientTurnId: "turn-test-legacy",
    responseLanguage: "en",
    responseLength: "detailed",
  });
  assert.equal(retryRequestForMessage({ retryRequest: { ...stored, clientTurnId: "bad id" } }), null);
});

function fakeLocks() {
  const held = new Set();
  return {
    async request(name, options, callback) {
      if (held.has(name)) {
        if (options?.ifAvailable) return callback(null);
        throw new Error("test would have blocked");
      }
      held.add(name);
      try {
        return await callback({ name });
      } finally {
        held.delete(name);
      }
    },
  };
}

test("chat locks are per store and reject a second turn in the same store", async () => {
  const locks = fakeLocks();
  assert.notEqual(chatLockName("skr"), chatLockName("demo"));
  let release;
  let firstId;
  const blocker = new Promise((resolve) => { release = resolve; });
  const first = withChatLock("skr", async () => {
    firstId = "running";
    await blocker;
    return "answer";
  }, { lockManager: locks });
  await new Promise((resolve) => setImmediate(resolve));
  let secondCalled = false;
  const second = await withChatLock("skr", async () => { secondCalled = true; }, { lockManager: locks });
  assert.equal(second.acquired, false);
  assert.equal(secondCalled, false);

  const otherStore = await withChatLock("demo", async () => "other", { lockManager: locks });
  assert.equal(otherStore.acquired, true);
  assert.equal(otherStore.value, "other");

  release();
  assert.deepEqual(await first, { acquired: true, value: "answer" });
  assert.equal(firstId, "running");
  const third = await withChatLock("skr", async () => "next", { lockManager: locks });
  assert.equal(third.acquired, true);
  assert.equal(third.value, "next");
});

test("a running chat lock is released after an error, and a missing lock API still runs", async () => {
  const locks = fakeLocks();
  await assert.rejects(() => withChatLock("skr", async () => { throw new Error("failed"); }, {
    lockManager: locks,
  }), /failed/);
  const after = await withChatLock("skr", async () => "available", { lockManager: locks });
  assert.equal(after.acquired, true);
  assert.equal(after.value, "available");

  const fallback = await withChatLock("skr", async () => "single-panel", { lockManager: null });
  assert.deepEqual(fallback, { acquired: true, value: "single-panel" });
});
