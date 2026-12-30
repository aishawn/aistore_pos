import test from "node:test";
import assert from "node:assert/strict";
import { mapNativeProduct } from "./native-product-mapping";

test("maps outlet price tiers as tier totals and derives case/item stock", () => {
  const record = mapNativeProduct({
    id: 163424,
    name: "148 PINOT NOIR",
    price: 12.99,
    cost: 9.1667,
    caseCost: 110,
    caseQuantity: 12,
    stockQuantity: 47,
    prices: [
      { quantity: 1, price: 12.99 },
      { quantity: 2, price: 12 },
    ],
  });

  assert.deepEqual(record.shopfront_price_tiers, [
    { quantity: 1, price: 12.99 },
    { quantity: 2, price: 24 },
  ]);
  assert.equal(record.shopfront_case_level, 3);
  assert.equal(record.shopfront_single_level, 11);
  // Provenance stays honest: without Shopfront confirmation the gated
  // shopfront_cost is unavailable, while tiers and stock still derive from
  // the real Orithos outlet data.
  assert.equal(record.shopfront_cost, null);
  assert.equal(record.shopfront_cost_status, "unavailable");
  assert.equal(record.standard_price, 9.1667);
  assert.equal(record.shopfront_data_status, "available");
  assert.equal(record.price_included, 12.99);
});

test("keeps negative ledger stock explicit instead of deriving cases", () => {
  const record = mapNativeProduct({
    id: 2,
    name: "Pending source product",
    price: 16.99,
    cost: 8,
    caseQuantity: 6,
    stockQuantity: -50,
    shopfrontCatalogConfirmed: null,
    shopfrontSourceUpdatedAt: null,
  });

  assert.equal(record.standard_price, 8);
  assert.equal(record.shopfront_cost, null);
  assert.equal(record.shopfront_cost_status, "unavailable");
  assert.equal(record.shopfront_data_status, "available");
  // Negative ledger stock is not disguised as cases/items.
  assert.equal(record.shopfront_case_level, null);
  assert.equal(record.shopfront_single_level, null);
  assert.equal(record.shopfront_quantity, -50);
});

test("keeps percentage cost provenance tied to Shopfront confirmation", () => {
  const record = mapNativeProduct({
    id: 3,
    name: "Consignment line",
    price: 20,
    cost: 25,
    costPercentage: true,
    stockQuantity: 1,
  });

  assert.equal(record.shopfront_cost_percentage, true);
  assert.equal(record.shopfront_cost, null);
  assert.equal(record.shopfront_cost_status, "unavailable");
});
