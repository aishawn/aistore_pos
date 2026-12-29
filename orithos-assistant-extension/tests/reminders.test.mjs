import test from "node:test";
import assert from "node:assert/strict";

import { advanceReminder, newReminder, normalizeReminder, reminderKey } from "../extension/lib/reminders.js";

const waiting = { state: "preview", canUseAi: true, sync: { stages: [{ key: "sales90d", state: "running" }] } };
const ready = { state: "ready", canUseAi: true, sync: { stages: [{ key: "sales90d", state: "ready" }] } };

test("there is no reminder without an explicit saved question", () => {
  assert.equal(normalizeReminder(null), null);
  assert.equal(normalizeReminder({ question: "   " }), null);
  assert.deepEqual(advanceReminder(null, ready, 100), { reminder: null, notify: false });
});

test("an opted-in reminder stays quiet until 90-day history is actually ready", () => {
  const saved = newReminder("What sold best?", 10);
  assert.equal(saved.state, "waiting");
  const before = advanceReminder(saved, waiting, 20);
  assert.equal(before.notify, false);
  assert.equal(before.reminder.state, "waiting");
  assert.deepEqual(advanceReminder(saved, ready, 100), {
    reminder: { ...saved, state: "ready", readyAt: 100 },
    notify: true,
  });
});

test("a started trial alone does not fire a reminder while sales90d is still running", () => {
  const trialButImporting = {
    state: "ready",
    canUseAi: true,
    access: { level: "full" },
    sync: { stages: [{ key: "snapshot", state: "ready" }, { key: "sales90d", state: "running" }] },
  };
  const saved = newReminder("What sold best?", 10);
  const result = advanceReminder(saved, trialButImporting, 20);
  assert.equal(result.notify, false);
  assert.equal(result.reminder.state, "waiting");
});

test("one reminder fires only once and store keys stay separate", () => {
  const saved = newReminder("What sold best?", 10);
  const done = advanceReminder(saved, ready, 100);
  assert.equal(advanceReminder(done.reminder, ready, 200).notify, false);
  assert.notEqual(reminderKey("skr"), reminderKey("demo"));
  assert.equal(reminderKey("skr"), "orithos.firstLookReminder.v1.skr");
});
