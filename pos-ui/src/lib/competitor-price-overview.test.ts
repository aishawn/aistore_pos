import assert from "node:assert/strict";
import test from "node:test";
import type { CompetitorPriceItem } from "./competitor-prices.ts";
import {
  GAP_FLAG_PCT,
  competitorSourceBlocker,
  gapBand,
  gapSeverity,
  isStaleQuote,
  matchesOverviewFilters,
  overviewCsv,
  pendingQuoteIds,
  quoteAgeDays,
  referenceTierFor,
  shadowEligibility,
  sortOverviewItems,
} from "./competitor-price-overview.ts";

function item(overrides: Partial<CompetitorPriceItem> & { name?: string } = {}): CompetitorPriceItem {
  const now = "2026-12-08T00:00:00Z";
  return {
    productId: 1,
    name: "Carlton Dry 330mL",
    volumeMl: 330,
    abv: 4.5,
    vintage: null,
    caseQuantity: 24,
    units28d: 120,
    unitCost: 2.4,
    tiers: [
      { quantity: 1, unitPrice: 5.99, packPrice: 5.99 },
      { quantity: 24, unitPrice: 3.3329, packPrice: 79.99 },
    ],
    comparison: {
      ourQuantity: 24,
      ourUnitPrice: 3.3329,
      ourPackPrice: 79.99,
      lowestSource: "dan-murphys",
      lowestUnitPrice: 2.91,
      gapPct: 0.1453,
      dmUnitPrice: 2.91,
      dmBelowCost: false,
      sources: [{
        sourceKey: "dan-murphys",
        sourceName: "Dan Murphy's",
        packSize: 24,
        packPrice: 69.99,
        unitPrice: 2.91,
        perLitre: 8.83,
        observedAt: now,
        reviewStatus: "VERIFIED",
        priceType: "STANDARD",
        sourceUrl: "https://example.com/p/1",
        competitorProductName: "Carlton Dry 330mL",
        gapPct: 0.1453,
      }],
    },
    quotes: [{
      id: 91,
      productId: 1,
      sourceId: 1,
      sourceKey: "bws",
      sourceName: "BWS",
      sourceType: "RETAILER",
      competitorProductName: "Carlton Dry 330mL",
      barcode: null,
      volumeMl: 330,
      packSize: 24,
      priceType: "STANDARD",
      observedPrice: 74.99,
      memberPrice: null,
      unitPrice: 3.12,
      unitPriceBasis: "PER_LITRE",
      perLitre: 9.47,
      observedAt: now,
      reviewStatus: "PENDING_REVIEW",
      matchMethod: "ATTRIBUTE",
      matchConfidence: 0.95,
      sourceUrl: "https://example.com/p/2",
      evidenceUrl: "https://example.com/p/2",
      postcode: "3004",
      fulfillment: "DELIVERY",
      runId: 7,
      priceTaxBasis: "INCLUDES_GST",
    }],
    reference: [{
      quantity: 24,
      ourUnitPrice: 3.3329,
      packPrice: 79.99,
      status: "OK",
      action: "LOWER",
      suggestedUnitPrice: 3.0,
      gapPct: 0.1453,
      referenceUnitPrice: 2.91,
      referencePerLitre: 8.83,
      sourceCount: 2,
      reasons: ["ABOVE_MARKET_15PCT"],
      sources: [],
    }],
    ...overrides,
  };
}

test("computes quote age and stale state in whole days", () => {
  const now = Date.parse("2026-12-09T00:00:00Z");
  assert.equal(quoteAgeDays("2026-12-08T00:00:00Z", now), 1);
  assert.equal(quoteAgeDays("not-a-date", now), 0);
  assert.equal(isStaleQuote("2026-11-20T00:00:00Z", now), true);
  assert.equal(isStaleQuote("2026-12-08T00:00:00Z", now), false);
});

