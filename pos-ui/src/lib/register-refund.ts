import type { SaleForRefund } from "./api";

export type RefundQuantityMap = Record<number, string>;

export type RefundPreview = {
  lines: Array<{ saleItemId: number; quantity: number }>;
  amount: number;
  gst: number;
  cashPaid: number;
  count: number;
};

const roundMoney = (amount: number) => Math.round(amount * 100) / 100;

/**
 * Turn the cashier's per-line quantity inputs into the exact refund request
 * and its customer-facing preview. Only positive quantities up to the
 * remaining refundable quantity count; partial lines are prorated and a full
 * refund uses the server's authoritative refundable amount/tax values.
 */
export function buildRegisterRefundPreview(
  sale: Pick<SaleForRefund, "items"> | null,
  quantities: RefundQuantityMap,
): RefundPreview | null {
  let amount = 0;
  let gst = 0;
  const lines: RefundPreview["lines"] = [];

  for (const line of sale?.items ?? []) {
    const quantity = Number(quantities[line.id] ?? "");
    if (!Number.isFinite(quantity) || quantity <= 0 || quantity > line.refundableQuantity || line.quantity <= 0) continue;
    const finalQuantity = Math.abs(quantity - line.refundableQuantity) < 1e-9;
    const factor = quantity / line.quantity;
    const lineTotal = Number(line.totalPrice ?? 0);
    const lineTax = Number(line.tax ?? 0);
    amount += finalQuantity ? Number(line.refundableAmount ?? 0) : Math.round(lineTotal * factor * 100) / 100;
    gst += finalQuantity ? Number(line.refundableTax ?? 0) : Math.round(lineTax * factor * 100) / 100;
    lines.push({ saleItemId: line.id, quantity });
  }

  if (!lines.length) return null;
  amount = roundMoney(amount);
  gst = roundMoney(gst);
  return {
    lines,
    amount,
    gst,
    cashPaid: Math.round(amount * 20) / 20,
    count: lines.length,
  };
}

/** Select every line that still has a refundable quantity. */
export function fillRegisterRefundQuantities(sale: Pick<SaleForRefund, "items"> | null): RefundQuantityMap {
  return Object.fromEntries((sale?.items ?? [])
    .filter((line) => line.refundableQuantity > 0 && line.quantity > 0)
    .map((line) => [line.id, String(line.refundableQuantity)]));
}
