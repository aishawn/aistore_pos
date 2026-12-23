"use client";

import {
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  type FocusEvent,
  type KeyboardEvent,
  type PointerEvent,
} from "react";
import { AlertCircle, ChevronDown, RefreshCw, ShieldCheck } from "lucide-react";
import type { StoreSalesForecast } from "@/lib/store-sales-forecast";
import {
  BACKTEST_RANGES,
  fetchStoreSalesBacktest,
  sliceBacktestSeries,
  summarizeBacktest,
  type BacktestHorizon,
  type BacktestMetric,
  type BacktestRangeKey,
  type StoreSalesBacktest,
  type StoreSalesBacktestPoint,
} from "@/lib/store-sales-backtest";
import {
  clamped,
  dayNumber,
  formatMetric,
  linePath,
  longDate,
  niceChartAxis,
  shortDate,
} from "@/lib/sales-forecast-chart";
import { cn } from "@/lib/utils";

const WIDTH = 1040;
const HEIGHT = 380;
const MARGIN = { top: 30, right: 28, bottom: 48, left: 68 };
const PLOT_W = WIDTH - MARGIN.left - MARGIN.right;
const PLOT_H = HEIGHT - MARGIN.top - MARGIN.bottom;
const TOOLTIP_WIDTH = 256;
const TOOLTIP_HEIGHT = 122;

type PlottedPoint = StoreSalesBacktestPoint & {
  key: string;
  actual: number;
  predicted: number;
  x: number;
  yActual: number;
  yPredicted: number;
};

function shareText(value: number | null, digits = 1) {
  if (value == null) return "—";
  return `${(value * 100).toFixed(digits)}%`;
}

function signedPercentText(value: number | null) {
  if (value == null) return "—";
  const percent = value * 100;
  return `${percent > 0 ? "+" : percent < 0 ? "−" : ""}${Math.abs(percent).toFixed(1)}%`;
}

function signedMetricText(delta: number, metric: BacktestMetric, currency: string) {
  const formatted = formatMetric(Math.abs(delta), metric, currency);
  return `${delta > 0 ? "+" : delta < 0 ? "−" : ""}${formatted}`;
}

function selectClass(className?: string) {
  return cn(
    "h-10 min-w-[8.5rem] appearance-none rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] pl-3 pr-8 text-xs font-semibold text-[var(--oh-text)] transition-colors hover:border-[var(--forecast-accent)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--forecast-accent)] disabled:cursor-wait disabled:opacity-60",
    className,
  );
}

