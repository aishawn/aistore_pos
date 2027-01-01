import type { NativeOverview, NativeOverviewDaily } from "@/lib/native-overview";
import type { PeriodCompareDeltas } from "@/lib/report-insights";

export const ANALYTICS_SCHEMA_VERSION = 1;

export type AnalyticsComparison = "none" | "previous_period";
export type AnalyticsUnit = "currency" | "count" | "percent";
export type AnalyticsReportStatus = "available" | "incomplete" | "no_data";

export type AnalyticsMetric = {
  key: string;
  definitionId: string;
  definitionVersion: string;
  label: string;
  description: string;
  unit: AnalyticsUnit;
  value: number | null;
  previousValue: number | null;
  changePct: number | null;
  available: boolean;
  unavailableReason: string | null;
};

export type AnalyticsSeriesPoint = {
  date: string;
  values: Record<string, number | null>;
};

export type AnalyticsProduct = {
  id: number;
  name: string;
  revenue: number;
  quantity: number;
};

export type AnalyticsInventory = {
  available: boolean;
  units: number | null;
  caseLevel: number | null;
  itemLevel: number | null;
  skuCount: number | null;
  positiveSkuCount: number | null;
  negativeStockProducts: number | null;
  status: string | null;
};

export type AnalyticsOverview = {
  schemaVersion: typeof ANALYTICS_SCHEMA_VERSION;
  queryId: string;
  scope: { outletId: number };
  period: { from: string; to: string; timezone: string; currency: string };
  comparison: { from: string; to: string } | null;
  metrics: AnalyticsMetric[];
  series: AnalyticsSeriesPoint[];
  topProducts: AnalyticsProduct[];
  inventory: AnalyticsInventory;
  dataQuality: {
    status: AnalyticsReportStatus;
    costAvailable: boolean;
    taxAvailable: boolean;
    issues: string[];
  };
  dataAsOf: string | null;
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

function nullableNumber(value: unknown): number | null {
  if (value === null || value === undefined || value === "") return null;
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

function integer(value: unknown, fallback = 0): number {
  return Math.trunc(nullableNumber(value) ?? fallback);
}

function unit(value: unknown): AnalyticsUnit {
  return value === "currency" || value === "percent" || value === "count" ? value : "count";
}

function reportStatus(value: unknown): AnalyticsReportStatus {
  return value === "available" || value === "incomplete" || value === "no_data" ? value : "incomplete";
}

/**
 * Validates the versioned analytics envelope before any page reads its values.
 * Missing optional fields degrade to explicit unavailable values, never to
 * invented zeroes; a missing metric is omitted rather than synthesised.
 */
export function parseAnalyticsOverview(value: unknown): AnalyticsOverview | null {
  const raw = asRecord(value);
  if (!raw || raw.schemaVersion !== ANALYTICS_SCHEMA_VERSION) return null;
  if (typeof raw.queryId !== "string" || raw.queryId.length === 0) return null;
  const scope = asRecord(raw.scope);
  const period = asRecord(raw.period);
  if (!scope || !period || nullableNumber(scope.outletId) == null) return null;
  if (!text(period.from) || !text(period.to) || !text(period.timezone)) return null;
  if (!Array.isArray(raw.metrics) || !Array.isArray(raw.series)) return null;
  const rawComparison = asRecord(raw.comparison);
  const comparison = rawComparison && text(rawComparison.from) && text(rawComparison.to)
    ? { from: text(rawComparison.from), to: text(rawComparison.to) }
    : null;
  const metrics = parseAnalyticsMetrics(raw.metrics);
  const series = raw.series.flatMap((item): AnalyticsSeriesPoint[] => {
    const row = asRecord(item);
    if (!row || typeof row.date !== "string") return [];
    const values = asRecord(row.values) ?? {};
    return [{
      date: row.date,
      values: Object.fromEntries(
        Object.entries(values).map(([key, entry]) => [key, nullableNumber(entry)]),
      ),
    }];
  });
  const topProducts = Array.isArray(raw.topProducts) ? raw.topProducts.flatMap((item): AnalyticsProduct[] => {
    const row = asRecord(item);
    if (!row || typeof row.id !== "number" || typeof row.name !== "string") return [];
    return [{
      id: row.id,
      name: row.name,
      revenue: nullableNumber(row.revenue) ?? 0,
      quantity: nullableNumber(row.quantity) ?? 0,
    }];
  }) : [];
  const rawInventory = asRecord(raw.inventory) ?? {};
  const inventory: AnalyticsInventory = {
    available: rawInventory.available === true,
    units: nullableNumber(rawInventory.units),
    caseLevel: nullableNumber(rawInventory.caseLevel),
    itemLevel: nullableNumber(rawInventory.itemLevel),
    skuCount: nullableNumber(rawInventory.skuCount),
    positiveSkuCount: nullableNumber(rawInventory.positiveSkuCount),
    negativeStockProducts: nullableNumber(rawInventory.negativeStockProducts),
    status: nullableText(rawInventory.status),
  };
  const rawQuality = asRecord(raw.dataQuality) ?? {};
  return {
    schemaVersion: ANALYTICS_SCHEMA_VERSION,
    queryId: raw.queryId,
    scope: { outletId: integer(scope.outletId) },
    period: {
      from: text(period.from),
      to: text(period.to),
      timezone: text(period.timezone),
      currency: text(period.currency) || "AUD",
    },
    comparison,
    metrics,
    series,
    topProducts,
    inventory,
    dataQuality: {
      status: reportStatus(rawQuality.status),
      costAvailable: rawQuality.costAvailable === true,
      taxAvailable: rawQuality.taxAvailable === true,
      issues: Array.isArray(rawQuality.issues)
        ? rawQuality.issues.filter((issue): issue is string => typeof issue === "string")
        : [],
    },
    dataAsOf: nullableText(raw.dataAsOf),
    generatedAt: text(raw.generatedAt),
  };
}

/**
 * Normalises the governed metric values shared by overview, insight and
 * product results. Invalid array entries are omitted, never invented.
 */
export function parseAnalyticsMetrics(value: unknown): AnalyticsMetric[] {
  if (!Array.isArray(value)) return [];
  return value.flatMap((item): AnalyticsMetric[] => {
    const row = asRecord(item);
    if (!row || typeof row.key !== "string" || row.key.length === 0) return [];
    return [{
      key: row.key,
      definitionId: text(row.definitionId),
      definitionVersion: text(row.definitionVersion),
      label: text(row.label),
      description: text(row.description),
      unit: unit(row.unit),
      value: nullableNumber(row.value),
      previousValue: nullableNumber(row.previousValue),
      changePct: nullableNumber(row.changePct),
      available: row.available === true,
      unavailableReason: nullableText(row.unavailableReason),
    }];
  });
}

function metricValue(metrics: Map<string, AnalyticsMetric>, key: string): number | null {
  return metrics.get(key)?.value ?? null;
}

/**
 * Projects the governed analytics response into the existing report widgets'
 * view model. Pages read KPI values and comparison percentages from the API;
 * this adapter only arranges fields for presentation, never recalculates them.
 */
export function analyticsOverviewToReport(overview: AnalyticsOverview): NativeOverview | null {
  const metrics = new Map(overview.metrics.map((metric) => [metric.key, metric]));
  const revenue = metricValue(metrics, "revenue");
  if (revenue == null) return null;

  const cost = metricValue(metrics, "cost");
  const tax = metricValue(metrics, "tax");
  const dailyTrend: NativeOverviewDaily[] = overview.series.map((point) => {
    const value = (key: string) => point.values[key] ?? null;
    const dayCost = value("cost");
    const dayTax = value("tax");
    return {
      date: point.date,
      revenue: value("revenue") ?? 0,
      salesAmount: value("grossSales"),
      refundAmount: value("refunds"),
      refundTransactions: value("refundTransactions") ?? 0,
      transaction_count: value("transactions") ?? 0,
      cost: dayCost,
      tax: dayTax,
      discount: value("discounts"),
      grossProfit: value("grossProfit"),
      profitMargin: value("grossMargin"),
      costAvailable: dayCost != null,
      taxAvailable: dayTax != null,
    };
  });

  return {
    source: "orithos_ledger",
    from: overview.period.from,
    to: overview.period.to,
    timezone: overview.period.timezone,
    currency: overview.period.currency,
    revenue,
    grossSales: metricValue(metrics, "grossSales"),
    refunds: metricValue(metrics, "refunds"),
    refundTransactions: metricValue(metrics, "refundTransactions") ?? 0,
    netRevenue: metricValue(metrics, "netSales"),
    cost,
    tax,
    discount: metricValue(metrics, "discounts"),
    grossProfit: metricValue(metrics, "grossProfit"),
    profitMargin: metricValue(metrics, "grossMargin"),
    averageSale: metricValue(metrics, "averageSale"),
    costAvailable: overview.dataQuality.costAvailable,
    taxAvailable: overview.dataQuality.taxAvailable,
    transactions: metricValue(metrics, "transactions") ?? 0,
    dataAsOf: overview.dataAsOf,
    reportDataStatus: overview.dataQuality.status,
    dailyTrend,
    topProducts: overview.topProducts.map((product) => ({
      id: product.id,
      name: product.name,
      revenue: product.revenue,
      quantity: product.quantity,
    })),
    inventoryAvailable: overview.inventory.available,
    inventoryUnits: overview.inventory.units,
    inventoryCaseLevel: overview.inventory.caseLevel,
    inventoryItemLevel: overview.inventory.itemLevel,
    inventoryStatus: overview.inventory.status,
    negativeStockProducts: overview.inventory.negativeStockProducts,
  };
}

export function analyticsPeriodDeltas(overview: AnalyticsOverview): PeriodCompareDeltas {
  const metrics = new Map(overview.metrics.map((metric) => [metric.key, metric]));
  const change = (key: string): number | null => {
    const metric = metrics.get(key);
    return metric && metric.unit !== "percent" ? metric.changePct : null;
  };
  return {
    revenuePct: change("revenue"),
    transactionsPct: change("transactions"),
    profitPct: change("grossProfit"),
    refundsPct: change("refunds"),
  };
}
