import { fetchOrithosApi } from "@/lib/orithos-api-fetch";

export type StoreSalesForecastStatus = "VALID" | "INSUFFICIENT_HISTORY";

export type StoreSalesHistoryPoint = {
  date: string;
  netRevenue: number;
  units: number;
};

export type StoreSalesForecastDay = {
  date: string;
  netRevenueP50: number;
  netRevenueP80: number;
  netRevenueP90: number;
  unitsP50: number;
  unitsP80: number;
  unitsP90: number;
  closed: boolean;
};

export type StoreSalesForecastWeek = {
  index: number;
  startDate: string;
  endDate: string;
  netRevenueP50: number;
  unitsP50: number;
};

export type StoreSalesCategoryContribution = {
  category: string;
  share: number;
  recentNetRevenue: number;
  forecastNetRevenueP50: number;
};

export type StoreSalesMetricTotal = { p50: number; p80: number; p90: number };
export type StoreSalesMetricBacktest = { wape: number | null; bias: number | null };

export type StoreSalesBacktest = {
  folds: number;
  minimumTrainingDays: number;
  firstOrigin: string | null;
  lastOrigin: string | null;
  netRevenue: StoreSalesMetricBacktest;
  units: StoreSalesMetricBacktest;
};

export type StoreSalesPeriodComparison = {
  available: boolean;
  from: string | null;
  to: string | null;
  netRevenue: number | null;
  units: number | null;
  netRevenueChangePct: number | null;
  unitsChangePct: number | null;
};

export type StoreSalesForecast = {
  status: StoreSalesForecastStatus;
  model: string;
  modelVersion: string;
  sourceVersion: string;
  currency: string;
  timezone: string;
  generatedAt: string;
  completeThrough: string;
  forecastStartDate: string;
  forecastEndDate: string;
  horizonDays: number;
  historyDaysUsed: number;
  dataQuality: "VALID" | "INCOMPLETE" | "INSUFFICIENT_HISTORY";
  confidence: "LOW" | "MEDIUM" | "HIGH";
  history: StoreSalesHistoryPoint[];
  today: { date: string; netRevenueSoFar: number; unitsSoFar: number };
  forecast: StoreSalesForecastDay[];
  weeks: StoreSalesForecastWeek[];
  categories: StoreSalesCategoryContribution[];
  totals: { netRevenue: StoreSalesMetricTotal; units: StoreSalesMetricTotal } | null;
  backtest: StoreSalesBacktest;
  comparisons: { previousPeriod: StoreSalesPeriodComparison; yearAgo: StoreSalesPeriodComparison };
  limitations: string[];
};

function num(value: unknown, fallback = 0): number {
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : fallback;
}

