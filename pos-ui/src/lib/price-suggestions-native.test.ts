import assert from "node:assert/strict";
import test from "node:test";
import { buildSuggestion, canBulkEditPriceSuggestion, suggestionUplift } from "./price-suggestions-native.ts";

const product = { id: 1, name: "GST-free groceries", price: 15, cost: 10, taxRateId: 2 };

test("preserves POS identity and beverage attributes for competitor review", () => {
  const result = buildSuggestion({
    ...product,
    barcodes: [{ code: "9320000100755" }],
    abv: "4.6",
    volumeMl: 375,
    vintage: "NV",
  }, 0.3, [{ id: 2, amount: 0 }]);
  assert.equal(result.sku, "9320000100755");
  assert.equal(result.abv, 4.6);
  assert.equal(result.volumeMl, 375);
  assert.equal(result.vintage, "NV");
});

test("uses a product's zero-percent GST rate without inventing GST", () => {
  const result = buildSuggestion(product, 0.3, [{ id: 2, amount: 0 }]);
  assert.equal(result.currentNetPrice, 15);
  assert.equal(result.currentGst, 0);
  assert.equal(result.currentMargin, 1 / 3);
  assert.equal(result.status, "ok");
  assert.equal(result.suggestedPrice, null);
  assert.equal(result.soldUnits, null);
});

test("totals actual units from the latest 28 of the product performance series", () => {
  const result = buildSuggestion({
    ...product,
    performance30d: [9000, 9000, ...Array.from({ length: 28 }, () => 3)],
  }, 0.3, [{ id: 2, amount: 0 }]);
  assert.equal(result.soldUnits, 84);
});

test("does not turn missing or incomplete sales history into zero units", () => {
  const result = buildSuggestion({ ...product, performance30d: [1, 2, 3] }, 0.3, [{ id: 2, amount: 0 }]);
  assert.equal(result.soldUnits, null);
});

test("does not suggest margin repricing for EPAY fixed-denomination products", () => {
  const result = buildSuggestion({ ...product, categoryName: "EPAY" }, 0.3, [{ id: 2, amount: 0 }]);
  assert.equal(result.status, "fixed_price");
  assert.equal(result.suggestedPrice, null);
  assert.match(result.reason, /provider terms/i);
});

test("does not suggest repricing for integrated denomination products", () => {
  const result = buildSuggestion({ ...product, type: "INTEGRATED" }, 0.3, [{ id: 2, amount: 0 }]);
  assert.equal(result.status, "fixed_price");
  assert.equal(result.suggestedPrice, null);
});

test("calculates GST-inclusive prices using the product's configured rate", () => {
  const result = buildSuggestion({ ...product, price: 10, cost: 8, taxRateId: 3 }, 0.3, [{ id: 3, amount: 10 }]);
  assert.equal(result.currentNetPrice, 9.09);
  assert.equal(result.currentGst, 0.91);
  assert.equal(result.status, "raise");
  assert.equal(result.suggestedPrice, 12.6);
  assert.equal(result.suggestedGst, 1.15);
});

test("blocks margin repricing when on-hand inventory is negative", () => {
  const result = buildSuggestion({ ...product, price: 5, cost: 4, stockQuantity: -13, taxRateId: 3 }, 0.3, [{ id: 3, amount: 10 }]);
  assert.equal(result.status, "review_stock");
  assert.equal(result.suggestedPrice, null);
  assert.equal(result.suggestedListPrice, null);
  assert.match(result.reason, /negative.*reconcile/i);
  assert.equal(canBulkEditPriceSuggestion(result), false);
});

test("keeps the bulk price editor available for other review states", () => {
  assert.equal(canBulkEditPriceSuggestion({ status: "review_tax" }), true);
  assert.equal(canBulkEditPriceSuggestion({ status: "raise" }), true);
});

test("requires tax review when a product tax rate is absent", () => {
  const result = buildSuggestion(product, 0.3, []);
  assert.equal(result.status, "review_tax");
  assert.equal(result.suggestedPrice, null);
});

test("ranks a price rise by the extra revenue at the last 28 days of volume", () => {
  assert.equal(suggestionUplift({ status: "raise", currentPrice: 10, suggestedPrice: 12.6, soldUnits: 40 }), 104);
});

test("only counts price rises as uplift", () => {
  assert.equal(suggestionUplift({ status: "ok", currentPrice: 10, suggestedPrice: null, soldUnits: 40 }), 0);
  assert.equal(suggestionUplift({ status: "missing_cost", currentPrice: 10, suggestedPrice: null, soldUnits: 40 }), 0);
  assert.equal(suggestionUplift({ status: "raise", currentPrice: 10, suggestedPrice: 12, soldUnits: null }), 0);
});
