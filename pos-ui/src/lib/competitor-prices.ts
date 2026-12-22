import { api } from "@/lib/api";

export type CompetitorSource = {
  id: number;
  sourceKey: string;
  name: string;
  baseUrl: string;
  sourceType: "MANUFACTURER" | "RETAILER";
  accessMode: "UNREVIEWED" | "MANUAL_ONLY" | "AUTOMATION_ALLOWED" | "LICENSED_FEED" | "BLOCKED";
  termsUrl: string | null;
  termsReviewedAt: string | null;
  reviewSummary: string | null;
  permittedFields: string | null;
  retentionTerms: string | null;
  rateLimitTerms: string | null;
  enabled: boolean;
  postcode: string | null;
  fulfillment: "DELIVERY" | "PICKUP" | "IN_STORE" | null;
  refreshDays: number;
  /** LOCAL_STORE feeds the weighted reference; ONLINE_SHIP is a benchmark only. */
  sourceClass?: "LOCAL_STORE" | "ONLINE_SHIP";
  collectionMode?: "SEARCH" | "CATALOG_FEED";
  dailyRequestBudget?: number;
  minGapSeconds?: number;
  /** Review version this store accepted; null until the store accepts. */
  acceptedReviewId?: number | null;
  /** Terms review the platform published for this source, shared by every store. */
  platformReviewId?: number | null;
  platformReviewVersion?: number | null;
  platformAccessMode?: "MANUAL_ONLY" | "AUTOMATION_ALLOWED" | "BLOCKED" | null;
  platformTermsUrl?: string | null;
  platformReviewSummary?: string | null;
  platformPermittedFields?: string | null;
  platformRetentionTerms?: string | null;
  platformRateLimitTerms?: string | null;
  platformReviewedBy?: number | null;
  platformReviewedAt?: string | null;
};

export type CompetitorObservation = {
  id: number;
  productId: number;
  sourceId: number;
  competitor: string;
  sourceType: "MANUFACTURER" | "RETAILER";
  competitorProductName: string;
  barcode: string | null;
  volumeMl: number | null;
  vintage: string | null;
  packSize: number;
  priceType: "STANDARD" | "PROMOTION" | "MULTIBUY" | "MEMBER" | "CLEARANCE";
  priceTaxBasis: "INCLUDES_GST" | "EXCLUDES_GST" | "UNKNOWN";
  observedPrice: number;
  memberPrice: number | null;
  unitPrice: number | null;
  unitPriceBasis: "PER_UNIT" | "PER_LITRE";
  promotionTerms: string | null;
  promotionStartsAt: string | null;
  promotionEndsAt: string | null;
  postcode: string;
  fulfillment: string;
  sourceUrl: string;
  evidenceUrl: string | null;
  captureMethod: string;
  matchMethod: string;
  matchConfidence: number | null;
  reviewStatus: "PENDING_REVIEW" | "VERIFIED" | "REJECTED";
  matchReviewStatus: "PENDING" | "PASS" | "FAIL";
  priceReviewStatus: "PENDING" | "PASS" | "FAIL";
  observedAt: string;
  observedTimezone: string;
  verifiedAt: string | null;
  createdBy: number | null;
  reviewNote: string | null;
};

export type CompetitorObservationInput = Omit<CompetitorObservation,
  "id" | "competitor" | "sourceType" | "captureMethod" | "reviewStatus" | "matchReviewStatus" | "priceReviewStatus"
  | "verifiedAt" | "createdBy" | "reviewNote" | "unitPrice" | "unitPriceBasis">;

export type CompetitorReferenceSource = {
  sourceKey: string;
  competitor: string;
  competitorProductName: string;
  packSize: number;
  packPrice: number;
  perLitre: number;
  observedAt: string | null;
  sourceUrl: string;
  isDanMurphys: boolean;
};

export type CompetitorReferenceTier = {
  quantity: number;
  ourUnitPrice: number;
  packPrice: number;
  status: "OK" | "NO_DATA" | "STALE" | "REVIEW_PURCHASE" | "PROMOTION_LOCK";
  action: "HOLD" | "RAISE" | "LOWER";
  suggestedUnitPrice: number | null;
  gapPct: number | null;
  referenceUnitPrice: number;
  referencePerLitre: number;
  sourceCount: number;
  /** Sales-rank tier that decides how often this SKU is collected. */
  marketTier?: "T0" | "T1" | "T2";
  staleAfterDays?: number;
  /** Cheapest online-only benchmark; never part of the weighted reference. */
  onlineBenchmarkPerLitre?: number | null;
  onlineBenchmarkUnitPrice?: number | null;
  reasons: string[];
  sources: CompetitorReferenceSource[];
};

export type CompetitorReference = {
  productId: number;
  name: string;
  volumeMl: number | null;
  unitCost: number | null;
  gstFactor: number;
  latestObservedAt: string | null;
  observationCount: number;
  tiers: CompetitorReferenceTier[];
};