function nullableNum(value: unknown): number | null {
  if (value == null) return null;
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

function str(value: unknown, fallback = ""): string {
  return typeof value === "string" ? value : fallback;
}

function normalizeMetricTotal(value: unknown): StoreSalesMetricTotal {
  const row = (value ?? {}) as Record<string, unknown>;
  return { p50: num(row.p50), p80: num(row.p80), p90: num(row.p90) };
}

function normalizeBacktest(value: unknown): StoreSalesBacktest {
  const row = (value ?? {}) as Record<string, unknown>;
  const metric = (input: unknown): StoreSalesMetricBacktest => {
    const item = (input ?? {}) as Record<string, unknown>;
    return { wape: nullableNum(item.wape), bias: nullableNum(item.bias) };
  };
  return {
    folds: num(row.folds),
    minimumTrainingDays: num(row.minimumTrainingDays, 56),
    firstOrigin: typeof row.firstOrigin === "string" ? row.firstOrigin : null,
    lastOrigin: typeof row.lastOrigin === "string" ? row.lastOrigin : null,
    netRevenue: metric(row.netRevenue),
    units: metric(row.units),
  };
}

function normalizeComparison(value: unknown): StoreSalesPeriodComparison {
  const row = (value ?? {}) as Record<string, unknown>;
  return {
    available: Boolean(row.available),
    from: typeof row.from === "string" ? row.from : null,
    to: typeof row.to === "string" ? row.to : null,
    netRevenue: nullableNum(row.netRevenue),
    units: nullableNum(row.units),
    netRevenueChangePct: nullableNum(row.netRevenueChangePct),
    unitsChangePct: nullableNum(row.unitsChangePct),
  };
}

export function normalizeStoreSalesForecast(raw: Record<string, unknown>): StoreSalesForecast | null {
  if (raw.status !== "VALID" && raw.status !== "INSUFFICIENT_HISTORY") return null;
  const history = Array.isArray(raw.history)
    ? raw.history.map((entry) => {
      const row = (entry ?? {}) as Record<string, unknown>;
      return { date: str(row.date), netRevenue: num(row.netRevenue), units: num(row.units) };
    }).filter((entry) => entry.date)
    : [];
  const forecast = Array.isArray(raw.forecast)
    ? raw.forecast.map((entry) => {
      const row = (entry ?? {}) as Record<string, unknown>;
      return {
        date: str(row.date),
        netRevenueP50: num(row.netRevenueP50),
        netRevenueP80: num(row.netRevenueP80),
        netRevenueP90: num(row.netRevenueP90),
        unitsP50: num(row.unitsP50),
        unitsP80: num(row.unitsP80),
        unitsP90: num(row.unitsP90),
        closed: Boolean(row.closed),
      };
    }).filter((entry) => entry.date)
    : [];
  const weeks = Array.isArray(raw.weeks)
    ? raw.weeks.map((entry) => {
      const row = (entry ?? {}) as Record<string, unknown>;
      return {
        index: num(row.index),
        startDate: str(row.startDate),
        endDate: str(row.endDate),
        netRevenueP50: num(row.netRevenueP50),
        unitsP50: num(row.unitsP50),
      };
    })
    : [];
  const categories = Array.isArray(raw.categories)
    ? raw.categories.map((entry) => {
      const row = (entry ?? {}) as Record<string, unknown>;
      return {
        category: str(row.category, "Uncategorised"),
        share: num(row.share),
        recentNetRevenue: num(row.recentNetRevenue),
        forecastNetRevenueP50: num(row.forecastNetRevenueP50),
      };
    })
    : [];
  const todayRow = (raw.today ?? {}) as Record<string, unknown>;
  const totalsRow = raw.totals == null ? null : raw.totals as Record<string, unknown>;
  const comparisonsRow = (raw.comparisons ?? {}) as Record<string, unknown>;
  const rawConfidence = str(raw.confidence, "LOW");
  const confidence = rawConfidence === "HIGH" || rawConfidence === "MEDIUM" ? rawConfidence : "LOW";
  const rawQuality = str(raw.dataQuality, "INSUFFICIENT_HISTORY");
  const dataQuality = rawQuality === "VALID" || rawQuality === "INCOMPLETE" ? rawQuality : "INSUFFICIENT_HISTORY";
  return {
    status: raw.status,
    model: str(raw.model),
    modelVersion: str(raw.modelVersion),
    sourceVersion: str(raw.sourceVersion),
    currency: str(raw.currency, "AUD"),
    timezone: str(raw.timezone, "Australia/Melbourne"),
    generatedAt: str(raw.generatedAt),
    completeThrough: str(raw.completeThrough),
    forecastStartDate: str(raw.forecastStartDate),
    forecastEndDate: str(raw.forecastEndDate),
    horizonDays: num(raw.horizonDays),
    historyDaysUsed: num(raw.historyDaysUsed),
    dataQuality,
    confidence,
    history,
    today: {
      date: str(todayRow.date),
      netRevenueSoFar: num(todayRow.netRevenueSoFar),
      unitsSoFar: num(todayRow.unitsSoFar),
    },
    forecast,
    weeks,
    categories,
    totals: totalsRow ? {
      netRevenue: normalizeMetricTotal(totalsRow.netRevenue),
      units: normalizeMetricTotal(totalsRow.units),
    } : null,
    backtest: normalizeBacktest(raw.backtest),
    comparisons: {
      previousPeriod: normalizeComparison(comparisonsRow.previousPeriod),
      yearAgo: normalizeComparison(comparisonsRow.yearAgo),
    },
    limitations: Array.isArray(raw.limitations) ? raw.limitations.filter((item): item is string => typeof item === "string") : [],
  };
}

export async function fetchStoreSalesForecast(horizonDays: 7 | 28, signal?: AbortSignal): Promise<StoreSalesForecast> {
  const response = await fetchOrithosApi(`/ai/forecast/store-sales?horizonDays=${horizonDays}`, { signal });
  const body = await response.json().catch(() => null) as { data?: Record<string, unknown>; message?: string } | null;
  const data = body?.data ? normalizeStoreSalesForecast(body.data) : null;
  if (!response.ok || !data) {
    throw new Error(body?.message || "The store sales outlook is unavailable.");
  }
  return data;
}

export function isValidHorizon(value: unknown): value is 7 | 28 {
  return value === 7 || value === 28;
}
