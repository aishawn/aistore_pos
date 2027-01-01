import test from "node:test";
import assert from "node:assert/strict";
import {
  analyticsOverviewToReport,
  analyticsPeriodDeltas,
  parseAnalyticsOverview,
} from "./analytics-contract.ts";

function payload() {
  return {
    schemaVersion: 1,
    queryId: "7a8b3f7e-0ff9-4ca2-9603-4a2a3250b4e4",
    scope: { outletId: 12 },
    period: { from: "2026-12-25", to: "2026-12-31", timezone: "Australia/Melbourne", currency: "AUD" },
    comparison: { from: "2026-12-18", to: "2026-12-24" },
    metrics: [
      {
        key: "revenue", definitionId: "sales.takings_including_gst", label: "Revenue",
        description: "Sales including GST", unit: "currency", value: 1100, previousValue: 1000,
        changePct: 10, available: true, unavailableReason: null,
      },
      {
        key: "netSales", definitionId: "sales.net_excluding_gst", label: "Net sales",
        description: "Sales excluding GST", unit: "currency", value: 1000, previousValue: 900,
        changePct: 11.11, available: true, unavailableReason: null,
      },
      {
        key: "grossSales", definitionId: "sales.gross", label: "Gross sales",
        description: "Gross sales", unit: "currency", value: 1200, previousValue: 1100,
        changePct: 9.09, available: true, unavailableReason: null,
      },
      {
        key: "refunds", definitionId: "sales.refunds", label: "Refunds",
        description: "Refunds", unit: "currency", value: 100, previousValue: 50,
        changePct: 100, available: true, unavailableReason: null,
      },
      {
        key: "cost", definitionId: "profit.cost_excluding_gst", label: "Cost",
        description: "Cost", unit: "currency", value: 400, previousValue: null,
        changePct: null, available: true, unavailableReason: null,
      },
      {
        key: "tax", definitionId: "sales.gst", label: "GST",
        description: "GST", unit: "currency", value: 100, previousValue: 100,
        changePct: null, available: true, unavailableReason: null,
      },
      {
        key: "discounts", definitionId: "sales.discounts", label: "Discounts",
        description: "Discounts", unit: "currency", value: 50, previousValue: 40,
        changePct: 25, available: true, unavailableReason: null,
      },
      {
        key: "grossProfit", definitionId: "profit.gross_profit_excluding_gst", label: "Gross profit",
        description: "Gross profit", unit: "currency", value: 600, previousValue: 500,
        changePct: 20, available: true, unavailableReason: null,
      },
      {
        key: "grossMargin", definitionId: "profit.gross_margin_excluding_gst", label: "Gross margin",
        description: "Gross margin", unit: "percent", value: 60, previousValue: 55,
        changePct: null, available: true, unavailableReason: null,
      },
      {
        key: "transactions", definitionId: "sales.transactions", label: "Transactions",
        description: "Transactions", unit: "count", value: 10, previousValue: 8,
        changePct: 25, available: true, unavailableReason: null,
      },
      {
        key: "averageSale", definitionId: "sales.average_sale", label: "Average sale",
        description: "Average sale", unit: "currency", value: 120, previousValue: 137.5,
        changePct: -12.73, available: true, unavailableReason: null,
      },
      {
        key: "refundTransactions", definitionId: "sales.refund_transactions", label: "Refund transactions",
        description: "Refund transactions", unit: "count", value: 1, previousValue: 1,
        changePct: 0, available: true, unavailableReason: null,
      },
    ],
    series: [
      {
        date: "2026-12-31",
        values: {
          revenue: 1100, netSales: 1000, grossSales: 1200, refunds: 100, discounts: 50,
          tax: 100, cost: 400, grossProfit: 600, grossMargin: 60, transactions: 10,
          averageSale: 120, refundTransactions: 1,
        },
      },
      {
        date: "2027-01-01",
        values: {
          revenue: 0, netSales: null, grossSales: 0, refunds: 0, discounts: 0,
          tax: null, cost: null, grossProfit: null, grossMargin: null, transactions: 0,
          averageSale: null, refundTransactions: 0,
        },
      },
    ],
    topProducts: [{ id: 41, name: "Sparkling water", revenue: 700, quantity: 14 }],
    inventory: {
      available: true, units: 90, caseLevel: 30, itemLevel: 60, skuCount: 12,
      positiveSkuCount: 11, negativeStockProducts: 1, status: "available",
    },
    dataQuality: { status: "incomplete", costAvailable: true, taxAvailable: true, issues: ["cost_incomplete"] },
    dataAsOf: "2026-12-31T14:00:00Z",
    generatedAt: "2027-01-01T00:00:00Z",
  };
}

test("analytics parser accepts the versioned contract and adapter maps governed values", () => {
  const parsed = parseAnalyticsOverview(payload());
  assert.ok(parsed);
  const report = analyticsOverviewToReport(parsed);
  assert.ok(report);
  assert.equal(report.from, "2026-12-25");
  assert.equal(report.timezone, "Australia/Melbourne");
  assert.equal(report.revenue, 1100);
  assert.equal(report.netRevenue, 1000);
  assert.equal(report.profitMargin, 60);
  assert.equal(report.dataAsOf, "2026-12-31T14:00:00Z");
  assert.equal(report.reportDataStatus, "incomplete");
  assert.equal(report.topProducts[0].name, "Sparkling water");
  assert.equal(report.inventoryCaseLevel, 30);
  assert.equal(report.negativeStockProducts, 1);
  assert.equal(report.dailyTrend.length, 2);
  assert.equal(report.dailyTrend[0].transaction_count, 10);
  assert.equal(report.dailyTrend[1].grossProfit, null);
  assert.equal(report.dailyTrend[1].costAvailable, false);
  assert.equal(report.dailyTrend[0].cost, 400);
});

test("comparison percentages come straight from server metrics", () => {
  const parsed = parseAnalyticsOverview(payload());
  assert.ok(parsed);
  assert.deepEqual(analyticsPeriodDeltas(parsed), {
    revenuePct: 10,
    transactionsPct: 25,
    profitPct: 20,
    refundsPct: 100,
  });
});

test("unavailable cost stays null rather than becoming a fabricated zero", () => {
  const raw = payload();
  raw.metrics = raw.metrics.map((metric) => (
    metric.key === "cost"
      ? { ...metric, value: null, available: false, unavailableReason: "cost_incomplete" }
      : metric.key === "grossProfit"
        ? { ...metric, value: null, available: false, unavailableReason: "cost_incomplete" }
        : metric
  ));
  raw.dataQuality.costAvailable = false;
  const parsed = parseAnalyticsOverview(raw);
  assert.ok(parsed);
  const report = analyticsOverviewToReport(parsed);
  assert.ok(report);
  assert.equal(report.costAvailable, false);
  assert.equal(report.cost, null);
  assert.equal(report.grossProfit, null);
});

test("the adapter rejects a response without the governed revenue metric", () => {
  const raw = payload();
  raw.metrics = raw.metrics.filter((metric) => metric.key !== "revenue");
  const parsed = parseAnalyticsOverview(raw);
  assert.ok(parsed);
  assert.equal(analyticsOverviewToReport(parsed), null);
});

test("unsupported or incomplete envelopes are rejected", () => {
  assert.equal(parseAnalyticsOverview({ ...payload(), schemaVersion: 2 }), null);
  assert.equal(parseAnalyticsOverview({ ...payload(), queryId: "" }), null);
  assert.equal(parseAnalyticsOverview({ ...payload(), metrics: "not-an-array" }), null);
  assert.equal(parseAnalyticsOverview(null), null);
});
