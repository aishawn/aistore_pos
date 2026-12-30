function displayNumber(value: number): string {
  return Number.isInteger(value) ? String(value) : String(Number(value.toFixed(4)));
}

export interface PurchaseQuantityParts {
  primary: string;
  primaryUnit: string;
  secondary: string | null;
  secondaryUnit: string | null;
}

export function formatPurchaseQuantity(quantity?: number | null, caseQuantity?: number | null): string {
  if (quantity == null || !Number.isFinite(Number(quantity))) return "—";
  const value = Number(quantity);
  const pack = Number(caseQuantity);
  if (!Number.isFinite(pack) || pack <= 0) return `${displayNumber(value)} items`;

  const cases = Math.floor((value + 1e-8) / pack);
  const items = Number((value - cases * pack).toFixed(4));
  const caseLabel = cases === 1 ? "case" : "cases";
  if (cases <= 0) return `${displayNumber(value)} items`;
  if (items === 0) return `${cases} ${caseLabel}`;
  return `${cases} ${caseLabel} + ${displayNumber(items)} items`;
}

/**
 * Split a purchase-order quantity into the stacked case/item display used by
 * Shopfront. Shopfront order lines store stocking units (caseQuantity is the
 * pack size); native Orithos orders store the number of cases directly.
 */
export function purchaseQuantityParts(
  quantity?: number | null,
  caseQuantity?: number | null,
  quantityIsCases = false,
): PurchaseQuantityParts | null {
  if (quantity == null || !Number.isFinite(Number(quantity))) return null;
  const value = Number(quantity);
  if (quantityIsCases) {
    return {
      primary: displayNumber(value),
      primaryUnit: Math.abs(value) === 1 ? "CASE" : "CASES",
      secondary: "0",
      secondaryUnit: "ITEMS",
    };
  }
  const pack = Number(caseQuantity);
  if (!Number.isFinite(pack) || pack <= 0) {
    return {
      primary: displayNumber(value),
      primaryUnit: Math.abs(value) === 1 ? "ITEM" : "ITEMS",
      secondary: null,
      secondaryUnit: null,
    };
  }
  const cases = Math.floor((value + 1e-8) / pack);
  const items = Number((value - cases * pack).toFixed(4));
  return {
    primary: String(cases),
    primaryUnit: cases === 1 ? "CASE" : "CASES",
    secondary: displayNumber(items),
    secondaryUnit: Math.abs(items) === 1 ? "ITEM" : "ITEMS",
  };
}

/** Readable single-line quantity for controls such as the receive-stock panel. */
export function formatOrderPurchaseQuantity(
  quantity?: number | null,
  caseQuantity?: number | null,
  quantityIsCases = false,
): string {
  if (!quantityIsCases) return formatPurchaseQuantity(quantity, caseQuantity);
  const parts = purchaseQuantityParts(quantity, caseQuantity, true);
  if (!parts) return "—";
  return `${parts.primary} ${parts.primaryUnit.toLowerCase()}`;
}

export function formatSuggestedPurchaseQuantity(
  quantity: number,
  caseQuantity: number | null | undefined,
  recommendationStatus: "REVIEW_DATA" | "NO_DEMAND" | "READY" | undefined,
): string {
  const formatted = formatPurchaseQuantity(quantity, caseQuantity);
  return recommendationStatus === "REVIEW_DATA" ? `Review · ${formatted}` : `Order ${formatted}`;
}

export function positivePurchaseLines<T extends { quantity: number }>(lines: readonly T[]): T[] {
  return lines.filter((line) => Number.isFinite(line.quantity) && line.quantity > 0);
}

export function estimatePurchaseValue(lines: readonly { quantity: number; unitCost?: number | null }[]): {
  subtotal: number; missingCosts: number;
} {
  let subtotal = 0;
  let missingCosts = 0;
  for (const line of positivePurchaseLines(lines)) {
    if (line.unitCost == null || !Number.isFinite(line.unitCost) || line.unitCost <= 0) {
      missingCosts += 1;
      continue;
    }
    subtotal += line.quantity * line.unitCost;
  }
  return { subtotal, missingCosts };
}
