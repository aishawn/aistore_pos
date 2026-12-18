import { api } from "./api";

export type ShadowState = "DISABLED" | "UNAVAILABLE" | "NO_DATA" | "READY";

export type ShadowCapability = {
  status: string;
  mode: string;
  score: number;
  blockers: string[];
};

export type ShadowMetrics = {
  inventoryDays?: number | null;
  inventoryRequiredDays?: number | null;
  costCoverage?: number | null;
  supplierCoverage?: number | null;
  leadTimeCoverage?: number | null;
  priceCoverage?: number | null;
  snapshotAgeHours?: number | null;
  forecastableSkus?: number | null;
};

export type ShadowSummary = {
  skusToOrder: number;
  unitsToOrder: number;
  orderValueExGst: string | null;
  highRisk: number;
  noSupplier: number;
  noCost: number;
  draftReady: number;
  reviewData: number;
  skusSkipped: number;
  uncoveredSkus: number;
  issueCounts: Record<string, number>;
};

export type ShadowLine = {
  skuId: string | null;
  name: string | null;
  status: string;
  risk: string;
  suggestedUnits: number | null;
  orderValueExGst: string | null;
  daysOfStock: number | null;
  demandPerDay?: number | null;
  supplierName: string | null;
  confidence: string;
  dataQuality: string;
  issues: string[];
  draftAllowed: boolean;
  posProductId?: number | null;
  onHand?: number | null;
  onOrder?: number | null;
  leadTimeDays?: number | null;
  posSupplierName?: string | null;
  supplierId?: string | null;
  costSource?: string | null;
  unitCostExGst?: string | null;
};

export type ShadowDraftOrder = {
  id: number;
  invoiceNumber: string;
  supplierId: number;
  supplierName: string;
  lineCount: number;
  totalCost: string;
};

export type ShadowDraftResult = {
  recommendationId: string;
  idempotencyKey: string;
  status: string;
  asOf: string | null;
  approvedBy: string;
  createdAt: string;
  replayed: boolean;
  includedLines: number;
  supplierCount: number;
  totalUnits: number;
  totalValueExGst: string;
  skippedByLimit: number;
  skippedByOrderLimit: number;
  skippedNoCost: number;
  skippedUnmapped: number;
  skippedMarked: number;
  skippedNotDraftable: number;
  orders: ShadowDraftOrder[];
  messages: string[];
};

export type ShadowPricingLine = {
  skuId: string | null;
  name: string | null;
  category: string | null;
  status: string;
  currentPriceIncGst: string | null;
  suggestedPriceIncGst: string | null;
  deltaIncGst: string | null;
  currentMargin: string | null;
  suggestedMargin: string | null;
  floorPriceIncGst: string | null;
  targetMargin: string | null;
  stockUnits: number | null;
  reasons: string[];
};

export type ShadowRun = {
  asOf: string;
  skusToOrder: number;
  unitsToOrder: number;
  orderValueExGst: string | null;
};

export type ShadowDataGate = {
  status: string;
  inventoryDays: number | null;
  requiredDays: number | null;
  daysRemaining: number | null;
  expectedCompletionDate: string | null;
  latestSnapshotDate: string | null;
  expectedBusinessDate: string | null;
  warnings: string[];
};

export type ShadowSnapshot = {
  enabled: boolean;
  state: ShadowState;
  message: string | null;
  tenantId: string | null;
  storeId: string | null;
  asOf: string | null;
  generatedAt: string | null;
  readiness: Record<string, ShadowCapability>;
  metrics: ShadowMetrics | null;
  replenishment: {
    recommendationId: string | null;
    status: string;
    asOf: string | null;
    mode: string;
    summary: ShadowSummary;
    lines: ShadowLine[];
  } | null;
  pricing: {
    recommendationId: string | null;
    status: string;
    asOf: string | null;
    mode: string;
    summary: {
      evaluated: number;
      review: number;
      hold: number;
      insufficient: number;
      marginsImproved: number;
    };
    lines: ShadowPricingLine[];
  } | null;
  recentRuns: ShadowRun[];
  warnings: string[];
  dataGate?: ShadowDataGate | null;
};

export const SHADOW_WARNING_NON_DRAFT = "NON_DRAFT_RECOMMENDATION";
export const SHADOW_WARNING_READINESS = "READINESS_UNAVAILABLE";

/** Read-only snapshot; the server never posts or approves anything. */
export function fetchRetailShadow(refresh = false): Promise<ShadowSnapshot> {
  return api.get<ShadowSnapshot>("/api/ai/retail/shadow", refresh ? { refresh: true } : undefined);
}

/**
 * Creates native draft purchase orders from an executable AI run.
 * The idempotency key is deterministic per recommendation, so a retry after a
 * network error returns the same POs instead of creating duplicates.
 */
