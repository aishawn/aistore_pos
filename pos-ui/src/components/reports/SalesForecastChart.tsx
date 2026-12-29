"use client";

import {
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  type FocusEvent,
  type KeyboardEvent,
  type MouseEvent,
  type PointerEvent,
} from "react";
import { ArrowRight, ChartNoAxesCombined, ChevronDown, Sparkles } from "lucide-react";
import { SalesForecastBacktest } from "@/components/reports/SalesForecastBacktest";
import type { StoreSalesForecast } from "@/lib/store-sales-forecast";
import {
  clamped,
  dayNumber,
  formatMetric,
  joinForecastToActual,
  linePath,
  longDate,
  niceChartAxis,
  shortDate,
} from "@/lib/sales-forecast-chart";
import { cn } from "@/lib/utils";

type Metric = "revenue" | "units";
type ChartView = "outlook" | "backtest";

type PlotPoint = {
  key: string;
  date: string;
  kind: "history" | "forecast";
  p50: number;
  p80: number;
  p90: number;
  closed: boolean;
};

type ScaledPoint = { date: string; x: number; y: number };

const WIDTH = 1040;
const HEIGHT = 380;
const MARGIN = { top: 38, right: 28, bottom: 48, left: 68 };
const PLOT_W = WIDTH - MARGIN.left - MARGIN.right;
const PLOT_H = HEIGHT - MARGIN.top - MARGIN.bottom;
const TOOLTIP_WIDTH = 240;