export type CompetitorPriceTier = {
  quantity: number;
  /** GST-inclusive price per single unit at this quantity tier. */
  unitPrice: number;
  /** Tier price multiplied by quantity. */
  packPrice: number;
};

export type CompetitorPriceQuote = {
  id: number;
  productId: number;
  sourceId: number;
  sourceKey: string;
  sourceName: string;
  sourceType: "MANUFACTURER" | "RETAILER";
  competitorProductName: string;
  barcode: string | null;
  volumeMl: number | null;
  packSize: number;
  priceType: "STANDARD" | "PROMOTION" | "MULTIBUY" | "MEMBER" | "CLEARANCE";
  observedPrice: number;
  memberPrice: number | null;
  unitPrice: number | null;
  unitPriceBasis: "PER_UNIT" | "PER_LITRE";
  perLitre: number | null;
  observedAt: string;
  reviewStatus: "PENDING_REVIEW" | "VERIFIED" | "REJECTED";
  matchMethod: string;
  matchConfidence: number | null;
  sourceUrl: string;
  evidenceUrl: string | null;
  postcode: string;
  fulfillment: string;
  runId: number | null;
  priceTaxBasis: string;
};

export type CompetitorSourcePrice = {
  sourceKey: string;
  sourceName: string;
  packSize: number;
  packPrice: number;
  unitPrice: number;
  perLitre: number | null;
  observedAt: string;
  reviewStatus: "PENDING_REVIEW" | "VERIFIED" | "REJECTED";
  priceType: string;
  sourceUrl: string;
  competitorProductName: string;
  gapPct: number | null;
};

export type CompetitorPriceComparison = {
  ourQuantity: number;
  ourUnitPrice: number;
  ourPackPrice: number;
  lowestSource: string | null;
  lowestUnitPrice: number | null;
  gapPct: number | null;
  dmUnitPrice: number | null;
  dmBelowCost: boolean;
  sources: CompetitorSourcePrice[];
};

export type CompetitorPriceItem = {
  productId: number;
  name: string;
  volumeMl: number | null;
  abv: number | null;
  vintage: string | null;
  caseQuantity: number;
  units28d: number;
  unitCost: number | null;
  tiers: CompetitorPriceTier[];
  comparison: CompetitorPriceComparison;
  quotes: CompetitorPriceQuote[];
  reference: CompetitorReferenceTier[];
};

export type CompetitorPriceSourceStatus = {
  id: number;
  sourceKey: string;
  name: string;
  sourceType: "MANUFACTURER" | "RETAILER";
  baseUrl: string;
  accessMode: "UNREVIEWED" | "MANUAL_ONLY" | "AUTOMATION_ALLOWED" | "LICENSED_FEED" | "BLOCKED";
  enabled: boolean;
  postcode: string | null;
  fulfillment: string | null;
  refreshDays: number;
  observationCount: number;
  verifiedCount: number;
  pendingCount: number;
  lastObservedAt: string | null;
  lastRunDate: string | null;
  lastRunStatus: "RUNNING" | "OK" | "PARTIAL" | "BLOCKED" | "FAILED" | null;
  lastRunInserted: number;
  lastRunError: string | null;
};

export type CompetitorPriceRun = {
  id: number;
  sourceId: number;
  sourceKey: string;
  sourceName: string;
  runDate: string;
  startedAt: string | null;
  finishedAt: string | null;
  status: "RUNNING" | "OK" | "PARTIAL" | "BLOCKED" | "FAILED";
  productsTargeted: number;
  observationsInserted: number;
  observationsSkipped: number;
  errorCode: string | null;
  notes: string | null;
  egressIp: string | null;
};

export type CompetitorPriceSummary = {
  products: number;
  productsWithQuotes: number;
  quotes: number;
  verifiedQuotes: number;
  pendingQuotes: number;
  sourcesReporting: number;
  pendingReview: number;
  dmBelowCost: number;
  lastObservedAt: string | null;
};

export type CompetitorPriceOverview = {
  generatedAt: string;
  vendorId: number;
  outletId: number;
  timezone: string;
  windowDays: number;
  topN: number;
  summary: CompetitorPriceSummary;
  sources: CompetitorPriceSourceStatus[];
  runs: CompetitorPriceRun[];
  items: CompetitorPriceItem[];
  asOfEpochSeconds: number;
};

export function getCompetitorSources() {
  return api.get<CompetitorSource[]>("/api/competition-prices/sources");
}

export function addCustomCompetitorSource(name: string, sourceType: CompetitorSource["sourceType"], baseUrl: string) {
  return api.post<CompetitorSource[]>("/api/competition-prices/sources", { name, sourceType, baseUrl });
}

