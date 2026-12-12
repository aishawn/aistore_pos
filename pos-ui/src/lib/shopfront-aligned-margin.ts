/** Shopfront Profit % = (revenue - cost) / revenue on tax-inclusive revenue. */
export function shopfrontAlignedMarginRatio(
  grossProfit: number | null | undefined,
  revenue: number | null | undefined,
): number | null {
  if (grossProfit == null || revenue == null) return null;
  if (!Number.isFinite(grossProfit) || !Number.isFinite(revenue) || !(revenue > 0)) return null;
  return grossProfit / revenue;
}

/** Shopfront FORMAT((revenue - cost) / revenue * 100, '', '%', 2). */
export function formatShopfrontProfitPercent(marginRatio: number, digits = 2): string {
  return `${(marginRatio * 100).toFixed(digits)}%`;
}

/**
 * Gross margin on GST-exclusive sales: (net revenue - cost) / net revenue.
 *
 * <p>Orithos reports revenue including GST but cost and gross profit excluding
 * GST, so dividing profit by the inclusive revenue understates the margin. Use
 * this ratio whenever the row carries tax; it matches the period summary.
 */
export function exGstMarginRatio(
  grossProfit: number | null | undefined,
  revenue: number | null | undefined,
  tax: number | null | undefined,
): number | null {
  if (grossProfit == null || revenue == null || tax == null) return null;
  if (!Number.isFinite(grossProfit) || !Number.isFinite(revenue) || !Number.isFinite(tax)) return null;
  const netRevenue = Number(revenue) - Number(tax);
  if (!(netRevenue > 0)) return null;
  const profit = Number(grossProfit);
  if (!Number.isFinite(profit)) return null;
  return profit / netRevenue;
}

export function formatMarginPercent(ratio: number | null | undefined, digits = 2): string {
  if (ratio == null || !Number.isFinite(ratio)) return "—";
  return `${(ratio * 100).toFixed(digits)}%`;
}