export function SalesForecastChart({ data, onExplainRevenueDay }: {
  data: StoreSalesForecast;
  onExplainRevenueDay?: (date: string) => void;
}) {
  const [view, setView] = useState<ChartView>("outlook");
  const [metric, setMetric] = useState<Metric>("revenue");
  const [hovered, setHovered] = useState<string | null>(null);
  const [focused, setFocused] = useState<string | null>(null);
  const [plotWidth, setPlotWidth] = useState(0);
  const plotRef = useRef<HTMLDivElement>(null);
  const baseId = useId().replace(/:/g, "");
  const titleId = `${baseId}-title`;
  const helpId = `${baseId}-help`;
  const gradientId = `${baseId}-actual-area`;
  const bandGradientId = `${baseId}-forecast-band`;
  const areaFadeId = `${baseId}-actual-fade`;
  const areaMaskId = `${baseId}-actual-mask`;

  const plot = useMemo(() => {
    const history: PlotPoint[] = data.history.map((point) => ({
      key: `h:${point.date}`, date: point.date, kind: "history",
      p50: metric === "revenue" ? point.netRevenue : point.units,
      p80: 0, p90: 0, closed: false,
    }));
    const forecast: PlotPoint[] = data.forecast.map((point) => ({
      key: `f:${point.date}`, date: point.date, kind: "forecast",
      p50: metric === "revenue" ? point.netRevenueP50 : point.unitsP50,
      p80: metric === "revenue" ? point.netRevenueP80 : point.unitsP80,
      p90: metric === "revenue" ? point.netRevenueP90 : point.unitsP90,
      closed: point.closed,
    }));
    const all = [...history, ...forecast];
    if (all.length === 0) return null;

    const firstDay = dayNumber(all[0].date);
    const lastDay = dayNumber(all[all.length - 1].date);
    const span = Math.max(1, lastDay - firstDay);
    const rawMax = Math.max(...all.map((point) => point.kind === "forecast" ? point.p90 : point.p50), 1);
    const axis = niceChartAxis(rawMax);
    const maxValue = axis.max;
    const x = (date: string) => MARGIN.left + ((dayNumber(date) - firstDay) / span) * PLOT_W;
    const y = (value: number) => MARGIN.top + PLOT_H - (Math.max(0, value) / maxValue) * PLOT_H;

    const historyPoints: ScaledPoint[] = history.map((point) => ({ date: point.date, x: x(point.date), y: y(point.p50) }));
    const forecastPoints: ScaledPoint[] = forecast.map((point) => ({ date: point.date, x: x(point.date), y: y(point.p50) }));
    const forecastLinePoints = joinForecastToActual(historyPoints.at(-1), forecastPoints);
    const forecastPath = linePath(forecastLinePoints);
    const historyPath = linePath(historyPoints);
    const latestActual = historyPoints.at(-1);
    const firstForecast = forecastPoints[0];

    const bandUpper = forecast.map((point) => `${x(point.date).toFixed(2)},${y(point.p90).toFixed(2)}`);
    const bandLower = [...forecast].reverse().map((point) => `${x(point.date).toFixed(2)},${y(point.p50).toFixed(2)}`);
    const band = forecast.length > 0 ? `M${bandUpper.join(" L")} L${bandLower.join(" L")} Z` : "";
    const actualArea = historyPoints.length > 0
      ? `${historyPath} L${historyPoints[historyPoints.length - 1].x.toFixed(2)},${y(0).toFixed(2)} L${historyPoints[0].x.toFixed(2)},${y(0).toFixed(2)} Z`
      : "";

    const ticks = axis.ticks;
    const tickCount = 6;
    const xTickDates: string[] = [];
    for (let index = 0; index < tickCount; index++) {
      const day = firstDay + Math.round((span * index) / (tickCount - 1));
      xTickDates.push(new Date(day * 86_400_000).toISOString().slice(0, 10));
    }

    const points = [...history, ...forecast].map((point) => ({ ...point, x: x(point.date), y: y(point.p50) }));
    const zoneStartX = firstForecast ? (latestActual ? (latestActual.x + firstForecast.x) / 2 : MARGIN.left) : null;
    const fadeActualArea = Boolean(
      latestActual && firstForecast
      && latestActual.date < firstForecast.date
      && latestActual.x > MARGIN.left + 1,
    );

    return {
      history, forecast, all, points, forecastPoints, latestActual, firstForecast,
      x, y, maxValue, ticks, xTickDates, historyPath, forecastPath, band, actualArea,
      zoneStartX, fadeActualArea, firstDay, lastDay, span,
    };
  }, [data, metric]);

  useEffect(() => {
    const node = plotRef.current;
    if (!node) return;
    const updateWidth = () => setPlotWidth(node.clientWidth);
    updateWidth();
    const observer = new ResizeObserver(updateWidth);
    observer.observe(node);
    return () => observer.disconnect();
  }, [plot]);

  if (!plot) return null;

  const activeKey = hovered ?? focused;
  const activePoint = plot.points.find((point) => point.key === activeKey) ?? null;
  const keyboardPoint = focused ? plot.points.find((point) => point.key === focused) ?? null : null;
  const closedDays = plot.forecast.filter((point) => point.closed);
  const closedLabelDates = new Set(
    closedDays
      .filter((point, index) => index === 0 || dayNumber(point.date) - dayNumber(closedDays[index - 1].date) > 1)
      .map((point) => point.date),
  );
  const displayTotal = data.totals
    ? metric === "revenue" ? data.totals.netRevenue : data.totals.units
    : null;
  const forecastActionEnabled = metric === "revenue" && Boolean(onExplainRevenueDay);
  const hasForecast = plot.forecast.length > 0;
  const dateRange = `${shortDate(plot.all[0].date)} – ${shortDate(plot.all[plot.all.length - 1].date)}`;
  const phaseSummary = [
    plot.history.length > 0 ? `actual through ${shortDate(plot.history[plot.history.length - 1].date)}` : null,
    hasForecast ? `forecast from ${shortDate(plot.forecast[0].date)}` : null,
  ].filter(Boolean).join(", ");
  const subtitle = view === "backtest"
    ? `Historical accuracy · Current best ${data.modelVersion || "model"} · strictly walk-forward`
    : `${dateRange} · ${phaseSummary}`;
  const ariaSummary = hasForecast
    ? `Actual and forecast ${metric === "revenue" ? `net sales in ${data.currency}` : "units"} from ${shortDate(data.history[0]?.date ?? data.forecastStartDate)} to ${shortDate(data.forecastEndDate)}. Median forecast ${formatMetric(displayTotal?.p50 ?? 0, metric, data.currency)}. Use the left and right arrow keys to inspect daily values.`
    : "No completed sales history is available for a chart.";

  const describePoint = (point: PlotPoint) => {
    const kindLabel = point.kind === "history" ? "Actual" : point.closed ? "Forecast, closed" : "Forecast, median";
    const spread = point.kind === "forecast" && !point.closed
      ? `, 80% bound ${formatMetric(point.p80, metric, data.currency)}, 90% bound ${formatMetric(point.p90, metric, data.currency)}`
      : "";
    return `${longDate(point.date)}: ${kindLabel} ${formatMetric(point.p50, metric, data.currency)}${spread}.`;
  };
  const chooseView = (next: ChartView) => {
    if (next === view) return;
    setHovered(null);
    setFocused(null);
    setView(next);
  };

  const nearestPoint = (event: PointerEvent<SVGSVGElement> | MouseEvent<SVGSVGElement>) => {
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
  const onChartClick = (event: MouseEvent<SVGSVGElement>) => {
    if (metric !== "revenue" || !onExplainRevenueDay) return;
    const nearest = nearestPoint(event);
    if (nearest?.kind === "forecast") onExplainRevenueDay(nearest.date);
  };
  const onChartFocus = (event: FocusEvent<SVGSVGElement>) => {
    if (focused || !event.currentTarget.matches(":focus-visible")) return;
    const initialPoint = plot.history.at(-1) ?? plot.points[0];
    if (initialPoint) setFocused(initialPoint.key);
  };
  const onChartKeyDown = (event: KeyboardEvent<SVGSVGElement>) => {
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
      return;
    }
    if (event.key === "Enter" || event.key === " ") {
      const point = plot.points.find((item) => item.key === focused);
      if (point?.kind === "forecast" && metric === "revenue" && onExplainRevenueDay) {
        event.preventDefault();
        onExplainRevenueDay(point.date);
      }
    }
  };

  const tooltipPosition = (() => {
    if (!activePoint || plotWidth <= 0) return null;
    const tooltipHeight = activePoint.kind === "history" ? 84 : forecastActionEnabled ? 138 : 112;
    const chartHeight = (plotWidth * HEIGHT) / WIDTH;
    const pointX = (activePoint.x / WIDTH) * plotWidth;
    const pointY = (activePoint.y / WIDTH) * plotWidth;
    const left = clamped(pointX - TOOLTIP_WIDTH / 2, 12, Math.max(12, plotWidth - TOOLTIP_WIDTH - 12));
    const above = pointY - tooltipHeight - 12;
    const below = pointY + 14;
    const top = clamped(above >= 8 ? above : below, 8, Math.max(8, chartHeight - tooltipHeight - 8));
    return { left, top };
  })();

  return (
    <section
      aria-labelledby={titleId}
      className="overflow-hidden rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[0_10px_36px_rgba(28,43,69,0.04)] [--forecast-accent:var(--oh-primary)] dark:[--forecast-accent:var(--brand-orange)]"
    >
      <header className="flex flex-wrap items-start justify-between gap-3 px-4 pb-3 pt-5 md:px-6 md:pb-4 md:pt-6">
        <div className="flex min-w-0 items-start gap-3.5">
          <span aria-hidden="true" className="grid size-10 shrink-0 place-items-center rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface)] text-[var(--oh-text)]">
            <ChartNoAxesCombined size={19} strokeWidth={1.8} />
          </span>
          <div className="min-w-0">
            <h2 id={titleId} className="text-lg font-semibold leading-6 tracking-[-0.015em] text-[var(--oh-text)]">Demand outlook</h2>
            <p className="mt-1 text-sm leading-5 text-[var(--oh-muted)]">{subtitle}</p>
          </div>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <div role="group" aria-label="Chart view" className="flex shrink-0 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface)] p-1">
            {([["outlook", "Outlook"], ["backtest", "Backtest"]] as const).map(([item, label]) => (
              <button
                key={item}
                type="button"
                aria-pressed={view === item}
                onClick={() => chooseView(item)}
                className={cn(
                  "min-h-9 rounded-lg px-3.5 text-xs font-semibold transition-[background-color,color,box-shadow] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--forecast-accent)]",
                  view === item
                    ? "bg-[var(--oh-text)] text-[var(--oh-surface-elevated)] shadow-[0_1px_3px_rgba(15,23,42,0.14)]"
                    : "text-[var(--oh-muted)] hover:text-[var(--oh-text)]",
                )}
              >
                {label}
              </button>
            ))}
          </div>
          <div role="group" aria-label="Chart metric" className="flex shrink-0 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface)] p-1">
            {(["revenue", "units"] as const).map((item) => (
              <button
                key={item}
                type="button"
                aria-pressed={metric === item}
                onClick={() => setMetric(item)}
                className={cn(
                  "min-h-9 rounded-lg px-3.5 text-xs font-semibold transition-[background-color,color,box-shadow] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--forecast-accent)]",
                  metric === item
                    ? "bg-[var(--oh-surface-elevated)] text-[var(--forecast-accent)] shadow-[0_1px_3px_rgba(15,23,42,0.12)]"
                    : "text-[var(--oh-muted)] hover:text-[var(--oh-text)]",
                )}
              >
                {item === "revenue" ? "Net sales" : "Units"}
              </button>
            ))}
          </div>
        </div>
      </header>

      {view === "outlook" && (
        <>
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
          Median forecast
        </span>
        <span className="inline-flex items-center gap-2">
          <span
            aria-hidden="true"
            className="h-3 w-5 rounded-[4px] border"
            style={{
              background: "color-mix(in srgb, var(--forecast-accent) 14%, transparent)",
              borderColor: "color-mix(in srgb, var(--forecast-accent) 24%, transparent)",
            }}
          />
          Planning range
        </span>
        <span className="inline-flex items-center gap-1 text-[11px] font-medium md:hidden">
          Swipe sideways for the forecast <ArrowRight size={12} aria-hidden="true" />
        </span>
      </div>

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
              onClick={onChartClick}
            >
              <defs>
                <linearGradient id={gradientId} x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" stopColor="var(--oh-text)" stopOpacity="0.15" />
                  <stop offset="100%" stopColor="var(--oh-text)" stopOpacity="0.012" />
                </linearGradient>
                <linearGradient id={bandGradientId} x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" stopColor="var(--forecast-accent)" stopOpacity="0.22" />
                  <stop offset="100%" stopColor="var(--forecast-accent)" stopOpacity="0.06" />
                </linearGradient>
                {plot.fadeActualArea && (
                  <>
                    <linearGradient id={areaFadeId} gradientUnits="userSpaceOnUse" x1={MARGIN.left} y1="0" x2={plot.latestActual!.x} y2="0">
                      <stop offset="0.9" stopColor="#fff" />
                      <stop offset="1" stopColor="#fff" stopOpacity="0" />
                    </linearGradient>
                    <mask id={areaMaskId} maskUnits="userSpaceOnUse" x={MARGIN.left} y={MARGIN.top} width={PLOT_W} height={PLOT_H}>
                      <rect x={MARGIN.left} y={MARGIN.top} width={PLOT_W} height={PLOT_H} fill={`url(#${areaFadeId})`} />
                    </mask>
                  </>
                )}
              </defs>

              {plot.zoneStartX !== null && (
                <g aria-hidden="true">
                  <rect
                    x={plot.zoneStartX}
                    y={MARGIN.top - 16}
                    width={WIDTH - MARGIN.right + 4 - plot.zoneStartX}
                    height={PLOT_H + 16}
                    rx="10"
                    fill="var(--forecast-accent)"
                    opacity="0.045"
                  />
                  <text
                    x={WIDTH - MARGIN.right + 1}
                    y={MARGIN.top - 5}
                    textAnchor="end"
                    fontSize="9.5"
                    fontWeight="700"
                    letterSpacing="0.1em"
                    fill="var(--forecast-accent)"
                    opacity="0.9"
                  >
                    FORECAST
                  </text>
                </g>
              )}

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
                    {formatMetric(tick, metric, data.currency, true)}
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
                  {shortDate(date)}
                </text>
              ))}

              {closedDays.map((point) => (
                <g key={`closed:${point.date}`}>
                  <rect
                    x={plot.x(point.date) - 7.5}
                    y={MARGIN.top}
                    width="15"
                    height={PLOT_H}
                    rx="4"
                    fill="var(--oh-border)"
                    opacity="0.5"
                  />
                  {closedLabelDates.has(point.date) && (
                    <text
                      x={plot.x(point.date)}
                      y={MARGIN.top + 14}
                      textAnchor="middle"
                      fontSize="9"
                      fontWeight="700"
                      letterSpacing="0.04em"
                      fill="var(--oh-muted)"
                    >
                      CLOSED
                    </text>
                  )}
                </g>
              ))}

              {hasForecast && (
                <>
                  <path d={plot.band} fill={`url(#${bandGradientId})`} />
                  <path d={plot.band} fill="none" stroke="var(--forecast-accent)" strokeOpacity="0.22" strokeWidth="1" />
                </>
              )}
              {plot.actualArea && (
                <path
                  d={plot.actualArea}
                  fill={`url(#${gradientId})`}
                  mask={plot.fadeActualArea ? `url(#${areaMaskId})` : undefined}
                />
              )}
              <path d={plot.historyPath} fill="none" stroke="var(--oh-text)" strokeWidth="2.4" strokeLinejoin="round" strokeLinecap="round" />
              {plot.forecastPath && (
                <path
                  d={plot.forecastPath}
                  fill="none"
                  stroke="var(--forecast-accent)"
                  strokeWidth="2.6"
                  strokeDasharray="7 6"
                  strokeLinejoin="round"
                  strokeLinecap="round"
                />
              )}

              {plot.forecastPoints.map((point, index) => (
                <circle
                  key={`marker:${point.date}`}
                  cx={point.x}
                  cy={point.y}
                  r="3.1"
                  fill="var(--oh-surface-elevated)"
                  stroke="var(--forecast-accent)"
                  strokeWidth="1.9"
                  className={cn(forecastActionEnabled && "cursor-pointer")}
                  aria-label={`${shortDate(point.date)} forecast P50 ${formatMetric(plot.forecast[index].p50, metric, data.currency)}`}
                />
              ))}

              {plot.latestActual && (
                <g>
                  {plot.firstForecast && (
                    <circle cx={plot.latestActual.x} cy={plot.latestActual.y} r="9" fill="var(--forecast-accent)" opacity="0.12" />
                  )}
                  <circle
                    cx={plot.latestActual.x}
                    cy={plot.latestActual.y}
                    r="4.4"
                    fill="var(--oh-text)"
                    stroke="var(--oh-surface-elevated)"
                    strokeWidth="2.2"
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
                    strokeOpacity="0.26"
                    strokeDasharray="3 5"
                  />
                  <circle
                    cx={activePoint.x}
                    cy={activePoint.y}
                    r="5.4"
                    fill={activePoint.kind === "history" ? "var(--oh-text)" : "var(--forecast-accent)"}
                    stroke="var(--oh-surface-elevated)"
                    strokeWidth="2.4"
                  />
                </g>
              )}
            </svg>

            {activePoint && tooltipPosition && (
              <div
                aria-hidden="true"
                className="pointer-events-none absolute z-10 w-60 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3 shadow-[0_16px_40px_-16px_rgba(15,23,42,0.3)]"
                style={{ left: `${tooltipPosition.left}px`, top: `${tooltipPosition.top}px` }}
              >
                <div className="flex items-center justify-between gap-2">
                  <p className="text-sm font-semibold leading-5 text-[var(--oh-text)]">{longDate(activePoint.date)}</p>
                  <span className={cn(
                    "inline-flex shrink-0 items-center gap-1 text-[10px] font-semibold uppercase leading-4 tracking-[0.08em]",
                    activePoint.kind === "history" ? "text-[var(--oh-muted)]" : "text-[var(--forecast-accent)]",
                  )}>
                    <span aria-hidden="true" className={cn(
                      "size-1.5 rounded-full",
                      activePoint.kind === "history" ? "bg-[var(--oh-text)]" : "bg-[var(--forecast-accent)]",
                    )} />
                    {activePoint.kind === "history" ? "Actual" : "Forecast"}
                  </span>
                </div>
                <div className="mt-1.5 flex items-baseline justify-between gap-3">
                  <span className="text-[11px] leading-4 text-[var(--oh-muted)]">
                    {activePoint.kind === "history"
                      ? metric === "revenue" ? "Net sales" : "Units sold"
                      : activePoint.closed ? "Closed · median" : "Median estimate"}
                  </span>
                  <span className="text-base font-semibold leading-6 tabular-nums text-[var(--oh-text)]">
                    {formatMetric(activePoint.p50, metric, data.currency)}
                  </span>
                </div>
                {activePoint.kind === "forecast" && !activePoint.closed && (
                  <p className="mt-2 flex items-baseline justify-between gap-3 border-t border-[var(--oh-border)] pt-2 text-[11px] leading-4 tabular-nums text-[var(--oh-muted)]">
                    <span>80% bound <span className="font-semibold text-[var(--oh-text)]">{formatMetric(activePoint.p80, metric, data.currency)}</span></span>
                    <span>90% bound <span className="font-semibold text-[var(--oh-text)]">{formatMetric(activePoint.p90, metric, data.currency)}</span></span>
                  </p>
                )}
                {activePoint.kind === "forecast" && forecastActionEnabled && (
                  <p className="mt-2 flex items-center gap-1.5 text-[11px] font-semibold leading-4 text-[var(--forecast-accent)]">
                    <Sparkles size={12} aria-hidden="true" /> Click for AI reasoning
                  </p>
                )}
              </div>
            )}

            <p className="sr-only" role="status" aria-live="polite">
              {keyboardPoint ? describePoint(keyboardPoint) : ""}
            </p>
          </div>
        </div>
      </div>

      <footer className="px-4 pb-4 md:px-6 md:pb-5">
        <div className="rounded-xl bg-[var(--oh-surface)] px-4 py-3.5 md:px-5">
          <div className="flex flex-col gap-3 xl:flex-row xl:items-start xl:justify-between xl:gap-6">
            <div className="space-y-1.5 text-xs leading-5 text-[var(--oh-muted)]">
              <p id={helpId}>
                Hover, tap, or focus the chart to inspect daily values, then use{" "}
                <kbd className="inline-flex h-4 min-w-4 items-center justify-center rounded border border-[var(--oh-border-strong)] bg-[var(--oh-surface-elevated)] px-1 font-sans text-[10px] font-semibold leading-none text-[var(--oh-text)]">←</kbd>{" "}
                <kbd className="inline-flex h-4 min-w-4 items-center justify-center rounded border border-[var(--oh-border-strong)] bg-[var(--oh-surface-elevated)] px-1 font-sans text-[10px] font-semibold leading-none text-[var(--oh-text)]">→</kbd>{" "}
                to move between days.
              </p>
              <p>
                Dashed line links the last actual day to the median forecast. The shaded band is a planning range, not a guarantee.
              </p>
              {closedDays.length > 0 && (
                <p>Closed in this outlook: {closedDays.map((point) => shortDate(point.date)).join(", ")}.</p>
              )}
            </div>
            {onExplainRevenueDay && metric === "revenue" && (
              <details className="group w-full shrink-0 xl:w-[22rem]">
                <summary className="flex min-h-10 w-full cursor-pointer list-none items-center gap-1.5 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-xs font-semibold text-[var(--oh-text)] transition-colors hover:border-[var(--forecast-accent)] hover:text-[var(--forecast-accent)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--forecast-accent)] [&::-webkit-details-marker]:hidden">
                  <Sparkles size={13} aria-hidden="true" /> Explain a forecast day
                  <ChevronDown size={14} aria-hidden="true" className="ml-auto transition-transform group-open:rotate-180" />
                </summary>
                <div className="mt-2 flex flex-wrap gap-1.5">
                  {plot.forecast.map((point) => (
                    <button
                      key={`explain:${point.date}`}
                      type="button"
                      onClick={() => onExplainRevenueDay(point.date)}
                      aria-label={`Explain the ${longDate(point.date)} net sales forecast`}
                      className="min-h-9 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-2.5 text-xs font-medium text-[var(--oh-text)] hover:border-[var(--forecast-accent)] hover:text-[var(--forecast-accent)] focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-[var(--forecast-accent)]"
                    >
                      {shortDate(point.date)}{point.closed ? " · closed" : ""}
                    </button>
                  ))}
                </div>
              </details>
            )}
          </div>
        </div>
      </footer>
        </>
      )}

      {view === "backtest" && <SalesForecastBacktest data={data} metric={metric} />}
    </section>
  );
}
