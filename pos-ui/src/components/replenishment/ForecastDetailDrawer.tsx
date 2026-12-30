"use client";

import { useEffect, useMemo, useRef, useState, type KeyboardEvent as ReactKeyboardEvent, type PointerEvent as ReactPointerEvent } from "react";
import { AlertTriangle, Check, Info, Plus, RefreshCw, X } from "lucide-react";
import { useDialogFocus } from "@/hooks/useDialogFocus";
import {
  forecastModelLabel,
  forecastWarningLabel,
  trailingAverage,
  type ForecastDetail,
  type ForecastHistoryPoint,
  type ForecastSeriesPoint,
} from "@/lib/replenishment-forecast";
import "./forecast-detail.css";

export type ForecastDrawerProduct = {
  id: number;
  name: string;
  sku: string;
  supplierName?: string | null;
  risk?: string | null;
  confidence?: string | null;
  suggestedQuantity: number;
  demandShortfallQuantity?: number;
  candidateOrderQuantity?: number;
  coverageOnlyTarget?: boolean;
  leadTimeDays?: number | null;
  leadTimeSource?: string | null;
  caseQuantity?: number | null;
  recommendationStatus?: string | null;
  shortReason?: string | null;
  reason?: string | null;
  reasonParts?: string[];
  dataIssues?: string[];
  warnings?: string[];
};

type Props = {
  open: boolean;
  product: ForecastDrawerProduct | null;
  detail: ForecastDetail | null;
  loading: boolean;
  error: string | null;
  requestedCoverage: number;
  canOrder: boolean;
  disabledReason?: string | null;
  selected: boolean;
  onToggleSelect: () => void;
  onClose: () => void;
  onRetry: () => void;
};

type ChartPoint =
  | { kind: "history"; point: ForecastHistoryPoint; index: number }
  | { kind: "forecast"; point: ForecastSeriesPoint; index: number };

const VB = { w: 764, h: 330, l: 42, r: 12, t: 46, b: 34 } as const;
const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
const DAYS = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];

function parseDay(value: string): Date {
  return new Date(`${value}T00:00:00Z`);
}
function shortDay(value: string): string {
  const date = parseDay(value);
  return `${date.getUTCDate()} ${MONTHS[date.getUTCMonth()]}`;
}
function longDay(value: string): string {
  const date = parseDay(value);
  return `${DAYS[date.getUTCDay()]} ${date.getUTCDate()} ${MONTHS[date.getUTCMonth()]} ${date.getUTCFullYear()}`;
}
function amount(value: number, digits = 1): string {
  return value.toLocaleString("en-AU", { minimumFractionDigits: digits, maximumFractionDigits: digits });
}
function plainAmount(value: number): string {
  return Number.isInteger(value) ? String(value) : amount(value, 1);
}
function pctChange(recent: number, previous: number): number | null {
  if (!Number.isFinite(recent) || !Number.isFinite(previous) || previous <= 0) return null;
  return ((recent - previous) / previous) * 100;
}
function modelExplanation(model: string | null | undefined): string {
  switch (model) {
    case "seasonal_naive_ew_v1":
      return "Uses this product's seasonal weekday pattern, weighted toward recent demand.";
    case "recency_weighted_mean_v1":
      return "Weights recent observed demand more heavily. Suitable for intermittent sales where a seasonal pattern is not reliable.";
    case "two_stage_occurrence_v1":
      return "Combines how often the product sells with the average size of a sale.";
    case "rules_v1_weighted_velocity":
      return "Rules-based estimate: the latest 28 days count for 70% and the previous 28 days for 30%.";
    case "croston_sba_v1":
    case "tsb_v1":
      return "Intermittent-demand model that estimates the size of a sale and how often it occurs.";
    case "moving_average_7_v1":
      return "Average of the most recent seven completed sales days.";
    case "exponential_smoothing_v1":
      return "Recent days are weighted more heavily than older days.";
    case "seasonal_naive_v1":
      return "Repeats the product's recent seasonal pattern.";
    default:
      return "Forecast model selected for this product by the replenishment plan.";
  }
}

