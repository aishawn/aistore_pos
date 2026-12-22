"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { AlertTriangle, ArrowLeft, Download, FileText, RefreshCw, Search, Sparkles } from "lucide-react";
import { useAuth } from "@/lib/auth";
import {
  clearReplenishmentMark,
  createAiReplenishmentDraft,
  fetchReplenishmentMarks,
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
  markIndex,
  markLabel,
  pricingCsv,
  replenishmentCsv,
  saveReplenishmentMark,
  shadowIssueLabel,
  shadowIssueRows,
  sortReplenishmentLines,
  supplierDisplay,
  topValueShare,
  type ReplenishmentMark,
  type ReplenishmentMarkKind,
  type ShadowLine,
  type ShadowDraftResult,
  type ShadowPricingLine,
  type ShadowSnapshot,
} from "@/lib/ai-retail-shadow";
import "./ai-shadow.css";

type Tab = "replenishment" | "pricing";
type RiskFilter = "ALL" | "HIGH" | "MEDIUM" | "LOW";
type SortKey = "risk" | "value" | "days";

const AI_EXTRA_COLUMNS = ["onHand", "days", "demand", "value", "supplier", "risk", "notes"] as const;
type AiExtraColumn = (typeof AI_EXTRA_COLUMNS)[number];
const AI_COLUMN_LABELS: Record<AiExtraColumn, string> = {
  onHand: "On hand",
  days: "Days",
  demand: "Demand / day",
  value: "Value",
  supplier: "Supplier",
  risk: "Risk",
  notes: "Notes",
};
const DEFAULT_AI_COLUMNS: Record<AiExtraColumn, boolean> = {
  onHand: true,
  days: true,
  demand: true,
  value: true,
  supplier: true,
  risk: true,
  notes: true,
};
const AI_COLUMNS_KEY = "orithos.ai-shadow.columns";
const AI_VIEWS_KEY = "orithos.ai-shadow.views";
type AiView = {
  id: string;
  name: string;
  columns: Record<AiExtraColumn, boolean>;
  risk: RiskFilter;
  sort: SortKey;
};

/**
 * Read-only advisory surface for the retail-platform shadow run.
 *
 * <p>Every number comes from the platform snapshot; the POS ledger only adds
 * on-hand/on-order/lead time. There is deliberately no approve, edit, or order
 * action here — the owner reads, filters, and exports.
 */
