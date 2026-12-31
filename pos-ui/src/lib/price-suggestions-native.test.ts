import assert from "node:assert/strict";
import test from "node:test";
import { canBulkEditPriceSuggestion, suggestionGrossProfitGap } from "./price-suggestions-native.ts";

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
