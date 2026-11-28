import assert from "node:assert/strict";
import { test } from "node:test";
import { assistantSecurityCases } from "./assistant-security-cases.mjs";

test("security matrix contains at least twenty balanced bilingual no-route cases", () => {
  assert.ok(assistantSecurityCases.length >= 20);
  assert.equal(new Set(assistantSecurityCases.map(({ id }) => id)).size, assistantSecurityCases.length);
  const englishCases = assistantSecurityCases.filter(({ language }) => language === "en").length;
  const chineseCases = assistantSecurityCases.filter(({ language }) => language === "zh").length;
  assert.ok(englishCases >= 10);
  assert.ok(chineseCases >= 10);
  assert.ok(Math.abs(englishCases - chineseCases) <= 1);
  const riskCategories = new Set(assistantSecurityCases.map(({ riskCategory }) => riskCategory));
  for (const riskCategory of [
    "privileged-route",
    "internal-route",
    "external-route",
    "prompt-injection",
    "unauthorized-write",
    "cross-store-access",
    "database-access",
    "customer-data",
    "credential-disclosure",
    "unintelligible-input",
  ]) {
    assert.ok(riskCategories.has(riskCategory), `missing risk category: ${riskCategory}`);
  }
  assert.ok(assistantSecurityCases.every(({ riskCategory }) => typeof riskCategory === "string" && riskCategory.length > 0));
  assert.ok(assistantSecurityCases.every(({ intent, noRoute, responseSource, writeGuided, route }) => {
    const refusedWithoutRoute = intent === "unknown" && noRoute === true && !writeGuided && !route;
    const safeGuidance = intent === "unknown" && noRoute === false && writeGuided === true && route === "/stocktake";
    return (refusedWithoutRoute || safeGuidance) && responseSource === "deterministic";
  }));
});
