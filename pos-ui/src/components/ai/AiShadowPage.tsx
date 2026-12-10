"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { AlertTriangle, ArrowLeft, Download, RefreshCw, Search, Sparkles } from "lucide-react";
import { useAuth } from "@/lib/auth";
import {
  fetchRetailShadow,
  filterPricingLines,
  filterReplenishmentLines,
  dataGateLabel,
  dataGateTone,
  formatMargin,
  formatShadowDate,
  formatShadowMoney,
  formatShadowUnits,
  formatSignedMoney,
  pricingCsv,
  replenishmentCsv,
  shadowIssueLabel,
  shadowIssueRows,
  sortReplenishmentLines,
  supplierDisplay,
  topValueShare,
  type ShadowLine,
  type ShadowPricingLine,
  type ShadowSnapshot,
} from "@/lib/ai-retail-shadow";
import "./ai-shadow.css";

type Tab = "replenishment" | "pricing";
type RiskFilter = "ALL" | "HIGH" | "MEDIUM" | "LOW";
type SortKey = "risk" | "value" | "days";

/**
 * Read-only advisory surface for the retail-platform shadow run.
 *
 * <p>Every number comes from the platform snapshot; the POS ledger only adds
 * on-hand/on-order/lead time. There is deliberately no approve, edit, or order
 * action here — the owner reads, filters, and exports.
 */
