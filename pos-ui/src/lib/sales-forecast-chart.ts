export type ForecastLinkPoint = {
  date: string;
  x: number;
  y: number;
};

export type ForecastChartMetric = "revenue" | "units";

export function dayNumber(date: string) {
  return Math.round(Date.parse(`${date}T00:00:00Z`) / 86_400_000);
}

function parse(date: string) {
  return new Date(`${date}T00:00:00Z`);
}

export function shortDate(date: string) {
  return new Intl.DateTimeFormat("en-AU", { timeZone: "UTC", day: "numeric", month: "short" }).format(parse(date));
}

export function longDate(date: string) {
  return new Intl.DateTimeFormat("en-AU", {
    timeZone: "UTC", weekday: "short", day: "numeric", month: "short", year: "numeric",
  }).format(parse(date));
}

export function formatMetric(value: number, metric: ForecastChartMetric, currency: string, compact = false) {
  if (metric === "revenue") {
    return new Intl.NumberFormat("en-AU", {
      style: "currency", currency, notation: compact ? "compact" : "standard",
      maximumFractionDigits: compact ? 1 : 0, minimumFractionDigits: 0,
    }).format(value);
  }
  return `${new Intl.NumberFormat("en-AU", {
    notation: compact ? "compact" : "standard", maximumFractionDigits: compact ? 1 : 0,
  }).format(value)}${compact ? "" : " units"}`;
}

export function linePath(points: Array<{ x: number; y: number }>) {
  if (points.length === 0) return "";
  return points.map((point, index) => `${index === 0 ? "M" : "L"}${point.x.toFixed(2)},${point.y.toFixed(2)}`).join(" ");
}

export function clamped(value: number, minimum: number, maximum: number) {
  return Math.min(maximum, Math.max(minimum, value));
}

/**
 * Joins a P50 forecast line to the last actual observation so the chart reads as
 * one continuous path. The returned anchor is shared geometry only: callers
 * should keep it out of forecast markers, tooltips, and click targets.
 */
export function joinForecastToActual<T extends ForecastLinkPoint>(
  lastActual: T | undefined,
  forecastPoints: readonly T[],
): T[] {
  if (forecastPoints.length === 0) return [];
  if (!lastActual || lastActual.date >= forecastPoints[0].date) return [...forecastPoints];
  return [lastActual, ...forecastPoints];
}

/**
 * Picks a readable P50/P90 axis and evenly divisible tick values. Using the
 * step to build the ticks avoids awkward quarter-step labels such as
 * 0, 375, 750, 1.1K, 1.5K when the chart is switched to units.
 */
export function niceChartAxis(rawMax: number): { max: number; ticks: number[] } {
  if (!(rawMax > 0)) return { max: 1, ticks: [0, 0.25, 0.5, 0.75, 1] };
  const padded = rawMax * 1.08;
  const magnitude = 10 ** Math.floor(Math.log10(padded / 4));
  const step = [1, 2, 2.5, 5, 10].find((candidate) => candidate * magnitude * 4 >= padded)! * magnitude;
  const intervals = Math.max(1, Math.ceil(padded / step));
  return {
    max: step * intervals,
    ticks: Array.from({ length: intervals + 1 }, (_, index) => Number((step * index).toPrecision(12))),
  };
}