export function createAiReplenishmentDraft(recommendationId: string): Promise<ShadowDraftResult> {
  return api.post<ShadowDraftResult>(
    "/api/ai/retail/replenishment/drafts",
    { recommendationId },
    { headers: { "Idempotency-Key": `ai-replenishment-${recommendationId}` } },
  );
}

/**
 * Owner marks on individual suggestions.
 *
 * <p>The shadow list is rebuilt every night, so without a mark an ordered SKU
 * would come back the next morning. Marks are POS bookkeeping only: they never
 * reach the platform and never create a purchase order.
 */
export type ReplenishmentMarkKind = "ORDERED" | "IGNORED";

export interface ReplenishmentMark {
  skuId: string;
  productName: string | null;
  mark: ReplenishmentMarkKind;
  quantity: number | null;
  note: string | null;
  markedAt: string | null;
  expiresAt: string | null;
}

export interface ReplenishmentMarkInput {
  skuId: string;
  productName?: string | null;
  mark: ReplenishmentMarkKind;
  quantity?: number | null;
  note?: string | null;
  expiresInDays?: number;
}

export function fetchReplenishmentMarks(): Promise<ReplenishmentMark[]> {
  return api.get<ReplenishmentMark[]>("/api/ai/retail/marks");
}

export function saveReplenishmentMark(input: ReplenishmentMarkInput): Promise<ReplenishmentMark> {
  return api.post<ReplenishmentMark>("/api/ai/retail/marks", input);
}

export function clearReplenishmentMark(skuId: string): Promise<boolean> {
  return api.del<boolean>(`/api/ai/retail/marks/${encodeURIComponent(skuId)}`);
}

/** Marks keyed by SKU for row rendering. */
export function markIndex(marks: ReplenishmentMark[] | null | undefined): Record<string, ReplenishmentMark> {
  const index: Record<string, ReplenishmentMark> = {};
  for (const mark of marks ?? []) {
    if (mark?.skuId) index[mark.skuId] = mark;
  }
  return index;
}

export function markLabel(mark: ReplenishmentMarkKind): string {
  return mark === "ORDERED" ? "Ordered" : "Ignored";
}

/** The card only renders for an enabled snapshot with data. */
export function shadowShouldRender(snapshot: ShadowSnapshot | null): boolean {
  return Boolean(snapshot && snapshot.enabled);
}

export function formatShadowMoney(value: string | number | null | undefined): string {
  const numeric = typeof value === "number" ? value : Number.parseFloat(value ?? "");
  if (!Number.isFinite(numeric)) return "—";
  return new Intl.NumberFormat("en-AU", { style: "currency", currency: "AUD" }).format(numeric);
}

export function formatShadowUnits(value: number | null | undefined): string {
  if (value == null || !Number.isFinite(value)) return "—";
  return new Intl.NumberFormat("en-AU", { maximumFractionDigits: 0 }).format(value);
}

export function formatShadowPercent(fraction: number | null | undefined): string {
  if (fraction == null || !Number.isFinite(fraction)) return "—";
  return `${(fraction * 100).toFixed(1)}%`;
}

/** Business dates are store-local date strings; never shift them through a timezone. */
export function formatShadowDate(value: string | null | undefined): string {
  if (!value) return "—";
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!match) return value;
  const date = new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])));
  return new Intl.DateTimeFormat("en-AU", {
    day: "2-digit",
    month: "short",
    timeZone: "UTC",
  }).format(date);
}

export type ShadowIssueRow = { key: string; label: string; count: number };

export function shadowIssueRows(summary: ShadowSummary | null | undefined): ShadowIssueRow[] {
  if (!summary) return [];
  return [
    { key: "urgent", label: "High risk", count: summary.highRisk },
    { key: "supplier", label: "No supplier", count: summary.noSupplier },
    { key: "cost", label: "Missing cost", count: summary.noCost },
    { key: "draft", label: "PO drafts", count: summary.draftReady },
  ];
}

const ISSUE_LABELS: Record<string, string> = {
  COST_MISSING: "Missing cost",
  SUPPLIER_MISSING: "No supplier",
  STALE_INVENTORY: "Stale inventory",
  NEGATIVE_STOCK: "Negative stock",
};

export function shadowIssueLabel(code: string): string {
  return ISSUE_LABELS[code] ?? code.replaceAll("_", " ").toLowerCase();
}

/** Maps a platform admission mode to a visual tone. */
export function shadowTone(mode: string | null | undefined): "advisory" | "shadow" | "blocked" {
  if (!mode) return "blocked";
  if (mode === "BLOCKED") return "blocked";
  if (mode === "CERTIFIED" || mode === "ADVISORY") return "advisory";
  return "shadow";
}

