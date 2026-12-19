export type RegisterDiscountMode = "percent" | "amount";

export type RegisterDiscountResult =
  | { ok: true; percent: number }
  | { ok: false; error: string };

/**
 * Validate a register line discount. The API stores a percentage, so dollar
 * mode is converted against the pre-discount line total here.
 */
export function parseRegisterDiscount(
  rawValue: string,
  mode: RegisterDiscountMode,
  baseTotal: number,
): RegisterDiscountResult {
  const cleaned = rawValue.trim().replace(/^\$/, "").replace(/%$/, "").trim();
  if (!cleaned) return { ok: false, error: "Enter a discount value." };
  if (!/^\d+(\.\d{1,2})?$/.test(cleaned)) {
    return { ok: false, error: "Enter a number with up to 2 decimal places." };
  }
  const amount = Number(cleaned);
  if (!Number.isFinite(amount) || amount <= 0) {
    return { ok: false, error: "Discount must be greater than 0." };
  }
  if (mode === "percent" && amount > 100) {
    return { ok: false, error: "Discount must be a percentage from 0 to 100." };
  }
  if (mode === "amount" && amount > baseTotal) {
    return { ok: false, error: "Discount amount cannot be more than the line total." };
  }
  const percent = mode === "percent" ? amount : (amount / baseTotal) * 100;
  if (!Number.isFinite(percent) || percent <= 0 || percent > 100) {
    return { ok: false, error: "Choose a discount that is greater than 0 and no more than the line total." };
  }
  return { ok: true, percent: Math.round(percent * 1_000_000) / 1_000_000 };
}
