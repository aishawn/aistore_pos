export const REMINDER_PREFIX = "orithos.firstLookReminder.v1.";
export const REMINDER_QUESTION_LIMIT = 4000;

export function reminderKey(store) {
  return `${REMINDER_PREFIX}${store}`;
}

export function normalizeReminder(raw) {
  if (!raw || typeof raw !== "object") return null;
  const question = typeof raw.question === "string" ? raw.question.trim().slice(0, REMINDER_QUESTION_LIMIT) : "";
  if (!question) return null;
  return {
    question,
    state: raw.state === "ready" ? "ready" : "waiting",
    createdAt: Number.isFinite(Number(raw.createdAt)) ? Number(raw.createdAt) : null,
    readyAt: Number.isFinite(Number(raw.readyAt)) ? Number(raw.readyAt) : null,
  };
}

export function newReminder(question, now = Date.now()) {
  return normalizeReminder({ question, state: "waiting", createdAt: now });
}

/**
 * Advances an explicitly opted-in reminder once. Missing storage means no
 * reminder; an automatic poll without opt-in must never produce a notification.
 */
export function advanceReminder(previous, readiness, now = Date.now()) {
  const reminder = normalizeReminder(previous);
  if (!reminder) return { reminder: null, notify: false };
  if (reminder.state !== "waiting" || !ninetyDayHistoryReady(readiness)) {
    return { reminder, notify: false };
  }
  return {
    reminder: { ...reminder, state: "ready", readyAt: now },
    notify: true,
  };
}
import { ninetyDayHistoryReady } from "./milestones.js";
