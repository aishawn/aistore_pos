import { test } from "node:test";
import assert from "node:assert/strict";
import { compareReplenishmentScenarios, needsLeadTimeReview, summarizeMissingLeadTime } from "./replenishment-scenario.ts";

test("coverage comparison reports quantity and cost deltas for existing SKUs", () => {
  const current = [
    { id: 1, suggestedQuantity: 12, unitCost: 5, leadTimeDays: 2 },
    { id: 2, suggestedQuantity: 6, unitCost: 2.5, leadTimeDays: null },
    { id: 3, suggestedQuantity: 0, unitCost: 9, leadTimeDays: null },
  ];
  const baseline = [
    { id: 1, suggestedQuantity: 6, unitCost: 5, leadTimeDays: 2 },
    { id: 2, suggestedQuantity: 6, unitCost: 2.5, leadTimeDays: null },
    { id: 3, suggestedQuantity: 0, unitCost: 9, leadTimeDays: null },
  ];

  const result = compareReplenishmentScenarios(current, baseline, 42, 21);

  assert.equal(result.currentSkuCount, 2);
  assert.equal(result.baselineSkuCount, 2);
  assert.equal(result.currentUnits, 18);
  assert.equal(result.baselineUnits, 12);
  assert.equal(result.unitDelta, 6);
  assert.equal(result.increasedCount, 1);
  assert.equal(result.increasedUnits, 6);
  assert.equal(result.decreasedCount, 0);
  assert.equal(result.newlyOrderedCount, 0);
  assert.equal(result.costDelta, 30);
  assert.equal(result.pricedChangedLines, 1);
  assert.equal(result.unpricedChangedLines, 0);
  assert.equal(result.currentMissingLeadTimeCount, 1);
  assert.equal(result.currentMissingLeadTimeUnits, 6);
  assert.equal(result.baselineMissingLeadTimeCount, 1);
});

test("coverage comparison separates newly needed and no-longer-needed SKUs", () => {
  const current = [{ id: 1, suggestedQuantity: 5, unitCost: 4, leadTimeDays: 4 }];
  const baseline = [
    { id: 1, suggestedQuantity: 2, unitCost: 4, leadTimeDays: 4 },
    { id: 2, suggestedQuantity: 3, unitCost: 2, leadTimeDays: 1 },
  ];

  const result = compareReplenishmentScenarios(current, baseline, 42, 21);

  assert.equal(result.newlyOrderedCount, 0);
  assert.equal(result.noLongerOrderedCount, 1);
  assert.equal(result.noLongerOrderedUnits, 3);
  assert.equal(result.increasedCount, 1);
  assert.equal(result.increasedUnits, 3);
  assert.equal(result.unitDelta, 0);
  assert.equal(result.costDelta, 6);
  assert.equal(result.pricedChangedLines, 2);
});

test("coverage comparison reports unpriced changes without inventing a cost", () => {
  const result = compareReplenishmentScenarios(
    [{ id: 7, suggestedQuantity: 2, unitCost: null, leadTimeDays: undefined }],
    [{ id: 7, suggestedQuantity: 5, unitCost: null, leadTimeDays: 2 }],
    7,
    21,
  );

  assert.equal(result.decreasedCount, 1);
  assert.equal(result.decreasedUnits, 3);
  assert.equal(result.unitDelta, -3);
  assert.equal(result.costDelta, 0);
  assert.equal(result.pricedChangedLines, 0);
  assert.equal(result.unpricedChangedLines, 1);
  assert.equal(result.currentMissingLeadTimeCount, 1);
  assert.equal(result.currentMissingLeadTimeUnits, 2);
  assert.equal(result.baselineMissingLeadTimeCount, 0);
});

test("missing lead time summary counts only positive recommendations and unique suppliers", () => {
  const summary = summarizeMissingLeadTime([
    { id: 1, suggestedQuantity: 8, leadTimeDays: null, supplierId: 20 },
    { id: 2, suggestedQuantity: 4, leadTimeDays: null, supplierId: 10 },
    { id: 3, suggestedQuantity: 2, leadTimeDays: 0, supplierId: 30 },
    { id: 4, suggestedQuantity: 0, leadTimeDays: null, supplierId: 40 },
    { id: 5, suggestedQuantity: 3, leadTimeDays: 2, supplierId: 10 },
  ]);

  assert.deepEqual(summary, { count: 2, units: 12, supplierIds: [10, 20] });
});

test("lead time review treats a recorded zero as known and ignores covered lines", () => {
  assert.equal(needsLeadTimeReview({ id: 1, suggestedQuantity: 4, leadTimeDays: null }), true);
  assert.equal(needsLeadTimeReview({ id: 2, suggestedQuantity: 4, leadTimeDays: undefined }), true);
  assert.equal(needsLeadTimeReview({ id: 3, suggestedQuantity: 4, leadTimeDays: 0 }), false);
  assert.equal(needsLeadTimeReview({ id: 4, suggestedQuantity: 0, leadTimeDays: null }), false);
  assert.equal(needsLeadTimeReview({ id: 5, suggestedQuantity: 4, leadTimeDays: 3 }), false);
});