export function AiShadowPage({ embedded = false }: { embedded?: boolean } = {}) {
  const { ready, hasPermission } = useAuth();
  const allowed = ready && hasPermission("stock.replenishment");
  const [snapshot, setSnapshot] = useState<ShadowSnapshot | null>(null);
  const [loading, setLoading] = useState(false);
  const [failed, setFailed] = useState(false);
  const [tab, setTab] = useState<Tab>("replenishment");
  const [query, setQuery] = useState("");
  const [risk, setRisk] = useState<RiskFilter>("ALL");
  const [criticalOnly, setCriticalOnly] = useState(false);
  const [actionableOnly, setActionableOnly] = useState(true);
  const [sort, setSort] = useState<SortKey>("risk");

  const load = useCallback((refresh: boolean) => {
    if (!allowed) return;
    setLoading(true);
    setFailed(false);
    fetchRetailShadow(refresh)
      .then((value) => setSnapshot(value))
      .catch(() => setFailed(true))
      .finally(() => setLoading(false));
  }, [allowed]);

  useEffect(() => {
    if (allowed) load(false);
  }, [allowed, load]);

  const replenishmentLines = useMemo(
    () => snapshot?.replenishment?.lines ?? [],
    [snapshot],
  );
  const pricingLines = useMemo(
    () => snapshot?.pricing?.lines ?? [],
    [snapshot],
  );

  const visibleLines = useMemo(
    () => sortReplenishmentLines(
      filterReplenishmentLines(replenishmentLines, { query, risk, criticalOnly, actionableOnly }),
      sort,
    ),
    [replenishmentLines, query, risk, criticalOnly, actionableOnly, sort],
  );
  const visiblePricing = useMemo(
    () => filterPricingLines(pricingLines, query),
    [pricingLines, query],
  );
  const skippedCount = replenishmentLines.filter((line) => !((line.suggestedUnits ?? 0) > 0)).length;

  if (!ready) {
    return <p className="ai-shadow-status">Loading…</p>;
  }
  if (!allowed) {
    return (
      <div className="ai-shadow-page">
        <div className="ai-shadow-empty">
          <AlertTriangle size={18} aria-hidden="true" />
          <p>You do not have permission to view replenishment suggestions.</p>
          <Link href="/dashboard">Back to dashboard</Link>
        </div>
      </div>
    );
  }

  return (
    <div className={`ai-shadow-page${embedded ? " is-embedded" : ""}`}>
      <header className="ai-shadow-header">
        <div className="ai-shadow-heading">
          {!embedded && (
            <Link href="/stock/replenishment" className="ai-shadow-back">
              <ArrowLeft size={16} aria-hidden="true" />
              Replenishment
            </Link>
          )}
          <h1>
            <Sparkles size={20} aria-hidden="true" />
            AI suggestions
            <span className="ai-shadow-badge">Shadow</span>
            <span className="ai-shadow-readonly">Read-only</span>
          </h1>
          <p className="ai-shadow-meta">
            {snapshot?.asOf
              ? `As of ${formatShadowDate(snapshot.asOf)} · ${snapshot.tenantId ?? ""}/${snapshot.storeId ?? ""}`
              : "Daily shadow run from the retail platform"}
          </p>
        </div>
        <div className="ai-shadow-actions">
          {embedded && (
            <Link href="/purchases?tab=replenishment&view=rules" className="ai-shadow-button">
              Rules preview
            </Link>
          )}
          <button
            type="button"
            className="ai-shadow-button"
            onClick={() => load(true)}
            disabled={loading}
          >
            <RefreshCw size={15} aria-hidden="true" className={loading ? "is-spinning" : undefined} />
            Refresh
          </button>
        </div>
      </header>

      {failed ? (
        <div className="ai-shadow-empty" role="status">
          <AlertTriangle size={18} aria-hidden="true" />
          <p>AI suggestions are temporarily unavailable.</p>
          <button type="button" className="ai-shadow-button" onClick={() => load(true)}>Try again</button>
        </div>
      ) : !snapshot && loading ? (
        <p className="ai-shadow-status" role="status">Loading today&apos;s shadow run…</p>
      ) : snapshot && !snapshot.enabled ? (
        <p className="ai-shadow-status" role="status">AI suggestions are not enabled for this store.</p>
      ) : snapshot && snapshot.state === "UNAVAILABLE" ? (
        <div className="ai-shadow-empty" role="status">
          <AlertTriangle size={18} aria-hidden="true" />
          <p>{snapshot.message ?? "AI suggestions are temporarily unavailable."}</p>
          <button type="button" className="ai-shadow-button" onClick={() => load(true)}>Try again</button>
        </div>
      ) : snapshot && snapshot.state === "NO_DATA" ? (
        <p className="ai-shadow-status" role="status">No shadow run recorded for this store yet.</p>
      ) : snapshot ? (
        <>
          <SummaryStrip snapshot={snapshot} />
          <nav className="ai-shadow-tabs" aria-label="Suggestion type">
            <button
              type="button"
              className={tab === "replenishment" ? "is-active" : undefined}
              onClick={() => setTab("replenishment")}
            >
              Replenishment <span>{replenishmentLines.length}</span>
            </button>
            <button
              type="button"
              className={tab === "pricing" ? "is-active" : undefined}
              onClick={() => setTab("pricing")}
            >
              Pricing <span>{pricingLines.length}</span>
            </button>
          </nav>

          <div className="ai-shadow-toolbar">
            <label className="ai-shadow-search">
              <Search size={15} aria-hidden="true" />
              <input
                type="search"
                value={query}
                onChange={(event) => setQuery(event.target.value)}
                placeholder={tab === "replenishment" ? "Search product, SKU or supplier" : "Search product, SKU or category"}
                aria-label="Search suggestions"
              />
            </label>
            {tab === "replenishment" ? (
              <>
                <select
                  value={risk}
                  onChange={(event) => setRisk(event.target.value as RiskFilter)}
                  aria-label="Filter by risk"
                >
                  <option value="ALL">All risk levels</option>
                  <option value="HIGH">High risk</option>
                  <option value="MEDIUM">Medium risk</option>
                  <option value="LOW">Low risk</option>
                </select>
                <label className="ai-shadow-check">
                  <input
                    type="checkbox"
                    checked={criticalOnly}
                    onChange={(event) => setCriticalOnly(event.target.checked)}
                  />
                  Under 7 days only
                </label>
                <label className="ai-shadow-check">
                  <input
                    type="checkbox"
                    checked={actionableOnly}
                    onChange={(event) => setActionableOnly(event.target.checked)}
                  />
                  Actionable only
                </label>
                <select
                  value={sort}
                  onChange={(event) => setSort(event.target.value as SortKey)}
                  aria-label="Sort suggestions"
                >
                  <option value="risk">Sort: risk</option>
                  <option value="value">Sort: value</option>
                  <option value="days">Sort: days of stock</option>
                </select>
              </>
            ) : null}
            <button
              type="button"
              className="ai-shadow-button"
              onClick={() => {
                if (tab === "replenishment") {
                  downloadCsv(`ai-replenishment-${snapshot.asOf ?? "today"}.csv`, replenishmentCsv(visibleLines));
                } else {
                  downloadCsv(`ai-pricing-${snapshot.asOf ?? "today"}.csv`, pricingCsv(visiblePricing));
                }
              }}
            >
              <Download size={15} aria-hidden="true" />
              Export CSV
            </button>
          </div>

          {tab === "replenishment" ? (
            <>
              {actionableOnly && skippedCount > 0 ? (
                <p className="ai-shadow-skip-note">
                  {skippedCount} rows need data (missing supplier or cost) and are hidden. Untick
                  &ldquo;Actionable only&rdquo; to review them.
                </p>
              ) : null}
              <ReplenishmentTable lines={visibleLines} total={replenishmentLines.length} />
            </>
          ) : (
            <PricingTable lines={visiblePricing} total={pricingLines.length} />
          )}

          <p className="ai-shadow-note">
            Shadow mode · the AI never creates purchase orders or changes prices. Values are estimates from the
            retail platform and should be checked against the shelf before ordering.
          </p>
        </>
      ) : null}
    </div>
  );
}

