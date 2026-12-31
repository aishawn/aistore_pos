import { api } from "@/lib/api";

/** Server-computed funnel for the full price-review queue (not just loaded rows). */
export type PriceSuggestionMetrics = {
  marginTarget: number;
  total: number;
  actionable: number;
  onTarget: number;
  needsReview: number;
  excluded: number;
  byStatus: Record<string, number>;
  reviewReasons: Record<string, number>;
  marketEvaluated: number;
  marketVerified: number;
  marketCoveragePct: number | null;
  costEvidenceReviews: number;
  cooldownHits: number;
  lockHits: number;
  promotionReviews: number;
  maxStepReviews: number;
  generatedAt: string;
  engineVersion: string;
};

export type ProductPriceLock = {
  productId: number;
  outletId: number;
  locked: boolean;
  reason: string | null;
  lockedBy: number | null;
  lockedAt: string | null;
  lockedUntil: string | null;
};

export function getPriceSuggestionMetrics(marginTarget: number, search = "") {
  const trimmed = search.trim();
  return api.get<PriceSuggestionMetrics>("/api/products/price-suggestions/metrics", {
    marginTarget,
    ...(trimmed ? { q: trimmed } : {}),
  });
}

export function getProductPriceLock(productId: number) {
  return api.get<ProductPriceLock>(`/api/products/${productId}/price-lock`);
}

export function setProductPriceLock(
  productId: number,
  input: { locked: boolean; reason: string | null; lockedUntil: string | null },
) {
  return api.put<ProductPriceLock>(`/api/products/${productId}/price-lock`, input);
}

export function unlockProductPriceLock(productId: number) {
  return api.del<ProductPriceLock>(`/api/products/${productId}/price-lock`);
}