export function configureCompetitorSource(sourceId: number, input: Pick<CompetitorSource, "postcode" | "fulfillment" | "enabled" | "refreshDays">) {
  return api.put<CompetitorSource[]>(`/api/competition-prices/sources/${sourceId}`, input);
}

export function configureCompetitorSourcePermission(sourceId: number, input: {
  accessMode: "UNREVIEWED" | "MANUAL_ONLY" | "AUTOMATION_ALLOWED" | "BLOCKED";
  termsUrl?: string | null;
  reviewSummary?: string;
  permittedFields?: string;
  retentionTerms?: string;
  rateLimitTerms?: string;
  confirmedReview: boolean;
}) {
  return api.put<CompetitorSource[]>(`/api/competition-prices/sources/${sourceId}/permission`, input);
}

export function getPlatformCompetitorSources() {
  return api.get<CompetitorSource[]>("/api/admin/competitor-sources");
}

export function publishPlatformCompetitorReview(sourceId: number, input: {
  accessMode: "MANUAL_ONLY" | "AUTOMATION_ALLOWED" | "BLOCKED";
  termsUrl?: string | null;
  reviewSummary?: string;
  permittedFields?: string;
  retentionTerms?: string;
  rateLimitTerms?: string;
}) {
  return api.post<CompetitorSource[]>(`/api/admin/competitor-sources/${sourceId}/reviews`, input);
}

export function acceptCompetitorSourceReview(sourceId: number) {
  return api.post<CompetitorSource[]>(`/api/competition-prices/sources/${sourceId}/acceptance`, {});
}

export function revokeCompetitorSourceReview(sourceId: number) {
  return api.del<CompetitorSource[]>(`/api/competition-prices/sources/${sourceId}/acceptance`);
}

export function getCompetitorObservations(productIds: number[], includePending = false) {
  if (!productIds.length) return Promise.resolve([] as CompetitorObservation[]);
  return api.get<CompetitorObservation[]>("/api/competition-prices/observations", {
    productIds: productIds.join(","),
    includePending,
  });
}

export function addCompetitorObservation(input: CompetitorObservationInput) {
  return api.post<CompetitorObservation>("/api/competition-prices/observations", input);
}

export function reviewCompetitorObservation(id: number, input: {
  matchStatus: "PASS" | "FAIL";
  priceStatus: "PASS" | "FAIL";
  matchNote: string | null;
  priceNote: string | null;
}) {
  return api.post<void>(`/api/competition-prices/observations/${id}/review`, input);
}

export function getCompetitorReference(productIds: number[]) {
  if (!productIds.length) return Promise.resolve([] as CompetitorReference[]);
  return api.get<CompetitorReference[]>("/api/competition-prices/reference", {
    productIds: productIds.join(","),
  });
}

export function getCompetitorPriceOverview(params?: { topN?: number; days?: number; includePending?: boolean }) {
  return api.get<CompetitorPriceOverview>("/api/competition-prices/overview", {
    topN: params?.topN ?? 40,
    days: params?.days ?? 30,
    includePending: params?.includePending ?? true,
  });
}

export function bulkReviewCompetitorObservations(ids: number[], note?: string | null) {
  return api.post<{ reviewed: number; skipped: number }>("/api/competition-prices/observations/bulk-review", {
    ids,
    note: note ?? null,
  });
}

export function logPriceSuggestionInteraction(input: {
  productId: number;
  eventType: "VIEW" | "OPEN_PRODUCT" | "OPEN_BULK_EDIT";
  currentPrice: number | null;
  suggestedPrice: number | null;
  marginTarget: number;
  pageGeneratedAt: string;
  suggestionId?: string | null;
  engineVersion?: string | null;
}) {
  return api.post<void>("/api/competition-prices/suggestion-interactions", input);
}

export type PriceSuggestionOutcome = {
  id: number;
  suggestionId: string;
  outcome: "APPLIED" | "MISMATCH";
  appliedPrice: number;
  readbackPrice: number | null;
  previousPrice: number | null;
  suggestedPrice: number | null;
  engineVersion: string | null;
};

/** After a manual price save, ask the server to re-read the price ledger for this suggestion. */
export function recordPriceSuggestionOutcome(input: {
  productId: number;
  suggestionId: string;
  appliedPrice: number;
  engineVersion?: string | null;
}) {
  return api.post<PriceSuggestionOutcome>("/api/products/price-suggestions/outcomes", input);
}

export type PriceSuggestionOutcomeReport = {
  days: number;
  since: string;
  total: number;
  applied: number;
  mismatch: number;
  items: Array<PriceSuggestionOutcome & { productId: number; productName: string; createdAt: string }>;
};

/** Latest server-readback outcomes for this outlet, with counts across the requested window. */
export function getPriceSuggestionOutcomes(days = 30, limit = 10) {
  return api.get<PriceSuggestionOutcomeReport>("/api/products/price-suggestions/outcomes", { days, limit });
}
