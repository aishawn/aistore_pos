/**
 * Local mirror of the canonical replenishment snapshot counters.
 *
 * The backend ReplenishmentWorkspaceService is the single source of truth; the
 * assistant preview, chat brief, stores brief, command preview and decision
 * preview all read its ReplenishmentPlan snapshot. This helper exists only for
 * the UI fallback path when an older workspace payload has no `snapshot`
 * object: it derives the same counters from the product rows so the page KPI
 * labels never drift from the shared contract (pinned by
 * `replenishment-assistant-alignment.test.ts`).
 */
export type ReplenishmentHeadlineProduct = {
  suggestedQuantity?: number | null;
  recommendationStatus?: string | null;
  risk?: string | null;
  onHand?: number | null;
  soldUnits?: number | null;
  dataIssues?: readonly string[] | null;
};

export type ReplenishmentHeadline = {
  toOrderSkuCount: number;
  toOrderUnits: number;
  urgentStockoutCount: number;
  reviewRequiredCount: number;
  reviewIssueCounts: Record<string, number>;
  negativeStockCount: number;
};

export function deriveReplenishmentHeadline(
  products: readonly ReplenishmentHeadlineProduct[],
): ReplenishmentHeadline {
  let toOrderSkuCount = 0;
  let toOrderUnits = 0;
  let urgentStockoutCount = 0;
  let reviewRequiredCount = 0;
  const reviewIssueCounts: Record<string, number> = {};
  for (const product of products) {
    const suggestedQuantity = product.suggestedQuantity ?? 0;
    const onHand = product.onHand ?? 0;
    const soldUnits = product.soldUnits ?? 0;
    if (suggestedQuantity > 0 && product.recommendationStatus === "READY") {
      toOrderSkuCount += 1;
      toOrderUnits += suggestedQuantity;
    }
    if (product.risk === "HIGH" || (onHand <= 0 && soldUnits > 0)) {
      urgentStockoutCount += 1;
    }
    if (product.recommendationStatus === "REVIEW_DATA") {
      reviewRequiredCount += 1;
      for (const issue of product.dataIssues ?? []) {
        reviewIssueCounts[issue] = (reviewIssueCounts[issue] ?? 0) + 1;
      }
    }
  }
  return {
    toOrderSkuCount,
    toOrderUnits,
    urgentStockoutCount,
    reviewRequiredCount,
    reviewIssueCounts,
    negativeStockCount: reviewIssueCounts.NEGATIVE_STOCK ?? 0,
  };
}
