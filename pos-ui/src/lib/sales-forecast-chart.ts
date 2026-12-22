export type ForecastLinkPoint = {
  date: string;
  x: number;
  y: number;
};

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
