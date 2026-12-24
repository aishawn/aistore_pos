import assert from "node:assert/strict";
import test from "node:test";
import type { SaleForRefund } from "./api";
import { buildRegisterRefundPreview, fillRegisterRefundQuantities } from "./register-refund";

function saleWithLines(items: NonNullable<SaleForRefund["items"]>): Pick<SaleForRefund, "items"> {
  return { items };
}

const line = {
  id: 11,
  productId: 7,
  quantity: 4,
  refundableQuantity: 4,
  refundableAmount: 40,
  refundableTax: 4,
  totalPrice: 40,
  tax: 4,
  note: "House red",
};

test("an empty refund selection has no preview", () => {
  assert.equal(buildRegisterRefundPreview(saleWithLines([line]), {}), null);
  assert.equal(buildRegisterRefundPreview(saleWithLines([line]), { 11: "0" }), null);
  assert.equal(buildRegisterRefundPreview(saleWithLines([line]), { 11: "-1" }), null);
});

test("a partial refund prorates the original line amount and GST", () => {
  assert.deepEqual(buildRegisterRefundPreview(saleWithLines([line]), { 11: "1" }), {
    lines: [{ saleItemId: 11, quantity: 1 }],
    amount: 10,
    gst: 1,
    cashPaid: 10,
    count: 1,
  });
});

test("refunding all remaining quantity uses the server's authoritative refundable values", () => {
  const finalLine = { ...line, quantity: 3, refundableQuantity: 2, refundableAmount: 9.99, refundableTax: 0.91, totalPrice: 14.99, tax: 1.36 };
  assert.deepEqual(buildRegisterRefundPreview(saleWithLines([finalLine]), { 11: "2" }), {
    lines: [{ saleItemId: 11, quantity: 2 }],
    amount: 9.99,
    gst: 0.91,
    cashPaid: 10,
    count: 1,
  });
});

test("quantities above the remaining refundable amount are ignored", () => {
  assert.equal(buildRegisterRefundPreview(saleWithLines([line]), { 11: "5" }), null);
  assert.equal(buildRegisterRefundPreview(saleWithLines([line]), { 11: "not-a-number" }), null);
});

test("multiple refund lines are summed without floating-point cents noise", () => {
  const first = { ...line, id: 1, quantity: 1, refundableQuantity: 1, refundableAmount: 0.1, refundableTax: 0.01, totalPrice: 0.2, tax: 0.02 };
  const second = { ...line, id: 2, quantity: 1, refundableQuantity: 1, refundableAmount: 0.2, refundableTax: 0.02, totalPrice: 0.2, tax: 0.02 };
  assert.deepEqual(buildRegisterRefundPreview(saleWithLines([first, second]), { 1: "1", 2: "1" }), {
    lines: [{ saleItemId: 1, quantity: 1 }, { saleItemId: 2, quantity: 1 }],
    amount: 0.3,
    gst: 0.03,
    cashPaid: 0.3,
    count: 2,
  });
});

test("cash refund rounding is to the nearest five cents", () => {
  const cashLine = { ...line, quantity: 1, refundableQuantity: 1, refundableAmount: 8.98, totalPrice: 8.98, refundableTax: 0.82, tax: 0.82 };
  assert.equal(buildRegisterRefundPreview(saleWithLines([cashLine]), { 11: "1" })?.cashPaid, 9);
});

test("refund all remaining fills only lines that can still be refunded", () => {
  const refunded = { ...line, id: 12, refundableQuantity: 0 };
  const partial = { ...line, id: 13, refundableQuantity: 1.5 };
  assert.deepEqual(fillRegisterRefundQuantities(saleWithLines([line, refunded, partial])), { 11: "4", 13: "1.5" });
  assert.deepEqual(fillRegisterRefundQuantities(null), {});
});
