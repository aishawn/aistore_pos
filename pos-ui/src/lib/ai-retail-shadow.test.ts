import assert from "node:assert/strict";
import { test } from "node:test";
import {
  SHADOW_WARNING_NON_DRAFT,
  SHADOW_WARNING_READINESS,
  formatShadowDate,
  formatShadowMoney,
  formatShadowPercent,
  formatShadowUnits,
  shadowHasNonDraftWarning,
  shadowIssueLabel,
  shadowIssueRows,
  shadowShouldRender,
  shadowTone,
  type ShadowSnapshot,
  type ShadowSummary,
} from "./ai-retail-shadow";

const summary: ShadowSummary = {
  skusToOrder: 105,
  unitsToOrder: 1914,
  orderValueExGst: "11539.71",
  highRisk: 77,
  noSupplier: 7,
  noCost: 2,
  draftReady: 0,
  reviewData: 0,
  skusSkipped: 8135,
  uncoveredSkus: 2,
  issueCounts: { COST_MISSING: 2, SUPPLIER_MISSING: 7 },
};

function snapshot(overrides: Partial<ShadowSnapshot> = {}): ShadowSnapshot {
  return {
    enabled: true,
    state: "READY",
    message: null,
    tenantId: "skr",
    storeId: "main",
    asOf: "2026-12-04",
    generatedAt: "2026-12-04T20:03:32+00:00",
    readiness: {},
    metrics: null,
    replenishment: null,
    pricing: null,
    recentRuns: [],
    warnings: [],
    ...overrides,
  };
}

test("formats AUD money from the platform string", () => {
  assert.equal(formatShadowMoney("11539.71"), "$11,539.71");
  assert.equal(formatShadowMoney(168), "$168.00");
  assert.equal(formatShadowMoney(null), "—");
  assert.equal(formatShadowMoney("not-a-number"), "—");
});

test("formats units and percentages", () => {
  assert.equal(formatShadowUnits(1914), "1,914");
  assert.equal(formatShadowUnits(null), "—");
  assert.equal(formatShadowPercent(0.921), "92.1%");
  assert.equal(formatShadowPercent(null), "—");
});

test("formats business dates without a timezone shift", () => {
  assert.equal(formatShadowDate("2026-12-04"), "04 Dec");
  assert.equal(formatShadowDate(null), "—");
  assert.equal(formatShadowDate("2026-12-04T20:03:32Z"), "2026-12-04T20:03:32Z");
});

test("only renders an enabled snapshot", () => {
  assert.equal(shadowShouldRender(null), false);
  assert.equal(shadowShouldRender(snapshot({ enabled: false, state: "DISABLED" })), false);
  assert.equal(shadowShouldRender(snapshot()), true);
});

test("builds the issue rows shown under the stats", () => {
  assert.deepEqual(shadowIssueRows(summary), [
    { key: "urgent", label: "High risk", count: 77 },
    { key: "supplier", label: "No supplier", count: 7 },
    { key: "cost", label: "Missing cost", count: 2 },
    { key: "draft", label: "PO drafts", count: 0 },
  ]);
  assert.deepEqual(shadowIssueRows(null), []);
});

test("labels issue codes for humans", () => {
  assert.equal(shadowIssueLabel("COST_MISSING"), "Missing cost");
  assert.equal(shadowIssueLabel("STALE_INVENTORY"), "Stale inventory");
  assert.equal(shadowIssueLabel("SOMETHING_NEW"), "something new");
});

test("maps admission modes to tones", () => {
  assert.equal(shadowTone("ADVISORY"), "advisory");
  assert.equal(shadowTone("SHADOW"), "shadow");
  assert.equal(shadowTone("BLOCKED"), "blocked");
  assert.equal(shadowTone(null), "blocked");
});

test("detects the non-draft canary warning", () => {
  assert.equal(shadowHasNonDraftWarning(snapshot({ warnings: [SHADOW_WARNING_NON_DRAFT] })), true);
  assert.equal(shadowHasNonDraftWarning(snapshot({ warnings: [SHADOW_WARNING_READINESS] })), false);
  assert.equal(shadowHasNonDraftWarning(null), false);
});
