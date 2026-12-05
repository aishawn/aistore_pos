"use client";

import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import Link from "next/link";
import { AlertTriangle, RefreshCw, Sparkles } from "lucide-react";
import { useAuth } from "@/lib/auth";
import {
  SHADOW_WARNING_NON_DRAFT,
  fetchRetailShadow,
  formatShadowDate,
  formatShadowMoney,
  formatShadowUnits,
  shadowIssueRows,
  shadowShouldRender,
  shadowTone,
  type ShadowSnapshot,
} from "@/lib/ai-retail-shadow";

const GATE_LABELS: Record<string, string> = {
  forecast: "Forecast",
  replenishment: "Replenishment",
  pricing: "Pricing",
};

/**
 * Read-only dashboard card for the retail-platform shadow run. It never offers an
 * approval or a write; it only relays the platform's daily numbers so the owner
 * can watch stability during the observation window.
 */
export function RetailShadowCard() {
  const { ready, hasPermission } = useAuth();
  const allowed = ready && hasPermission("stock.replenishment");
  const [snapshot, setSnapshot] = useState<ShadowSnapshot | null>(null);
  const [loading, setLoading] = useState(false);
  const [failed, setFailed] = useState(false);
  const [expanded, setExpanded] = useState(false);
  const mounted = useRef(true);

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  const load = useCallback((refresh: boolean) => {
    if (!allowed) return;
    setLoading(true);
    setFailed(false);
    fetchRetailShadow(refresh)
      .then((value) => { if (mounted.current) setSnapshot(value); })
      .catch(() => { if (mounted.current) setFailed(true); })
      .finally(() => { if (mounted.current) setLoading(false); });
  }, [allowed]);

  useEffect(() => {
    if (allowed) load(false);
  }, [allowed, load]);

  if (!allowed) return null;
  if (!snapshot) {
    if (loading) return <LoadingCard />;
    if (failed) {
      return (
        <CardFrame loading={false} onRefresh={() => load(true)}>
          <UnavailableBody message="AI shadow data is temporarily unavailable." onRetry={() => load(true)} />
        </CardFrame>
      );
    }
    return null;
  }
  if (!shadowShouldRender(snapshot)) return null;
  if (snapshot.state === "UNAVAILABLE") {
    return (
      <CardFrame loading={loading} onRefresh={() => load(true)}>
        <UnavailableBody message={snapshot.message ?? "AI shadow data is temporarily unavailable."} onRetry={() => load(true)} />
      </CardFrame>
    );
  }
  if (snapshot.state === "NO_DATA") {
    return (
      <CardFrame loading={loading} onRefresh={() => load(true)}>
        <NoDataBody snapshot={snapshot} />
      </CardFrame>
    );
  }
  return (
    <CardFrame
      loading={loading}
      onRefresh={() => load(true)}
      meta={`Read-only · As of ${formatShadowDate(snapshot.asOf)}`}
    >
      <ReadyBody snapshot={snapshot} expanded={expanded} onToggle={() => setExpanded((value) => !value)} />
    </CardFrame>
  );
}

function CardFrame({
  loading,
  onRefresh,
  meta,
  children,
}: {
  loading: boolean;
  onRefresh: () => void;
  meta?: string;
  children: ReactNode;
}) {
  return (
    <section className="ov-shadow-panel" aria-label="AI replenishment shadow" aria-busy={loading}>
      <header className="ov-shadow-head">
        <span className="ov-shadow-icon" aria-hidden="true"><Sparkles size={17} /></span>
        <div className="ov-shadow-title-group">
          <h2>AI replenishment <span className="ov-shadow-badge">Shadow</span></h2>
          <p className="ov-shadow-meta">{meta ?? "Read-only"}</p>
        </div>
        <button
          type="button"
          className="ov-shadow-refresh"
          onClick={onRefresh}
          disabled={loading}
          aria-label="Refresh AI shadow data"
        >
          <RefreshCw size={15} aria-hidden="true" className={loading ? "is-spinning" : undefined} />
        </button>
      </header>
      {children}
    </section>
  );
}

function LoadingCard() {
  return (
    <section className="ov-shadow-panel ov-shadow-loading" aria-busy="true" aria-label="Loading AI shadow data">
      <div className="ov-shadow-head">
        <span className="ov-shadow-icon" aria-hidden="true"><Sparkles size={17} /></span>
        <div className="ov-shadow-title-group">
          <h2>AI replenishment <span className="ov-shadow-badge">Shadow</span></h2>
          <p className="ov-shadow-meta" role="status">Loading today&apos;s shadow run</p>
        </div>
      </div>
      <div className="ov-shadow-skeleton" aria-hidden="true">
        <span className="ov-skeleton" />
        <span className="ov-skeleton" />
      </div>
    </section>
  );
}

function UnavailableBody({ message, onRetry }: { message: string; onRetry: () => void }) {
  return (
    <div className="ov-shadow-state">
      <p role="status">{message}</p>
      <button type="button" className="ov-shadow-retry" onClick={onRetry}>Try again</button>
    </div>
  );
}