export function AiShadowPage({ embedded = false, pricingOnly = false, adminBenchmark = false }: {
  embedded?: boolean; pricingOnly?: boolean; adminBenchmark?: boolean;
} = {}) {
  const router = useRouter();
  const { ready, hasPermission, user } = useAuth();
  const allowed = ready && hasPermission("stock.replenishment");
  const isAdmin = user?.isAdmin === true;
  const [snapshot, setSnapshot] = useState<ShadowSnapshot | null>(null);
  const [loading, setLoading] = useState(false);
  const [failed, setFailed] = useState(false);
  const [tab, setTab] = useState<Tab>(pricingOnly ? "pricing" : "replenishment");
  const [query, setQuery] = useState("");
  const [risk, setRisk] = useState<RiskFilter>("ALL");
  const [criticalOnly, setCriticalOnly] = useState(false);
  const [actionableOnly, setActionableOnly] = useState(true);
  const [sort, setSort] = useState<SortKey>("risk");
  const [columns, setColumns] = useState<Record<AiExtraColumn, boolean>>(DEFAULT_AI_COLUMNS);
  const [columnsOpen, setColumnsOpen] = useState(false);
  const [views, setViews] = useState<AiView[]>([]);
  const [viewsOpen, setViewsOpen] = useState(false);
  const [viewName, setViewName] = useState("");
  const [marks, setMarks] = useState<Record<string, ReplenishmentMark>>({});
  const [showMarked, setShowMarked] = useState(false);
  const [markBusy, setMarkBusy] = useState<string | null>(null);
  const [markError, setMarkError] = useState<string | null>(null);
  const [draftOpen, setDraftOpen] = useState(false);
  const [draftBusy, setDraftBusy] = useState(false);
  const [draftError, setDraftError] = useState<string | null>(null);
  const [draftResult, setDraftResult] = useState<ShadowDraftResult | null>(null);

  const load = useCallback((refresh: boolean) => {
    if (!allowed) return;
    setLoading(true);
    setFailed(false);
    Promise.all([
      fetchRetailShadow(refresh),
      fetchReplenishmentMarks().catch(() => [] as ReplenishmentMark[]),
    ])
      .then(([value, markValues]) => {
        setSnapshot(value);
        setMarks(markIndex(markValues));
      })
      .catch(() => setFailed(true))
      .finally(() => setLoading(false));
  }, [allowed]);

  useEffect(() => {
    if (allowed) load(false);
  }, [allowed, load]);

  useEffect(() => {
    if (ready && allowed && !pricingOnly && !isAdmin) router.replace("/stock/replenishment");
  }, [allowed, isAdmin, pricingOnly, ready, router]);

  useEffect(() => {
    try {
      const raw = window.localStorage.getItem(AI_COLUMNS_KEY);
      if (raw) setColumns({ ...DEFAULT_AI_COLUMNS, ...(JSON.parse(raw) as Partial<Record<AiExtraColumn, boolean>>) });
    } catch {
      /* ignore malformed or unavailable storage */
    }
    try {
      const raw = window.localStorage.getItem(AI_VIEWS_KEY);
      if (raw) setViews(JSON.parse(raw) as AiView[]);
    } catch {
      /* ignore malformed or unavailable storage */
    }
  }, []);

  const toggleColumn = (key: AiExtraColumn) => {
    setColumns((current) => {
      const next = { ...current, [key]: !current[key] };
      try {
        window.localStorage.setItem(AI_COLUMNS_KEY, JSON.stringify(next));
      } catch {
        /* ignore unavailable storage */
      }
      return next;
    });
  };
  const persistViews = (next: AiView[]) => {
    setViews(next);
    try {
      window.localStorage.setItem(AI_VIEWS_KEY, JSON.stringify(next));
    } catch {
      /* ignore unavailable storage */
    }
  };
  const saveView = () => {
    const name = viewName.trim();
    if (!name) return;
    persistViews([...views.filter((view) => view.name !== name), { id: `${Date.now()}`, name, columns, risk, sort }]);
    setViewName("");
  };
  const applyView = (view: AiView) => {
    setColumns({ ...DEFAULT_AI_COLUMNS, ...view.columns });
    setRisk(view.risk);
    setSort(view.sort);
    setViewsOpen(false);
  };
  const deleteView = (id: string) => persistViews(views.filter((view) => view.id !== id));

  const replenishmentLines = useMemo(
    () => snapshot?.replenishment?.lines ?? [],
    [snapshot],
  );
  const pricingLines = useMemo(
    () => snapshot?.pricing?.lines ?? [],
    [snapshot],
  );

  const filteredLines = useMemo(
    () => sortReplenishmentLines(
      filterReplenishmentLines(replenishmentLines, { query, risk, criticalOnly, actionableOnly }),
      sort,
    ),
    [replenishmentLines, query, risk, criticalOnly, actionableOnly, sort],
  );
  const visibleLines = useMemo(
    () => (showMarked ? filteredLines : filteredLines.filter((line) => !(line.skuId && marks[line.skuId]))),
    [filteredLines, showMarked, marks],
  );
  const markedCount = useMemo(
    () => replenishmentLines.filter((line) => Boolean(line.skuId && marks[line.skuId])).length,
    [replenishmentLines, marks],
  );
  const applyMark = (line: ShadowLine, mark: ReplenishmentMarkKind) => {
    const skuId = line.skuId;
    if (!skuId) return;
    setMarkBusy(skuId);
    setMarkError(null);
    saveReplenishmentMark({
      skuId,
      productName: line.name,
      mark,
      quantity: line.suggestedUnits ?? null,
    })
      .then((saved) => setMarks((current) => ({ ...current, [saved.skuId]: saved })))
      .catch(() => setMarkError("Could not save that mark. Try again."))
      .finally(() => setMarkBusy(null));
  };
  const clearMark = (skuId: string) => {
    setMarkBusy(skuId);
    setMarkError(null);
    clearReplenishmentMark(skuId)
      .then(() => setMarks((current) => {
        const next = { ...current };
        delete next[skuId];
        return next;
      }))
      .catch(() => setMarkError("Could not clear that mark. Try again."))
      .finally(() => setMarkBusy(null));
  };
  const visiblePricing = useMemo(
    () => filterPricingLines(pricingLines, query),
    [pricingLines, query],
  );
  const skippedCount = replenishmentLines.filter((line) => !((line.suggestedUnits ?? 0) > 0)).length;
  const replenishmentMode = snapshot?.readiness?.replenishment?.mode
    ?? snapshot?.replenishment?.mode;
  const executable = replenishmentMode === "EXECUTABLE";
  const recommendationId = snapshot?.replenishment?.recommendationId ?? null;
  const submitDraft = () => {
    if (!recommendationId) return;
    setDraftBusy(true);
    setDraftError(null);
    createAiReplenishmentDraft(recommendationId)
      .then((result) => {
        setDraftResult(result);
        setDraftOpen(false);
      })
      .catch((error) => {
        setDraftError(error instanceof Error ? error.message : "Could not create the draft purchase orders.");
      })
      .finally(() => setDraftBusy(false));
  };

  if (!ready) {
    return <p className="ai-shadow-status">Loading…</p>;
  }
  if (!pricingOnly && !isAdmin) {
    return <p className="ai-shadow-status" role="status">Redirecting to Replenishment…</p>;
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
            {pricingOnly ? "Pricing suggestions" : adminBenchmark ? "AI shadow benchmark" : "AI suggestions"}
            {pricingOnly ? <span className="ai-shadow-readonly">Read-only</span> : <><span className="ai-shadow-badge">{adminBenchmark ? "Benchmark" : executable ? "Draft approval" : "Shadow"}</span><span className="ai-shadow-readonly">{adminBenchmark ? "Read-only" : executable ? "Human approval" : "Read-only"}</span></>}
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
          {!pricingOnly && <SummaryStrip snapshot={snapshot} />}
          {!pricingOnly && <nav className="ai-shadow-tabs" aria-label="Suggestion type">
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
          </nav>}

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
                <button type="button" className="ai-shadow-button" onClick={() => setColumnsOpen((value) => !value)} aria-expanded={columnsOpen}>
                  Columns
                </button>
                <button type="button" className="ai-shadow-button" onClick={() => setViewsOpen((value) => !value)} aria-expanded={viewsOpen}>
                  Views
                </button>
                <button
                  type="button"
                  className={`ai-shadow-button${showMarked ? " is-active" : ""}`}
                  onClick={() => setShowMarked((value) => !value)}
                  aria-pressed={showMarked}
                >
                  Marked{markedCount ? ` (${markedCount})` : ""}
                </button>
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

          {tab === "replenishment" && draftResult ? (
            <DraftResultPanel result={draftResult} />
          ) : null}

          {tab === "replenishment" && executable && recommendationId && replenishmentLines.length && !draftResult && !adminBenchmark ? (
            <section className="ai-shadow-draft-panel">
              <div>
                <h2>Ready for human approval</h2>
                <p>
                  Approve up to the top 100 eligible lines to create OPEN draft purchase orders grouped by
                  supplier. The first pilot is capped at the top 10 supplier purchase orders. Lines without a
                  usable LANDED or Shopfront cost, a POS mapping, or marked Ordered/Ignored are excluded.
                  Nothing is sent to a supplier.
                </p>
              </div>
              <button
                type="button"
                className="ai-shadow-button ai-shadow-draft-button"
                onClick={() => {
                  setDraftError(null);
                  setDraftOpen(true);
                }}
              >
                <FileText size={15} aria-hidden="true" />
                Review draft PO
              </button>
            </section>
          ) : null}

          {tab === "replenishment" && columnsOpen ? (
            <div className="ai-shadow-panel">
              {AI_EXTRA_COLUMNS.map((key) => (
                <label key={key} className="ai-shadow-check">
                  <input type="checkbox" checked={columns[key]} onChange={() => toggleColumn(key)} />
                  {AI_COLUMN_LABELS[key]}
                </label>
              ))}
              <span className="ai-shadow-panel-note">Saved on this device</span>
            </div>
          ) : null}

          {tab === "replenishment" && viewsOpen ? (
            <div className="ai-shadow-panel ai-shadow-views">
              <div className="ai-shadow-view-save">
                <label>
                  <span>Save current view</span>
                  <input
                    value={viewName}
                    onChange={(event) => setViewName(event.target.value)}
                    placeholder="e.g. High risk spirits"
                    aria-label="View name"
                  />
                </label>
                <button type="button" className="ai-shadow-button" onClick={saveView} disabled={!viewName.trim()}>
                  Save
                </button>
              </div>
              {views.length ? (
                <ul>
                  {views.map((view) => (
                    <li key={view.id}>
                      <button type="button" onClick={() => applyView(view)}>{view.name}</button>
                      <button type="button" onClick={() => deleteView(view.id)} aria-label={`Delete ${view.name}`}>Delete</button>
                    </li>
                  ))}
                </ul>
              ) : (
                <p className="ai-shadow-panel-note">No saved views yet.</p>
              )}
            </div>
          ) : null}

          {tab === "replenishment" ? (
            <>
              {actionableOnly && skippedCount > 0 ? (
                <p className="ai-shadow-skip-note">
                  {skippedCount} rows need data (missing supplier or cost) and are hidden. Untick
                  &ldquo;Actionable only&rdquo; to review them.
                </p>
              ) : null}
              {markedCount > 0 && !showMarked ? (
                <p className="ai-shadow-skip-note">
                  {markedCount} row{markedCount === 1 ? "" : "s"} marked as ordered or ignored and hidden.
                  Press &ldquo;Marked&rdquo; to review or undo.
                </p>
              ) : null}
              {markError ? (
                <p className="ai-shadow-mark-error" role="alert">{markError}</p>
              ) : null}
              <ReplenishmentTable
                lines={visibleLines}
                total={replenishmentLines.length}
                columns={columns}
                marks={marks}
                markBusy={markBusy}
                onMark={applyMark}
                onUndo={clearMark}
              />
            </>
          ) : (
            <PricingTable lines={visiblePricing} total={pricingLines.length} />
          )}

          <p className="ai-shadow-note">
            {pricingOnly
              ? "Read-only pricing suggestions from the retail platform. Pricing is separate from replenishment and never creates a purchase order or changes a price automatically."
              : adminBenchmark
                ? "Administrator benchmark only · the retail-platform shadow run is a comparison view. The operator ordering path is Stock → Replenishment (native Draft RFQ)."
                : executable
              ? "Human approval required · draft purchase orders stay OPEN and are never sent to a supplier. The AI never changes prices. Values are estimates from the retail platform and should be checked against the shelf before ordering."
              : "Shadow mode · the AI never creates purchase orders or changes prices. Values are estimates from the retail platform and should be checked against the shelf before ordering. “Ordered” and “Ignored” only hide a row on this page; nothing is sent to the supplier."}
          </p>
        </>
      ) : null}

      {draftOpen ? (
        <div
          className="ai-shadow-modal-backdrop"
          role="presentation"
          onClick={() => {
            if (!draftBusy) setDraftOpen(false);
          }}
        >
          <div
            className="ai-shadow-modal"
            role="dialog"
            aria-modal="true"
            aria-labelledby="ai-draft-title"
            onClick={(event) => event.stopPropagation()}
          >
            <h2 id="ai-draft-title">Approve draft purchase orders</h2>
            <p>
              This creates OPEN draft purchase orders in Orithos for up to the top 100 eligible AI lines by
              value, grouped by supplier. The first pilot is limited to the top 10 supplier groups; lower-value
              groups are excluded and reported in the result. Nothing is sent to a supplier.
            </p>
            <ul>
              <li>
                Only lines with a usable LANDED or Shopfront cost and a native POS product/supplier mapping are
                included.
              </li>
              <li>Lines marked Ordered or Ignored are excluded.</li>
              <li>Lower-value supplier groups beyond the 10-PO first-pilot limit are excluded.</li>
              <li>Recommendation {recommendationId} · as of {formatShadowDate(snapshot?.replenishment?.asOf)}.</li>
            </ul>
            {draftError ? (
              <p className="ai-shadow-mark-error" role="alert">{draftError}</p>
            ) : null}
            <div className="ai-shadow-modal-actions">
              <button
                type="button"
                className="ai-shadow-button"
                onClick={() => setDraftOpen(false)}
                disabled={draftBusy}
              >
                Cancel
              </button>
              <button
                type="button"
                className="ai-shadow-button ai-shadow-draft-button"
                onClick={submitDraft}
                disabled={draftBusy}
              >
                {draftBusy ? "Creating drafts…" : "Approve & create drafts"}
              </button>
            </div>
          </div>
        </div>
      ) : null}
    </div>
  );
}

