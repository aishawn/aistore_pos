"use client";

import { useState, type FormEvent } from "react";
import Link from "next/link";
import { CheckCircle2, LoaderCircle, RefreshCw, Search, TriangleAlert, X } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { useApi } from "@/hooks/useApi";
import { useAuth } from "@/lib/auth";
import {
  formatPlatformDateTime,
  PlatformEmpty,
  PlatformModal,
  PlatformPageHeader,
} from "@/components/platform/PlatformBits";

interface FailureGroup {
  fingerprint: string;
  environment: string;
  service: string;
  tenantId: number | null;
  tenantName: string | null;
  tenantSlug: string | null;
  httpMethod: string;
  requestPath: string;
  httpStatus: number;
  errorCode: number | null;
  errorType: string;
  errorSummary: string | null;
  occurrences: number;
  latestDurationMs: number | null;
  firstSeenAt: string;
  lastSeenAt: string;
  latestCorrelationId: string | null;
  runtimeCommit: string | null;
}

interface PlatformAlert {
  fingerprint: string;
  status: "OPEN" | "ACKNOWLEDGED" | "RESOLVED";
  assignee: string | null;
  acknowledgementNote: string | null;
  resolutionNote: string | null;
  occurrenceCount: number;
  lastSeenAt: string;
  latestCorrelationId: string | null;
  runtimeCommit: string | null;
}

interface Page<T> { items: T[]; total: number; }

type Filters = { q: string; tenantId: string; httpStatus: string; errorCode: string; from: string; to: string; alertStatus: string };
type Applied = Omit<Filters, "from" | "to"> & { from?: string; to?: string };

const PAGE_SIZE = 50;
const ALERT_STATUSES = ["OPEN", "ACKNOWLEDGED", "RESOLVED"] as const;

function iso(value: string): string | undefined {
  if (!value) return undefined;
  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime()) ? undefined : parsed.toISOString();
}

function alertTone(status: PlatformAlert["status"]): string {
  if (status === "OPEN") return "is-danger";
  if (status === "ACKNOWLEDGED") return "is-warning";
  return "is-success";
}