function NoDataBody({ snapshot }: { snapshot: ShadowSnapshot }) {
  return (
    <>
      <div className="ov-shadow-state">
        <p role="status">No shadow run recorded for this store yet.</p>
      </div>
      <GateChips snapshot={snapshot} />
      <p className="ov-shadow-note">Shadow mode · no purchase orders or price changes.</p>
    </>
  );
}

function ReadyBody({
  snapshot,
  expanded,
  onToggle,
}: {
  snapshot: ShadowSnapshot;
  expanded: boolean;
  onToggle: () => void;
}) {
  const replenishment = snapshot.replenishment;
  const pricing = snapshot.pricing;
  const summary = replenishment?.summary;
  const lines = useMemo(() => replenishment?.lines ?? [], [replenishment]);
  const issueRows = useMemo(() => shadowIssueRows(summary), [summary]);
  const warnings = snapshot.warnings ?? [];
  const runs = snapshot.recentRuns ?? [];

  return (
    <>
      {warnings.includes(SHADOW_WARNING_NON_DRAFT) ? (
        <p className="ov-shadow-alert" role="alert">
          <AlertTriangle size={14} aria-hidden="true" />
          A recommendation is no longer a draft. Check the platform before relying on this card.
        </p>
      ) : null}

      {summary ? (
        <>
          <dl className="ov-shadow-stats">
            <div>
              <dt>SKUs to order</dt>
              <dd>{summary.skusToOrder}</dd>
            </div>
            <div>
              <dt>Units</dt>
              <dd>{formatShadowUnits(summary.unitsToOrder)}</dd>
            </div>
            <div>
              <dt>Value ex GST</dt>
              <dd>{formatShadowMoney(summary.orderValueExGst)}</dd>
            </div>
          </dl>
          <ul className="ov-shadow-flags">
            {issueRows.map((row) => (
              <li key={row.key} className={row.count === 0 ? "is-zero" : undefined}>
                <span>{row.label}</span>
                <strong>{row.count}</strong>
              </li>
            ))}
          </ul>
        </>
      ) : (
        <p className="ov-shadow-state-note" role="status">No replenishment draft for this run.</p>
      )}

      <GateChips snapshot={snapshot} />

      {lines.length > 0 ? (
        <div className="ov-shadow-lines">
          <div className="ov-shadow-lines-head">
            <h3>Top suggestions</h3>
            <button type="button" onClick={onToggle} aria-expanded={expanded}>
              {expanded ? "Show less" : `Show all (${lines.length})`}
            </button>
          </div>
          <ul className={expanded ? "ov-shadow-lines-list is-expanded" : "ov-shadow-lines-list"}>
            {(expanded ? lines : lines.slice(0, 3)).map((line, index) => (
              <li key={line.skuId ?? line.name ?? index}>
                <span className="ov-shadow-line-name" title={line.name ?? line.skuId ?? "Unknown SKU"}>
                  {line.name ?? line.skuId ?? "Unknown SKU"}
                </span>
                <span className="ov-shadow-line-units">
                  {line.suggestedUnits == null ? "—" : `${formatShadowUnits(line.suggestedUnits)} u`}
                </span>
                <span className="ov-shadow-line-value">{formatShadowMoney(line.orderValueExGst)}</span>
              </li>
            ))}
          </ul>
        </div>
      ) : null}

      {pricing ? (
        <p className="ov-shadow-foot">
          Pricing: {pricing.summary.evaluated} evaluated · {pricing.summary.review} review · {pricing.summary.hold} hold
        </p>
      ) : null}

      {runs.length > 1 ? (
        <p className="ov-shadow-runs">
          Recent runs: {runs.slice(0, 4).map((run) => `${formatShadowDate(run.asOf)} · ${run.skusToOrder}`).join("  ·  ")}
        </p>
      ) : null}

      <Link href="/stock/replenishment/ai-shadow" className="ov-shadow-view-all">
        View all suggestions
      </Link>

      <p className="ov-shadow-note">Shadow mode · no purchase orders or price changes.</p>
    </>
  );
}

function GateChips({ snapshot }: { snapshot: ShadowSnapshot }) {
  const metrics = snapshot.metrics;
  const gates = (["forecast", "replenishment", "pricing"] as const)
    .map((name) => ({ name, capability: snapshot.readiness?.[name] }))
    .filter((entry) => Boolean(entry.capability));

  if (!gates.length && !metrics?.inventoryDays) return null;

  return (
    <div className="ov-shadow-gates" aria-label="Data admission">
      {gates.map(({ name, capability }) => (
        <span key={name} className={`ov-shadow-chip ov-shadow-chip-${shadowTone(capability?.mode)}`}>
          <span>{GATE_LABELS[name]}</span>
          <strong>{capability?.mode ?? "UNKNOWN"}</strong>
        </span>
      ))}
      {metrics?.inventoryDays != null ? (
        <span className="ov-shadow-chip ov-shadow-chip-metric">
          <span>Inventory</span>
          <strong>
            {formatShadowUnits(metrics.inventoryDays)} / {formatShadowUnits(metrics.inventoryRequiredDays ?? 28)} days
          </strong>
        </span>
      ) : null}
    </div>
  );
}
