import assert from "node:assert/strict";
import test from "node:test";
import {
  applyPriceSuggestionEvidence,
  canBulkEditPriceSuggestion,
  suggestionGrossProfitGap,
  type PriceSuggestionData,
} from "./price-suggestions-native.ts";

test("ranks a price rise by the GST-exclusive gross-profit gap at unchanged volume", () => {
  const gap = suggestionGrossProfitGap({
    status: "raise",
    currentNetPrice: 9.09,
    suggestedNetPrice: 11.45,
    soldUnits: 40,
  });
  assert.equal(gap, 94.4);
  assert.ok(gap < (12.6 - 10) * 40, "GST is not gross profit");
});

test("only counts price rises with both net prices and positive volume", () => {
  assert.equal(suggestionGrossProfitGap({
    status: "ok", currentNetPrice: 9.09, suggestedNetPrice: null, soldUnits: 40,
  }), 0);
  assert.equal(suggestionGrossProfitGap({
    status: "raise", currentNetPrice: null, suggestedNetPrice: 11.45, soldUnits: 40,
  }), 0);
  assert.equal(suggestionGrossProfitGap({
    status: "raise", currentNetPrice: 9.09, suggestedNetPrice: 11.45, soldUnits: null,
  }), 0);
  assert.equal(suggestionGrossProfitGap({
    status: "raise", currentNetPrice: 11.45, suggestedNetPrice: 9.09, soldUnits: 40,
  }), 0);
  assert.equal(suggestionGrossProfitGap({
    status: "lower", currentNetPrice: 11.45, suggestedNetPrice: 9.09, soldUnits: 40,
  }), 0);
  assert.equal(suggestionGrossProfitGap({
    status: "clearance", currentNetPrice: 11.45, suggestedNetPrice: 9.09, soldUnits: 40,
  }), 0);
});

test("keeps the bulk price editor available for bounded raises, lowers and clearance", () => {
    assert.equal(canBulkEditPriceSuggestion({ status: "raise" }), true);
    assert.equal(canBulkEditPriceSuggestion({ status: "lower" }), true);
    assert.equal(canBulkEditPriceSuggestion({ status: "clearance" }), true);
    assert.equal(canBulkEditPriceSuggestion({ status: "review_tax" }), false);
    assert.equal(canBulkEditPriceSuggestion({ status: "review_stock" }), false);
    assert.equal(canBulkEditPriceSuggestion({ status: "review_market" }), false);
    assert.equal(canBulkEditPriceSuggestion({ status: "review_cost" }), false);
    assert.equal(canBulkEditPriceSuggestion({ status: "missing_cost" }), false);
    assert.equal(canBulkEditPriceSuggestion({ status: "fixed_price" }), false);
    assert.equal(canBulkEditPriceSuggestion({ status: "unsaleable" }), false);
    assert.equal(canBulkEditPriceSuggestion({ status: "ok" }), false);
});

test("merges competitor evidence only into the requested rows and leaves earlier pages untouched", () => {
  const firstPageProduct = { id: 1, competitorPrices: [{ productId: 1 }], market: { productId: 1 } };
  const secondPageProduct = { id: 2, competitorPrices: [], market: null };
  const data = {
    company: "Store",
    historyDays: 28,
    marginTarget: 0.3,
    products: [firstPageProduct, secondPageProduct],
    total: 2,
    truncated: false,
    generatedAt: "2026-12-31T00:00:00Z",
    writeEnabled: false,
    nextOffset: null,
  } as unknown as PriceSuggestionData;

  const merged = applyPriceSuggestionEvidence(data, {
    productIds: [2],
    observations: [{ productId: 2, unitPrice: 5 }],
    references: [{ productId: 2 }],
  } as never);

  assert.equal(merged.products[0], firstPageProduct);
  assert.equal(merged.products[1]!.competitorPrices.length, 1);
  assert.equal(merged.products[1]!.competitorPrices[0]!.productId, 2);
  assert.equal(merged.products[1]!.market?.productId, 2);
  assert.equal(merged.products[0]!.market?.productId, 1);
  assert.equal(applyPriceSuggestionEvidence(data, { productIds: [], observations: [], references: [] }), data);
});