export function SalesForecastBacktest({ data, metric }: {
  data: StoreSalesForecast;
  metric: BacktestMetric;
}) {
  const defaultHorizon: BacktestHorizon = data.horizonDays === 28 ? 28 : 7;
  const [horizon, setHorizon] = useState<BacktestHorizon>(defaultHorizon);
  const [range, setRange] = useState<BacktestRangeKey>("12m");
  const [result, setResult] = useState<StoreSalesBacktest | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [retryKey, setRetryKey] = useState(0);
  const cacheRef = useRef<Partial<Record<BacktestHorizon, StoreSalesBacktest>>>({});
  const [hovered, setHovered] = useState<string | null>(null);
  const [focused, setFocused] = useState<string | null>(null);
  const [plotWidth, setPlotWidth] = useState(0);
  const plotRef = useRef<HTMLDivElement>(null);
  const baseId = useId().replace(/:/g, "");
  const helpId = `${baseId}-help`;
  const gradientId = `${baseId}-actual-area`;

  useEffect(() => {
    const controller = new AbortController();
    const cached = cacheRef.current[horizon];
    if (cached) {
      setResult(cached);
      setLoading(false);
      setError(null);
      return () => controller.abort();
    }
    setResult(null);
    setLoading(true);
    setError(null);
    setHovered(null);
    setFocused(null);
    void fetchStoreSalesBacktest(horizon, controller.signal)
      .then((next) => {
        if (controller.signal.aborted) return;
        cacheRef.current[horizon] = next;
        setResult(next);
      })
      .catch((cause) => {
        if (controller.signal.aborted) return;
        setError(cause instanceof Error ? cause.message : "The historical backtest is unavailable.");
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [horizon, retryKey]);

  const activeResult = result?.horizonDays === horizon ? result : null;
  const isPending = loading || (!activeResult && !error);
  const currency = activeResult?.currency ?? data.currency;
  const evaluatedThrough = activeResult?.evaluatedThrough ?? activeResult?.completeThrough ?? data.completeThrough;
  const series = useMemo(
    () => activeResult ? sliceBacktestSeries(activeResult.series, range, evaluatedThrough) : [],
    [activeResult, range, evaluatedThrough],
  );
  const summary = useMemo(() => summarizeBacktest(series, metric, horizon), [series, metric, horizon]);

  const plot = useMemo(() => {
    if (series.length === 0) return null;
    const rawPoints = series.map((point) => ({
      ...point,
      actual: metric === "revenue" ? point.actualNetRevenue : point.actualUnits,
      predicted: metric === "revenue" ? point.predictedNetRevenueP50 : point.predictedUnitsP50,
    }));
    const firstDay = dayNumber(rawPoints[0].date);
    const lastDay = dayNumber(rawPoints[rawPoints.length - 1].date);
    const span = Math.max(1, lastDay - firstDay);
    const rawMax = Math.max(...rawPoints.flatMap((point) => [point.actual, point.predicted]), 1);
    const axis = niceChartAxis(rawMax);
    const maxValue = axis.max;
    const x = (date: string) => MARGIN.left + ((dayNumber(date) - firstDay) / span) * PLOT_W;
    const y = (value: number) => MARGIN.top + PLOT_H - (Math.max(0, value) / maxValue) * PLOT_H;
    const points: PlottedPoint[] = rawPoints.map((point) => ({
      ...point,
      key: `b:${point.date}`,
      x: x(point.date),
      yActual: y(point.actual),
      yPredicted: y(point.predicted),
    }));
    const actualPath = linePath(points.map((point) => ({ x: point.x, y: point.yActual })));
    const predictedPath = linePath(points.map((point) => ({ x: point.x, y: point.yPredicted })));
    const actualArea = points.length > 0
      ? `${actualPath} L${points[points.length - 1].x.toFixed(2)},${y(0).toFixed(2)} L${points[0].x.toFixed(2)},${y(0).toFixed(2)} Z`
      : "";
    const tickCount = 6;
    const xTickDates: string[] = [];
    for (let index = 0; index < tickCount; index++) {
      const day = firstDay + Math.round((span * index) / (tickCount - 1));
      xTickDates.push(new Date(day * 86_400_000).toISOString().slice(0, 10));
    }
    return { points, actualPath, predictedPath, actualArea, x, y, maxValue, ticks: axis.ticks, xTickDates };
  }, [series, metric]);

  useEffect(() => {
    const node = plotRef.current;
    if (!node) return;
    const updateWidth = () => setPlotWidth(node.clientWidth);
    updateWidth();
    const observer = new ResizeObserver(updateWidth);
    observer.observe(node);
    return () => observer.disconnect();
  }, [plot]);

  const activeKey = hovered ?? focused;
  const activePoint = plot?.points.find((point) => point.key === activeKey) ?? null;
  const keyboardPoint = focused ? plot?.points.find((point) => point.key === focused) ?? null : null;

  const chooseHorizon = (next: BacktestHorizon) => {
    if (next === horizon) return;
    const cached = cacheRef.current[next];
    setHorizon(next);
    setRetryKey(0);
    setHovered(null);
    setFocused(null);
    if (cached) {
      setResult(cached);
      setLoading(false);
      setError(null);
    } else {
      setResult(null);
      setError(null);
      setLoading(true);
    }
  };

  const retry = () => {
    delete cacheRef.current[horizon];
    setRetryKey((value) => value + 1);
  };

  const comparison = (point: StoreSalesBacktestPoint) => {
    const actual = metric === "revenue" ? point.actualNetRevenue : point.actualUnits;
    const predicted = metric === "revenue" ? point.predictedNetRevenueP50 : point.predictedUnitsP50;
    const difference = predicted - actual;
    const percentage = actual > 0 ? difference / actual : null;
    const direction = Math.abs(difference) < 0.005 ? "In line with actual" : difference > 0 ? "Over-forecast" : "Under-forecast";
    return { actual, predicted, difference, percentage, direction };
  };

  const describePoint = (point: StoreSalesBacktestPoint) => {
    const value = comparison(point);
    const percentage = value.percentage == null ? "" : `, ${signedPercentText(value.percentage)}`;
    return `${longDate(point.date)}: Actual ${formatMetric(value.actual, metric, currency)}; AI backtest P50 ${formatMetric(value.predicted, metric, currency)}. ${value.direction} ${signedMetricText(value.difference, metric, currency)}${percentage}. Lead ${point.leadDays} of ${horizon} days.`;
  };

  const nearestPoint = (event: PointerEvent<SVGSVGElement>) => {
    if (!plot) return null;
    const bounds = event.currentTarget.getBoundingClientRect();
    if (bounds.width <= 0) return null;
    const viewX = ((event.clientX - bounds.left) / bounds.width) * WIDTH;
    let nearest = plot.points[0];
    for (const point of plot.points) {
      if (Math.abs(point.x - viewX) < Math.abs(nearest.x - viewX)) nearest = point;
    }
    return nearest;
  };
  const onPointerMove = (event: PointerEvent<SVGSVGElement>) => {
    if (event.pointerType === "touch") return;
    const nearest = nearestPoint(event);
    if (nearest) setHovered(nearest.key);
  };
  const onPointerDown = (event: PointerEvent<SVGSVGElement>) => {
    const nearest = nearestPoint(event);
    if (nearest) {
      setHovered(nearest.key);
      setFocused(nearest.key);
    }
  };
  const onChartFocus = (event: FocusEvent<SVGSVGElement>) => {
    if (focused || !event.currentTarget.matches(":focus-visible") || !plot) return;
    setFocused(plot.points[plot.points.length - 1].key);
  };
  const onChartKeyDown = (event: KeyboardEvent<SVGSVGElement>) => {
    if (!plot) return;
    if (event.key === "Escape") {
      setFocused(null);
      setHovered(null);
      return;
    }
    if (["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) {
      event.preventDefault();
      const currentIndex = plot.points.findIndex((point) => point.key === activeKey);
      let nextIndex = currentIndex;
      if (event.key === "Home") nextIndex = 0;
      else if (event.key === "End") nextIndex = plot.points.length - 1;
      else if (currentIndex < 0) nextIndex = event.key === "ArrowRight" ? 0 : plot.points.length - 1;
      else nextIndex = clamped(currentIndex + (event.key === "ArrowRight" ? 1 : -1), 0, plot.points.length - 1);
      setHovered(null);
      setFocused(plot.points[nextIndex].key);
    }
  };

  const tooltipPosition = (() => {
    if (!activePoint || plotWidth <= 0) return null;
    const chartHeight = (plotWidth * HEIGHT) / WIDTH;
    const pointX = (activePoint.x / WIDTH) * plotWidth;
    const highY = Math.min(activePoint.yActual, activePoint.yPredicted) / WIDTH * plotWidth;
    const lowY = Math.max(activePoint.yActual, activePoint.yPredicted) / WIDTH * plotWidth;
    const left = clamped(pointX - TOOLTIP_WIDTH / 2, 12, Math.max(12, plotWidth - TOOLTIP_WIDTH - 12));
    const above = highY - TOOLTIP_HEIGHT - 12;
    const below = lowY + 14;
    const top = clamped(above >= 8 ? above : below, 8, Math.max(8, chartHeight - TOOLTIP_HEIGHT - 8));
    return { left, top };
  })();

  const wapeText = shareText(summary.wape);
  const biasText = signedPercentText(summary.bias);
  const withinText = summary.within10Pct == null ? "—" : `${Math.round(summary.within10Pct * 100)}%`;
  const firstDate = series[0]?.date ?? "";
  const lastDate = series[series.length - 1]?.date ?? "";
  const coverageText = series.length > 0
    ? firstDate.slice(0, 4) === lastDate.slice(0, 4)
      ? `${shortDate(firstDate)} – ${shortDate(lastDate)} ${lastDate.slice(0, 4)}`
      : `${shortDate(firstDate)} ${firstDate.slice(0, 4)} – ${shortDate(lastDate)} ${lastDate.slice(0, 4)}`
    : "";
  const pendingDays = activeResult?.evaluatedThrough
    ? Math.max(0, dayNumber(activeResult.completeThrough) - dayNumber(activeResult.evaluatedThrough))
    : 0;
  const pendingNote = pendingDays > 0
    ? `${pendingDays === 1 ? "One completed day is" : `The latest ${pendingDays} completed days are`} outside a finished cycle and not scored yet.`
    : "";
  const ariaSummary = activeResult && series.length > 0
    ? `Actual versus AI backtest median ${metric === "revenue" ? `net sales in ${currency}` : "units"} from ${shortDate(firstDate)} ${firstDate.slice(0, 4)} to ${shortDate(lastDate)} ${lastDate.slice(0, 4)}. Cycle WAPE ${wapeText}, bias ${biasText}, within plus or minus ten percent ${withinText} of complete cycles. Use the left and right arrow keys to inspect daily values.`
    : "Historical backtest is not available for this period.";

  const modelLabel = activeResult?.modelVersion || "store-weekly-4";
  const modelTitle = activeResult ? `${activeResult.model} · ${activeResult.modelVersion}` : "Current best store forecast model";

  return (
    <>
      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 px-4 pb-3 md:px-6">
        <div role="group" aria-label="Backtest settings" className="flex flex-wrap items-center gap-x-4 gap-y-2">
          <label className="inline-flex items-center gap-2 text-xs font-medium text-[var(--oh-muted)]">
            History
            <span className="relative">
              <select
                aria-label="Backtest history range"
                value={range}
                onChange={(event) => {
                  setHovered(null);
                  setFocused(null);
                  setRange(event.target.value as BacktestRangeKey);
                }}
                className={selectClass()}
              >
                {BACKTEST_RANGES.map((option) => (
                  <option key={option.key} value={option.key}>{option.label}</option>
                ))}
              </select>
              <ChevronDown size={14} aria-hidden="true" className="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 text-[var(--oh-muted)]" />
            </span>
          </label>
          <label className="inline-flex items-center gap-2 text-xs font-medium text-[var(--oh-muted)]">
            Cycle
            <span className="relative">
              <select
                aria-label="Backtest forecast cycle"
                value={horizon}
                onChange={(event) => chooseHorizon(Number(event.target.value) === 28 ? 28 : 7)}
                className={selectClass("min-w-[7.25rem]")}
              >
                <option value={7}>7 days</option>
                <option value={28}>28 days</option>
              </select>
              <ChevronDown size={14} aria-hidden="true" className="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 text-[var(--oh-muted)]" />
            </span>
          </label>
        </div>
        <span
          title={modelTitle}
          className="inline-flex items-center gap-1.5 rounded-full border border-[var(--oh-border)] bg-[var(--oh-surface)] px-2.5 py-1 text-[11px] font-semibold text-[var(--oh-muted)]"
        >
          <ShieldCheck size={13} aria-hidden="true" className="text-[var(--forecast-accent)]" />
          Current best · {modelLabel}
        </span>
      </div>

      <div className="flex flex-wrap items-center gap-x-5 gap-y-2 px-4 pb-3 text-xs font-medium text-[var(--oh-muted)] md:px-6">
        <span className="inline-flex items-center gap-2">
          <svg width="28" height="12" viewBox="0 0 28 12" aria-hidden="true" className="overflow-visible">
            <path d="M2 6H22" fill="none" stroke="var(--oh-text)" strokeWidth="2.2" strokeLinecap="round" />
            <circle cx="22" cy="6" r="3" fill="var(--oh-text)" />
          </svg>
          Actual
        </span>
        <span className="inline-flex items-center gap-2">
          <svg width="28" height="12" viewBox="0 0 28 12" aria-hidden="true" className="overflow-visible">
            <path d="M2 6H22" fill="none" stroke="var(--forecast-accent)" strokeWidth="2.2" strokeDasharray="5 4" strokeLinecap="round" />
            <circle cx="22" cy="6" r="3" fill="var(--oh-surface-elevated)" stroke="var(--forecast-accent)" strokeWidth="1.8" />
          </svg>
          AI backtest P50
        </span>
        <span className="hidden items-center gap-1.5 text-[11px] font-normal sm:inline-flex">
          <ShieldCheck size={12} aria-hidden="true" /> Strictly walk-forward
        </span>
        <span className="inline-flex items-center gap-1 text-[11px] font-medium md:hidden">
          Swipe sideways to compare <span aria-hidden="true">→</span>
        </span>
      </div>

      {isPending && (
        <div aria-busy="true" aria-label="Loading historical backtest" className="px-4 pb-4 md:px-6">
          <div className="h-[290px] animate-pulse rounded-xl bg-[var(--oh-surface)] motion-reduce:animate-none md:h-[360px]" />
          <span className="sr-only" role="status">Loading the walk-forward backtest history.</span>
        </div>
      )}

      {!isPending && error && (
        <div role="alert" className="mx-4 mb-4 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-red-200 bg-red-50 px-4 py-3.5 text-sm text-red-900 md:mx-6">
          <span className="inline-flex items-start gap-2"><AlertCircle size={17} className="mt-0.5 shrink-0" aria-hidden="true" /> {error}</span>
          <button type="button" onClick={retry} className="inline-flex min-h-9 items-center gap-1.5 rounded-lg border border-red-300 bg-white px-3 text-xs font-semibold hover:bg-red-100 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-red-700">
            <RefreshCw size={13} aria-hidden="true" /> Try again
          </button>
        </div>
      )}

      {!isPending && !error && activeResult?.status === "INSUFFICIENT_HISTORY" && (
        <div className="mx-4 mb-4 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface)] px-5 py-12 text-center md:mx-6">
          <p className="text-sm font-semibold text-[var(--oh-text)]">Not enough completed history for a walk-forward backtest yet</p>
          <p className="mx-auto mt-1.5 max-w-lg text-xs leading-5 text-[var(--oh-muted)]">
            A full year of completed sales is needed before a {horizon}-day cycle can be scored. We hide the curve rather than train it on too little evidence.
          </p>
        </div>
      )}

      {!isPending && !error && activeResult?.status === "VALID" && plot && (
        <>
          <div className="relative px-2 pb-1 md:px-4">
            <div className="overflow-x-auto overflow-y-hidden">
              <div ref={plotRef} className="relative min-w-[720px]">
                <svg
                  viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
                  className="block h-auto w-full touch-auto select-none rounded-xl focus-visible:outline-2 focus-visible:outline-offset-[-4px] focus-visible:outline-[var(--forecast-accent)]"
                  role="img"
                  tabIndex={0}
                  aria-label={ariaSummary}
                  aria-describedby={helpId}
                  onPointerMove={onPointerMove}
                  onPointerDown={onPointerDown}
                  onPointerLeave={() => setHovered(null)}
                  onFocus={onChartFocus}
                  onBlur={() => setFocused(null)}
                  onKeyDown={onChartKeyDown}
                >
                  <defs>
                    <linearGradient id={gradientId} x1="0" y1="0" x2="0" y2="1">
                      <stop offset="0%" stopColor="var(--oh-text)" stopOpacity="0.1" />
                      <stop offset="100%" stopColor="var(--oh-text)" stopOpacity="0.008" />
                    </linearGradient>
                  </defs>

                  {plot.ticks.map((tick) => (
                    <g key={tick}>
                      <line
                        x1={MARGIN.left}
                        x2={WIDTH - MARGIN.right}
                        y1={plot.y(tick)}
                        y2={plot.y(tick)}
                        stroke="var(--oh-border)"
                        strokeWidth="1"
                        strokeDasharray={tick === 0 ? undefined : "2 6"}
                      />
                      <text x={MARGIN.left - 12} y={plot.y(tick) + 4} textAnchor="end" fontSize="11.5" fontWeight="500" fill="var(--oh-muted)">
                        {formatMetric(tick, metric, currency, true)}
                      </text>
                    </g>
                  ))}

                  {plot.xTickDates.map((date, index) => (
                    <text
                      key={date}
                      x={plot.x(date)}
                      y={HEIGHT - 15}
                      textAnchor={index === 0 ? "start" : index === plot.xTickDates.length - 1 ? "end" : "middle"}
                      fontSize="11.5"
                      fontWeight="500"
                      fill="var(--oh-muted)"
                    >
                      {plot.xTickDates[0].slice(0, 4) !== plot.xTickDates[plot.xTickDates.length - 1].slice(0, 4)
                        && (index === 0 || index === plot.xTickDates.length - 1)
                        ? `${shortDate(date)} '${date.slice(2, 4)}`
                        : shortDate(date)}
                    </text>
                  ))}

                  <path d={plot.actualArea} fill={`url(#${gradientId})`} />
                  <path d={plot.actualPath} fill="none" stroke="var(--oh-text)" strokeWidth="2.3" strokeLinejoin="round" strokeLinecap="round" />
                  <path
                    d={plot.predictedPath}
                    fill="none"
                    stroke="var(--forecast-accent)"
                    strokeWidth="2.4"
                    strokeDasharray="7 5"
                    strokeLinejoin="round"
                    strokeLinecap="round"
                  />

                  {plot.points.length > 0 && (
                    <g>
                      <circle
                        cx={plot.points[plot.points.length - 1].x}
                        cy={plot.points[plot.points.length - 1].yActual}
                        r="4.2"
                        fill="var(--oh-text)"
                        stroke="var(--oh-surface-elevated)"
                        strokeWidth="2.2"
                      />
                      <circle
                        cx={plot.points[plot.points.length - 1].x}
                        cy={plot.points[plot.points.length - 1].yPredicted}
                        r="3.7"
                        fill="var(--oh-surface-elevated)"
                        stroke="var(--forecast-accent)"
                        strokeWidth="2"
                      />
                    </g>
                  )}

                  {activePoint && (
                    <g pointerEvents="none">
                      <line
                        x1={activePoint.x}
                        x2={activePoint.x}
                        y1={MARGIN.top}
                        y2={MARGIN.top + PLOT_H}
                        stroke="var(--oh-text)"
                        strokeOpacity="0.24"
                        strokeDasharray="3 5"
                      />
                      <line
                        x1={activePoint.x}
                        x2={activePoint.x}
                        y1={activePoint.yActual}
                        y2={activePoint.yPredicted}
                        stroke="var(--forecast-accent)"
                        strokeOpacity="0.55"
                        strokeWidth="2"
                        strokeDasharray="3 3"
                      />
                      <circle cx={activePoint.x} cy={activePoint.yActual} r="4.6" fill="var(--oh-text)" stroke="var(--oh-surface-elevated)" strokeWidth="2.2" />
                      <circle cx={activePoint.x} cy={activePoint.yPredicted} r="4.6" fill="var(--forecast-accent)" stroke="var(--oh-surface-elevated)" strokeWidth="2.2" />
                    </g>
                  )}
                </svg>

                {activePoint && tooltipPosition && (() => {
                  const value = comparison(activePoint);
                  const percent = value.percentage == null ? null : signedPercentText(value.percentage);
                  return (
                    <div
                      aria-hidden="true"
                      className="pointer-events-none absolute z-10 w-64 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3 shadow-[0_16px_40px_-16px_rgba(15,23,42,0.3)]"
                      style={{ left: `${tooltipPosition.left}px`, top: `${tooltipPosition.top}px` }}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <p className="text-sm font-semibold leading-5 text-[var(--oh-text)]">{longDate(activePoint.date)}</p>
                        <span className="inline-flex shrink-0 items-center gap-1 text-[10px] font-semibold uppercase leading-4 tracking-[0.08em] text-[var(--forecast-accent)]">
                          <span aria-hidden="true" className="size-1.5 rounded-full bg-[var(--forecast-accent)]" />
                          Lead {activePoint.leadDays}/{horizon}
                        </span>
                      </div>
                      <dl className="mt-2 space-y-1">
                        <div className="flex items-baseline justify-between gap-3">
                          <dt className="text-[11px] leading-4 text-[var(--oh-muted)]">Actual</dt>
                          <dd className="text-[13px] font-semibold leading-5 tabular-nums text-[var(--oh-text)]">
                            {formatMetric(value.actual, metric, currency)}
                          </dd>
                        </div>
                        <div className="flex items-baseline justify-between gap-3">
                          <dt className="text-[11px] leading-4 text-[var(--forecast-accent)]">AI backtest P50</dt>
                          <dd className="text-[13px] font-semibold leading-5 tabular-nums text-[var(--oh-text)]">
                            {formatMetric(value.predicted, metric, currency)}
                          </dd>
                        </div>
                      </dl>
                      <p className="mt-2 flex items-baseline justify-between gap-3 border-t border-[var(--oh-border)] pt-2 text-[11px] leading-4">
                        <span className="text-[var(--oh-muted)]">{value.direction}</span>
                        <span className="font-semibold tabular-nums text-[var(--oh-text)]">
                          {signedMetricText(value.difference, metric, currency)}{percent ? ` · ${percent}` : ""}
                        </span>
                      </p>
                    </div>
                  );
                })()}

                <p className="sr-only" role="status" aria-live="polite">
                  {keyboardPoint ? describePoint(keyboardPoint) : ""}
                </p>
              </div>
            </div>
          </div>

          <div className="mx-4 mb-3 mt-1 grid grid-cols-3 divide-x divide-[var(--oh-border)] overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface)] md:mx-6">
            <div className="px-3 py-3 md:px-4">
              <p className="text-[10px] font-semibold uppercase tracking-[0.08em] text-[var(--oh-muted)] md:text-[11px]">Cycle WAPE</p>
              <p className="mt-1 text-lg font-semibold tabular-nums text-[var(--oh-text)]">{wapeText}</p>
              <p className="mt-0.5 text-[10px] leading-4 text-[var(--oh-muted)]">Lower is better</p>
            </div>
            <div className="px-3 py-3 md:px-4">
              <p className="text-[10px] font-semibold uppercase tracking-[0.08em] text-[var(--oh-muted)] md:text-[11px]">Bias</p>
              <p className="mt-1 text-lg font-semibold tabular-nums text-[var(--oh-text)]">{biasText}</p>
              <p className="mt-0.5 text-[10px] leading-4 text-[var(--oh-muted)]">+ means over-forecast</p>
            </div>
            <div className="px-3 py-3 md:px-4">
              <p className="text-[10px] font-semibold uppercase tracking-[0.08em] text-[var(--oh-muted)] md:text-[11px]">Within ±10%</p>
              <p className="mt-1 text-lg font-semibold tabular-nums text-[var(--oh-text)]">{withinText}</p>
              <p className="mt-0.5 text-[10px] leading-4 text-[var(--oh-muted)]">{summary.within10Cycles} of {summary.cycles} cycles</p>
            </div>
          </div>

          <footer className="px-4 pb-4 md:px-6 md:pb-5">
            <div className="rounded-xl bg-[var(--oh-surface)] px-4 py-3.5 md:px-5">
              <p className="text-xs leading-5 text-[var(--oh-muted)]">
                <span className="font-semibold text-[var(--oh-text)]">{coverageText}</span>
                {" · "}{summary.days} completed days · {summary.cycles} complete {horizon}-day cycles scored. Every cycle is refitted and predicted only from completed sales before its first day.{" "}
                {summary.partialCycles > 0 ? "A leading partial cycle is shown but not scored." : ""}{pendingNote ? ` ${pendingNote}` : ""}
              </p>
              <p id={helpId} className="mt-1 text-[11px] leading-4 text-[var(--oh-muted)]">
                Hover, tap or focus the chart to compare actual and backtest values, then use{" "}
                <kbd className="inline-flex h-4 min-w-4 items-center justify-center rounded border border-[var(--oh-border-strong)] bg-[var(--oh-surface-elevated)] px-1 font-sans text-[10px] font-semibold leading-none text-[var(--oh-text)]">←</kbd>{" "}
                <kbd className="inline-flex h-4 min-w-4 items-center justify-center rounded border border-[var(--oh-border-strong)] bg-[var(--oh-surface-elevated)] px-1 font-sans text-[10px] font-semibold leading-none text-[var(--oh-text)]">→</kbd>{" "}
                to move between days. Cycle WAPE = Σ|cycle forecast total − cycle actual total| ÷ Σ cycle actual total over complete cycles in view. Positive Bias means over-forecast. Retrospective results are not archived forecasts or a guarantee.
              </p>
            </div>
          </footer>
        </>
      )}
    </>
  );
}
