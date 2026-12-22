"use client";

import { useId, useMemo, useState, type MouseEvent, type PointerEvent } from "react";
import { Sparkles } from "lucide-react";
import type { StoreSalesForecast } from "@/lib/store-sales-forecast";
import { cn } from "@/lib/utils";

type Metric = "revenue" | "units";

type PlotPoint = {
  key: string;
  date: string;
  kind: "history" | "forecast";
  p50: number;
  p80: number;
  p90: number;
  closed: boolean;
};

const WIDTH = 920;
const HEIGHT = 340;
const MARGIN = { top: 24, right: 22, bottom: 42, left: 64 };
const PLOT_W = WIDTH - MARGIN.left - MARGIN.right;
const PLOT_H = HEIGHT - MARGIN.top - MARGIN.bottom;

function dayNumber(date: string) {
  return Math.round(Date.parse(`${date}T00:00:00Z`) / 86_400_000);
}

function parse(date: string) {
  return new Date(`${date}T00:00:00Z`);
}

function shortDate(date: string) {
  return new Intl.DateTimeFormat("en-AU", { timeZone: "UTC", day: "numeric", month: "short" }).format(parse(date));
}

function longDate(date: string) {
  return new Intl.DateTimeFormat("en-AU", {
    timeZone: "UTC", weekday: "short", day: "numeric", month: "short", year: "numeric",
  }).format(parse(date));
}