test("bands the shelf-price gap around a five percent dead band", () => {
  assert.equal(gapBand(0.2), "above");
  assert.equal(gapBand(-0.2), "below");
  assert.equal(gapBand(0.02), "close");
  assert.equal(gapBand(null), "none");
});

test("ranks the gap on the same threshold the filters use", () => {
  assert.equal(gapSeverity(0.2), "risk");
  assert.equal(gapSeverity(GAP_FLAG_PCT), "risk");
  assert.equal(gapSeverity(0.07), "watch");
  assert.equal(gapSeverity(0.02), "level");
  assert.equal(gapSeverity(-0.02), "level");
  assert.equal(gapSeverity(-0.07), "watch");
  assert.equal(gapSeverity(-GAP_FLAG_PCT), "opportunity");
  assert.equal(gapSeverity(null), "none");
});

test("keeps a flagged gap inside the matching filter", () => {
  // A red chip must never sit outside the filter named after the same threshold.
  for (const gapPct of [0.1, 0.159, 0.31]) {
    const row = item({ comparison: { ...item().comparison, gapPct } });
    assert.equal(gapSeverity(gapPct), "risk");
    assert.equal(matchesOverviewFilters(row, { filter: "gap", query: "", sourceKey: "all" }), true);
  }
  for (const gapPct of [0.09, 0.05, 0.01, -0.01, -0.09]) {
    const row = item({ comparison: { ...item().comparison, gapPct } });
    assert.equal(matchesOverviewFilters(row, { filter: "gap", query: "", sourceKey: "all" }), false);
    assert.equal(matchesOverviewFilters(row, { filter: "under", query: "", sourceKey: "all" }), false);
  }
  for (const gapPct of [-0.1, -0.18]) {
    const row = item({ comparison: { ...item().comparison, gapPct } });
    assert.equal(gapSeverity(gapPct), "opportunity");
    assert.equal(matchesOverviewFilters(row, { filter: "under", query: "", sourceKey: "all" }), true);
  }
});

test("filters by source, review state, gap and search text", () => {
  const row = item();
  assert.equal(matchesOverviewFilters(row, { filter: "all", query: "", sourceKey: "all" }), true);
  assert.equal(matchesOverviewFilters(row, { filter: "all", query: "carlton", sourceKey: "all" }), true);
  assert.equal(matchesOverviewFilters(row, { filter: "all", query: "peroni", sourceKey: "all" }), false);
  assert.equal(matchesOverviewFilters(row, { filter: "all", query: "", sourceKey: "bws" }), false);
  assert.equal(matchesOverviewFilters(row, { filter: "review", query: "", sourceKey: "all" }), true);
  assert.equal(matchesOverviewFilters(row, { filter: "gap", query: "", sourceKey: "all" }), true);
  assert.equal(matchesOverviewFilters(row, { filter: "noprice", query: "", sourceKey: "all" }), false);
});

test("sorts by sales, largest gap first, and name", () => {
  const highSalesNoGap = item({ name: "Zed", units28d: 500 });
  highSalesNoGap.comparison = { ...highSalesNoGap.comparison, gapPct: null };
  const lowSalesWideGap = item({ name: "Alpha", units28d: 10 });
  lowSalesWideGap.comparison = { ...lowSalesWideGap.comparison, gapPct: 0.4 };

  assert.deepEqual(sortOverviewItems([lowSalesWideGap, highSalesNoGap], "sales").map((row) => row.name),
    ["Zed", "Alpha"]);
  assert.deepEqual(sortOverviewItems([highSalesNoGap, lowSalesWideGap], "gap").map((row) => row.name),
    ["Alpha", "Zed"]);
  assert.deepEqual(sortOverviewItems([highSalesNoGap, lowSalesWideGap], "gapAsc").map((row) => row.name),
    ["Alpha", "Zed"]);

  const deepBelow = item({ name: "Beta", units28d: 20 });
  deepBelow.comparison = { ...deepBelow.comparison, gapPct: -0.3 };
  assert.deepEqual(sortOverviewItems([lowSalesWideGap, deepBelow], "gap").map((row) => row.name),
    ["Alpha", "Beta"]);
  assert.deepEqual(sortOverviewItems([lowSalesWideGap, deepBelow], "gapAsc").map((row) => row.name),
    ["Beta", "Alpha"]);
  assert.deepEqual(sortOverviewItems([highSalesNoGap, lowSalesWideGap], "name").map((row) => row.name),
    ["Alpha", "Zed"]);
  assert.deepEqual(sortOverviewItems([lowSalesWideGap, highSalesNoGap], "salesAsc").map((row) => row.name),
    ["Alpha", "Zed"]);
  assert.deepEqual(sortOverviewItems([lowSalesWideGap, highSalesNoGap], "nameDesc").map((row) => row.name),
    ["Zed", "Alpha"]);
});

