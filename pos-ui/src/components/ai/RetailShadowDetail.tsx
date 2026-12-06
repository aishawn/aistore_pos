"use client";

import { useMemo, useState } from "react";
import Link from "next/link";
import { AlertTriangle } from "lucide-react";
import {
  SHADOW_WARNING_NON_DRAFT,
  dataGateLabel,
  dataGateTone,
  formatShadowDate,
  formatShadowMoney,
  formatShadowUnits,
  shadowIssueRows,
  shadowTone,
  type ShadowSnapshot,
} from "@/lib/ai-retail-shadow";

const GATE_LABELS: Record<string, string> = {
  forecast: "Forecast",
  replenishment: "Replenishment",
  pricing: "Pricing",
};

/**
 * Read-only body of the AI replenishment shadow run. It is rendered inside the
 * Quick insights dialog so the dashboard rail keeps a single insight list; it never
 * offers an approval or a write.
 */
export function RetailShadowDetail({
  snapshot,
  onRefresh,
}: {
  snapshot: ShadowSnapshot | null;
  onRefresh: () => void;
}) {
  const [expanded, setExpanded] = useState(false);

  if (!snapshot) {
    return <UnavailableBody message="AI shadow data is temporarily unavailable." onRetry={onRefresh} />;
  }
  if (snapshot.state === "UNAVAILABLE") {
    return (
      <UnavailableBody
        message={snapshot.message ?? "AI shadow data is temporarily unavailable."}
        onRetry={onRefresh}
      />
    );
  }
  if (snapshot.state === "NO_DATA") {
    return <NoDataBody snapshot={snapshot} />;
  }
  return <ReadyBody snapshot={snapshot} expanded={expanded} onToggle={() => setExpanded((value) => !value)} />;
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
  const lines = useMemo(
    () => (replenishment?.lines ?? []).filter((line) => (line.suggestedUnits ?? 0) > 0),
    [replenishment],
  );
  const dataGapRows = (replenishment?.lines.length ?? 0) - lines.length;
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

      {snapshot.dataGate ? (
        <p className={`ov-shadow-gate-line is-${dataGateTone(snapshot.dataGate.status)}`}>
          {dataGateLabel(snapshot.dataGate)}
        </p>
      ) : null}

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
          {dataGapRows > 0 ? (
            <p className="ov-shadow-runs">
              {dataGapRows} row{dataGapRows === 1 ? "" : "s"} need data (missing supplier or cost) and are hidden here.
            </p>
          ) : null}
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
