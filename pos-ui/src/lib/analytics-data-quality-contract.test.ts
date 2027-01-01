import test from "node:test";
import assert from "node:assert/strict";
import {
  parseAnalyticsDataQualityResult,
  type AnalyticsDataQualityResult,
} from "@/lib/analytics-data-quality-contract";

function fixture(): AnalyticsDataQualityResult {
  return {
    schema: "data_quality_result_v1",
    schemaVersion: 1,
    queryId: "dq-query-1",
    scope: { outletId: 87 },
    period: {
      from: "2026-12-24",
      to: "2026-12-30",
      timezone: "Australia/Melbourne",
      currency: "AUD",
    },
    summary: {
      complete: false,
      totalLines: 20,
      affectedLines: 2,
      missingCostLines: 1,
      missingTaxLines: 1,
      affectedProducts: 1,
    },
    filter: { issue: "all", productId: null },
    products: [
      {
        productId: 9,
        name: "Cask whisky",
        missingCostLines: 1,
        missingTaxLines: 1,
        affectedLines: 2,
        affectedUnits: 3,
        knownAffectedNetSalesExGst: 110.5,
        knownAffectedTax: 3.5,
        firstBusinessDate: "2026-12-24",
        lastBusinessDate: "2026-12-30",
      },
    ],
    lines: [
      {
        saleId: 1001,
        saleItemId: 2001,
        productId: 9,
        productName: "Cask whisky",
        businessDate: "2026-12-24",
        quantity: 1,
        lineTotal: 44,
        recordedTax: null,
        recordedUnitCost: null,
        issues: ["missingCost", "missingTax"],
        sourceSystem: "Orithos POS",
        saleStatus: "COMPLETED",
        invoiceId: "INV-1",
        sourceReference: "SRC-9",
      },
    ],
    page: { page: 0, pageSize: 25, totalRows: 1, hasMore: false },
    limitations: ["Missing values are never inferred by the audit."],
    dataAsOf: "2027-01-01T00:00:00Z",
    generatedAt: "2027-01-01T00:01:00Z",
  };
}

test("data quality parser accepts the versioned audit and keeps recorded nulls", () => {
  const result = parseAnalyticsDataQualityResult(fixture());
  assert.ok(result);
  assert.equal(result.queryId, "dq-query-1");
  assert.equal(result.summary.affectedLines, 2);
  assert.equal(result.lines[0].recordedTax, null);
  assert.equal(result.lines[0].recordedUnitCost, null);
  assert.deepEqual(result.lines[0].issues, ["missingCost", "missingTax"]);
  assert.equal(result.products[0].knownAffectedNetSalesExGst, 110.5);
});

test("data quality parser rejects mismatched versions, pagination or filters", () => {
  const wrongVersion = { ...fixture(), schemaVersion: 2 };
  const wrongMore = { ...fixture(), page: { page: 0, pageSize: 25, totalRows: 1, hasMore: true } };
  const wrongFilter = { ...fixture(), filter: { issue: "missingTax", productId: 999 } };
  assert.equal(parseAnalyticsDataQualityResult(wrongVersion), null);
  assert.equal(parseAnalyticsDataQualityResult(wrongMore), null);
  assert.equal(parseAnalyticsDataQualityResult(wrongFilter), null);
});

test("data quality parser rejects malformed rows and does not coerce strings to numbers", () => {
  const base = fixture();
  assert.equal(parseAnalyticsDataQualityResult({
    ...base,
    summary: { ...base.summary, totalLines: "20" },
  }), null);
  assert.equal(parseAnalyticsDataQualityResult({
    ...base,
    period: { ...base.period, from: "2026-02-30" },
  }), null);
  assert.equal(parseAnalyticsDataQualityResult({
    ...base,
    lines: [base.lines[0], base.lines[0]],
  }), null);
  assert.equal(parseAnalyticsDataQualityResult({
    ...base,
    limitations: [42],
  }), null);
  assert.equal(parseAnalyticsDataQualityResult({
    ...base,
    generatedAt: "not-a-time",
  }), null);
});