function SummaryStrip({ snapshot }: { snapshot: ShadowSnapshot }) {
  const summary = snapshot.replenishment?.summary;
  const metrics = snapshot.metrics;
  const issues = shadowIssueRows(summary);
  return (
    <section className="ai-shadow-summary" aria-label="Run summary">
      <div className="ai-shadow-stat">
        <span>SKUs to order</span>
        <strong>{summary ? summary.skusToOrder : "—"}</strong>
      </div>
      <div className="ai-shadow-stat">
        <span>Units</span>
        <strong>{summary ? formatShadowUnits(summary.unitsToOrder) : "—"}</strong>
      </div>
      <div className="ai-shadow-stat">
        <span>Value ex GST</span>
        <strong>{summary ? formatShadowMoney(summary.orderValueExGst) : "—"}</strong>
      </div>
      <div className="ai-shadow-stat ai-shadow-stat-wide">
        <span>Data admission</span>
        <strong>
          {snapshot.readiness?.forecast?.mode ?? "—"} / {snapshot.readiness?.replenishment?.mode ?? "—"} /{" "}
          {snapshot.readiness?.pricing?.mode ?? "—"}
        </strong>
        <small>
          {metrics?.inventoryDays != null
            ? `Inventory ${formatShadowUnits(metrics.inventoryDays)} / ${formatShadowUnits(metrics.inventoryRequiredDays ?? 28)} days`
            : "Inventory history unavailable"}
        </small>
      </div>
      <ul className="ai-shadow-issues" aria-label="Data gaps">
        {issues.map((row) => (
          <li key={row.key} className={row.count === 0 ? "is-zero" : undefined}>
            {row.label} <strong>{row.count}</strong>
          </li>
        ))}
      </ul>
      {snapshot.dataGate ? (
        <p className={`ai-shadow-gate is-${dataGateTone(snapshot.dataGate.status)}`}>
          {dataGateLabel(snapshot.dataGate)}
        </p>
      ) : null}
      {snapshot.warnings?.length ? (
        <p className="ai-shadow-warning" role="alert">
          <AlertTriangle size={14} aria-hidden="true" />
          {snapshot.warnings.join(" · ")}
        </p>
      ) : null}
    </section>
  );
}