export function ForecastDetailDrawer({
  open, product, detail, loading, error, requestedCoverage, canOrder, disabledReason,
  selected, onToggleSelect, onClose, onRetry,
}: Props) {
  const closeRef = useRef<HTMLButtonElement>(null);
  useDialogFocus(open, onClose, detail?.productId ?? product?.id ?? "forecast-detail", closeRef);
  useEffect(() => {
    if (!open) return;
    const previous = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => { document.body.style.overflow = previous; };
  }, [open]);

  if (!open || !product) return null;
  const titleId = "forecast-detail-title";

  return (
    <>
      <div className="rfd-scrim" onClick={onClose} aria-hidden="true" />
      <aside className="rfd-drawer" role="dialog" aria-modal="true" aria-labelledby={titleId} aria-describedby={`${titleId}-meta`}>
        <header className="rfd-head">
          <div className="rfd-topline">
            <span className="rfd-kicker">Forecast detail · AI forecast v{detail?.modelVersion ?? "8"}</span>
            <button ref={closeRef} type="button" className="rfd-close" onClick={onClose} aria-label="Close forecast detail"><X size={18} aria-hidden="true" /></button>
          </div>
          <h2 id={titleId} className="rfd-title">{product.name}</h2>
          <div id={`${titleId}-meta`} className="rfd-meta">
            SKU {product.sku}{product.supplierName ? ` · ${product.supplierName}` : ""}
          </div>
          <div className="rfd-badges" aria-label="Forecast status">
            {product.risk === "HIGH" && <span className="rfd-pill rfd-pill-red">High risk</span>}
            {detail?.basis.confidence && <span className={`rfd-pill ${detail.basis.confidence === "LOW" ? "rfd-pill-amber" : "rfd-pill-green"}`}>{detail.basis.confidence.toLowerCase()} confidence</span>}
            {detail?.basis.quality === "CENSORED_DEMAND" && <span className="rfd-pill rfd-pill-blue">Stockout-adjusted</span>}
            {detail && !detail.forecast.applied && <span className="rfd-pill rfd-pill-grey">Rules estimate</span>}
          </div>
        </header>
        <div className="rfd-body">
          {(product.shortReason ?? product.reason) && <RecommendationRationale product={product} />}
          {loading && !detail ? (
            <div className="rfd-state" role="status"><RefreshCw size={17} className="rfd-spin" aria-hidden="true" />Loading forecast detail…</div>
          ) : error && !detail ? (
            <div className="rfd-state rfd-state-error" role="alert"><AlertTriangle size={17} aria-hidden="true" /><span>{error}</span><button type="button" className="rfd-btn" onClick={onRetry}>Try again</button></div>
          ) : detail ? (
            <ForecastDetailContent
              key={`${detail.productId}-${detail.generatedAt}`}
              product={product} detail={detail} requestedCoverage={requestedCoverage}
              canOrder={canOrder} disabledReason={disabledReason} selected={selected}
              onToggleSelect={onToggleSelect}
            />
          ) : (
            <div className="rfd-state" role="status">Open a product from the order queue to see its forecast.</div>
          )}
        </div>
      </aside>
    </>
  );
}

