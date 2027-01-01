import test from "node:test";
import assert from "node:assert/strict";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import {
  DataQualityLinesTable,
  DataQualityProductsTable,
} from "@/components/reports/AnalyticsDataQualityTables";
import type {
  AnalyticsDataQualitySummary,
  AnalyticsProductDataGap,
} from "@/lib/analytics-data-quality-contract";
import {
  dataQualityIssueCount,
  readDataQualityFilterFromSearch,
  reportPageHref,
} from "@/lib/analytics-data-quality-presentation";

const gap: AnalyticsProductDataGap = {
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
};

test("data quality links keep the report period and store", () => {
  assert.equal(
    reportPageHref("/reports/data-quality", {
      period: "last_30_days",
      from: "2026-12-02",
      to: "2026-12-31",
      outletId: 87,
    }),
    "/reports/data-quality?period=last_30_days&outlet=87",
  );
  assert.equal(
    reportPageHref("/reports/data-quality", {
      period: "custom",
      from: "2026-12-24",
      to: "2026-12-30",
      outletId: null,
    }, { issue: "missingTax", productId: 9, page: 2 }),
    "/reports/data-quality?from=2026-12-24&to=2026-12-30&issue=missingTax&productId=9&page=2",
  );
});

test("data quality URL filters are allowlisted", () => {
  assert.deepEqual(
    readDataQualityFilterFromSearch("?issue=missingTax&productId=9&page=3"),
    { issue: "missingTax", productId: 9, page: 3 },
  );
  assert.deepEqual(
    readDataQualityFilterFromSearch("?issue=unknown&productId=-2&page=1.5"),
    { issue: "all", productId: null, page: 0 },
  );
});

test("data quality tab counts come from the unfiltered summary", () => {
  const summary: AnalyticsDataQualitySummary = {
    complete: false,
    totalLines: 20,
    affectedLines: 5,
    missingCostLines: 3,
    missingTaxLines: 4,
    affectedProducts: 2,
  };
  assert.equal(dataQualityIssueCount(summary, "all"), 5);
  assert.equal(dataQualityIssueCount(summary, "missingCost"), 3);
  assert.equal(dataQualityIssueCount(summary, "missingTax"), 4);
});

test("product gap table exposes recorded values and selectable product names", () => {
  const html = renderToStaticMarkup(createElement(DataQualityProductsTable, {
    products: [gap],
    selectedProductId: 9,
    onSelectProduct: () => {},
  }));

  assert.match(html, /Cask whisky/);
  assert.match(html, /Product #9/);
  assert.match(html, /\$110\.50/);
  assert.match(html, /\$3\.50/);
  assert.match(html, /2026-12-24 → 2026-12-30/);
  assert.match(html, /aria-pressed="true"/);
  assert.match(html, /<button/);
});

test("sale-line table shows both gaps, source identifiers, and never displays missing values as zero", () => {
  const html = renderToStaticMarkup(createElement(DataQualityLinesTable, {
    lines: [{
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
    }],
  }));

  assert.match(html, /Cask whisky/);
  assert.match(html, /Sale #1001/);
  assert.match(html, /Line #2001/);
  assert.match(html, /Missing usable cost/);
  assert.match(html, /Missing GST/);
  assert.match(html, /Not recorded/);
  assert.match(html, /Orithos POS/);
  assert.match(html, /COMPLETED/);
  assert.match(html, /INV-1/);
  assert.match(html, /SRC-9/);
  assert.match(html, /\$44\.00/);
  assert.equal(html.includes("$0.00"), false);
});
