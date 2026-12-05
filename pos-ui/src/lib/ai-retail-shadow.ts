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
  supplierName: string | null;
  confidence: string;
  dataQuality: string;
  issues: string[];
  draftAllowed: boolean;
};

export type ShadowRun = {
  asOf: string;
  skusToOrder: number;
  unitsToOrder: number;
  orderValueExGst: string | null;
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
  } | null;
  recentRuns: ShadowRun[];
  warnings: string[];
};

export const SHADOW_WARNING_NON_DRAFT = "NON_DRAFT_RECOMMENDATION";
export const SHADOW_WARNING_READINESS = "READINESS_UNAVAILABLE";

/** Read-only snapshot; the server never posts or approves anything. */
export function fetchRetailShadow(refresh = false): Promise<ShadowSnapshot> {
  return api.get<ShadowSnapshot>("/api/ai/retail/shadow", refresh ? { refresh: true } : undefined);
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
  if (mode === "ADVISORY") return "advisory";
  return "shadow";
}

export function shadowHasNonDraftWarning(snapshot: ShadowSnapshot | null): boolean {
  return Boolean(snapshot?.warnings?.includes(SHADOW_WARNING_NON_DRAFT));
}