function ForecastDetailContent({
  product, detail, requestedCoverage, canOrder, disabledReason, selected, onToggleSelect,
}: {
  product: ForecastDrawerProduct; detail: ForecastDetail; requestedCoverage: number;
  canOrder: boolean; disabledReason?: string | null; selected: boolean; onToggleSelect: () => void;
}) {
  const [rangeDays, setRangeDays] = useState<28 | 56>(56);
  const [selectedIndex, setSelectedIndex] = useState<number | null>(null);

  const history = useMemo(() => detail.history?.points ?? [], [detail.history]);
  const visibleHistory = useMemo(() => rangeDays === 56 ? history : history.slice(-28), [history, rangeDays]);
  const forecast = useMemo(() => detail.forecast.applied ? detail.forecast.points : [], [detail.forecast]);
  const points: ChartPoint[] = useMemo(() => [
    ...visibleHistory.map((point, index) => ({ kind: "history" as const, point, index })),
    ...forecast.map((point, index) => ({ kind: "forecast" as const, point, index })),
  ], [visibleHistory, forecast]);
  const average = useMemo(() => trailingAverage(visibleHistory), [visibleHistory]);
  const warningLabels = detail.warnings.map(forecastWarningLabel).filter((value): value is string => Boolean(value));
  const calc = detail.calculation;
  const basis = detail.basis;
  const change = pctChange(basis.recent28Units, basis.previous28Units);
  const qty = plainAmount(calc.suggestedQuantity);
  const stock = calc.availableUnits ?? calc.onHand + calc.onOrder;
  const safetyBuffer = calc.safetyBufferUnits ?? 0;
  const targetUnits = calc.targetUnits ?? calc.forecastDemandUnits + safetyBuffer;
  const stillToCover = Math.max(0, targetUnits - stock);
  const demandGap = product.demandShortfallQuantity ?? stillToCover;
  const candidateOrder = product.candidateOrderQuantity ?? calc.suggestedQuantity;
  const withheldByChecks = Math.max(0, candidateOrder - calc.suggestedQuantity);
  const isCase = calc.caseQuantity != null && calc.caseQuantity > 1;
  const reviewDays = calc.reviewDays ?? requestedCoverage;
  const leadDaysUsed = calc.leadTimeDays ?? product.leadTimeDays ?? 0;
  const leadTimeAssumed = calc.leadTimeAssumed ?? product.leadTimeDays == null;
  const modelName = forecastModelLabel(basis.model);
  const canSelect = canOrder && product.suggestedQuantity > 0
    && (!product.recommendationStatus || product.recommendationStatus === "READY");
  const whyTitle = "Why this forecast";
  const leadEstimateExcluded = product.leadTimeDays == null
    && (product.warnings?.includes("LEAD_TIME_UNCONFIRMED") ?? false);

  return (
    <>
      <section className="rfd-quick" aria-label="Decision summary">
        <div className="rfd-quick-primary">
          <span className="rfd-quick-label">Suggested order</span>
          <div className="rfd-quick-value rfd-num">{qty} <small>units</small></div>
        </div>
        <div className="rfd-quick-metric"><span className="rfd-quick-label">Forecast / day</span><b className="rfd-num">{amount(calc.dailyDemand, 2)}</b><small>P50 avg over {calc.coverageDays} protection days</small></div>
        <div className="rfd-quick-metric"><span className="rfd-quick-label">On hand</span><b className="rfd-num">{plainAmount(calc.onHand)}</b><small>available now</small></div>
        <div className="rfd-quick-metric"><span className="rfd-quick-label">On order</span><b className="rfd-num">{plainAmount(calc.onOrder)}</b><small>included in cover</small></div>
        <div className="rfd-quick-metric"><span className="rfd-quick-label">Lead time</span>{product.leadTimeDays == null ? <b className="rfd-num rfd-lead-missing">{leadEstimateExcluded ? "Unconfirmed" : "Not recorded"}</b> : <b className="rfd-num">{product.leadTimeDays} days</b>}<small>{product.leadTimeDays == null ? (leadEstimateExcluded ? (product.leadTimeSource === "DERIVED_PO_DUE_DATE" ? "PO estimate excluded" : "unconfirmed value excluded") : "confirm with supplier") : (product.leadTimeSource === "MANUAL" ? "manually confirmed" : "recorded lead time")}</small></div>
        <button
          type="button" className={`rfd-btn rfd-btn-primary rfd-quick-action${selected ? " rfd-selected" : ""}`}
          onClick={onToggleSelect} disabled={!canSelect}
          title={!canOrder ? disabledReason ?? "Ordering is paused while stock data needs review." : undefined}
          aria-pressed={selected}
        >
          {selected ? <Check size={15} aria-hidden="true" /> : <Plus size={15} aria-hidden="true" />}
          {selected ? "Selected for order draft" : "Select for order draft"}
        </button>
      </section>
      {!canOrder && (
        <p className="rfd-order-off" role="status">
          <Info size={14} aria-hidden="true" />{disabledReason ?? "Ordering is paused while stock data needs review."}
        </p>
      )}

      <section className="rfd-chart-card" aria-labelledby="rfd-chart-title">
        <div className="rfd-chart-head">
          <div>
            <h3 id="rfd-chart-title">Daily demand</h3>
            <p>Last {visibleHistory.length} days actual{forecast.length ? ` · next ${forecast.length} days forecast` : ""} · units per day</p>
          </div>
          <div className="rfd-segmented" role="group" aria-label="History window">
            {([28, 56] as const).map((days) => (
              <button key={days} type="button" className={rangeDays === days ? "is-active" : undefined} aria-pressed={rangeDays === days} onClick={() => { setRangeDays(days); setSelectedIndex(null); }}>{days}D</button>
            ))}
          </div>
        </div>
        <div className="rfd-legend" aria-label="Chart legend">
          <span className="rfd-legend-item"><i className="rfd-swatch-bar" />Observed net sales</span>
          <span className="rfd-legend-item"><i className="rfd-swatch-line" />7-day average</span>
          <span className="rfd-legend-item"><i className="rfd-swatch-forecast" />Forecast p50</span>
          <span className="rfd-legend-item"><i className="rfd-swatch-band" />p50–p90 range</span>
          <span className="rfd-legend-item"><i className="rfd-swatch-stockout" />Stockout flag</span>
          <span className="rfd-legend-item"><i className="rfd-swatch-closed" />Closed day</span>
        </div>
        {visibleHistory.length === 0 ? (
          <div className="rfd-chart-empty" role="status">No daily sales history is available for this product in the current window.</div>
        ) : (
          <DemandChart
            points={points} historyLength={visibleHistory.length} history={visibleHistory}
            forecast={forecast} applied={detail.forecast.applied} average={average}
            effectiveCoverage={detail.forecast.effectiveCoverageDays}
            selectedIndex={selectedIndex} onSelect={setSelectedIndex}
          />
        )}
        <ChartCaption detail={detail} visibleHistory={visibleHistory} />
      </section>

      <div className="rfd-evidence-grid">
        <article className="rfd-evidence-card" aria-labelledby="rfd-why-title">
          <p className="rfd-kicker">{whyTitle}</p>
          <h4 id="rfd-why-title">{modelName}</h4>
          <p className="rfd-evidence-sub">{basis.model} · Forecast v{detail.modelVersion ?? "8"}</p>
          <p className="rfd-evidence-copy">
            {detail.forecast.applied
              ? `${modelExplanation(basis.model)} Uses ${basis.historyDays} days of completed net sales.`
              : "No usable AI forecast for this product, so the suggested quantity uses the rules-based demand estimate. The chart shows observed sales only."}
          </p>
          <div className="rfd-trend-stats">
            <div className="rfd-trend-stat"><span>Last 28 days</span><b className="rfd-num">{amount(basis.recent28Units, 0)} units</b></div>
            <div className="rfd-trend-stat"><span>Prior 28 days</span><b className="rfd-num">{amount(basis.previous28Units, 0)} units</b></div>
            <div className="rfd-trend-stat"><span>Change</span><b className={`rfd-num ${change != null && change >= 0 ? "rfd-up" : "rfd-down"}`}>{change == null ? "—" : `${change >= 0 ? "+" : ""}${amount(change, 1)}%`}</b></div>
            <div className="rfd-trend-stat"><span>Stockouts · 28d</span><b className="rfd-num">{basis.stockoutDaysLast28} days</b></div>
          </div>
        </article>
        <article className="rfd-evidence-card" aria-labelledby="rfd-calc-title">
          <p className="rfd-kicker">Decision arithmetic</p>
          <h4 id="rfd-calc-title">From coverage to {qty}</h4>
          <div className="rfd-calc-list">
            <div className="rfd-calc-row"><span>Central forecast · {amount(calc.dailyDemand, 2)}/day × {calc.coverageDays} protection days</span><b>{amount(calc.forecastDemandUnits, 1)} units</b></div>
            {safetyBuffer > 0 && <div className="rfd-calc-row"><span>P80 uncertainty buffer · upper vs central forecast</span><b>+ {amount(safetyBuffer, 1)} units</b></div>}
            <div className="rfd-calc-row"><span>Target stock · central forecast + P80 buffer</span><b>{amount(targetUnits, 1)} units</b></div>
            <div className="rfd-calc-row"><span>Stock already available · on hand {plainAmount(calc.onHand)} + on order {plainAmount(calc.onOrder)}</span><b>− {plainAmount(stock)} units</b></div>
            <div className="rfd-calc-row"><span>Demand gap · {amount(targetUnits, 1)} target − {plainAmount(stock)} available</span><b>{amount(demandGap, 1)} units</b></div>
            <div className="rfd-calc-row"><span>Candidate order · {isCase ? `full cases of ${plainAmount(calc.caseQuantity ?? 1)}` : "whole units"} and any supplier minimum</span><b>{amount(candidateOrder, 1)} units</b></div>
            {withheldByChecks > 0 && <div className="rfd-calc-row"><span>Held back by data checks</span><b>− {amount(withheldByChecks, 1)} units</b></div>}
            <p className="rfd-evidence-sub rfd-cover-note">
              {leadTimeAssumed
                ? `Lead time is not recorded, so the protection period uses the ${reviewDays}-day review coverage only and adds no lead-time days.`
                : `Protection period = ${reviewDays}-day review coverage + ${leadDaysUsed}-day recorded lead time = ${calc.coverageDays} days.`}
            </p>
          </div>
          <div className="rfd-calc-total"><span>Suggested order · final after data checks</span><b>{qty} units</b></div>
        </article>
      </div>

      {warningLabels.length > 0 && (
        <div className="rfd-warning" role="note">
          <AlertTriangle size={14} aria-hidden="true" />
          <span>{warningLabels.map((label) => <span key={label} className="rfd-warning-line">{label}</span>)}</span>
        </div>
      )}

      <details className="rfd-data-table">
        <summary>View daily values as a table</summary>
        <div className="rfd-data-scroll">
          <table>
            <thead><tr><th>Date</th><th>Type</th><th className="rfd-r">Net sales</th><th className="rfd-r">p50</th><th className="rfd-r">p80</th><th className="rfd-r">p90</th><th>Note</th></tr></thead>
            <tbody>
              {visibleHistory.map((point, index) => (
                <tr key={`h-${point.date}`}>
                  <td>{point.date}</td><td>Actual{!point.isComplete ? " · today so far" : ""}</td><td className="rfd-r rfd-num">{point.units}</td><td className="rfd-r">—</td><td className="rfd-r">—</td><td className="rfd-r">—</td>
                  <td>{point.isStockout ? "Stockout flagged" : point.isClosed ? "Closed" : average[index] != null ? `7-day avg ${amount(average[index] as number, 1)}` : "In progress"}</td>
                </tr>
              ))}
              {forecast.map((point) => (
                <tr key={`f-${point.date}`}>
                  <td>{point.date}</td><td>Forecast</td><td className="rfd-r">—</td><td className="rfd-r rfd-num">{amount(point.p50, 2)}</td><td className="rfd-r rfd-num">{amount(point.p80, 2)}</td><td className="rfd-r rfd-num">{amount(point.p90, 2)}</td>
                  <td>{point.isClosed ? "Closed" : forecast.indexOf(point) < detail.forecast.effectiveCoverageDays ? "Inside protection period" : "Beyond protection period"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>
      <div className="rfd-footnote"><span>Estimate, not a guarantee · Source: Orithos completed POS sales · Store time: {detail.history?.timezone ?? "store timezone"}</span></div>
    </>
  );
}

function recommendationIssueLabel(code: string): string {
  switch (code) {
    case "SUPPLIER_MISSING": return "Supplier missing";
    case "SUPPLIER_SELECTION_REQUIRED": return "Supplier selection needed";
    case "REVIEW_COST_PRICE": return "Purchase cost missing";
    case "REVIEW_SELLING_PRICE": return "Selling price missing";
    case "PRICE_BELOW_COST": return "Price below landed cost";
    case "NEGATIVE_STOCK": return "Negative on-hand stock";
    case "INVENTORY_RECORD_REPAIR": return "Stock record needs repair";
    case "RECENT_DEMAND_GAP": return "No recent sales";
    case "LEAD_TIME_MISSING": return "Lead time not recorded";
    case "LEAD_TIME_UNCONFIRMED": return "Lead time unconfirmed";
    case "FORECAST_UNAVAILABLE": return "AI forecast unavailable";
    case "RULES_FALLBACK": return "Rules estimate";
    case "STOCKOUT_ADJUSTED": return "Stockout-adjusted demand";
    case "LOW_CONFIDENCE": return "Low forecast confidence";
    default: return code.split("_").join(" ").toLowerCase();
  }
}

function RecommendationRationale({ product }: { product: ForecastDrawerProduct }) {
  const summary = product.shortReason ?? product.reason;
  if (!summary) return null;
  const statusLabel = product.recommendationStatus === "READY"
    ? "Ready for review"
    : product.recommendationStatus === "REVIEW_DATA"
      ? "Needs review"
      : product.recommendationStatus === "NO_DEMAND" ? "No order needed" : null;
  const checks = Array.from(new Set(product.dataIssues ?? []));
  const warnings = Array.from(new Set(product.warnings ?? []));
  const parts = (product.reasonParts ?? []).filter(Boolean);

  return (
    <section className="rfd-rationale" aria-labelledby="rfd-reason-title">
      <div className="rfd-rationale-head">
        <p className="rfd-kicker">Why this recommendation</p>
        {statusLabel && (
          <span className={`rfd-pill ${product.recommendationStatus === "REVIEW_DATA" ? "rfd-pill-amber" : product.recommendationStatus === "READY" ? "rfd-pill-green" : "rfd-pill-grey"}`}>
            {statusLabel}
          </span>
        )}
      </div>
      <h3 id="rfd-reason-title">{summary}</h3>
      {parts.length > 0 && (
        <ol className="rfd-rationale-steps">
          {parts.map((part) => <li key={part}>{part}</li>)}
        </ol>
      )}
      {(checks.length > 0 || warnings.length > 0) && (
        <div className="rfd-rationale-checks">
          {checks.map((code) => <span key={`issue-${code}`} className="rfd-check rfd-check-block">{recommendationIssueLabel(code)}</span>)}
          {warnings.map((code) => <span key={`warning-${code}`} className="rfd-check rfd-check-warn">{recommendationIssueLabel(code)}</span>)}
        </div>
      )}
    </section>
  );
}

function ChartCaption({ detail, visibleHistory }: { detail: ForecastDetail; visibleHistory: ForecastHistoryPoint[] }) {
  const flagged = visibleHistory.filter((point) => point.isStockout).length;
  const hasForecast = detail.forecast.applied && detail.forecast.points.length > 0;
  return (
    <div className="rfd-chart-caption">
      <span>{flagged > 0 ? <><strong>{flagged} stockout {flagged === 1 ? "day" : "days"}</strong> flagged in this window — treated as under-recorded demand, not as zero demand.</> : <>No stockout flags in the last 28 days.</>}</span>
      <span className="rfd-spacer" />
      <span>{hasForecast ? `Forecast from the same plan run · ${detail.forecast.effectiveCoverageDays}-day protection period` : "Observed sales only — no usable AI forecast for this product"}</span>
    </div>
  );
}

function DemandChart({
  points, historyLength, history, forecast, applied, average, effectiveCoverage, selectedIndex, onSelect,
}: {
  points: ChartPoint[]; historyLength: number; history: ForecastHistoryPoint[]; forecast: ForecastSeriesPoint[];
  applied: boolean; average: Array<number | null>; effectiveCoverage: number; selectedIndex: number | null;
  onSelect: (index: number | null) => void;
}) {
  const svgRef = useRef<SVGSVGElement>(null);
  const N = points.length;
  const innerW = VB.w - VB.l - VB.r;
  const innerH = VB.h - VB.t - VB.b;
  const slot = innerW / Math.max(1, N);
  const x = (index: number) => VB.l + (index + 0.5) * slot;
  const boundary = VB.l + historyLength * slot;

  let yMaxRaw = 0;
  for (const point of history) yMaxRaw = Math.max(yMaxRaw, point.units);
  for (const point of forecast) yMaxRaw = Math.max(yMaxRaw, point.p90);
  for (const value of average) yMaxRaw = Math.max(yMaxRaw, value ?? 0);
  let ticks: number[];
  if (yMaxRaw <= 4) ticks = [0, 1, 2, 3, 4];
  else if (yMaxRaw <= 6) ticks = [0, 2, 4, 6];
  else if (yMaxRaw <= 8) ticks = [0, 2, 4, 6, 8];
  else { const top = Math.ceil(yMaxRaw / 2) * 2; ticks = []; for (let value = 0; value <= top; value += 2) ticks.push(value); }
  const yMax = ticks[ticks.length - 1] ?? 1;
  const y = (value: number) => VB.t + innerH - (value / yMax) * innerH;
  const baseline = y(0);

  const avgPath = average.map((value, index) => {
    if (value == null || !history[index] || history[index].isClosed) return null;
    return `${index === 0 || average[index - 1] == null || history[index - 1]?.isClosed ? "M" : "L"} ${x(index).toFixed(2)} ${y(value).toFixed(2)}`;
  }).filter(Boolean).join(" ");

  const runs: number[][] = [];
  let run: number[] = [];
  forecast.forEach((point, index) => {
    if (point.isClosed) { if (run.length) { runs.push(run); run = []; } return; }
    run.push(index);
  });
  if (run.length) runs.push(run);
  const coverageEnd = VB.l + (historyLength + Math.min(effectiveCoverage, forecast.length)) * slot;

  function onPointerMove(event: ReactPointerEvent<SVGSVGElement>) {
    const rect = event.currentTarget.getBoundingClientRect();
    const px = ((event.clientX - rect.left) / rect.width) * VB.w;
    const index = Math.max(0, Math.min(N - 1, Math.floor((px - VB.l) / slot)));
    onSelect(index);
  }
  function onKeyDown(event: ReactKeyboardEvent<HTMLDivElement>) {
    if (event.key === "Escape") { onSelect(null); return; }
    if (event.key !== "ArrowLeft" && event.key !== "ArrowRight") return;
    event.preventDefault();
    const current = selectedIndex ?? historyLength - 1;
    const next = Math.max(0, Math.min(N - 1, current + (event.key === "ArrowRight" ? 1 : -1)));
    onSelect(next);
  }

  const tickIndexes = [0, Math.floor((historyLength - 1) / 2), historyLength - 1, historyLength + Math.round(Math.max(0, forecast.length - 1) * 0.5), N - 1]
    .filter((value, index, all) => value >= 0 && all.indexOf(value) === index && value < N);
  const tip = selectedIndex != null ? points[selectedIndex] : null;
  const tipX = selectedIndex != null ? x(selectedIndex) : 0;
  const tipValue = tip?.kind === "history" ? tip.point.units : tip?.kind === "forecast" ? tip.point.p50 : 0;

  return (
    <div className="rfd-chart-wrap" tabIndex={0} onKeyDown={onKeyDown} aria-label="Daily demand chart. Use left and right arrow keys to inspect days.">
      <svg
        ref={svgRef} className="rfd-chart-svg" viewBox={`0 0 ${VB.w} ${VB.h}`} role="img"
        aria-label={`Daily net sales for the last ${historyLength} days${applied && forecast.length ? ` with a ${forecast.length}-day demand forecast` : ""}. Bars are observed sales; the dark line is the 7-day average; the orange line is forecast p50 with a p50 to p90 band.`}
        onPointerMove={onPointerMove} onPointerLeave={() => onSelect(null)}
      >
        <defs>
          <pattern id="rfdPartialHatch" width="4" height="4" patternUnits="userSpaceOnUse" patternTransform="rotate(45)"><rect width="4" height="4" fill="#eef3f8" /><rect width="1.7" height="4" fill="#9aabba" /></pattern>
          <linearGradient id="rfdForecastWash" x1="0" x2="1" y1="0" y2="0"><stop offset="0" stopColor="#fff8f2" /><stop offset="1" stopColor="#fffdfb" /></linearGradient>
        </defs>
        {applied && forecast.length > 0 && (
          <>
            <rect x={boundary} y={VB.t} width={VB.w - VB.r - boundary} height={innerH} fill="url(#rfdForecastWash)" />
            <rect x={boundary} y={VB.t} width={Math.max(0, coverageEnd - boundary)} height={innerH} fill="rgba(240,90,23,.045)" />
            {coverageEnd > boundary + 14 && (
              <>
                <path d={`M ${boundary + 2} 25 v-4 H ${coverageEnd - 2} v4`} fill="none" stroke="#d77739" strokeWidth="1.15" />
                <text x={(boundary + coverageEnd) / 2} y="13" textAnchor="middle" fontSize="10.5" fontWeight="650" fill="#9a4a20">{effectiveCoverage}-day protection period</text>
                {VB.w - VB.r - coverageEnd > 46 && <text x={coverageEnd + 7} y="17" fontSize="9.5" fill="#9a8790">beyond protection</text>}
              </>
            )}
          </>
        )}
        {ticks.map((tick) => (
          <g key={`ytick-${tick}`}>
            <line x1={VB.l} x2={VB.w - VB.r} y1={y(tick)} y2={y(tick)} stroke={tick === 0 ? "#cfd8e3" : "#edf1f5"} strokeWidth="1" />
            <text x={VB.l - 9} y={y(tick) + 3.5} textAnchor="end" fontSize="10.5" fill="#7e8a9a">{tick}</text>
          </g>
        ))}
        <text x="2" y="14" fontSize="10" fill="#7e8a9a">units / day</text>
        <line x1={boundary} x2={boundary} y1={VB.t - 3} y2={baseline} stroke="#8d99a9" strokeWidth="1" strokeDasharray="2 3" />
        {history.map((point, index) => point.isClosed ? <rect key={`hc-${point.date}`} x={x(index) - slot / 2} y={VB.t} width={slot} height={innerH} fill="rgba(100,116,139,.10)" /> : null)}
        {forecast.map((point, index) => point.isClosed ? <rect key={`fc-${point.date}`} x={x(historyLength + index) - slot / 2} y={VB.t} width={slot} height={innerH} fill="rgba(100,116,139,.12)" /> : null)}
        {history.map((point, index) => (
          <g key={`bar-${point.date}`}>
            {point.units > 0 && !point.isClosed && (
              <rect x={x(index) - slot * 0.29} y={y(point.units)} width={Math.max(1, slot * 0.58)} height={Math.max(1.2, baseline - y(point.units))} rx="1" fill={point.isComplete ? "#91a2b4" : "url(#rfdPartialHatch)"} />
            )}
            {point.isStockout && (
              <path d={`M ${x(index)} ${baseline - 8.6} l 3.6 3.6 l -3.6 3.6 l -3.6 -3.6 Z`} fill="#fff" stroke="#b91c1c" strokeWidth="1.4" />
            )}
          </g>
        ))}
        {avgPath && <path d={avgPath} fill="none" stroke="#203247" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />}
        {applied && runs.map((segment, index) => {
          const band = `M ${segment.map((i) => `${x(historyLength + i).toFixed(2)} ${y(forecast[i].p90).toFixed(2)}`).join(" L ")} L ${[...segment].reverse().map((i) => `${x(historyLength + i).toFixed(2)} ${y(forecast[i].p50).toFixed(2)}`).join(" L ")} Z`;
          return <path key={`band-${index}`} d={band} fill="rgba(240,90,23,.145)" />;
        })}
        {applied && runs.map((segment, index) => {
          const split = segment.filter((i) => i < effectiveCoverage);
          const beyond = segment.filter((i) => i >= effectiveCoverage);
          const pathFor = (part: number[]) => part.length ? part.map((i, p) => `${p === 0 ? "M" : "L"} ${x(historyLength + i).toFixed(2)} ${y(forecast[i].p50).toFixed(2)}`).join(" ") : null;
          return (
            <g key={`p50-${index}`}>
              {split.length > 0 && <path d={pathFor(split) ?? undefined} fill="none" stroke="#c2410c" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" />}
              {beyond.length > 0 && <path d={pathFor(beyond) ?? undefined} fill="none" stroke="#c2410c" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" strokeDasharray="4 3" opacity=".58" />}
            </g>
          );
        })}
        {tickIndexes.map((index, position) => {
          const label = index === historyLength - 1 ? "Today" : (() => { const p = points[index]; return shortDay(p.point.date); })();
          const anchor = position === 0 ? "start" : position === tickIndexes.length - 1 ? "end" : "middle";
          return <text key={`xtick-${index}`} x={position === tickIndexes.length - 1 ? x(index) + 2 : x(index)} y={baseline + 19} textAnchor={anchor} fontSize="10.5" fontWeight={label === "Today" ? "700" : "500"} fill={label === "Today" ? "#263449" : "#798697"}>{label}</text>;
        })}
        {selectedIndex != null && tip && (
          <>
            <line x1={tipX} x2={tipX} y1={VB.t - 2} y2={baseline} stroke="#4e5f76" strokeWidth="1" strokeDasharray="3 3" />
            <circle cx={tipX} cy={y(tipValue)} r="3.2" fill="#fff" stroke={tip.kind === "forecast" ? "#c2410c" : "#203247"} strokeWidth="1.6" />
          </>
        )}
      </svg>
      {selectedIndex != null && tip && (
        <div className={`rfd-tip${tipX > VB.w * 0.66 ? " rfd-tip-left" : ""}`} role="status" style={{ left: `${Math.max(2, Math.min(88, (tipX / VB.w) * 100 + 1))}%`, top: 48 }}>
          {tip.kind === "history" ? (
            <>
              <span className="rfd-tip-date">{longDay(tip.point.date)}</span>
              <div className="rfd-tip-row"><span>Net sales</span><b>{tip.point.units} units</b></div>
              {average[tip.index] != null && <div className="rfd-tip-row"><span>7-day average</span><b>{amount(average[tip.index] as number, 1)} units</b></div>}
              {tip.point.isStockout ? <div className="rfd-tip-flag">Stockout flagged — recorded sales are censored, not zero demand.</div>
                : tip.point.isClosed ? <div className="rfd-tip-flag">Store closed — excluded from demand.</div>
                : !tip.point.isComplete ? <div className="rfd-tip-flag rfd-blue">Today is still in progress — don’t compare it like a full day.</div> : null}
            </>
          ) : (
            <>
              <span className="rfd-tip-date">{longDay(tip.point.date)} · forecast</span>
              {tip.point.isClosed ? <div className="rfd-tip-flag">Store closed — no demand forecast.</div> : (
                <>
                  <div className="rfd-tip-row"><span>p50</span><b>{amount(tip.point.p50, 2)} units</b></div>
                  <div className="rfd-tip-row"><span>p80</span><b>{amount(tip.point.p80, 2)} units</b></div>
                  <div className="rfd-tip-row"><span>p90</span><b>{amount(tip.point.p90, 2)} units</b></div>
                  <div className="rfd-tip-flag rfd-blue">{tip.index < effectiveCoverage ? `Inside the ${effectiveCoverage}-day protection period.` : "Beyond the protection period — shown for context only."}</div>
                </>
              )}
            </>
          )}
        </div>
      )}
    </div>
  );
}
