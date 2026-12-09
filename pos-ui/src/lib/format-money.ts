/**
 * Shared money / promotion copy for recommendation and wine detail surfaces.
 *
 * Prices from the POS API are GST-inclusive shelf prices. This helper only
 * formats them; it never derives a price.
 */
export function formatMoney(n: number | null | undefined) {
  const v = Number(n ?? 0);
  return `$${v.toFixed(2).replace(/\.00$/, "")}`;
}

export function promotionEndLabel(endsAt: string | null | undefined, status: string | null | undefined) {
  if (endsAt) return `Offer ends ${endsAt}`;
  return status === "NO_END_DATE" ? "No end date listed by Shopfront" : "Promotion end date unverified";
}
