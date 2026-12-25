import assert from "node:assert/strict";
import { test } from "node:test";
import {
  DEFAULT_ASSISTANT_PREFERENCES,
  loadAssistantPreferences,
  saveAssistantPreferences,
  type AssistantPreferenceStorage,
} from "./assistant-preferences.ts";

test("assistant preferences default to automatic language and standard answer length", () => {
  const values = new Map<string, string>();
  const storage: AssistantPreferenceStorage = {
    getItem: (key) => values.get(key) ?? null,
    setItem: (key, value) => { values.set(key, value); },
  };

  assert.deepEqual(DEFAULT_ASSISTANT_PREFERENCES, { responseLanguage: "auto", responseLength: "standard" });
  assert.deepEqual(loadAssistantPreferences(storage), DEFAULT_ASSISTANT_PREFERENCES);
});

test("assistant preferences persist and invalid stored values fall back to defaults", () => {
  const values = new Map<string, string>();
  const storage: AssistantPreferenceStorage = {
    getItem: (key) => values.get(key) ?? null,
    setItem: (key, value) => { values.set(key, value); },
  };
  const selected = { responseLanguage: "en" as const, responseLength: "detailed" as const };

  saveAssistantPreferences(storage, selected);
  assert.deepEqual(loadAssistantPreferences(storage), selected);
  values.set("orithos.ai.preferences", JSON.stringify({ responseLanguage: "zh", responseLength: "invalid" }));
  assert.deepEqual(loadAssistantPreferences(storage), DEFAULT_ASSISTANT_PREFERENCES);
});

test("legacy and versioned automatic preference both remain automatic", () => {
  const values = new Map<string, string>();
  const storage: AssistantPreferenceStorage = {
    getItem: (key) => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, value),
  };
  values.set("orithos.ai.preferences", JSON.stringify({ responseLanguage: "auto", responseLength: "detailed" }));
  assert.deepEqual(loadAssistantPreferences(storage), { responseLanguage: "auto", responseLength: "detailed" });

  saveAssistantPreferences(storage, { responseLanguage: "auto", responseLength: "detailed" });
  assert.deepEqual(loadAssistantPreferences(storage), { responseLanguage: "auto", responseLength: "detailed" });
});
