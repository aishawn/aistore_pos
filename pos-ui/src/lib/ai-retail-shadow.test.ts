import assert from "node:assert/strict";
import { test } from "node:test";
import {
  SHADOW_WARNING_NON_DRAFT,
  SHADOW_WARNING_READINESS,
  dataGateLabel,
  dataGateTone,
  filterPricingLines,
  filterReplenishmentLines,
  formatMargin,
  formatShadowDate,
  formatShadowMoney,
  formatShadowPercent,
  formatShadowUnits,
  formatSignedMoney,
  markIndex,
  markLabel,
  pricingCsv,
  replenishmentCsv,
  shadowHasNonDraftWarning,
  shadowInsightRow,
  shadowIssueLabel,
  shadowIssueRows,
  shadowShouldRender,
  shadowTone,
  sortReplenishmentLines,
  supplierDisplay,
  topValueShare,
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
  assert.equal(shadowTone("CERTIFIED"), "advisory");
  assert.equal(shadowTone("SHADOW"), "shadow");
  assert.equal(shadowTone("BLOCKED"), "blocked");
  assert.equal(shadowTone(null), "blocked");
});

test("detects the non-draft canary warning", () => {
  assert.equal(shadowHasNonDraftWarning(snapshot({ warnings: [SHADOW_WARNING_NON_DRAFT] })), true);
  assert.equal(shadowHasNonDraftWarning(snapshot({ warnings: [SHADOW_WARNING_READINESS] })), false);
  assert.equal(shadowHasNonDraftWarning(null), false);
});

test("summarises the shadow run for the Quick insights row", () => {
  const replenishment = {
    recommendationId: "rec-1",
    status: "DRAFT",
    asOf: "2026-12-04",
    mode: "SHADOW",
    summary,
    lines: [],
  };
  assert.deepEqual(shadowInsightRow(snapshot({ replenishment })), {
    detail: "105 SKUs · 1,914 units · $11,539.71 ex GST · As of 04 Dec",
    tone: "shadow",
    warning: false,
  });
  assert.deepEqual(
    shadowInsightRow(snapshot({ replenishment, warnings: [SHADOW_WARNING_NON_DRAFT] })),
    {
      detail: "105 SKUs · 1,914 units · $11,539.71 ex GST · As of 04 Dec",
      tone: "shadow",
      warning: true,
    },
  );
});

test("hides or mutes the Quick insights row when there is nothing to act on", () => {
  assert.equal(shadowInsightRow(null), null);
  assert.equal(shadowInsightRow(snapshot({ enabled: false, state: "DISABLED" })), null);
  assert.equal(shadowInsightRow(snapshot({ state: "DISABLED" })), null);
  assert.equal(shadowInsightRow(snapshot({ state: "UNAVAILABLE", message: "down" })), null);
  assert.deepEqual(shadowInsightRow(snapshot({ state: "NO_DATA" })), {
    detail: "No shadow run recorded for this store yet.",
    tone: "muted",
    warning: false,
  });
  assert.deepEqual(shadowInsightRow(snapshot({ replenishment: null })), {
    detail: "No replenishment draft for this run · As of 04 Dec.",
    tone: "muted",
    warning: false,
  });
});

const detailLines = [
  {
    skuId: "SKU-A", name: "Henschke Shiraz", status: "REORDER", risk: "HIGH",
    suggestedUnits: 24, orderValueExGst: "2064.48", daysOfStock: 4.67,
    demandPerDay: 5.1, supplierName: "Supplier A", confidence: "HIGH",
    dataQuality: "VALID", issues: [], draftAllowed: false, onHand: 3, leadTimeDays: 7,
  },
  {
    skuId: "SKU-B", name: "Gordons Pink 1L", status: "REORDER", risk: "MEDIUM",
    suggestedUnits: 6, orderValueExGst: "391.74", daysOfStock: 0,
    demandPerDay: 0.2, supplierName: "Supplier B", confidence: "HIGH",
    dataQuality: "VALID", issues: ["COST_MISSING"], draftAllowed: false, onHand: 0,
  },
  {
    skuId: "SKU-C", name: "Bond Street Blue", status: "REORDER", risk: "LOW",
    suggestedUnits: 10, orderValueExGst: "420.80", daysOfStock: 12.6,
    demandPerDay: 0.8, supplierName: "Supplier C", confidence: "HIGH",
    dataQuality: "VALID", issues: [], draftAllowed: false, onHand: 11,
  },
] satisfies import("./ai-retail-shadow").ShadowLine[];

test("filters replenishment lines by text, risk and criticality", () => {
  assert.equal(filterReplenishmentLines(detailLines, { query: "gordon" }).length, 1);
  assert.equal(filterReplenishmentLines(detailLines, { query: "supplier c" }).length, 1);
  assert.equal(filterReplenishmentLines(detailLines, { risk: "HIGH" }).length, 1);
  assert.equal(filterReplenishmentLines(detailLines, { criticalOnly: true }).length, 2);
  assert.equal(filterReplenishmentLines(detailLines).length, 3);
});

test("hides zero-unit data-gap rows unless explicitly requested", () => {
  const withGap = [
    ...detailLines,
    {
      skuId: "SKU-GAP", name: "Open Sale", status: "NO_SUPPLIER", risk: "HIGH",
      suggestedUnits: 0, orderValueExGst: "0.00", daysOfStock: 0, supplierName: null,
      confidence: "LOW", dataQuality: "VALID", issues: ["SUPPLIER_MISSING", "COST_MISSING"],
      draftAllowed: false, onHand: 0,
    },
  ] satisfies import("./ai-retail-shadow").ShadowLine[];
  assert.equal(filterReplenishmentLines(withGap).length, 3);
  assert.equal(filterReplenishmentLines(withGap, { actionableOnly: false }).length, 4);
});

