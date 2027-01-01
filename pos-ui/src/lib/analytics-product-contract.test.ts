import test from "node:test";
import assert from "node:assert/strict";
import { parseAnalyticsProductResult } from "./analytics-product-contract.ts";

function payload() {
  return {
    schema: "product_result_v1",
    schemaVersion: 1,
    queryId: "product-query-1",
    scope: { outletId: 87 },
    period: {
      from: "2026-12-24", to: "2026-12-30",
      timezone: "Australia/Melbourne", currency: "AUD",
    },
    metrics: [{
      key: "netSales", definitionId: "sales.net_sales_including_gst",
      definitionVersion: "1", label: "Net sales", description: "Sales after discounts and refunds",
      unit: "currency", value: 32033.03, previousValue: null, changePct: null,
      available: true, unavailableReason: null,
    }],
    topByProfit: [{
      id: 10, name: "Costed product", unitsSold: 12,
      netRevenueExGst: 180, recordedCogs: 120, grossProfit: 60, grossMarginPct: 33.33,
    }],
    topByMargin: [{
      id: 11, name: "Liquor product", unitsSold: 2,
      netRevenueExGst: 70, recordedCogs: 20, grossProfit: 50, grossMarginPct: null,
    }],
    charts: [{
      id: "products-profit",
      type: "bar",
      title: "Gross profit by product",
      dimension: "product",
      unit: "currency",
      series: [{ key: "netSales", label: "Net sales" }],
      rows: [{ key: "10", label: "Costed product", values: { netSales: 180 } }],
      html: "<script>ignored</script>",
    }],
    rankingQuality: { complete: false, missingCostLines: 2, missingTaxLines: 1, totalLines: 5 },
    limitations: ["Rankings exclude products with incomplete cost or GST data."],
    dataAsOf: "2027-01-01T00:00:00Z",
    rankingDataAsOf: "2027-01-01T00:01:00Z",
    generatedAt: "2027-01-01T00:02:00Z",
  };
}

test("product parser keeps server values, nullable margin and quality limitations", () => {
  const parsed = parseAnalyticsProductResult(payload());
  assert.ok(parsed);
  assert.equal(parsed.schema, "product_result_v1");
  assert.equal(parsed.topByProfit[0].grossProfit, 60);
  assert.equal(parsed.topByMargin[0].grossMarginPct, null);
  assert.equal(parsed.rankingQuality.complete, false);
  assert.equal(parsed.rankingQuality.missingCostLines, 2);
  assert.equal(parsed.charts[0].type, "bar");
  assert.equal("html" in parsed.charts[0], false);
});

test("product parser rejects wrong schemas and unknown chart types", () => {
  const wrongSchema = payload();
  wrongSchema.schema = "metric_result_v1";
  assert.equal(parseAnalyticsProductResult(wrongSchema), null);

  const wrongVersion = payload();
  wrongVersion.schemaVersion = 2;
  assert.equal(parseAnalyticsProductResult(wrongVersion), null);

  const unsafeChart = payload();
  unsafeChart.charts[0].type = "html";
  assert.equal(parseAnalyticsProductResult(unsafeChart), null);
});

test("product parser rejects duplicate products, invalid margins and dangling chart metrics", () => {
  const duplicate = payload();
  duplicate.topByProfit.push({ ...duplicate.topByProfit[0] });
  assert.equal(parseAnalyticsProductResult(duplicate), null);

  const badMargin = payload();
  badMargin.topByProfit[0].grossMarginPct = Number.NaN;
  assert.equal(parseAnalyticsProductResult(badMargin), null);

  const danglingMetric = payload();
  danglingMetric.charts[0].series[0].key = "inventedMetric";
  assert.equal(parseAnalyticsProductResult(danglingMetric), null);

  const badQuality = payload();
  badQuality.rankingQuality.missingCostLines = -1;
  assert.equal(parseAnalyticsProductResult(badQuality), null);
});
