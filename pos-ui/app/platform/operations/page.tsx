"use client";

import { RefreshCw } from "lucide-react";
import { useApi } from "@/hooks/useApi";
import { useAuth } from "@/lib/auth";
import {
  formatPlatformDateTime,
  PlatformEmpty,
  PlatformPageHeader,
} from "@/components/platform/PlatformBits";

type DependencyName = "database" | "redis" | "odoo" | "ai";

interface DependencyStatus {
  name: DependencyName;
  status: "UP" | "DOWN" | "DISABLED" | "NOT_CONFIGURED" | "CONFIGURED_UNVERIFIED" | "MISCONFIGURED";
  durationMs: number | null;
  note: string;
}

interface BuildIdentity {
  service: string;
  commit: string | null;
  builtAt: string | null;
}

interface OperationsHealth {
  checkedAt: string;
  environment: string;
  backend: BuildIdentity | null;
  dependencies: DependencyStatus[];
}

const SERVICE_LABELS: Record<DependencyName, string> = {
  database: "PostgreSQL", redis: "Redis", odoo: "Orithos", ai: "AI provider",
};

const STATUS_LABELS: Record<DependencyStatus["status"], string> = {
  UP: "Available", DOWN: "Unavailable", DISABLED: "Disabled", NOT_CONFIGURED: "Not configured",
  CONFIGURED_UNVERIFIED: "Configured · not checked", MISCONFIGURED: "Configuration incomplete",
};

function statusTone(status: DependencyStatus["status"]): string {
  if (status === "UP") return "is-success";
  if (status === "DOWN" || status === "MISCONFIGURED") return "is-danger";
  if (status === "DISABLED") return "is-neutral";
  return "is-warning";
}

function identityState(frontend: BuildIdentity | null | undefined, backend: BuildIdentity | null | undefined): "verified" | "mismatch" | "unknown" {
  if (!frontend?.commit || !backend?.commit) return "unknown";
  return frontend.commit === backend.commit ? "verified" : "mismatch";
}

export default function PlatformOperationsPage() {
  const { user, ready } = useAuth();
  const canView = ready && Boolean(user?.platformOperator)
    && Boolean(user?.platformPermissions?.includes("platform.operations.read"));
  const health = useApi<OperationsHealth>(canView ? "/api/admin/operations/health" : null);
  const version = useApi<{ frontend?: BuildIdentity | null }>(canView ? "/api/public/version" : null);
  const frontend = version.data?.frontend ?? null;
  const backend = health.data?.backend ?? null;
  const identity = identityState(frontend, backend);
  const identityPending = (health.loading && !health.data) || (version.loading && !version.data);
  const refreshing = health.loading || version.loading;

  if (!ready) return null;
  if (!canView) return <div className="pf-panel"><PlatformEmpty title="You cannot view operations" description="Your platform role does not include operations read access." /></div>;

  return (
    <>
      <PlatformPageHeader
        title="Operations"
        description="Runtime identity and dependency checks for the platform services. Unknown and unverified states stay explicit."
        actions={(
          <button type="button" className="pf-btn pf-btn-secondary" onClick={() => { health.reload(); version.reload(); }} disabled={refreshing}>
            <RefreshCw size={14} className={refreshing ? "animate-spin" : ""} aria-hidden="true" />
            {refreshing ? "Refreshing…" : "Refresh"}
          </button>
        )}
      />

      {health.error ? (
        <div role="alert" className="pf-callout is-danger" style={{ marginBottom: 14 }}>
          <span>{health.error}</span><span className="pf-spacer" /><button type="button" className="pf-row-action-link" onClick={() => health.reload()}>Try again</button>
        </div>
      ) : null}

      {identityPending ? (
        <div role="status" className="pf-callout" style={{ marginBottom: 14 }}>
          <span><strong>Checking runtime identity…</strong> Waiting for the frontend and backend build reports.</span>
        </div>
      ) : identity === "verified" ? (
        <div role="status" className="pf-callout is-info" style={{ marginBottom: 14 }}>
          <span><strong>Runtime identity verified.</strong> Frontend and backend report the same commit.</span>
        </div>
      ) : identity === "mismatch" ? (
        <div role="alert" className="pf-callout is-danger" style={{ marginBottom: 14 }}>
          <span><strong>Runtime identity mismatch.</strong> Frontend and backend report different commits; do not treat this deployment as verified.</span>
        </div>
      ) : (
        <div role="status" className="pf-callout is-warning" style={{ marginBottom: 14 }}>
          <span><strong>Runtime identity unknown.</strong> A missing frontend or backend commit prevents source-to-runtime verification.</span>
        </div>
      )}

      <div className="pf-grid-sidebar">
        <section className="pf-panel" aria-labelledby="dependencies-heading">
          <div className="pf-panel-head">
            <div>
              <h2 id="dependencies-heading" className="pf-section-title">Dependencies</h2>
              <p className="pf-section-desc">Checked {formatPlatformDateTime(health.data?.checkedAt)} · environment {health.data?.environment || "unknown"}.</p>
            </div>
          </div>
          <div className="pf-panel-body" style={{ paddingTop: 8 }}>
            {health.loading && !health.data ? (
              <div className="pf-stack" role="status" aria-label="Loading dependencies">{[0, 1, 2].map((row) => <div key={row} className="pf-skeleton pf-skeleton-row" />)}</div>
            ) : (health.data?.dependencies.length ?? 0) === 0 ? (
              <PlatformEmpty title="No dependency results returned" description="The health endpoint returned no dependency checks." />
            ) : (
              <div>
                {health.data?.dependencies.map((item) => (
                  <div key={item.name} className="pf-action-row" style={{ alignItems: "flex-start" }}>
                    <div style={{ flex: "1 1 240px" }}>
                      <div className="pf-inline"><h3 className="pf-action-name">{SERVICE_LABELS[item.name] || item.name}</h3><span className={`pf-badge ${statusTone(item.status)}`}>{STATUS_LABELS[item.status]}</span></div>
                      <p className="pf-action-help" style={{ marginTop: 4 }}>{item.note}</p>
                    </div>
                    <span className="pf-small pf-muted pf-num" style={{ whiteSpace: "nowrap" }}>{item.durationMs == null ? "No probe" : `${item.durationMs} ms`}</span>
                  </div>
                ))}
              </div>
            )}
          </div>
        </section>

        <section className="pf-panel" aria-labelledby="runtime-heading">
          <div className="pf-panel-head">
            <div>
              <h2 id="runtime-heading" className="pf-section-title">Runtime versions</h2>
              <p className="pf-section-desc">Source commit and build time reported by each service.</p>
            </div>
          </div>
          <div className="pf-panel-body">
            <dl className="pf-dl" style={{ gridTemplateColumns: "1fr" }}>
              <div><dt>Frontend</dt><dd><code className="pf-mono" style={{ overflowWrap: "anywhere" }}>{frontend?.commit || "Unknown"}</code><span className="pf-subline">Built {formatPlatformDateTime(frontend?.builtAt)}</span></dd></div>
              <div><dt>Backend</dt><dd><code className="pf-mono" style={{ overflowWrap: "anywhere" }}>{backend?.commit || "Unknown"}</code><span className="pf-subline">Built {formatPlatformDateTime(backend?.builtAt)}</span></dd></div>
              <div><dt>Environment</dt><dd>{health.data?.environment || "Unknown"}</dd></div>
              <div><dt>Last health check</dt><dd>{formatPlatformDateTime(health.data?.checkedAt)}</dd></div>
            </dl>
          </div>
        </section>
      </div>
    </>
  );
}