test("finds the reference tier and pending quote ids", () => {
  const row = item();
  assert.equal(referenceTierFor(row)?.quantity, 24);
  assert.deepEqual(pendingQuoteIds(row), [91]);
});

test("shadow eligibility requires confidence, a standard price, and the case pack", () => {
  const row = item();
  const pending = row.quotes[0];
  assert.equal(shadowEligibility(row, pending).eligible, true);

  const lowConfidence = shadowEligibility(row, { ...pending, matchConfidence: 0.9 });
  assert.equal(lowConfidence.eligible, false);
  assert.deepEqual(lowConfidence.reasons, ["LOW_CONFIDENCE"]);

  const promotion = shadowEligibility(row, { ...pending, priceType: "MEMBER" });
  assert.equal(promotion.eligible, false);
  assert.deepEqual(promotion.reasons, ["PROMOTION"]);

  const wrongPack = shadowEligibility(row, { ...pending, packSize: 6 });
  assert.equal(wrongPack.eligible, false);
  assert.deepEqual(wrongPack.reasons, ["PACK_MISMATCH"]);
  assert.equal(matchesOverviewFilters(row, { filter: "auto", query: "", sourceKey: "all" }), true);
});

test("reports the first fixable blocker instead of one flat not-approved badge", () => {
  type Input = Parameters<typeof competitorSourceBlocker>[0];
  const base: Input = {
    accessMode: "AUTOMATION_ALLOWED",
    enabled: true,
    postcode: "3182",
    lastRunStatus: null,
    observationCount: 4,
  };

  assert.equal(competitorSourceBlocker(base), "OK");
  assert.equal(competitorSourceBlocker({ ...base, observationCount: 0 }), "NO_DATA");
  assert.equal(competitorSourceBlocker({ ...base, accessMode: "UNREVIEWED", postcode: null }), "NOT_REVIEWED");
  assert.equal(competitorSourceBlocker({ ...base, accessMode: "BLOCKED", lastRunStatus: "FAILED" }), "BLOCKED");
  assert.equal(competitorSourceBlocker({ ...base, enabled: false, postcode: null }), "DISABLED");
  assert.equal(competitorSourceBlocker({ ...base, postcode: null, lastRunStatus: "FAILED" }), "NO_REGION");
  assert.equal(competitorSourceBlocker({ ...base, lastRunStatus: "FAILED" }), "FAILED");
  assert.equal(competitorSourceBlocker({ ...base, accessMode: "MANUAL_ONLY", lastRunStatus: null }), "MANUAL_ONLY");
});

test("exports one CSV row per matched source and escapes quotes", () => {
  const csv = overviewCsv([item(), item({ name: 'Quoted "Lager"' })]);
  const lines = csv.split("\r\n");
  assert.equal(lines.length, 3);
  assert.match(lines[0], /^"Product"/);
  assert.match(lines[1], /Dan Murphy's/);
  assert.match(lines[1], /14\.53/);
  assert.match(lines[2], /""Lager""/);
});