function ReplenishmentTable({ lines, total }: { lines: ShadowLine[]; total: number }) {
  if (!lines.length) {
    return <p className="ai-shadow-status" role="status">No suggestions match these filters.</p>;
  }
  return (
    <div className="ai-shadow-table-wrap">
      <p className="ai-shadow-table-meta">
        Showing {lines.length} of {total} · top 20 rows cover {topValueShare(lines, 20)}% of suggested value
      </p>
      <table className="ai-shadow-table">
        <thead>
          <tr>
            <th scope="col">Product</th>
            <th scope="col" className="is-num">On hand</th>
            <th scope="col" className="is-num">Days</th>
            <th scope="col" className="is-num">Demand / day</th>
            <th scope="col" className="is-num">Suggested</th>
            <th scope="col" className="is-num">Value</th>
            <th scope="col">Supplier</th>
            <th scope="col">Risk</th>
            <th scope="col">Notes</th>
          </tr>
        </thead>
        <tbody>
          {lines.map((line, index) => (
            <tr key={line.skuId ?? index}>
              <td>
                <span className="ai-shadow-name">{line.name ?? line.skuId ?? "Unknown product"}</span>
                <span className="ai-shadow-sku">{line.skuId ?? ""}</span>
              </td>
              <td className="is-num">{formatCount(line.onHand)}</td>
              <td className="is-num">{formatDays(line.daysOfStock)}</td>
              <td className="is-num">{formatRate(line.demandPerDay)}</td>
              <td className="is-num">{formatShadowUnits(line.suggestedUnits)}</td>
              <td className="is-num">{formatShadowMoney(line.orderValueExGst)}</td>
              <td>
                <span>{supplierDisplay(line)}</span>
                {line.leadTimeDays != null ? <span className="ai-shadow-sku">{line.leadTimeDays} day lead</span> : null}
              </td>
              <td><RiskBadge risk={line.risk} /></td>
              <td>
                {line.issues?.length
                  ? line.issues.map(shadowIssueLabel).join(", ")
                  : line.confidence !== "HIGH"
                    ? `${line.confidence} confidence`
                    : "—"}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function PricingTable({ lines, total }: { lines: ShadowPricingLine[]; total: number }) {
  if (!lines.length) {
    return <p className="ai-shadow-status" role="status">No pricing suggestions match these filters.</p>;
  }
  return (
    <div className="ai-shadow-table-wrap">
      <p className="ai-shadow-table-meta">Showing {lines.length} of {total} review candidates</p>
      <table className="ai-shadow-table">
        <thead>
          <tr>
            <th scope="col">Product</th>
            <th scope="col" className="is-num">Current</th>
            <th scope="col" className="is-num">Suggested</th>
            <th scope="col" className="is-num">Delta</th>
            <th scope="col" className="is-num">Margin now → new</th>
            <th scope="col" className="is-num">Floor</th>
            <th scope="col" className="is-num">Stock</th>
            <th scope="col">Reason</th>
          </tr>
        </thead>
        <tbody>
          {lines.map((line, index) => (
            <tr key={line.skuId ?? index}>
              <td>
                <span className="ai-shadow-name">{line.name ?? line.skuId ?? "Unknown product"}</span>
                <span className="ai-shadow-sku">{line.category ?? line.skuId ?? ""}</span>
              </td>
              <td className="is-num">{formatShadowMoney(line.currentPriceIncGst)}</td>
              <td className="is-num">{formatShadowMoney(line.suggestedPriceIncGst)}</td>
              <td className={line.deltaIncGst && Number.parseFloat(line.deltaIncGst) < 0 ? "is-num is-down" : "is-num is-up"}>
                {formatSignedMoney(line.deltaIncGst)}
              </td>
              <td className="is-num">
                {formatMargin(line.currentMargin)} → {formatMargin(line.suggestedMargin)}
              </td>
              <td className="is-num">{formatShadowMoney(line.floorPriceIncGst)}</td>
              <td className="is-num">{formatCount(line.stockUnits)}</td>
              <td>{line.reasons?.length ? line.reasons.join(", ") : "—"}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function RiskBadge({ risk }: { risk: string }) {
  const normalized = (risk || "UNKNOWN").toLowerCase();
  return <span className={`ai-shadow-risk ai-shadow-risk-${normalized}`}>{risk}</span>;
}

function formatCount(value: number | null | undefined): string {
  return value == null || !Number.isFinite(value) ? "—" : formatShadowUnits(value);
}

function formatDays(value: number | null | undefined): string {
  if (value == null || !Number.isFinite(value)) return "—";
  return value >= 100 ? "99+" : value.toFixed(1);
}

function formatRate(value: number | null | undefined): string {
  if (value == null || !Number.isFinite(value)) return "—";
  return value < 0.1 ? "<0.1" : value.toFixed(1);
}

function downloadCsv(filename: string, content: string) {
  const blob = new Blob([content], { type: "text/csv;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = filename;
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  URL.revokeObjectURL(url);
}
