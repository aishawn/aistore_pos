import { fetchOrithosApi } from "@/lib/orithos-api-fetch";

export type BacktestHorizon = 7 | 28;
export type BacktestStatus = "VALID" | "INSUFFICIENT_HISTORY";
export type BacktestMetric = "revenue" | "units";

export type StoreSalesBacktestPoint = {
  date: string;
  actualNetRevenue: number;
  actualUnits: number;
  predictedNetRevenueP50: number;
  predictedUnitsP50: number;
  leadDays: number;
  cycle: number;
  closed: boolean;
};

export type StoreSalesBacktest = {
  status: BacktestStatus;
  model: string;
  modelVersion: string;
  currency: string;
  timezone: string;
  generatedAt: string;
  completeThrough: string;
  evaluatedThrough: string | null;
  horizonDays: BacktestHorizon;
  cycles: number;
  series: StoreSalesBacktestPoint[];
  limitations: string[];
};

export const BACKTEST_RANGES = [
  { key: "3m", label: "Last 3 months", days: 90 },
  { key: "6m", label: "Last 6 months", days: 180 },
  { key: "12m", label: "Last 12 months", days: 365 },
  { key: "all", label: "All available", days: null },
] as const;

export type BacktestRangeKey = (typeof BACKTEST_RANGES)[number]["key"];

export type BacktestSummary = {
  wape: number | null;
  bias: number | null;
  within10Pct: number | null;
  days: number;
  within10Cycles: number;
  cycles: number;
  partialCycles: number;
};

function num(value: unknown, fallback = 0): number {
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : fallback;
}

function str(value: unknown, fallback = ""): string {
  return typeof value === "string" ? value : fallback;
}

function dayNumber(date: string) {
  return Math.round(Date.parse(`${date}T00:00:00Z`) / 86_400_000);
}

export function normalizeStoreSalesBacktest(raw: Record<string, unknown> | null | undefined): StoreSalesBacktest | null {
  if (!raw || (raw.status !== "VALID" && raw.status !== "INSUFFICIENT_HISTORY")) return null;
  const horizonDays = num(raw.horizonDays);
  if (horizonDays !== 7 && horizonDays !== 28) return null;
  const series = Array.isArray(raw.series)
    ? raw.series.map((entry) => {
      const row = (entry ?? {}) as Record<string, unknown>;
      return {
        date: str(row.date),
        actualNetRevenue: num(row.actualNetRevenue),
        actualUnits: num(row.actualUnits),
        predictedNetRevenueP50: num(row.predictedNetRevenueP50),
        predictedUnitsP50: num(row.predictedUnitsP50),
        leadDays: num(row.leadDays),
        cycle: num(row.cycle),
        closed: Boolean(row.closed),
      };
    }).filter((entry) => entry.date && dayNumber(entry.date) >= 0)
      .sort((left, right) => left.date.localeCompare(right.date))
    : [];
  return {
    status: raw.status,
    model: str(raw.model),
    modelVersion: str(raw.modelVersion),
    currency: str(raw.currency, "AUD"),
    timezone: str(raw.timezone, "Australia/Melbourne"),
    generatedAt: str(raw.generatedAt),
    completeThrough: str(raw.completeThrough),
    evaluatedThrough: str(raw.evaluatedThrough) || null,
    horizonDays,
    cycles: num(raw.cycles, series.length ? series[series.length - 1].cycle : 0),
    series,
    limitations: Array.isArray(raw.limitations)
      ? raw.limitations.filter((item): item is string => typeof item === "string")
      : [],
  };
}

export async function fetchStoreSalesBacktest(
  horizonDays: BacktestHorizon,
  signal?: AbortSignal,
): Promise<StoreSalesBacktest> {
  const response = await fetchOrithosApi(`/ai/forecast/store-sales/backtest?horizonDays=${horizonDays}`, { signal });
  const body = await response.json().catch(() => null) as {
    data?: Record<string, unknown>;
    message?: string;
  } | null;
  const data = body?.data ? normalizeStoreSalesBacktest(body.data) : null;
  if (!response.ok || !data) {
    throw new Error(body?.message || "The historical backtest is unavailable.");
  }
  return data;
}

/** Slices a completed-day backtest using days relative to its last completed date. */
export function sliceBacktestSeries(
  series: readonly StoreSalesBacktestPoint[],
  rangeKey: BacktestRangeKey,
  completeThrough: string,
): StoreSalesBacktestPoint[] {
  const range = BACKTEST_RANGES.find((item) => item.key === rangeKey);
  if (!range?.days || series.length === 0) return [...series];
  const end = Date.parse(`${completeThrough}T00:00:00Z`);
  if (!Number.isFinite(end)) return [...series];
  const cutoff = new Date(end - (range.days - 1) * 86_400_000).toISOString().slice(0, 10);
  return series.filter((point) => point.date >= cutoff);
}

/**
 * Cycle-total WAPE and bias over complete forecast cycles in the displayed
 * points. A leading partial cycle remains visible in the chart but is not
 * scored as a full horizon; closed days naturally contribute zero to totals.
 * "Within 10%" is the share of scored cycles within 10% of actual sales.
 */
export function summarizeBacktest(
  points: readonly StoreSalesBacktestPoint[],
  metric: BacktestMetric,
  horizonDays: number,
): BacktestSummary {
  const groups = new Map<number, { count: number; actual: number; predicted: number }>();
  for (const point of points) {
    const actual = metric === "revenue" ? point.actualNetRevenue : point.actualUnits;
    const predicted = metric === "revenue" ? point.predictedNetRevenueP50 : point.predictedUnitsP50;
    const group = groups.get(point.cycle) ?? { count: 0, actual: 0, predicted: 0 };
    group.count++;
    group.actual += actual;
    group.predicted += predicted;
    groups.set(point.cycle, group);
  }
  let actualTotal = 0;
  let absoluteError = 0;
  let signedError = 0;
  let cycles = 0;
  let completeGroups = 0;
  let within10Cycles = 0;
  for (const group of groups.values()) {
    if (group.count < horizonDays) continue;
    completeGroups++;
    if (!(group.actual > 0)) continue;
    const error = group.predicted - group.actual;
    cycles++;
    actualTotal += group.actual;
    absoluteError += Math.abs(error);
    signedError += error;
    if (Math.abs(error) <= 0.10 * group.actual) within10Cycles++;
  }
  return {
    wape: actualTotal > 0 ? absoluteError / actualTotal : null,
    bias: actualTotal > 0 ? signedError / actualTotal : null,
    within10Pct: cycles > 0 ? within10Cycles / cycles : null,
    days: points.length,
    within10Cycles,
    cycles,
    partialCycles: groups.size - completeGroups,
  };
}
