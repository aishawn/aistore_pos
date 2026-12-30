import test from "node:test";
import assert from "node:assert/strict";
import * as purchaseQuantity from "./purchase-quantity.ts";

test("purchase quantities display the same case and item split as Shopfront", () => {
  assert.equal(purchaseQuantity.formatPurchaseQuantity(12, 12), "1 case");
  assert.equal(purchaseQuantity.formatPurchaseQuantity(20, 12), "1 case + 8 items");
  assert.equal(purchaseQuantity.formatPurchaseQuantity(8, 16), "8 items");
  assert.equal(purchaseQuantity.formatPurchaseQuantity(0, 16), "0 items");
});

test("the order table shows Shopfront stocking units as stacked cases and items", () => {
  assert.deepEqual(purchaseQuantity.purchaseQuantityParts(6, 6), {
    primary: "1",
    primaryUnit: "CASE",
    secondary: "0",
    secondaryUnit: "ITEMS",
  });
  assert.deepEqual(purchaseQuantity.purchaseQuantityParts(48, 24), {
    primary: "2",
    primaryUnit: "CASES",
    secondary: "0",
    secondaryUnit: "ITEMS",
  });
  assert.deepEqual(purchaseQuantity.purchaseQuantityParts(20, 12), {
    primary: "1",
    primaryUnit: "CASE",
    secondary: "8",
    secondaryUnit: "ITEMS",
  });
  assert.deepEqual(purchaseQuantity.purchaseQuantityParts(1, 6), {
    primary: "0",
    primaryUnit: "CASES",
    secondary: "1",
    secondaryUnit: "ITEM",
  });
});

test("native order quantities are already cases and must not be divided by pack size", () => {
  assert.deepEqual(purchaseQuantity.purchaseQuantityParts(2, 6, true), {
    primary: "2",
    primaryUnit: "CASES",
    secondary: "0",
    secondaryUnit: "ITEMS",
  });
  assert.equal(purchaseQuantity.formatOrderPurchaseQuantity(2, 6, true), "2 cases");
  assert.equal(purchaseQuantity.formatOrderPurchaseQuantity(12, 6, false), "2 cases");
  assert.equal(purchaseQuantity.formatOrderPurchaseQuantity(8, 6, false), "1 case + 2 items");
});

test("order quantities without a usable pack size remain readable", () => {
  assert.deepEqual(purchaseQuantity.purchaseQuantityParts(8, 0), {
    primary: "8",
    primaryUnit: "ITEMS",
    secondary: null,
    secondaryUnit: null,
  });
  assert.equal(purchaseQuantity.purchaseQuantityParts(null, 6), null);
});

test("suggested quantities distinguish data review from order-ready quantities", () => {
  assert.equal(purchaseQuantity.formatSuggestedPurchaseQuantity(6, 6, "REVIEW_DATA"), "Review · 1 case");
  assert.equal(purchaseQuantity.formatSuggestedPurchaseQuantity(12, 6, "READY"), "Order 2 cases");
});

test("a zero quantity removes the line even when the assistant suggested ordering it", () => {
  const removed = { productId: 101, quantity: 0, suggestedQuantity: 24 };
  const accepted = { productId: 102, quantity: 12, suggestedQuantity: 12 };
  assert.deepEqual(purchaseQuantity.positivePurchaseLines([removed, accepted]), [accepted]);
  assert.deepEqual(purchaseQuantity.positivePurchaseLines([removed]), []);
});

test("purchase estimates cover the remaining lines and identify unknown costs", () => {
  assert.deepEqual(purchaseQuantity.estimatePurchaseValue([
    { quantity: 12, unitCost: 2.5 },
    { quantity: 0, unitCost: null },
    { quantity: 6, unitCost: null },
  ]), { subtotal: 30, missingCosts: 1 });
});