export function shadowHasNonDraftWarning(snapshot: ShadowSnapshot | null): boolean {
  return Boolean(snapshot?.warnings?.includes(SHADOW_WARNING_NON_DRAFT));
}

/** One-line summary of the 28-day data gate for cards and detail views. */
export function dataGateLabel(gate: ShadowDataGate | null | undefined): string {
  if (!gate) return "";
  const days = gate.inventoryDays ?? 0;
  const required = gate.requiredDays ?? 28;
  const parts = [`Data gate ${days}/${required} days`];
  if (gate.expectedCompletionDate) {
    parts.push(`completes ${formatShadowDate(gate.expectedCompletionDate)}`);
  }
  if (gate.status && gate.status !== "OK") {
    parts.push(gate.status.toLowerCase());
  }
  return parts.join(" · ");
}

export function dataGateTone(status: string | null | undefined): "ok" | "warn" | "blocked" {
  if (status === "OK") return "ok";
  if (status === "BLOCKED") return "blocked";
  return "warn";
}

export type ShadowInsightRow = {
  detail: string;
  tone: "shadow" | "muted";
  warning: boolean;
};

/**
 * One-line summary for the Quick insights panel. The dashboard folds AI replenishment into
 * the insight list instead of spending a whole rail card on it, so this helper owns the
 * wording. Returns null when there is nothing the owner can act on (disabled, platform
 * unavailable, or no data at all) — the full page still covers the deep dive.
 */
export function shadowInsightRow(snapshot: ShadowSnapshot | null): ShadowInsightRow | null {
  if (!snapshot || !shadowShouldRender(snapshot)) return null;
  if (snapshot.state === "DISABLED" || snapshot.state === "UNAVAILABLE") return null;
  const warning = shadowHasNonDraftWarning(snapshot);
  if (snapshot.state === "NO_DATA") {
    return { detail: "No shadow run recorded for this store yet.", tone: "muted", warning };
  }
  const summary = snapshot.replenishment?.summary;
  const asOf = formatShadowDate(snapshot.replenishment?.asOf ?? snapshot.asOf);
  const suffix = asOf === "—" ? "" : ` · As of ${asOf}`;
  if (!summary) {
    return { detail: `No replenishment draft for this run${suffix}.`, tone: "muted", warning };
  }
  const detail = [
    `${formatShadowUnits(summary.skusToOrder)} SKUs`,
    `${formatShadowUnits(summary.unitsToOrder)} units`,
    `${formatShadowMoney(summary.orderValueExGst)} ex GST`,
  ].join(" · ");
  return { detail: `${detail}${suffix}`, tone: "shadow", warning };
}

/* -------------------------------------------------------------------------- */
/* Detail-page helpers (pure, unit-tested)                                     */
/* -------------------------------------------------------------------------- */

function moneyValue(value: string | number | null | undefined): number {
  const numeric = typeof value === "number" ? value : Number.parseFloat(value ?? "");
  return Number.isFinite(numeric) ? numeric : 0;
}

const RISK_RANK: Record<string, number> = { HIGH: 0, MEDIUM: 1, LOW: 2 };

export type ReplenishmentFilter = {
  query?: string;
  risk?: "ALL" | "HIGH" | "MEDIUM" | "LOW";
  criticalOnly?: boolean;
  actionableOnly?: boolean;
};

export type ReplenishmentSort = "risk" | "value" | "days";

/** The retail platform stores supplier codes, not names; POS resolves the real name. */
export function supplierDisplay(line: Pick<ShadowLine, "posSupplierName" | "supplierName">): string {
  const name = (line.posSupplierName ?? "").trim();
  if (name) return name;
  const fallback = (line.supplierName ?? "").trim();
  if (!fallback) return "Unmapped supplier";
  // A raw source id (32 hex chars) or a supplier code such as "511967" is not a
  // usable supplier name; show the owner that the mapping is missing instead.
  return /^[0-9a-f]{32}$/i.test(fallback) || /^\d+$/.test(fallback) ? "Unmapped supplier" : fallback;
}

export function filterReplenishmentLines(
  lines: ShadowLine[],
  filter: ReplenishmentFilter = {},
): ShadowLine[] {
  const query = (filter.query ?? "").trim().toLowerCase();
  const risk = filter.risk ?? "ALL";
  return lines.filter((line) => {
    if (filter.actionableOnly !== false && !((line.suggestedUnits ?? 0) > 0)) return false;
    if (risk !== "ALL" && line.risk !== risk) return false;
    if (filter.criticalOnly && !(line.daysOfStock != null && line.daysOfStock < 7)) return false;
    if (!query) return true;
    const haystack = [line.name, line.skuId, supplierDisplay(line)]
      .filter(Boolean)
      .join(" ")
      .toLowerCase();
    return haystack.includes(query);
  });
}

