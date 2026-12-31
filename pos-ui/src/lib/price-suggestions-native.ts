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

export type PriceSuggestionEvidence = {
  productIds: number[];
  observations: CompetitorObservation[];
  references: CompetitorReference[];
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

function suggestionError(cause: unknown) {
  if (cause instanceof ApiError && (cause.status === 401 || cause.status === 403)) {
    return Object.assign(new Error(cause.message), { needsConnection: true });
  }
  return cause;
}

/**
 * Loads the server-computed review queue without waiting for the optional
 * competitor evidence shown in the same rows. The caller can paint these
 * suggestions first and enrich them when the competitor lookups finish.
 */
export async function fetchPriceSuggestionCore(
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
    const items: PriceSuggestionProduct[] = page.items.map((product) => ({
      ...product,
      competitorPrices: [],
      market: null,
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
    throw suggestionError(cause);
  }
}

/**
 * Competitor lookups are best-effort display evidence. A failure here must not
 * hide the server's price suggestions or block their review actions.
 */
export async function fetchPriceSuggestionEvidence(productIds: number[]): Promise<PriceSuggestionEvidence> {
  const ids = Array.from(new Set(productIds.map(Number).filter(Number.isFinite)));
  if (ids.length === 0) return { productIds: [], observations: [], references: [] };
  const [observations, references] = await Promise.all([
    getCompetitorObservations(ids, true).catch(() => [] as CompetitorObservation[]),
    getCompetitorReference(ids).catch(() => [] as CompetitorReference[]),
  ]);
  return { productIds: ids, observations: observations ?? [], references: references ?? [] };
}

/** Merge evidence for the requested page only, leaving already-loaded pages intact. */
export function applyPriceSuggestionEvidence(
  data: PriceSuggestionData,
  evidence: PriceSuggestionEvidence,
): PriceSuggestionData {
  const targetIds = new Set(evidence.productIds.map(Number));
  if (targetIds.size === 0) return data;
  const observationsByProduct = new Map<number, CompetitorObservation[]>();
  for (const observation of evidence.observations) {
    const productId = Number(observation.productId);
    if (!targetIds.has(productId)) continue;
    const existing = observationsByProduct.get(productId);
    if (existing) existing.push(observation);
    else observationsByProduct.set(productId, [observation]);
  }
  const referenceByProduct = new Map<number, CompetitorReference>();
  for (const reference of evidence.references) {
    const productId = Number(reference.productId);
    if (targetIds.has(productId)) referenceByProduct.set(productId, reference);
  }
  return {
    ...data,
    products: data.products.map((product) => {
      const productId = Number(product.id);
      if (!targetIds.has(productId)) return product;
      return {
        ...product,
        competitorPrices: observationsByProduct.get(productId) ?? [],
        market: referenceByProduct.get(productId) ?? null,
      };
    }),
  };
}

export async function fetchPriceSuggestions(
  marginTarget: number,
  offset: number,
  search = "",
): Promise<PriceSuggestionData> {
  const core = await fetchPriceSuggestionCore(marginTarget, offset, search);
  const evidence = await fetchPriceSuggestionEvidence(core.products.map((product) => Number(product.id)));
  return applyPriceSuggestionEvidence(core, evidence);
}
