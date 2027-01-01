import test from "node:test";
import assert from "node:assert/strict";
import {
  analyticsInsightToOverview,
  parseAnalyticsInsightEnvelope,
} from "./analytics-insight-contract.ts";

function payload() {
  return {
    schema: "insight_envelope_v1",
    schemaVersion: 1,
    title: "Trading overview",
    summary: "Revenue is higher than the prior period.",
    result: {
      schema: "metric_result_v1",
      schemaVersion: 1,
      queryId: "query-1",
      scope: { outletId: 87 },
      period: {
        from: "2026-12-24", to: "2026-12-30",
        timezone: "Australia/Melbourne", currency: "AUD",
      },
      comparison: { from: "2026-12-17", to: "2026-12-23" },
      metrics: [{
        key: "revenue", definitionId: "sales.takings_including_gst",
        definitionVersion: "1", label: "Revenue", description: "Takings including GST",
        unit: "currency", value: 1100, previousValue: 1000, changePct: 10,
        available: true, unavailableReason: null,
      }],
      series: [{ date: "2026-12-30", values: { revenue: 1100, netSales: null } }],
      topProducts: [],
      inventory: {
        available: false, units: null, caseLevel: null, itemLevel: null,
        skuCount: null, positiveSkuCount: null, negativeStockProducts: null, status: null,
      },
      dataQuality: { status: "available", costAvailable: false, taxAvailable: true, issues: [] },
      dataAsOf: "2026-12-31T00:00:00Z",
      generatedAt: "2027-01-01T00:00:00Z",
    },
    charts: [{
      id: "daily-revenue",
      type: "line",
      title: "Daily revenue",
      dimension: "date",
      unit: "currency",
      series: [{ key: "revenue", label: "Revenue" }],
      rows: [{ key: "2026-12-30", label: "30/12", values: { revenue: 1100 } }],
      html: "<script>ignored</script>",
      option: { series: [{ type: "custom" }] },
    }],
    insights: [{
      id: "revenue-higher", kind: "comparison", text: "Revenue is 10% higher.",
      metricKeys: ["revenue"], evidenceIds: ["evidence-revenue"],
    }],
    recommendations: [{
      id: "review", action: "Review the trading plan.", rationale: "Revenue changed.",
      constraints: ["Human approval required."], requiresHumanConfirmation: true,
    }],
    evidence: [{
      id: "evidence-revenue", type: "metric_value", queryId: "query-1",
      metricKey: "revenue", metricId: "sales.takings_including_gst",
      definitionVersion: "1", from: "2026-12-24", to: "2026-12-30",
      dataAsOf: "2026-12-31T00:00:00Z",
    }],
    limitations: ["Inventory valuation is unavailable."],
    generation: { source: "deterministic_rules", modelVersion: null, promptVersion: null },
    generatedAt: "2027-01-01T00:00:01Z",
  };
}

test("insight parser accepts the versioned envelope and strips non-contract chart fields", () => {
  const parsed = parseAnalyticsInsightEnvelope(payload());
  assert.ok(parsed);
  assert.equal(parsed.schema, "insight_envelope_v1");
  assert.equal(parsed.result.metrics[0].definitionVersion, "1");
  assert.equal(parsed.charts[0].type, "line");
  assert.equal(parsed.charts[0].rows[0].values.revenue, 1100);
  assert.equal("html" in parsed.charts[0], false);
  assert.equal("option" in parsed.charts[0], false);
  assert.equal(parsed.insights[0].evidenceIds[0], "evidence-revenue");
  assert.equal(parsed.recommendations[0].requiresHumanConfirmation, true);
  assert.equal(analyticsInsightToOverview(parsed).queryId, "query-1");
});

test("insight parser rejects mismatched schemas and unallowlisted chart types", () => {
  const wrongEnvelope = payload();
  wrongEnvelope.schemaVersion = 2;
  assert.equal(parseAnalyticsInsightEnvelope(wrongEnvelope), null);

  const wrongResult = payload();
  wrongResult.result.schema = "other_result_v1";
  assert.equal(parseAnalyticsInsightEnvelope(wrongResult), null);

  const wrongChart = payload();
  wrongChart.charts[0].type = "html";
  assert.equal(parseAnalyticsInsightEnvelope(wrongChart), null);
});

test("insight parser rejects dangling evidence, unknown chart metrics and unconfirmed advice", () => {
  const danglingEvidence = payload();
  danglingEvidence.insights[0].evidenceIds = ["missing"];
  assert.equal(parseAnalyticsInsightEnvelope(danglingEvidence), null);

  const unknownMetric = payload();
  unknownMetric.charts[0].series[0].key = "salesAmount";
  assert.equal(parseAnalyticsInsightEnvelope(unknownMetric), null);

  const unconfirmed = payload();
  unconfirmed.recommendations[0].requiresHumanConfirmation = false;
  assert.equal(parseAnalyticsInsightEnvelope(unconfirmed), null);
});
