/** Same-run forecast detail returned by /api/replenishment/plan?detailProductId=... */

export type ForecastHistoryPoint = {
  date: string;
  units: number;
  isComplete: boolean;
  isStockout: boolean;
  isClosed: boolean;
};

export type ForecastHistory = {
  startDate: string;
  endDate: string;
  completeThrough: string;
  timezone: string;
  stockoutDataQuality: string;
  points: ForecastHistoryPoint[];
};

export type ForecastSeriesPoint = {
  date: string;
  p50: number;
  p80: number;
  p90: number;
  isClosed: boolean;
};

export type ForecastSeries = {
  horizonDays: number;
  effectiveCoverageDays: number;
  applied: boolean;
  points: ForecastSeriesPoint[];
};

export type ForecastBasis = {
  model: string;
  confidence?: string | null;
  quality?: string | null;
  historyDays: number;
  recent28Units: number;
  previous28Units: number;
  stockoutDaysLast28: number;
  closedDaysLast28: number;
  selectionStatus?: string | null;
  selectionMetric?: string | null;
};

export type ForecastCalculation = {
  dailyDemand: number;
  coverageDays: number;
  forecastDemandUnits: number;
  reviewDays?: number;
  leadTimeDays?: number;
  leadTimeAssumed?: boolean;
  safetyBufferUnits?: number;
  targetUnits?: number;
  availableUnits?: number;
  onHand: number;
  onOrder: number;
  suggestedQuantity: number;
  caseQuantity?: number | null;
  roundedBy: string;
};

export type ForecastDetail = {
  productId: number;
  generatedAt: string;
  modelVersion?: string | null;
  status: string;
  history: ForecastHistory | null;
  forecast: ForecastSeries;
  basis: ForecastBasis;
  calculation: ForecastCalculation;
  warnings: string[];
};

const MODEL_NAMES: Record<string, string> = {
  seasonal_naive_ew_v1: "Seasonal pattern + recent demand",
  recency_weighted_mean_v1: "Recent demand average",
  two_stage_occurrence_v1: "Occurrence × average size",
  croston_sba_v1: "Croston intermittent demand",
  tsb_v1: "TSB intermittent demand",
  moving_average_7_v1: "7-day moving average",
  exponential_smoothing_v1: "Exponential smoothing",
  seasonal_naive_v1: "Seasonal naive",
  rules_v1_weighted_velocity: "Rules-based weighted demand",
};

/** Friendly labels are presentation only; the raw model id stays visible in the detail. */
export function forecastModelLabel(model: string | null | undefined): string {
  if (!model) return "Forecast model unavailable";
  return MODEL_NAMES[model] ?? model;
}

/**
 * Trailing average of observed net sales. Today (isComplete=false) is never
 * averaged in; stockout-flagged days still keep their recorded sales, because
 * the chart must not silently impute demand.
 */
export function trailingAverage(points: ForecastHistoryPoint[], window = 7): Array<number | null> {
  const result: Array<number | null> = [];
  for (let i = 0; i < points.length; i++) {
    const point = points[i];
    if (!point.isComplete || point.isClosed) { result.push(null); continue; }
    let sum = 0;
    let count = 0;
    for (let k = Math.max(0, i - window + 1); k <= i; k++) {
      const prior = points[k];
      if (!prior.isComplete || prior.isClosed) continue;
      sum += prior.units;
      count += 1;
    }
    result.push(count > 0 ? sum / count : null);
  }
  return result;
}

export function forecastWarningLabel(code: string): string | null {
  switch (code) {
    case "LEAD_TIME_MISSING": return "Supplier lead time isn't recorded — the target uses review coverage only and adds no lead-time days.";
    case "LEAD_TIME_UNCONFIRMED": return "A PO-date or legacy lead-time value exists but isn't manually confirmed. AI replenishment treats it as missing and adds no lead-time days.";
    case "FORECAST_UNAVAILABLE": return "AI forecast is unavailable for this plan — the suggestion uses the rules-based demand estimate.";
    case "RULES_FALLBACK": return "This product has no usable AI forecast — the suggestion uses the rules-based demand estimate.";
    case "STOCKOUT_ADJUSTED": return "Historical stockout days were treated as under-recorded demand, not as zero demand.";
    case "LOW_CONFIDENCE": return "Low forecast confidence — treat this as a guide and check the shelf before ordering.";
    default: return null;
  }
}