function formatMetric(value: number, metric: Metric, currency: string, compact = false) {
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

function niceMax(rawMax: number) {
  if (!(rawMax > 0)) return 1;
  const padded = rawMax * 1.08;
  const magnitude = 10 ** Math.floor(Math.log10(padded / 4));
  const candidates = [1, 2, 2.5, 5, 10];
  const step = candidates.find((candidate) => candidate * magnitude * 4 >= padded)! * magnitude;
  return Math.ceil(padded / step) * step;
}

function linePath(points: Array<{ x: number; y: number }>) {
  if (points.length === 0) return "";
  return points.map((point, index) => `${index === 0 ? "M" : "L"}${point.x.toFixed(2)},${point.y.toFixed(2)}`).join(" ");
}

export function SalesForecastChart({ data, onExplainRevenueDay }: {
  data: StoreSalesForecast;
  onExplainRevenueDay?: (date: string) => void;
}) {
  const [metric, setMetric] = useState<Metric>("revenue");
  const [hovered, setHovered] = useState<string | null>(null);
  const gradientId = `${useId().replace(/:/g, "")}-actual-area`;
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
    const maxValue = niceMax(rawMax);
    const x = (date: string) => MARGIN.left + ((dayNumber(date) - firstDay) / span) * PLOT_W;
    const y = (value: number) => MARGIN.top + PLOT_H - (Math.max(0, value) / maxValue) * PLOT_H;
    const historyPath = history.map((point) => ({ x: x(point.date), y: y(point.p50) }));
    const forecastPath = forecast.map((point) => ({ x: x(point.date), y: y(point.p50) }));
    const bandUpper = forecast.map((point) => `${x(point.date).toFixed(2)},${y(point.p90).toFixed(2)}`);
    const bandLower = [...forecast].reverse().map((point) => `${x(point.date).toFixed(2)},${y(point.p50).toFixed(2)}`);
    const band = forecast.length > 0 ? `M${bandUpper.join(" L")} L${bandLower.join(" L")} Z` : "";
    const actualArea = historyPath.length > 0
      ? `${linePath(historyPath)} L${historyPath[historyPath.length - 1].x.toFixed(2)},${y(0).toFixed(2)} L${historyPath[0].x.toFixed(2)},${y(0).toFixed(2)} Z`
      : "";
    const ticks = Array.from({ length: 5 }, (_, index) => (maxValue / 4) * index);
    const tickCount = 6;
    const xTickDates: string[] = [];
    for (let index = 0; index < tickCount; index++) {
      const day = firstDay + Math.round((span * index) / (tickCount - 1));
      xTickDates.push(new Date(day * 86_400_000).toISOString().slice(0, 10));
    }
    const points = [...history, ...forecast].map((point) => ({ ...point, x: x(point.date), y: y(point.p50) }));
    return { history, forecast, all, points, x, y, maxValue, ticks, xTickDates, historyPath, forecastPath, band, actualArea, firstDay, lastDay, span };
  }, [data, metric]);

  if (!plot) return null;
  const hoveredPoint = plot.points.find((point) => point.key === hovered) ?? null;
  const closedDays = plot.forecast.filter((point) => point.closed);
  const displayTotal = data.totals
    ? metric === "revenue" ? data.totals.netRevenue : data.totals.units
    : null;
  const ariaSummary = data.forecast.length
    ? `Actual and forecast ${metric === "revenue" ? `net sales in ${data.currency}` : "units"} from ${shortDate(data.history[0]?.date ?? data.forecastStartDate)} to ${shortDate(data.forecastEndDate)}. Median forecast ${formatMetric(displayTotal?.p50 ?? 0, metric, data.currency)}.`
    : "No completed sales history is available for a chart.";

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
    const nearest = nearestPoint(event);
    if (nearest) setHovered(nearest.key);
  };
  const onChartClick = (event: MouseEvent<SVGSVGElement>) => {
    if (metric !== "revenue" || !onExplainRevenueDay) return;
    const nearest = nearestPoint(event);
    if (nearest?.kind === "forecast") onExplainRevenueDay(nearest.date);
  };

  return (
    <section className="rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[0_10px_36px_rgba(28,43,69,0.04)]">
      <header className="flex flex-wrap items-start justify-between gap-3 px-4 pb-2 pt-4 md:px-6 md:pt-5">
        <div>
          <h2 className="text-base font-semibold text-[var(--oh-text)]">Demand outlook</h2>
          <p className="mt-1 text-sm text-[var(--oh-muted)]">
            {shortDate(data.history[0]?.date ?? data.forecastStartDate)} – {shortDate(data.forecastEndDate)} · actual then forecast
          </p>
        </div>
        <div role="group" aria-label="Chart metric" className="flex rounded-xl bg-[var(--oh-surface)] p-1">
          {(["revenue", "units"] as const).map((item) => (
            <button
              key={item}
              type="button"
              aria-pressed={metric === item}
              onClick={() => setMetric(item)}
              className={cn(
                "min-h-9 rounded-lg px-3 text-xs font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]",
                metric === item
                  ? "bg-[var(--oh-surface-elevated)] text-[var(--oh-primary)] shadow-sm"
                  : "text-[var(--oh-muted)] hover:text-[var(--oh-text)]",
              )}
            >
              {item === "revenue" ? "Net sales" : "Units"}
            </button>
          ))}
        </div>
      </header>
      <div className="flex flex-wrap gap-x-5 gap-y-2 px-4 pb-2 text-xs text-[var(--oh-muted)] md:px-6">
        <span className="inline-flex items-center gap-2"><span aria-hidden="true" className="h-0.5 w-5 rounded-full bg-[var(--oh-text)]" />Actual</span>
        <span className="inline-flex items-center gap-1.5"><span aria-hidden="true" className="h-0.5 w-5 [background:repeating-linear-gradient(to_right,var(--oh-primary)_0_4px,transparent_4px_7px)]" />Forecast P50</span>
        <span className="inline-flex items-center gap-2"><span aria-hidden="true" className="h-2.5 w-5 rounded-[3px]" style={{ background: "color-mix(in srgb, var(--oh-primary) 18%, transparent)" }} />P50–P90 planning range</span>
      </div>
      <div className="relative px-2 pb-1 md:px-4">
        <div className="overflow-x-auto overflow-y-hidden">
          <div className="relative min-w-[720px]">
            <svg
              viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
              className={cn("block h-auto w-full touch-pan-y select-none", metric === "revenue" && onExplainRevenueDay && "cursor-pointer")}
              role="img"
              aria-label={ariaSummary}
              onPointerMove={onPointerMove}
              onPointerLeave={() => setHovered(null)}
              onClick={onChartClick}
            >
              <defs>
                <linearGradient id={gradientId} x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" stopColor="var(--oh-text)" stopOpacity="0.16" />
                  <stop offset="100%" stopColor="var(--oh-text)" stopOpacity="0.015" />
                </linearGradient>
              </defs>
              {plot.ticks.map((tick) => (
                <g key={tick}>
                  <line x1={MARGIN.left} x2={WIDTH - MARGIN.right} y1={plot.y(tick)} y2={plot.y(tick)}
                    stroke="var(--oh-border)" strokeWidth="1" strokeDasharray={tick === 0 ? undefined : "3 5"} />
                  <text x={MARGIN.left - 10} y={plot.y(tick) + 4} textAnchor="end" fontSize="11" fill="var(--oh-muted)">
                    {formatMetric(tick, metric, data.currency, true)}
                  </text>
                </g>
              ))}
              {plot.xTickDates.map((date) => (
                <text key={date} x={plot.x(date)} y={HEIGHT - 15} textAnchor="middle" fontSize="11" fill="var(--oh-muted)">
                  {shortDate(date)}
                </text>
              ))}
              {closedDays.map((point) => (
                <g key={`closed:${point.date}`}>
                  <rect x={plot.x(point.date) - 8} y={MARGIN.top} width="16" height={PLOT_H} rx="4"
                    fill="var(--oh-border)" opacity="0.42" />
                  <text x={plot.x(point.date)} y={MARGIN.top + 13} textAnchor="middle" fontSize="10" fontWeight="650" fill="var(--oh-muted)">
                    Closed
                  </text>
                </g>
              ))}
              {plot.forecast.length > 0 && (
                <>
                  <path d={plot.band} fill="var(--oh-primary)" opacity="0.14" />
                  <path d={plot.band} fill="none" stroke="var(--oh-primary)" strokeOpacity="0.18" strokeWidth="1" />
                </>
              )}
              {plot.actualArea && <path d={plot.actualArea} fill={`url(#${gradientId})`} />}
              <path d={linePath(plot.historyPath)} fill="none" stroke="var(--oh-text)" strokeWidth="2.4"
                strokeLinejoin="round" strokeLinecap="round" />
              <path d={linePath(plot.forecastPath)} fill="none" stroke="var(--oh-primary)" strokeWidth="2.6"
                strokeDasharray="6 5" strokeLinejoin="round" strokeLinecap="round" />
              {plot.forecast.map((point) => (
                <circle key={`marker:${point.date}`} cx={plot.x(point.date)} cy={plot.y(point.p50)} r="3.2"
                  fill="var(--oh-surface-elevated)" stroke="var(--oh-primary)" strokeWidth="2" />
              ))}
              {plot.history.length > 0 && (
                <circle cx={plot.x(plot.history[plot.history.length - 1].date)} cy={plot.y(plot.history[plot.history.length - 1].p50)}
                  r="4" fill="var(--oh-text)" stroke="var(--oh-surface-elevated)" strokeWidth="2" />
              )}
              {hoveredPoint && (
                <>
                  <line x1={hoveredPoint.x} x2={hoveredPoint.x} y1={MARGIN.top} y2={MARGIN.top + PLOT_H}
                    stroke="var(--oh-text)" strokeOpacity="0.3" strokeDasharray="4 4" />
                  <circle cx={hoveredPoint.x} cy={hoveredPoint.y} r="5" fill="var(--oh-primary)"
                    stroke="var(--oh-surface-elevated)" strokeWidth="2" />
                </>
              )}
            </svg>
            {hoveredPoint && (
              <div
                className="pointer-events-none absolute z-10 w-44 -translate-y-full whitespace-nowrap rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-2 text-xs shadow-lg"
                style={{
                  left: `${Math.min(82, Math.max(18, (hoveredPoint.x / WIDTH) * 100))}%`,
                  top: `${Math.max(18, (hoveredPoint.y / HEIGHT) * 100)}%`,
                }}
              >
                <p className="font-semibold text-[var(--oh-text)]">{longDate(hoveredPoint.date)}</p>
                <p className="mt-0.5 text-[var(--oh-muted)]">{hoveredPoint.kind === "history" ? "Actual" : hoveredPoint.closed ? "Forecast · closed" : "Forecast"}</p>
                <p className="mt-1 font-semibold tabular-nums text-[var(--oh-text)]">
                  {hoveredPoint.kind === "history" ? formatMetric(hoveredPoint.p50, metric, data.currency) : `P50 ${formatMetric(hoveredPoint.p50, metric, data.currency)}`}
                </p>
                {hoveredPoint.kind === "forecast" && !hoveredPoint.closed && (
                  <p className="mt-0.5 tabular-nums text-[var(--oh-muted)]">P80 {formatMetric(hoveredPoint.p80, metric, data.currency)}</p>
                )}
                {hoveredPoint.kind === "forecast" && !hoveredPoint.closed && (
                  <p className="tabular-nums text-[var(--oh-muted)]">P90 {formatMetric(hoveredPoint.p90, metric, data.currency)}</p>
                )}
                {hoveredPoint.kind === "forecast" && metric === "revenue" && onExplainRevenueDay && (
                  <p className="mt-1 text-[var(--oh-primary)]">Click for AI explanation</p>
                )}
              </div>
            )}
          </div>
        </div>
        <p className="px-2 pb-3 pt-1 text-xs leading-5 text-[var(--oh-muted)] md:px-3">
          {closedDays.length > 0
            ? `Closed in this outlook: ${closedDays.map((point) => shortDate(point.date)).join(", ")}. `
            : ""}
          Hover a point for P50, P80 and P90. {metric === "revenue" && onExplainRevenueDay
            ? "Click any forecast point to see the reasoning behind it. "
            : onExplainRevenueDay ? "Switch to Net sales to open AI explanations. " : ""}
          The shaded band is a planning range, not a guarantee.
        </p>
        {onExplainRevenueDay && metric === "revenue" && (
          <details className="px-2 pb-3 md:px-3">
            <summary className="inline-flex min-h-9 cursor-pointer list-none items-center gap-1.5 rounded-lg text-xs font-semibold text-[var(--oh-primary)] hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
              <Sparkles size={13} aria-hidden="true" /> Choose a forecast day to explain
            </summary>
            <div className="mt-1.5 flex flex-wrap gap-1.5">
              {plot.forecast.map((point) => (
                <button
                  key={`explain:${point.date}`}
                  type="button"
                  onClick={() => onExplainRevenueDay(point.date)}
                  aria-label={`Explain the ${longDate(point.date)} net sales forecast`}
                  className="min-h-9 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-2.5 text-xs font-medium text-[var(--oh-text)] hover:border-[var(--oh-primary)] hover:text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-[var(--oh-primary)]"
                >
                  {shortDate(point.date)}{point.closed ? " · closed" : ""}
                </button>
              ))}
            </div>
          </details>
        )}
      </div>
    </section>
  );
}
