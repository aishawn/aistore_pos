import {
  ANALYTICS_SCHEMA_VERSION,
  parseAnalyticsMetrics,
  type AnalyticsMetric,
} from "@/lib/analytics-contract";
import {
  parseAnalyticsCharts,
  type AnalyticsChartSpec,
} from "@/lib/analytics-insight-contract";

export const PRODUCT_RESULT_SCHEMA = "product_result_v1";

export type AnalyticsProductPerformance = {
  id: number;
  name: string;
  unitsSold: number;
  netRevenueExGst: number;
  recordedCogs: number;
  grossProfit: number;
  grossMarginPct: number | null;
};

export type AnalyticsProductRankingQuality = {
  complete: boolean;
  missingCostLines: number;
  missingTaxLines: number;
  totalLines: number;
};

export type AnalyticsProductResult = {
  schema: typeof PRODUCT_RESULT_SCHEMA;
  schemaVersion: typeof ANALYTICS_SCHEMA_VERSION;
  queryId: string;
  scope: { outletId: number };
  period: { from: string; to: string; timezone: string; currency: string };
  metrics: AnalyticsMetric[];
  topByProfit: AnalyticsProductPerformance[];
  topByMargin: AnalyticsProductPerformance[];
  charts: AnalyticsChartSpec[];
  rankingQuality: AnalyticsProductRankingQuality;
  limitations: string[];
  dataAsOf: string | null;
  rankingDataAsOf: string | null;
  generatedAt: string;
};

function asRecord(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === "object" && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}

function text(value: unknown): string {
  return typeof value === "string" ? value : "";
}

function nullableText(value: unknown): string | null {
  return typeof value === "string" ? value : null;
}

function finiteNumber(value: unknown): number | null {
  if (value === null || value === undefined || value === "") return null;
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

function stringList(value: unknown): string[] | null {
  if (!Array.isArray(value) || !value.every((item) => typeof item === "string")) return null;
  return [...value];
}

function parseProduct(value: unknown): AnalyticsProductPerformance | null {
  const row = asRecord(value);
  const id = finiteNumber(row?.id);
  const name = text(row?.name);
  const unitsSold = finiteNumber(row?.unitsSold);
  const netRevenueExGst = finiteNumber(row?.netRevenueExGst);
  const recordedCogs = finiteNumber(row?.recordedCogs);
  const grossProfit = finiteNumber(row?.grossProfit);
  const grossMarginPct = row?.grossMarginPct == null ? null : finiteNumber(row.grossMarginPct);
  if (!row || id == null || !Number.isInteger(id) || !name || unitsSold == null
    || netRevenueExGst == null || recordedCogs == null || grossProfit == null
    || (row.grossMarginPct != null && grossMarginPct == null)) return null;
  return { id, name, unitsSold, netRevenueExGst, recordedCogs, grossProfit, grossMarginPct };
}

function parseProducts(value: unknown): AnalyticsProductPerformance[] | null {
  if (!Array.isArray(value)) return null;
  const ids = new Set<number>();
  const rows: AnalyticsProductPerformance[] = [];
  for (const item of value) {
    const row = parseProduct(item);
    if (!row || ids.has(row.id)) return null;
    ids.add(row.id);
    rows.push(row);
  }
  return rows;
}

function parseQuality(value: unknown): AnalyticsProductRankingQuality | null {
  const raw = asRecord(value);
  const missingCostLines = finiteNumber(raw?.missingCostLines);
  const missingTaxLines = finiteNumber(raw?.missingTaxLines);
  const totalLines = finiteNumber(raw?.totalLines);
  if (!raw || typeof raw.complete !== "boolean" || missingCostLines == null
    || missingTaxLines == null || totalLines == null
    || [missingCostLines, missingTaxLines, totalLines].some((count) => !Number.isInteger(count) || count < 0)) {
    return null;
  }
  return { complete: raw.complete, missingCostLines, missingTaxLines, totalLines };
}

/**
 * Runtime allowlist for the versioned Product Intelligence result. Margin and
 * cost values arrive only from the server; the browser never recalculates
 * them. Unknown chart types, duplicate IDs and off-contract fields are rejected.
 */
export function parseAnalyticsProductResult(value: unknown): AnalyticsProductResult | null {
  const raw = asRecord(value);
  if (!raw || raw.schema !== PRODUCT_RESULT_SCHEMA
    || raw.schemaVersion !== ANALYTICS_SCHEMA_VERSION) return null;

  const queryId = text(raw.queryId);
  const scope = asRecord(raw.scope);
  const period = asRecord(raw.period);
  const outletId = finiteNumber(scope?.outletId);
  const from = text(period?.from);
  const to = text(period?.to);
  const timezone = text(period?.timezone);
  if (!queryId || outletId == null || !Number.isInteger(outletId) || !from || !to || !timezone) return null;
  if (!Array.isArray(raw.metrics) || !Array.isArray(raw.charts)) return null;

  const topByProfit = parseProducts(raw.topByProfit);
  const topByMargin = parseProducts(raw.topByMargin);
  const rankingQuality = parseQuality(raw.rankingQuality);
  const limitations = stringList(raw.limitations);
  const generatedAt = text(raw.generatedAt);
  if (!topByProfit || !topByMargin || !rankingQuality || !limitations || !generatedAt) return null;

  const metrics = parseAnalyticsMetrics(raw.metrics);
  const metricKeys = new Set(metrics.map((metric) => metric.key));
  const charts = parseAnalyticsCharts(raw.charts, metricKeys);
  if (!charts) return null;

  return {
    schema: PRODUCT_RESULT_SCHEMA,
    schemaVersion: ANALYTICS_SCHEMA_VERSION,
    queryId,
    scope: { outletId },
    period: {
      from,
      to,
      timezone,
      currency: text(period?.currency) || "AUD",
    },
    metrics,
    topByProfit,
    topByMargin,
    charts,
    rankingQuality,
    limitations,
    dataAsOf: nullableText(raw.dataAsOf),
    rankingDataAsOf: nullableText(raw.rankingDataAsOf),
    generatedAt,
  };
}
