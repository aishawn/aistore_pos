import test from "node:test";
import assert from "node:assert/strict";
import { normalizeAnswerPreference, resolveAnswerLanguage } from "../extension/lib/i18n.js";

test("normalizeAnswerPreference keeps explicit choices and defaults to auto", () => {
  assert.equal(normalizeAnswerPreference("zh"), "zh");
  assert.equal(normalizeAnswerPreference("en"), "en");
  assert.equal(normalizeAnswerPreference("auto"), "auto");
  assert.equal(normalizeAnswerPreference(undefined), "auto");
  assert.equal(normalizeAnswerPreference("fr"), "auto");
});

test("resolveAnswerLanguage follows the question under auto", () => {
  assert.equal(resolveAnswerLanguage("auto", "昨天卖的最好的是？"), "zh");
  assert.equal(resolveAnswerLanguage("auto", "昨天 what about products?"), "zh");
  assert.equal(resolveAnswerLanguage("auto", "What was the best seller yesterday?"), "en");
  assert.equal(resolveAnswerLanguage(undefined, "哪些产品滞销了？"), "zh");
});

test("explicit answer language preference overrides the question language", () => {
  assert.equal(resolveAnswerLanguage("en", "昨天卖的最好的是？"), "en");
  assert.equal(resolveAnswerLanguage("zh", "What was the best seller yesterday?"), "zh");
});
