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
import { AlertCircle, ChevronDown, Info, RefreshCw } from "lucide-react";
import type { StoreSalesForecast } from "@/lib/store-sales-forecast";
import {
  BACKTEST_RANGES,
  aggregateBacktestCycles,
  fetchStoreSalesBacktest,
  niceErrorLimit,
  sliceBacktestSeries,
  summarizeBacktest,
  type BacktestHorizon,
  type BacktestMetric,
  type BacktestRangeKey,
  type StoreSalesBacktest,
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
const HEIGHT = 368;
const MARGIN = { top: 26, right: 28, left: 68 };
const PLOT_W = WIDTH - MARGIN.left - MARGIN.right;
const MAIN_H = 220;
const MAIN_BOTTOM = MARGIN.top + MAIN_H;
const ERROR_TOP = 268;
const ERROR_H = 48;
const ERROR_ZERO = ERROR_TOP + ERROR_H / 2;
const ERROR_PAD = 4;
const TOOLTIP_WIDTH = 256;
const TOOLTIP_HEIGHT = 132;

type BacktestDetail = "cycles" | "daily";

type PlottedPoint = {
  key: string;
  kind: "cycle" | "daily";
  cycle: number;
  date: string;
  fromDate: string;
  toDate: string;
  days: number;
  leadDays: number | null;
  actual: number;
  predicted: number;
  x: number;
  yActual: number;
  yPredicted: number;
};

type ErrorBar = {
  cycle: number;
  x: number;
  top: number;
  height: number;
  percentage: number;
  outside: boolean;
};

function shareText(value: number | null, digits = 1) {
  if (value == null) return "—";
  return `${(value * 100).toFixed(digits)}%`;
}

function signedPercentText(value: number | null) {
  if (value == null) return "—";
  const rounded = Math.round(value * 1000) / 10;
  return `${rounded > 0 ? "+" : rounded < 0 ? "−" : ""}${Math.abs(rounded).toFixed(1)}%`;
}

function signedMetricText(delta: number, metric: BacktestMetric, currency: string) {
  const formatted = formatMetric(Math.abs(delta), metric, currency);
  return `${delta > 0 ? "+" : delta < 0 ? "−" : ""}${formatted}`;
}

function rangeLabel(from: string, to: string) {
  if (from === to) return `${shortDate(from)} ${to.slice(0, 4)}`;
  const fromYear = from.slice(0, 4);
  const toYear = to.slice(0, 4);
  if (fromYear !== toYear) return `${shortDate(from)} ${fromYear} – ${shortDate(to)} ${toYear}`;
  if (from.slice(5, 7) === to.slice(5, 7)) return `${Number(from.slice(8, 10))}–${shortDate(to)} ${toYear}`;
  return `${shortDate(from)} – ${shortDate(to)} ${toYear}`;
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
  const [detail, setDetail] = useState<BacktestDetail>("cycles");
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
  const cycles = useMemo(() => aggregateBacktestCycles(series, horizon), [series, horizon]);
  const completeCycles = useMemo(() => cycles.filter((cycle) => cycle.complete), [cycles]);
  const summary = useMemo(() => summarizeBacktest(series, metric, horizon), [series, metric, horizon]);

  const plot = useMemo(() => {
    if (series.length === 0 || (detail === "cycles" && completeCycles.length === 0)) return null;
    const rawCycles = completeCycles.map((cycle) => ({
      actual: metric === "revenue" ? cycle.actualNetRevenue : cycle.actualUnits,
      predicted: metric === "revenue" ? cycle.predictedNetRevenueP50 : cycle.predictedUnitsP50,
      cycle: cycle.cycle,
      to: cycle.to,
    }));
    const rawPoints = detail === "cycles"
      ? completeCycles.map((cycle) => ({
        kind: "cycle" as const,
        key: `c:${cycle.cycle}`,
        cycle: cycle.cycle,
        date: cycle.to,
        fromDate: cycle.from,
        toDate: cycle.to,
        days: cycle.days,
        leadDays: null,
        actual: metric === "revenue" ? cycle.actualNetRevenue : cycle.actualUnits,
        predicted: metric === "revenue" ? cycle.predictedNetRevenueP50 : cycle.predictedUnitsP50,
      }))
      : series.map((point) => ({
        kind: "daily" as const,
        key: `d:${point.date}`,
        cycle: point.cycle,
        date: point.date,
        fromDate: point.date,
        toDate: point.date,
        days: 1,
        leadDays: point.leadDays,
        actual: metric === "revenue" ? point.actualNetRevenue : point.actualUnits,
        predicted: metric === "revenue" ? point.predictedNetRevenueP50 : point.predictedUnitsP50,
      }));
    const firstDay = detail === "cycles"
      ? dayNumber(completeCycles[0].to)
      : dayNumber(series[0].date);
    const lastDay = detail === "cycles"
      ? dayNumber(completeCycles[completeCycles.length - 1].to)
      : dayNumber(series[series.length - 1].date);
    const span = Math.max(1, lastDay - firstDay);
    const rawMax = Math.max(...rawPoints.flatMap((point) => [point.actual, point.predicted]), 1);
    const axis = niceChartAxis(rawMax);
    const maxValue = axis.max;
    const x = (date: string) => MARGIN.left + ((dayNumber(date) - firstDay) / span) * PLOT_W;
    const y = (value: number) => MAIN_BOTTOM - (Math.max(0, value) / maxValue) * MAIN_H;
    const points: PlottedPoint[] = rawPoints.map((point) => ({
      ...point,
      x: x(point.date),
      yActual: y(point.actual),
      yPredicted: y(point.predicted),
    }));
    const actualPath = linePath(points.map((point) => ({ x: point.x, y: point.yActual })));
    const predictedPath = linePath(points.map((point) => ({ x: point.x, y: point.yPredicted })));
    const actualArea = points.length > 0
      ? `${actualPath} L${points[points.length - 1].x.toFixed(2)},${y(0).toFixed(2)} L${points[0].x.toFixed(2)},${y(0).toFixed(2)} Z`
      : "";

    const errorData = rawCycles.flatMap((cycle) => cycle.actual > 0
      ? [{ cycle: cycle.cycle, to: cycle.to, percentage: (cycle.predicted - cycle.actual) / cycle.actual }]
      : []);
    const errorLimit = niceErrorLimit(Math.max(0, ...errorData.map((item) => Math.abs(item.percentage))));
    const errorY = (percentage: number) => ERROR_ZERO
      - (clamped(percentage, -errorLimit, errorLimit) / errorLimit) * (ERROR_H / 2 - ERROR_PAD);
    const errorXs = errorData.map((item) => x(item.to)).sort((left, right) => left - right);
    let minimumGap = PLOT_W;
    for (let index = 1; index < errorXs.length; index++) {
      minimumGap = Math.min(minimumGap, errorXs[index] - errorXs[index - 1]);
    }
    const errorBarWidth = clamped(minimumGap * 0.38, 3, 16);
    const errorBars: ErrorBar[] = errorData.map((item) => {
      const end = errorY(item.percentage);
      return {
        cycle: item.cycle,
        x: x(item.to),
        top: Math.min(ERROR_ZERO, end),
        height: Math.max(1, Math.abs(end - ERROR_ZERO)),
        percentage: item.percentage,
        outside: Math.abs(item.percentage) > 0.1000001,
      };
    });

    const tickCount = 6;
    const xTickDates: string[] = [];
    for (let index = 0; index < tickCount; index++) {
      const day = firstDay + Math.round((span * index) / (tickCount - 1));
      xTickDates.push(new Date(day * 86_400_000).toISOString().slice(0, 10));
    }
    return {
      points, actualPath, predictedPath, actualArea, x, y, maxValue, ticks: axis.ticks,
      xTickDates, errorBars, errorY, errorLimit, errorBarWidth,
    };
  }, [series, completeCycles, metric, detail]);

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
  const activeErrorBar = activePoint
    ? plot?.errorBars.find((item) => item.cycle === activePoint.cycle) ?? null
    : null;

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

  const chooseDetail = (next: BacktestDetail) => {
    if (next === detail) return;
    setHovered(null);
    setFocused(null);
    setDetail(next);
  };

  const retry = () => {
    delete cacheRef.current[horizon];
    setRetryKey((value) => value + 1);
  };

  const comparison = (actual: number, predicted: number) => {
    const difference = predicted - actual;
    const percentage = actual > 0 ? difference / actual : null;
    const direction = Math.abs(difference) < 0.005 ? "In line with actual" : difference > 0 ? "Over-forecast" : "Under-forecast";
    return { difference, percentage, direction };
  };

  const describePoint = (point: PlottedPoint) => {
    const value = comparison(point.actual, point.predicted);
    const percentage = value.percentage == null ? "" : `, ${signedPercentText(value.percentage)}`;
    const scope = point.kind === "cycle"
      ? `Cycle ${point.cycle}, ${rangeLabel(point.fromDate, point.toDate)}`
      : `${longDate(point.date)}, lead ${point.leadDays} of ${horizon} days`;
    return `${scope}: Actual ${formatMetric(point.actual, metric, currency)}; AI backtest P50 ${formatMetric(point.predicted, metric, currency)}. ${value.direction} ${signedMetricText(value.difference, metric, currency)}${percentage}.`;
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
  const displayStart = detail === "cycles" ? completeCycles[0]?.from ?? firstDate : firstDate;
  const displayEnd = detail === "cycles"
    ? completeCycles[completeCycles.length - 1]?.to ?? lastDate
    : lastDate;
  const coverageText = series.length > 0 && displayStart && displayEnd ? rangeLabel(displayStart, displayEnd) : "";
  const pendingDays = activeResult?.evaluatedThrough
    ? Math.max(0, dayNumber(activeResult.completeThrough) - dayNumber(activeResult.evaluatedThrough))
    : 0;
  const pendingNote = pendingDays > 0
    ? `${pendingDays === 1 ? "One completed day is" : `The latest ${pendingDays} completed days are`} outside a finished cycle and not scored yet.`
    : "";
  const ariaSummary = activeResult && series.length > 0
    ? `Actual versus AI backtest median ${metric === "revenue" ? `net sales in ${currency}` : "units"} for ${detail === "cycles" ? `${horizon}-day cycle totals` : "daily detail"} from ${rangeLabel(displayStart, displayEnd)}. Cycle WAPE ${wapeText}, bias ${biasText}, within plus or minus ten percent ${withinText} of complete cycles. The lower strip shows each cycle's percentage error against a plus or minus ten percent tolerance band. Use the left and right arrow keys to inspect points.`
    : "Historical backtest is not available for this period.";

  const showYearOnTicks = plot ? plot.xTickDates[0].slice(0, 4) !== plot.xTickDates[plot.xTickDates.length - 1].slice(0, 4) : false;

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
        <div role="group" aria-label="Backtest detail level" className="flex shrink-0 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface)] p-1">
          {([["cycles", "Cycle totals"], ["daily", "Daily detail"]] as const).map(([item, label]) => (
            <button
              key={item}
              type="button"
              aria-pressed={detail === item}
              onClick={() => chooseDetail(item)}
              className={cn(
                "min-h-9 rounded-lg px-3 text-xs font-semibold transition-[background-color,color,box-shadow] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--forecast-accent)]",
                detail === item
                  ? "bg-[var(--oh-surface-elevated)] text-[var(--forecast-accent)] shadow-[0_1px_3px_rgba(15,23,42,0.12)]"
                  : "text-[var(--oh-muted)] hover:text-[var(--oh-text)]",
              )}
            >
              {label}
            </button>
          ))}
        </div>
      </div>

      <div className="flex flex-wrap items-center justify-between gap-x-6 gap-y-2 px-4 pb-3 md:px-6">
        <div className="flex flex-wrap items-center gap-x-5 gap-y-2 text-xs font-medium text-[var(--oh-muted)]">
          <span className="inline-flex items-center gap-2">
            <svg width="28" height="12" viewBox="0 0 28 12" aria-hidden="true" className="overflow-visible">
              <path d="M2 6H22" fill="none" stroke="var(--oh-text)" strokeWidth="2.2" strokeLinecap="round" />
              <circle cx="22" cy="6" r="3" fill="var(--oh-text)" />
            </svg>
            Actual
          </span>
          <span className="inline-flex items-center gap-2">
            <svg width="28" height="12" viewBox="0 0 28 12" aria-hidden="true" className="overflow-visible">
              <path d="M2 6H22" fill="none" stroke="var(--oh-surface-elevated)" strokeWidth="5.2" strokeLinecap="round" />
              <path d="M2 6H22" fill="none" stroke="var(--forecast-accent)" strokeWidth="2.2" strokeLinecap="round" />
              <circle cx="22" cy="6" r="3" fill="var(--oh-surface-elevated)" stroke="var(--forecast-accent)" strokeWidth="1.8" />
            </svg>
            AI backtest P50
          </span>
          <span className="inline-flex items-center gap-1 text-[11px] font-medium md:hidden">
            Swipe sideways to compare <span aria-hidden="true">→</span>
          </span>
        </div>
        {activeResult?.status === "VALID" && series.length > 0 && (
          <dl aria-label="Backtest scorecard" className="flex flex-wrap items-baseline gap-x-5 gap-y-1.5">
            <div className="inline-flex items-baseline gap-1.5 whitespace-nowrap" title="Cycle-total weighted absolute percentage error; lower is better">
              <dt className="text-xs font-medium text-[var(--oh-muted)]">Cycle WAPE</dt>
              <dd className="text-xl font-semibold leading-none tracking-[-0.02em] tabular-nums text-[var(--oh-text)] md:text-[22px]">{wapeText}</dd>
            </div>
            <div className="inline-flex items-baseline gap-1.5 whitespace-nowrap" title="Positive means cycle forecast totals are above actual">
              <dt className="text-xs font-medium text-[var(--oh-muted)]">Bias</dt>
              <dd className="text-xl font-semibold leading-none tracking-[-0.02em] tabular-nums text-[var(--oh-text)] md:text-[22px]">{biasText}</dd>
            </div>
            <div className="inline-flex items-baseline gap-1.5 whitespace-nowrap" title="Share of scored cycles within 10% of actual">
              <dt className="text-xs font-medium text-[var(--oh-muted)]">Within ±10%</dt>
              <dd className="text-xl font-semibold leading-none tracking-[-0.02em] tabular-nums text-[var(--oh-text)] md:text-[22px]">{withinText}</dd>
              <span className="text-[11px] text-[var(--oh-muted)]">{summary.within10Cycles} of {summary.cycles} cycles</span>
            </div>
          </dl>
        )}
      </div>

      {isPending && (
        <div aria-busy="true" aria-label="Loading historical backtest" className="px-4 pb-4 md:px-6">
          <div className="h-[280px] animate-pulse rounded-xl bg-[var(--oh-surface)] motion-reduce:animate-none md:h-[350px]" />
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
                      y={HEIGHT - 14}
                      textAnchor={index === 0 ? "start" : index === plot.xTickDates.length - 1 ? "end" : "middle"}
                      fontSize="11.5"
                      fontWeight="500"
                      fill="var(--oh-muted)"
                    >
                      {showYearOnTicks && (index === 0 || index === plot.xTickDates.length - 1)
                        ? `${shortDate(date)} '${date.slice(2, 4)}`
                        : shortDate(date)}
                    </text>
                  ))}

                  <text x={MARGIN.left} y={ERROR_TOP - 8} fontSize="10.5" fontWeight="500" fill="var(--oh-muted)">Error vs actual</text>
                  <text x={WIDTH - MARGIN.right} y={ERROR_TOP - 8} textAnchor="end" fontSize="10.5" fontWeight="500" fill="var(--oh-muted)">±10% tolerance band</text>
                  <rect
                    x={MARGIN.left}
                    y={plot.errorY(0.1)}
                    width={PLOT_W}
                    height={Math.max(1, plot.errorY(-0.1) - plot.errorY(0.1))}
                    fill="var(--brand-success)"
                    opacity="0.07"
                  />
                  {[0.1, -0.1].map((value) => (
                    <line
                      key={value}
                      x1={MARGIN.left}
                      x2={WIDTH - MARGIN.right}
                      y1={plot.errorY(value)}
                      y2={plot.errorY(value)}
                      stroke="var(--brand-success)"
                      strokeOpacity="0.32"
                      strokeWidth="1"
                      strokeDasharray="2 4"
                    />
                  ))}
                  <line x1={MARGIN.left} x2={WIDTH - MARGIN.right} y1={ERROR_ZERO} y2={ERROR_ZERO} stroke="var(--oh-border-strong)" strokeOpacity="0.65" strokeWidth="1" />
                  {plot.errorBars.map((bar) => (
                    <rect
                      key={`error:${bar.cycle}`}
                      x={bar.x - plot.errorBarWidth / 2}
                      y={bar.top}
                      width={plot.errorBarWidth}
                      height={bar.height}
                      rx={Math.min(2.2, plot.errorBarWidth / 2)}
                      fill="var(--forecast-accent)"
                      opacity={bar.outside ? 0.86 : 0.3}
                    />
                  ))}
                  {activeErrorBar && (
                    <rect
                      x={activeErrorBar.x - plot.errorBarWidth / 2 - 0.5}
                      y={activeErrorBar.top - 0.5}
                      width={plot.errorBarWidth + 1}
                      height={activeErrorBar.height + 1}
                      rx={Math.min(2.6, plot.errorBarWidth / 2 + 0.5)}
                      fill="var(--forecast-accent)"
                      opacity="1"
                    />
                  )}

                  <path d={plot.actualArea} fill={`url(#${gradientId})`} />
                  <path d={plot.actualPath} fill="none" stroke="var(--oh-text)" strokeWidth="2.2" strokeLinejoin="round" strokeLinecap="round" />
                  <path
                    d={plot.predictedPath}
                    fill="none"
                    stroke="var(--oh-surface-elevated)"
                    strokeWidth="5.2"
                    strokeLinejoin="round"
                    strokeLinecap="round"
                  />
                  <path
                    d={plot.predictedPath}
                    fill="none"
                    stroke="var(--forecast-accent)"
                    strokeWidth="2.5"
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
                        y2={ERROR_TOP + ERROR_H}
                        stroke="var(--oh-text)"
                        strokeOpacity="0.22"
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
                      <circle cx={activePoint.x} cy={activePoint.yPredicted} r="4.6" fill="var(--forecast-accent)" stroke="var(--oh-surface-elevated)" strokeWidth="2.4" />
                    </g>
                  )}
                </svg>

                {activePoint && tooltipPosition && (() => {
                  const value = comparison(activePoint.actual, activePoint.predicted);
                  const percent = value.percentage == null ? null : signedPercentText(value.percentage);
                  return (
                    <div
                      aria-hidden="true"
                      className="pointer-events-none absolute z-10 w-64 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3 shadow-[0_16px_40px_-16px_rgba(15,23,42,0.3)]"
                      style={{ left: `${tooltipPosition.left}px`, top: `${tooltipPosition.top}px` }}
                    >
                      <div className="flex items-center justify-between gap-2">
                        {activePoint.kind === "cycle" ? (
                          <p className="text-[13px] font-semibold leading-5 text-[var(--oh-text)]">
                            Cycle {activePoint.cycle} <span className="font-medium text-[var(--oh-muted)]">· {rangeLabel(activePoint.fromDate, activePoint.toDate)}</span>
                          </p>
                        ) : (
                          <p className="text-sm font-semibold leading-5 text-[var(--oh-text)]">{longDate(activePoint.date)}</p>
                        )}
                        {activePoint.kind === "daily" && (
                          <span className="inline-flex shrink-0 items-center gap-1 text-[10px] font-semibold uppercase leading-4 tracking-[0.08em] text-[var(--forecast-accent)]">
                            <span aria-hidden="true" className="size-1.5 rounded-full bg-[var(--forecast-accent)]" />
                            Lead {activePoint.leadDays}/{horizon}
                          </span>
                        )}
                      </div>
                      <dl className="mt-2 space-y-1">
                        <div className="flex items-baseline justify-between gap-3">
                          <dt className="text-[11px] leading-4 text-[var(--oh-muted)]">Actual</dt>
                          <dd className="text-[13px] font-semibold leading-5 tabular-nums text-[var(--oh-text)]">
                            {formatMetric(activePoint.actual, metric, currency)}
                          </dd>
                        </div>
                        <div className="flex items-baseline justify-between gap-3">
                          <dt className="text-[11px] leading-4 text-[var(--forecast-accent)]">AI backtest P50</dt>
                          <dd className="text-[13px] font-semibold leading-5 tabular-nums text-[var(--oh-text)]">
                            {formatMetric(activePoint.predicted, metric, currency)}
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

          <footer className="px-4 pb-4 md:px-6 md:pb-5">
            <div className="border-t border-[var(--oh-border)] pt-3">
              <p className="text-[11px] leading-4 text-[var(--oh-muted)]">
                <span className="font-semibold text-[var(--oh-text)]">{coverageText}</span>
                {" · "}{summary.cycles} complete {horizon}-day cycles scored
                {pendingDays > 0 ? ` · ${pendingDays} recent ${pendingDays === 1 ? "day" : "days"} awaiting cycle close` : ""}.
              </p>
              <p id={helpId} className="sr-only">
                Hover, tap or focus the chart to compare actual and backtest values, then use the left and right arrow keys to move between points.
                {" "}The lower strip shows each cycle&apos;s percentage error against a ±10% tolerance band.
                {" "}Cycle WAPE = Σ|cycle forecast total − cycle actual total| ÷ Σ cycle actual total over complete cycles in view.
                {" "}Positive Bias means over-forecast. Darker error bars fall outside the ±10% tolerance band, which is not a confidence interval.
                {" "}Retrospective results are not archived forecasts or a guarantee.
              </p>
              <details className="group mt-2">
                <summary className="inline-flex min-h-7 cursor-pointer list-none items-center gap-1.5 rounded text-[11px] font-semibold text-[var(--oh-muted)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--forecast-accent)] [&::-webkit-details-marker]:hidden">
                  <Info size={13} aria-hidden="true" /> How this backtest works
                  <ChevronDown size={13} aria-hidden="true" className="transition-transform group-open:rotate-180" />
                </summary>
                <div className="mt-2 max-w-4xl space-y-1.5 text-[11px] leading-4 text-[var(--oh-muted)]">
                  <p>
                    Every {horizon}-day cycle is refitted and forecast only from completed sales before its first day.
                    {summary.partialCycles > 0
                      ? detail === "cycles"
                        ? " A partial cycle at the range edge is excluded from cycle totals and metrics."
                        : " A partial cycle at the range edge is visible here but excluded from cycle totals and metrics."
                      : ""}
                    {pendingNote ? ` ${pendingNote}` : ""}
                  </p>
                  <p>
                    Cycle WAPE = Σ|cycle forecast total − cycle actual total| ÷ Σ cycle actual total over complete cycles in view.
                    Positive Bias means over-forecast. Within ±10% is the share of complete cycles within 10% of actual.
                    The error strip shows each cycle&apos;s percentage error; darker bars fall outside the shaded ±10% tolerance band, which is not a confidence interval.
                  </p>
                  <p>
                    Hover, tap or focus the chart to compare values; use ← → to move between points.
                    Retrospective results are not archived forecasts or a guarantee.
                  </p>
                </div>
              </details>
            </div>
          </footer>
        </>
      )}
    </>
  );
}