export function sortReplenishmentLines(
  lines: ShadowLine[],
  sort: ReplenishmentSort = "risk",
): ShadowLine[] {
  return [...lines].sort((a, b) => {
    if (sort === "value") return moneyValue(b.orderValueExGst) - moneyValue(a.orderValueExGst);
    if (sort === "days") {
      return (a.daysOfStock ?? Number.MAX_SAFE_INTEGER) - (b.daysOfStock ?? Number.MAX_SAFE_INTEGER);
    }
    const rank = (RISK_RANK[a.risk] ?? 9) - (RISK_RANK[b.risk] ?? 9);
    if (rank !== 0) return rank;
    return moneyValue(b.orderValueExGst) - moneyValue(a.orderValueExGst);
  });
}

/** Share of total suggested value covered by the first N lines (already sorted by value). */
export function topValueShare(lines: ShadowLine[], count: number): number {
  const total = lines.reduce((sum, line) => sum + moneyValue(line.orderValueExGst), 0);
  if (total <= 0) return 0;
  const sorted = [...lines].sort(
    (a, b) => moneyValue(b.orderValueExGst) - moneyValue(a.orderValueExGst),
  );
  const top = sorted.slice(0, Math.max(0, count)).reduce((sum, line) => sum + moneyValue(line.orderValueExGst), 0);
  return Math.round((top / total) * 1000) / 10;
}

export function filterPricingLines(lines: ShadowPricingLine[], query: string): ShadowPricingLine[] {
  const needle = query.trim().toLowerCase();
  if (!needle) return lines;
  return lines.filter((line) =>
    [line.name, line.skuId, line.category].filter(Boolean).join(" ").toLowerCase().includes(needle),
  );
}

export function formatMargin(fraction: string | number | null | undefined): string {
  const numeric = typeof fraction === "number" ? fraction : Number.parseFloat(fraction ?? "");
  if (!Number.isFinite(numeric)) return "—";
  return `${(numeric * 100).toFixed(1)}%`;
}

export function formatSignedMoney(value: string | number | null | undefined): string {
  const numeric = typeof value === "number" ? value : Number.parseFloat(value ?? "");
  if (!Number.isFinite(numeric)) return "—";
  const formatted = formatShadowMoney(Math.abs(numeric));
  if (numeric > 0) return `+${formatted}`;
  if (numeric < 0) return `-${formatted}`;
  return formatted;
}

function toCsv(rows: string[][]): string {
  return rows
    .map((row) =>
      row
        .map((cell) => {
          const text = String(cell ?? "");
          return /[",\r\n]/.test(text) ? `"${text.replaceAll('"', '""')}"` : text;
        })
        .join(","),
    )
    .join("\r\n");
}

function numberCell(value: number | null | undefined): string {
  return value == null || !Number.isFinite(value) ? "" : String(value);
}

export function replenishmentCsv(lines: ShadowLine[]): string {
  const rows: string[][] = [[
    "SKU", "Product", "Supplier", "On hand", "On order", "Days of stock", "Demand per day",
    "Suggested units", "Value ex GST", "Risk", "Lead time days", "Issues",
  ]];
  for (const line of lines) {
    rows.push([
      line.skuId ?? "",
      line.name ?? "",
      supplierDisplay(line),
      numberCell(line.onHand),
      numberCell(line.onOrder),
      numberCell(line.daysOfStock),
      numberCell(line.demandPerDay),
      numberCell(line.suggestedUnits),
      line.orderValueExGst ?? "",
      line.risk,
      numberCell(line.leadTimeDays),
      (line.issues ?? []).map(shadowIssueLabel).join(" | "),
    ]);
  }
  return toCsv(rows);
}

export function pricingCsv(lines: ShadowPricingLine[]): string {
  const rows: string[][] = [[
    "SKU", "Product", "Category", "Current price inc GST", "Suggested price inc GST",
    "Delta inc GST", "Current margin", "Suggested margin", "Floor price inc GST",
    "Stock units", "Reasons",
  ]];
  for (const line of lines) {
    rows.push([
      line.skuId ?? "",
      line.name ?? "",
      line.category ?? "",
      line.currentPriceIncGst ?? "",
      line.suggestedPriceIncGst ?? "",
      line.deltaIncGst ?? "",
      line.currentMargin ?? "",
      line.suggestedMargin ?? "",
      line.floorPriceIncGst ?? "",
      numberCell(line.stockUnits),
      (line.reasons ?? []).join(" | "),
    ]);
  }
  return toCsv(rows);
}