export default function PlatformFailuresPage() {
  const { user, ready } = useAuth();
  const canView = ready && Boolean(user?.platformOperator)
    && Boolean(user?.platformPermissions?.includes("platform.operations.read"));
  const canWrite = Boolean(user?.platformPermissions?.includes("platform.operations.write"));
  const [filters, setFilters] = useState<Filters>({ q: "", tenantId: "", httpStatus: "", errorCode: "", from: "", to: "", alertStatus: "" });
  const [applied, setApplied] = useState<Applied>({ q: "", tenantId: "", httpStatus: "", errorCode: "", alertStatus: "" });
  const [page, setPage] = useState(1);
  const [alertAction, setAlertAction] = useState<{ alert: PlatformAlert; status: "ACKNOWLEDGED" | "RESOLVED" } | null>(null);
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const failures = useApi<Page<FailureGroup>>(canView ? "/api/admin/failures/events" : null, {
    q: applied.q || undefined,
    tenantId: applied.tenantId || undefined,
    httpStatus: applied.httpStatus || undefined,
    errorCode: applied.errorCode || undefined,
    from: applied.from,
    to: applied.to,
    page,
    size: PAGE_SIZE,
  });
  const alerts = useApi<Page<PlatformAlert>>(canView ? "/api/admin/alerts" : null, {
    status: applied.alertStatus || undefined,
    tenantId: applied.tenantId || undefined,
    page: 1,
    size: 100,
  });
  const total = failures.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  const hasFilters = Boolean(applied.q || applied.tenantId || applied.httpStatus || applied.errorCode || applied.from || applied.to || applied.alertStatus);
  const invalidRange = Boolean(filters.from && filters.to && new Date(filters.from).getTime() > new Date(filters.to).getTime());
  const refreshing = failures.loading || alerts.loading;

  function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (invalidRange) return;
    setPage(1);
    setApplied({ ...filters, q: filters.q.trim(), from: iso(filters.from), to: iso(filters.to) });
  }

  function clear() {
    setFilters({ q: "", tenantId: "", httpStatus: "", errorCode: "", from: "", to: "", alertStatus: "" });
    setApplied({ q: "", tenantId: "", httpStatus: "", errorCode: "", alertStatus: "" });
    setPage(1);
  }

  function openAlertAction(alert: PlatformAlert, status: "ACKNOWLEDGED" | "RESOLVED") {
    setAlertAction({ alert, status });
    setNote("");
    setActionError(null);
  }

  async function submitAlertAction() {
    if (!alertAction || busy) return;
    if (note.trim().length < 4) {
      setActionError("Add a short note (at least 4 characters).");
      return;
    }
    setBusy(true);
    setActionError(null);
    try {
      await api.post(`/api/admin/alerts/${alertAction.alert.fingerprint}`, {
        status: alertAction.status,
        note: note.trim(),
        assignee: alertAction.alert.assignee || user?.name || user?.username || undefined,
      });
      setNotice(alertAction.status === "RESOLVED" ? "Alert resolved." : "Alert acknowledged.");
      setAlertAction(null);
      alerts.reload();
      failures.reload();
    } catch (cause) {
      setActionError(cause instanceof ApiError ? cause.message : "Could not update this alert.");
    } finally {
      setBusy(false);
    }
  }

  if (!ready) return null;
  if (!canView) return <div className="pf-panel"><PlatformEmpty title="You cannot view failures" description="Your platform role does not include operations read access." /></div>;

  return (
    <>
      <PlatformPageHeader
        title="Failures"
        description="Unexpected server failures grouped by store, route, error and runtime version."
        actions={(
          <button type="button" className="pf-btn pf-btn-secondary" onClick={() => { failures.reload(); alerts.reload(); }} disabled={refreshing}>
            <RefreshCw size={14} className={refreshing ? "animate-spin" : ""} aria-hidden="true" />
            {refreshing ? "Refreshing…" : "Refresh"}
          </button>
        )}
      />

      {notice ? <p role="status" className="pf-callout is-info" style={{ marginBottom: 12 }}>{notice}</p> : null}
      {failures.error ? (
        <div role="alert" className="pf-callout is-danger" style={{ marginBottom: 12 }}>
          <span>{failures.error}</span><span className="pf-spacer" /><button type="button" className="pf-row-action-link" onClick={() => failures.reload()}>Try again</button>
        </div>
      ) : null}
      {alerts.error ? <p role="status" className="pf-callout is-warning" style={{ marginBottom: 12 }}>Operational alerts are unavailable; failure groups remain available. {alerts.error}</p> : null}

      <section className="pf-panel" aria-labelledby="alerts-heading" style={{ marginBottom: 16 }}>
        <div className="pf-panel-head">
          <div>
            <h2 id="alerts-heading" className="pf-section-title">Operational alerts</h2>
            <p className="pf-section-desc">Deduplicated by failure fingerprint. Triage actions require a short note and are audited.</p>
          </div>
          <span className="pf-badge is-neutral">{alerts.data?.total ?? "—"} alert{alerts.data?.total === 1 ? "" : "s"}</span>
        </div>
        <div className="pf-panel-body" style={{ paddingTop: 10 }}>
          {alerts.loading && !alerts.data ? (
            <div className="pf-stack" role="status" aria-label="Loading operational alerts">{[0, 1].map((row) => <div key={row} className="pf-skeleton pf-skeleton-row" />)}</div>
          ) : (alerts.data?.items.length ?? 0) === 0 ? (
            <PlatformEmpty title="No alerts in this state" description="Change the alert filter or wait for failure ingestion." />
          ) : (
            <div>
              {alerts.data?.items.map((alert) => (
                <div key={alert.fingerprint} className="pf-action-row" style={{ alignItems: "flex-start" }}>
                  <div style={{ minWidth: 0, flex: "1 1 280px" }}>
                    <div className="pf-inline">
                      <span className={`pf-badge ${alertTone(alert.status)}`}>{alert.status.toLowerCase()}</span>
                      <code className="pf-mono pf-muted">{alert.fingerprint.slice(0, 16)}…</code>
                      <span className="pf-small pf-muted">{alert.occurrenceCount.toLocaleString("en-AU")} occurrence{alert.occurrenceCount === 1 ? "" : "s"}</span>
                    </div>
                    <p className="pf-action-help" style={{ marginTop: 4 }}>Last seen {formatPlatformDateTime(alert.lastSeenAt)}{alert.assignee ? ` · Owner: ${alert.assignee}` : ""}</p>
                    {alert.acknowledgementNote ? <p className="pf-help" style={{ marginTop: 4 }}>Acknowledged: {alert.acknowledgementNote}</p> : null}
                    {alert.resolutionNote ? <p className="pf-help" style={{ marginTop: 4 }}>Resolved: {alert.resolutionNote}</p> : null}
                  </div>
                  {canWrite && alert.status !== "RESOLVED" ? (
                    <div className="pf-inline">
                      {alert.status === "OPEN" ? <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" onClick={() => openAlertAction(alert, "ACKNOWLEDGED")}>Acknowledge</button> : null}
                      <button type="button" className="pf-btn pf-btn-primary pf-btn-sm" onClick={() => openAlertAction(alert, "RESOLVED")}><CheckCircle2 size={13} aria-hidden="true" /> Resolve</button>
                    </div>
                  ) : null}
                </div>
              ))}
            </div>
          )}
        </div>
      </section>

      <form className="pf-panel" onSubmit={apply} style={{ padding: 14, marginBottom: 14 }}>
        <div className="pf-inline" style={{ alignItems: "flex-end" }}>
          <label className="pf-field" style={{ flex: "1 1 220px", minWidth: 180 }}>
            <span className="pf-label">Search store, route, error or request ID</span>
            <div className="pf-search" style={{ maxWidth: "none" }}>
              <Search size={15} aria-hidden="true" />
              <input className="pf-input" value={filters.q} onChange={(event) => setFilters((current) => ({ ...current, q: event.target.value }))} placeholder="Name, route, request ID" />
            </div>
          </label>
          <label className="pf-field" style={{ flex: "0 1 110px" }}><span className="pf-label">Store ID</span><input className="pf-input" inputMode="numeric" value={filters.tenantId} onChange={(event) => setFilters((current) => ({ ...current, tenantId: event.target.value.replace(/\D/g, "") }))} placeholder="All" /></label>
          <label className="pf-field" style={{ flex: "0 1 180px" }}><span className="pf-label">HTTP status</span><select className="pf-select" style={{ width: "100%" }} value={filters.httpStatus} onChange={(event) => setFilters((current) => ({ ...current, httpStatus: event.target.value }))}><option value="">All failures</option><option value="200">API error envelope (200)</option>{[500, 502, 503, 504].map((value) => <option key={value} value={value}>{value}</option>)}</select></label>
          <label className="pf-field" style={{ flex: "0 1 120px" }}><span className="pf-label">App error code</span><input className="pf-input" inputMode="numeric" value={filters.errorCode} onChange={(event) => setFilters((current) => ({ ...current, errorCode: event.target.value.replace(/\D/g, "").slice(0, 9) }))} placeholder="Any" /></label>
          <label className="pf-field" style={{ flex: "0 1 140px" }}><span className="pf-label">Alert status</span><select className="pf-select" style={{ width: "100%" }} value={filters.alertStatus} onChange={(event) => setFilters((current) => ({ ...current, alertStatus: event.target.value }))}><option value="">All alerts</option>{ALERT_STATUSES.map((status) => <option key={status} value={status}>{status.toLowerCase()}</option>)}</select></label>
          <label className="pf-field" style={{ flex: "0 1 185px" }}><span className="pf-label">From (local)</span><input className="pf-input" type="datetime-local" value={filters.from} onChange={(event) => setFilters((current) => ({ ...current, from: event.target.value }))} aria-invalid={invalidRange} /></label>
          <label className="pf-field" style={{ flex: "0 1 185px" }}><span className="pf-label">To (local)</span><input className="pf-input" type="datetime-local" value={filters.to} onChange={(event) => setFilters((current) => ({ ...current, to: event.target.value }))} aria-invalid={invalidRange} /></label>
          <button type="submit" className="pf-btn pf-btn-primary" disabled={invalidRange}><Search size={14} aria-hidden="true" /> Apply</button>
          {hasFilters || filters.q || filters.from || filters.to || filters.tenantId ? <button type="button" className="pf-btn pf-btn-ghost" onClick={clear}><X size={14} aria-hidden="true" /> Clear</button> : null}
        </div>
        {invalidRange ? <p className="pf-error-text" role="alert" style={{ marginTop: 10 }}>The start of the range must be before the end.</p> : null}
      </form>

      {failures.loading && !failures.data ? (
        <div className="pf-table-wrap" role="status" aria-label="Loading failures" style={{ padding: 16, display: "grid", gap: 10 }}>{[0, 1, 2, 3].map((row) => <div key={row} className="pf-skeleton pf-skeleton-row" />)}</div>
      ) : (failures.data?.items.length ?? 0) === 0 ? (
        <div className="pf-panel"><PlatformEmpty title={hasFilters ? "No failures match these filters" : "No server failures recorded"} description={hasFilters ? "Try a broader date range or clear the filters." : "Grouped unexpected server failures will appear here."} action={hasFilters ? <button type="button" className="pf-btn pf-btn-secondary" onClick={clear}>Clear filters</button> : undefined} /></div>
      ) : (
        <>
          <div className="pf-table-wrap pf-responsive-table">
            <table className="pf-table" style={{ minWidth: 1040 }}>
              <caption className="sr-only">Grouped server failures</caption>
              <thead><tr><th scope="col">Failure</th><th scope="col">Store</th><th scope="col" className="pf-col-number">Occurrences</th><th scope="col">Last seen</th><th scope="col">Last duration</th><th scope="col">Request ID</th><th scope="col">Runtime SHA</th></tr></thead>
              <tbody>
                {failures.data?.items.map((item) => (
                  <tr key={`${item.fingerprint}-${item.tenantId ?? "platform"}`} style={{ verticalAlign: "top" }}>
                    <td style={{ minWidth: 280 }}>
                      <div className="pf-inline"><span className="pf-badge is-danger">HTTP {item.httpStatus}</span><span className="pf-person-name">{item.errorType}</span>{item.errorCode != null ? <span className="pf-small pf-error-text">Code {item.errorCode}</span> : null}</div>
                      <p className="pf-subline pf-mono" style={{ overflowWrap: "anywhere" }}>{item.httpMethod} {item.requestPath}</p>
                      <p className="pf-subline">{item.environment} · {item.service}</p>
                      {item.errorSummary ? <details style={{ marginTop: 6 }}><summary className="pf-row-action-link" style={{ cursor: "pointer" }}>Sanitized summary</summary><p className="pf-help" style={{ marginTop: 5, overflowWrap: "anywhere" }}>{item.errorSummary}</p></details> : null}
                    </td>
                    <td>{item.tenantId ? <><Link href={`/platform/stores/${item.tenantId}`} className="pf-store-link">{item.tenantName || item.tenantSlug || `Store ${item.tenantId}`}</Link><span className="pf-subline pf-mono">{item.tenantSlug || ""}</span></> : <span className="pf-faint">Platform</span>}</td>
                    <td className="pf-col-number">{item.occurrences.toLocaleString("en-AU")}</td>
                    <td className="pf-col-narrow">{formatPlatformDateTime(item.lastSeenAt)}</td>
                    <td className="pf-col-narrow">{item.latestDurationMs == null ? "Unknown" : `${item.latestDurationMs} ms`}</td>
                    <td className="pf-mono" style={{ maxWidth: 170 }}>{item.latestCorrelationId ? <Link href={`/platform/audit?q=${encodeURIComponent(item.latestCorrelationId)}`} className="pf-id-link" style={{ overflowWrap: "anywhere" }} title="View the related audit event">{item.latestCorrelationId}</Link> : <span className="pf-muted">Unknown</span>}</td>
                    <td className="pf-mono" style={{ whiteSpace: "nowrap" }}>{item.runtimeCommit ? <span title={`Full commit: ${item.runtimeCommit}`}>{item.runtimeCommit.slice(0, 12)}</span> : <span className="pf-muted">Unknown</span>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className="pf-mobile-cards" aria-label="Failures">
            {failures.data?.items.map((item) => (
              <article className="pf-mobile-card" key={`${item.fingerprint}-${item.tenantId ?? "platform"}`}>
                <div className="pf-mobile-card-head">
                  <div><h2 className="pf-mobile-card-title">{item.errorType}</h2><span className="pf-subline pf-mono">{item.httpMethod} {item.requestPath}</span>{item.errorCode != null ? <span className="pf-subline pf-error-text">Code {item.errorCode}</span> : null}</div>
                  <span className="pf-badge is-danger">HTTP {item.httpStatus}</span>
                </div>
                <dl className="pf-mobile-card-grid">
                  <div><dt>Store</dt><dd>{item.tenantId ? item.tenantName || `Store ${item.tenantId}` : "Platform"}</dd></div>
                  <div><dt>Occurrences</dt><dd>{item.occurrences.toLocaleString("en-AU")}</dd></div>
                  <div><dt>Last seen</dt><dd>{formatPlatformDateTime(item.lastSeenAt)}</dd></div>
                  <div><dt>Last duration</dt><dd>{item.latestDurationMs == null ? "Unknown" : `${item.latestDurationMs} ms`}</dd></div>
                  <div><dt>Request ID</dt><dd className="pf-mono">{item.latestCorrelationId ? <Link href={`/platform/audit?q=${encodeURIComponent(item.latestCorrelationId)}`} className="pf-id-link" title="View the related audit event">{item.latestCorrelationId}</Link> : "—"}</dd></div>
                  <div><dt>Runtime SHA</dt><dd className="pf-mono" title={item.runtimeCommit ? `Full commit: ${item.runtimeCommit}` : undefined}>{item.runtimeCommit ? item.runtimeCommit.slice(0, 12) : "—"}</dd></div>
                </dl>
                {item.errorSummary ? <details style={{ marginTop: 10 }}><summary className="pf-row-action-link" style={{ cursor: "pointer" }}>Sanitized summary</summary><p className="pf-help" style={{ marginTop: 5, overflowWrap: "anywhere" }}>{item.errorSummary}</p></details> : null}
              </article>
            ))}
          </div>
          <div className="pf-pagination">
            <span>Page {page} of {pages} · {total.toLocaleString("en-AU")} failure groups</span>
            <div className="pf-inline">
              <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" disabled={page <= 1 || failures.loading} onClick={() => setPage((value) => Math.max(1, value - 1))}>Previous</button>
              <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" disabled={page >= pages || failures.loading} onClick={() => setPage((value) => Math.min(pages, value + 1))}>Next</button>
            </div>
          </div>
        </>
      )}

      <PlatformModal
        open={Boolean(alertAction)}
        title={alertAction?.status === "RESOLVED" ? "Resolve alert" : "Acknowledge alert"}
        description={alertAction ? `${alertAction.alert.fingerprint.slice(0, 20)}… · ${alertAction.alert.occurrenceCount} occurrences. The note is saved with your operator account.` : undefined}
        onClose={() => { if (!busy) setAlertAction(null); }}
        busy={busy}
        footer={(
          <>
            <button type="button" className="pf-btn pf-btn-ghost" onClick={() => setAlertAction(null)} disabled={busy}>Cancel</button>
            <button type="button" className="pf-btn pf-btn-primary" onClick={() => void submitAlertAction()} disabled={busy}>
              {busy ? <LoaderCircle size={14} className="animate-spin" aria-hidden="true" /> : alertAction?.status === "RESOLVED" ? <CheckCircle2 size={14} aria-hidden="true" /> : <TriangleAlert size={14} aria-hidden="true" />}
              {busy ? "Saving…" : alertAction?.status === "RESOLVED" ? "Resolve alert" : "Acknowledge"}
            </button>
          </>
        )}
      >
        {alertAction ? (
          <label className="pf-field">
            <span className="pf-label">{alertAction.status === "RESOLVED" ? "Resolution note" : "Acknowledgement note"} <span aria-hidden="true">*</span></span>
            <textarea className="pf-textarea" value={note} onChange={(event) => setNote(event.target.value)} placeholder={alertAction.status === "RESOLVED" ? "What changed, and why is this safe to resolve?" : "Who is looking at this, and what are they checking?"} maxLength={500} />
            <span className="pf-help">Required. Do not include customer data or secrets.</span>
            {actionError ? <span className="pf-error-text" role="alert">{actionError}</span> : null}
          </label>
        ) : null}
      </PlatformModal>
    </>
  );
}
