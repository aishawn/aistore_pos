import assert from "node:assert/strict";
import test from "node:test";
import { canReceivePurchaseOrder, canRecordPurchaseOrderSent, formatPurchaseOrderSentAt } from "./purchase-order-events";

test("only open purchase orders can be recorded as sent", () => {
  assert.equal(canRecordPurchaseOrderSent("ORDER", "OPEN"), true);
  assert.equal(canRecordPurchaseOrderSent("TRANSFER", "OPEN"), false);
  assert.equal(canRecordPurchaseOrderSent("ORDER", "SENT"), false);
  assert.equal(canRecordPurchaseOrderSent("ORDER", "PARTIALLY_RECEIVED"), false);
});

test("only receivable purchase-order lines expose receiving", () => {
  assert.equal(canReceivePurchaseOrder("SENT", 1), true);
  assert.equal(canReceivePurchaseOrder("OPEN", 2), true);
  assert.equal(canReceivePurchaseOrder("PARTIALLY_RECEIVED", 1), true);
  assert.equal(canReceivePurchaseOrder("SENT", 0), false);
  assert.equal(canReceivePurchaseOrder("RECEIVED", 3), false);
  assert.equal(canReceivePurchaseOrder("SENT", null), false);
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