test("renders supplier names, not platform codes", () => {
  assert.equal(supplierDisplay({ supplierName: "11ef4e3faa78c99eabf80676c6aaa385", posSupplierName: "Metcash" }), "Metcash");
  assert.equal(supplierDisplay({ supplierName: "511967" }), "Unmapped supplier");
  assert.equal(supplierDisplay({ supplierName: "00526446", posSupplierName: "ALM" }), "ALM");
  assert.equal(supplierDisplay({ supplierName: "11ef4e3faa78c99eabf80676c6aaa385" }), "Unmapped supplier");
  assert.equal(supplierDisplay({ supplierName: null }), "Unmapped supplier");
});

test("sorts replenishment lines by risk, value and days", () => {
  assert.deepEqual(sortReplenishmentLines(detailLines, "risk").map((line) => line.skuId),
    ["SKU-A", "SKU-B", "SKU-C"]);
  assert.deepEqual(sortReplenishmentLines(detailLines, "value").map((line) => line.skuId),
    ["SKU-A", "SKU-C", "SKU-B"]);
  assert.deepEqual(sortReplenishmentLines(detailLines, "days").map((line) => line.skuId),
    ["SKU-B", "SKU-A", "SKU-C"]);
});

test("reports the top-N value share", () => {
  assert.equal(topValueShare(detailLines, 1), 71.8);
  assert.equal(topValueShare(detailLines, 2), 86.4);
  assert.equal(topValueShare([], 5), 0);
});

test("summarises the 28-day data gate", () => {
  const gate = {
    status: "PENDING", inventoryDays: 11, requiredDays: 28, daysRemaining: 17,
    expectedCompletionDate: "2026-12-22", latestSnapshotDate: "2026-12-05",
    expectedBusinessDate: "2026-12-05", warnings: [],
  };
  assert.equal(dataGateLabel(gate), "Data gate 11/28 days · completes 22 Dec · pending");
  assert.equal(dataGateLabel(null), "");
  assert.equal(dataGateTone("OK"), "ok");
  assert.equal(dataGateTone("PENDING"), "warn");
  assert.equal(dataGateTone("BLOCKED"), "blocked");
});

test("formats margins and signed money deltas", () => {
  assert.equal(formatMargin("0.30"), "30.0%");
  assert.equal(formatMargin(null), "—");
  assert.equal(formatSignedMoney("-5.50"), "-$5.50");
  assert.equal(formatSignedMoney("2.00"), "+$2.00");
  assert.equal(formatSignedMoney("0"), "$0.00");
});

test("exports replenishment rows as quoted CSV", () => {
  const csv = replenishmentCsv(detailLines);
  const lines = csv.split("\r\n");
  assert.equal(lines.length, 4);
  assert.ok(lines[0].startsWith("SKU,Product,Supplier"));
  assert.ok(lines[1].includes("Henschke Shiraz"));
  assert.ok(lines[2].includes("Missing cost"));
});

test("filters pricing lines by text", () => {
  const rows = [{
    skuId: "SKU-P1", name: "Penfolds Bin 28", category: "Wine", status: "REVIEW",
    currentPriceIncGst: "55.00", suggestedPriceIncGst: "49.50", deltaIncGst: "-5.50",
    currentMargin: "0.30", suggestedMargin: "0.23", floorPriceIncGst: "45.00",
    targetMargin: "0.25", stockUnits: 12, reasons: ["Slow seller"],
  }];
  assert.equal(filterPricingLines(rows, "penf").length, 1);
  assert.equal(filterPricingLines(rows, "beer").length, 0);
  assert.equal(filterPricingLines(rows, "  ").length, 1);
});

test("exports pricing rows as CSV", () => {
  const csv = pricingCsv([{
    skuId: "SKU-P1", name: "Penfolds, Bin 28", category: "Wine", status: "REVIEW",
    currentPriceIncGst: "55.00", suggestedPriceIncGst: "49.50", deltaIncGst: "-5.50",
    currentMargin: "0.30", suggestedMargin: "0.23", floorPriceIncGst: "45.00",
    targetMargin: "0.25", stockUnits: 12, reasons: ["Slow seller"],
  }]);
  const lines = csv.split("\r\n");
  assert.equal(lines.length, 2);
  assert.ok(lines[1].startsWith("SKU-P1"));
  assert.ok(lines[1].includes('"Penfolds, Bin 28"'));
});

test("indexes owner marks by SKU and labels them", () => {
  const indexed = markIndex([
    { skuId: "SKU-A", productName: "A", mark: "ORDERED", quantity: 6, note: null, markedAt: null, expiresAt: null },
    { skuId: "SKU-B", productName: "B", mark: "IGNORED", quantity: null, note: null, markedAt: null, expiresAt: null },
    null as unknown as import("./ai-retail-shadow").ReplenishmentMark,
  ]);
  assert.deepEqual(Object.keys(indexed).sort(), ["SKU-A", "SKU-B"]);
  assert.equal(indexed["SKU-A"].mark, "ORDERED");
  assert.equal(markLabel("ORDERED"), "Ordered");
  assert.equal(markLabel("IGNORED"), "Ignored");
  assert.deepEqual(markIndex(null), {});
});