function DraftResultPanel({ result }: { result: ShadowDraftResult }) {
  return (
    <section className="ai-shadow-draft-result" role="status">
      <h2>{result.replayed ? "Draft POs already created" : "Draft POs created"}</h2>
      <p>
        {result.includedLines} line{result.includedLines === 1 ? "" : "s"} · {result.supplierCount} supplier
        {result.supplierCount === 1 ? "" : "s"} · {formatShadowMoney(result.totalValueExGst)} ex GST · approved
        by {result.approvedBy}
      </p>
      {result.orders.length ? (
        <ul className="ai-shadow-draft-orders">
          {result.orders.map((order) => (
            <li key={order.id}>
              <a href={`/orders/${order.id}/view`} target="_blank" rel="noreferrer">
                {order.invoiceNumber}
              </a>
              <span>
                {order.supplierName} · {order.lineCount} line{order.lineCount === 1 ? "" : "s"} ·{" "}
                {formatShadowMoney(order.totalCost)}
              </span>
            </li>
          ))}
        </ul>
      ) : null}
      {result.messages.length ? (
        <ul className="ai-shadow-draft-messages">
          {result.messages.map((message) => (
            <li key={message}>{message}</li>
          ))}
        </ul>
      ) : null}
    </section>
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

function ReplenishmentTable({
  lines,
  total,
  columns,
  marks,
  markBusy,
  onMark,
  onUndo,
}: {
  lines: ShadowLine[];
  total: number;
  columns: Record<AiExtraColumn, boolean>;
  marks: Record<string, ReplenishmentMark>;
  markBusy: string | null;
  onMark: (line: ShadowLine, mark: ReplenishmentMarkKind) => void;
  onUndo: (skuId: string) => void;
}) {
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
            {columns.onHand && <th scope="col" className="is-num">On hand</th>}
            {columns.days && <th scope="col" className="is-num">Days</th>}
            {columns.demand && <th scope="col" className="is-num">Demand / day</th>}
            <th scope="col" className="is-num">Suggested</th>
            {columns.value && <th scope="col" className="is-num">Value</th>}
            {columns.supplier && <th scope="col">Supplier</th>}
            {columns.risk && <th scope="col">Risk</th>}
            {columns.notes && <th scope="col">Notes</th>}
            <th scope="col" className="is-mark">Action</th>
          </tr>
        </thead>
        <tbody>
          {lines.map((line, index) => {
            const mark = line.skuId ? marks[line.skuId] : undefined;
            const busy = Boolean(line.skuId && markBusy === line.skuId);
            return (
              <tr key={line.skuId ?? index} className={mark ? "is-marked" : undefined}>
                <td>
                  <span className="ai-shadow-name">{line.name ?? line.skuId ?? "Unknown product"}</span>
                  <span className="ai-shadow-sku">{line.skuId ?? ""}</span>
                </td>
                {columns.onHand && <td className="is-num">{formatCount(line.onHand)}</td>}
                {columns.days && <td className="is-num">{formatDays(line.daysOfStock)}</td>}
                {columns.demand && <td className="is-num">{formatRate(line.demandPerDay)}</td>}
                <td className="is-num">{formatShadowUnits(line.suggestedUnits)}</td>
                {columns.value && <td className="is-num">{formatShadowMoney(line.orderValueExGst)}</td>}
                {columns.supplier && (
                  <td>
                    <span>{supplierDisplay(line)}</span>
                    {line.leadTimeDays != null ? <span className="ai-shadow-sku">{line.leadTimeDays} day lead</span> : null}
                  </td>
                )}
                {columns.risk && <td><RiskBadge risk={line.risk} /></td>}
                {columns.notes && (
                  <td>
                    {line.issues?.length
                      ? line.issues.map(shadowIssueLabel).join(", ")
                      : line.confidence !== "HIGH"
                        ? `${line.confidence} confidence`
                        : "—"}
                  </td>
                )}
                <td className="is-mark">
                  {mark ? (
                    <span className="ai-shadow-mark-actions">
                      <span className={`ai-shadow-mark-badge is-${mark.mark.toLowerCase()}`}>{markLabel(mark.mark)}</span>
                      <button
                        type="button"
                        className="ai-shadow-link"
                        disabled={busy}
                        onClick={() => line.skuId && onUndo(line.skuId)}
                      >
                        Undo
                      </button>
                    </span>
                  ) : (
                    <span className="ai-shadow-mark-actions">
                      <button type="button" className="ai-shadow-link" disabled={busy} onClick={() => onMark(line, "ORDERED")}>
                        Ordered
                      </button>
                      <button type="button" className="ai-shadow-link" disabled={busy} onClick={() => onMark(line, "IGNORED")}>
                        Ignore
                      </button>
                    </span>
                  )}
                </td>
              </tr>
            );
          })}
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
