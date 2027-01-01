import test from "node:test";
import assert from "node:assert/strict";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { ProductProfitTables } from "@/components/reports/ProductProfitTables";
import type {
  AnalyticsProductPerformance,
  AnalyticsProductRankingQuality,
} from "@/lib/analytics-product-contract";
import { productMetricDetail } from "@/lib/analytics-product-presentation";

const profitRow: AnalyticsProductPerformance = {
  id: 1,
  name: "Ranked whisky",
  unitsSold: 12,
  netRevenueExGst: 180,
  recordedCogs: 120,
  grossProfit: 60,
  grossMarginPct: 33.33,
};

const marginRow: AnalyticsProductPerformance = {
  id: 2,
  name: "Margin wine",
  unitsSold: 6,
  netRevenueExGst: 100,
  recordedCogs: 60,
  grossProfit: 40,
  grossMarginPct: 40,
};

const complete: AnalyticsProductRankingQuality = {
  complete: true,
  missingCostLines: 0,
  missingTaxLines: 0,
  totalLines: 18,
};

const incomplete: AnalyticsProductRankingQuality = {
  ...complete,
  complete: false,
  missingCostLines: 2,
  missingTaxLines: 1,
};

test("product tables withhold every ranking and candidate name when coverage is incomplete", () => {
  const html = renderToStaticMarkup(createElement(ProductProfitTables, {
    topByProfit: [profitRow],
    topByMargin: [marginRow],
    quality: incomplete,
  }));

  assert.match(html, /Rankings are withheld because cost or GST coverage is incomplete/);
  assert.match(html, /Margin leaders are withheld until cost and GST coverage are complete/);
  assert.equal(html.includes("Ranked whisky"), false);
  assert.equal(html.includes("Margin wine"), false);
  assert.equal(html.includes("<table"), false);
  assert.equal(html.includes("<tbody"), false);
});

test("product tables render server-selected complete rankings unchanged", () => {
  const html = renderToStaticMarkup(createElement(ProductProfitTables, {
    topByProfit: [profitRow],
    topByMargin: [marginRow],
    quality: complete,
  }));

  assert.match(html, /Ranked whisky/);
  assert.match(html, /Margin wine/);
  assert.match(html, /33\.33%/);
  assert.match(html, /40\.00%/);
  assert.equal(html.includes("withheld"), false);
});

test("available store metrics keep their definition while rankings are withheld", () => {
  const definition = "Sales including GST minus recorded GST.";
  const metric = {
    key: "netSales",
    definitionId: "net_sales",
    definitionVersion: "1",
    label: "NET SALES (EX GST)",
    description: `${definition} Not available while GST coverage is incomplete.`,
    unit: "currency" as const,
    value: 29241.87,
    previousValue: null,
    changePct: null,
    available: true,
    unavailableReason: null,
  };

  assert.equal(productMetricDetail(metric, definition), definition);
  assert.equal(productMetricDetail({ ...metric, value: null, available: false, unavailableReason: "GST coverage is incomplete." }, definition), "GST coverage is incomplete.");
  assert.equal(productMetricDetail({ ...metric, value: null, available: false, unavailableReason: null }, definition).includes("Not available"), true);
});
