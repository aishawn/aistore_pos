import assert from "node:assert/strict";
import test from "node:test";
import { canReceivePurchaseOrder, canRecordPurchaseOrderSent, formatPurchaseOrderSentAt } from "./purchase-order-events";

test("only open purchase orders can be recorded as sent", () => {
  assert.equal(canRecordPurchaseOrderSent("ORDER", "OPEN"), true);
  assert.equal(canRecordPurchaseOrderSent("TRANSFER", "OPEN"), false);
  assert.equal(canRecordPurchaseOrderSent("ORDER", "SENT"), false);
  assert.equal(canRecordPurchaseOrderSent("ORDER", "PARTIALLY_RECEIVED"), false);
});

test("open, sent and partially received orders expose receiving", () => {
  assert.equal(canReceivePurchaseOrder("SENT"), true);
  assert.equal(canReceivePurchaseOrder("OPEN"), true);
  assert.equal(canReceivePurchaseOrder("PARTIALLY_RECEIVED"), true);
  assert.equal(canReceivePurchaseOrder("RECEIVED"), false);
  assert.equal(canReceivePurchaseOrder("CANCELLED"), false);
  assert.equal(canReceivePurchaseOrder(null), false);
  assert.equal(canReceivePurchaseOrder(undefined), false);
});

test("formats the UTC send timestamp in the Melbourne store timezone", () => {
  const formatted = formatPurchaseOrderSentAt("2026-12-02T19:00:00");
  assert.match(formatted, /03\/12\/2026/);
  assert.match(formatted, /06:00/);
  assert.match(formatted, /AEDT/);
});

test("keeps a clear placeholder when no send time is recorded", () => {
  assert.equal(formatPurchaseOrderSentAt(null), "—");
});
