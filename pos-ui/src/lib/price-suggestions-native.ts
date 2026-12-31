import { api, ApiError } from "@/lib/api";
import {
  getCompetitorObservations,
  getCompetitorReference,
  type CompetitorObservation,
  type CompetitorReference,
} from "@/lib/competitor-prices";

export type SuggestionStatus =
  | "ok"
  | "raise"
  | "lower"
  | "clearance"
  | "review_stock"
  | "review_cost"
  | "review_tax"
  | "review_market"
  | "review_cooldown"
  | "review_locked"
  | "review_promotion"
  | "missing_cost"
  | "fixed_price"
  | "unsaleable";

/**
 * Server-computed suggestion plus competitor context. Margin maths, guards and
 * cost-source selection live in PriceSuggestionService/PriceSuggestionPolicy on
 * the backend; this file only types, fetches and merges competitor evidence.
 */
export type PriceSuggestionProduct = {
  id: number;
  name: string;
  sku: string;
  abv: number | null;
  volumeMl: number | null;
  vintage: string | null;
  unit: string;
  soldUnits: number | null;
  onHand: number;
  cost: number | null;
  currentPrice: number | null;
  currentMargin: number | null;
  suggestedPrice: number | null;
  suggestedMargin: number | null;
  status: SuggestionStatus;
  reason: string;
  reasonCodes?: string[];
  currentNetPrice?: number | null;
  currentGst?: number | null;
  suggestedNetPrice?: number | null;
  suggestedGst?: number | null;
  currentListPrice?: number | null;
  suggestedListPrice?: number | null;
  costSource?: string | null;
  costBasis?: string | null;
  costObservedAt?: string | null;
  costSampleUnits?: number | null;
  /** End of the post-change cooldown when a recent price change blocked a raise. */
  cooldownUntil?: string | null;
  taxPercent?: number | null;
  type?: string | null;
  categoryName?: string | null;
  /** Deterministic server identity for the exact inputs and outcome shown. */
  suggestionId?: string;
  inputsHash?: string;
  competitorPrices: CompetitorObservation[];
  market: CompetitorReference | null;
};

type ServerPriceSuggestion = Omit<PriceSuggestionProduct, "competitorPrices" | "market">;

export function canBulkEditPriceSuggestion(product: Pick<PriceSuggestionProduct, "status">) {
  return product.status === "raise" || product.status === "lower" || product.status === "clearance";
}

/**
 * Illustrative gross-profit gap over the 28-day sales window if the suggested
 * price had been charged for the same units. Uses GST-exclusive prices because
 * GST is collected for the tax office, not earned as margin. This assumes
 * constant volume and constant cost; it is not a forecast or a realised gain.
 */
export function suggestionGrossProfitGap(
  product: Pick<PriceSuggestionProduct, "status" | "soldUnits" | "currentNetPrice" | "suggestedNetPrice">,
) {
  if (product.status !== "raise" || product.currentNetPrice == null || product.suggestedNetPrice == null) return 0;
  const gap = product.suggestedNetPrice - product.currentNetPrice;
  const units = product.soldUnits ?? 0;
  if (!Number.isFinite(gap) || gap <= 0 || !Number.isFinite(units) || units <= 0) return 0;
  return Math.round(gap * units * 100) / 100;
}

export type PriceSuggestionData = {
  company: string;
  historyDays: number;
  marginTarget: number;
  products: PriceSuggestionProduct[];
  /** Active products matching the catalogue search, not just the loaded page. */
  total: number;
  truncated: boolean;
  generatedAt: string;
  engineVersion?: string;
  writeEnabled: false;
  nextOffset?: number | null;
  offset?: number;
};

type PriceSuggestionPage = {
  marginTarget: number;
  items: ServerPriceSuggestion[];
  total: number;
  page: number;
  size: number;
  generatedAt: string;
  engineVersion: string;
};

// One page of the sales-ranked review queue. Kept under the 100-id cap on the
// competitor observation lookup and large enough to include high-impact items
// that sit just outside the top sellers.
const PAGE_SIZE = 80;

export async function fetchPriceSuggestions(
  marginTarget: number,
  offset: number,
  search = "",
): Promise<PriceSuggestionData> {
  try {
    const trimmed = search.trim();
    const [me, page] = await Promise.all([
      api.get<{ name?: string }>("/api/auth/me"),
      api.get<PriceSuggestionPage>("/api/products/price-suggestions", {
        offset,
        limit: PAGE_SIZE,
        marginTarget,
        ...(trimmed ? { q: trimmed } : {}),
      }),
    ]);
    const ids = page.items.map((product) => Number(product.id));
    const [observations, references] = await Promise.all([
      getCompetitorObservations(ids, true).catch(() => [] as CompetitorObservation[]),
      getCompetitorReference(ids).catch(() => [] as CompetitorReference[]),
    ]);
    const items: PriceSuggestionProduct[] = page.items.map((product) => ({
      ...product,
      competitorPrices: observations.filter((observation) => observation.productId === Number(product.id)),
      market: references.find((reference) => reference.productId === Number(product.id)) ?? null,
    }));
    const loaded = offset + items.length;
    const nextOffset = loaded < page.total ? loaded : null;
    return {
      company: me.name || "Store",
      historyDays: 28,
      marginTarget: page.marginTarget,
      products: items,
      total: page.total,
      truncated: nextOffset != null,
      generatedAt: page.generatedAt,
      engineVersion: page.engineVersion,
      writeEnabled: false,
      nextOffset,
      offset,
    };
  } catch (cause) {
    if (cause instanceof ApiError && (cause.status === 401 || cause.status === 403)) {
      throw Object.assign(new Error(cause.message), { needsConnection: true });
    }
    throw cause;
  }
}
