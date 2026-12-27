"use client";

import { useState, type FormEvent } from "react";
import Link from "next/link";
import { RefreshCw, Search, X } from "lucide-react";
import { useApi } from "@/hooks/useApi";
import { useAuth } from "@/lib/auth";
import {
  formatPlatformDateTime,
  humanizePlatformAction,
  PlatformEmpty,
  PlatformPageHeader,
} from "@/components/platform/PlatformBits";

interface AuditEvent {
  id: number;
  eventId: string;
  correlationId: string | null;
  tenantId: number | null;
  tenantName: string | null;
  tenantSlug: string | null;
  actorId: number | null;
  actorUsername: string | null;
  action: string;
  targetType: string;
  targetId: string | null;
  reason: string;
  outcome: "IN_PROGRESS" | "SUCCEEDED" | "FAILED";
  beforeSummary: string | null;
  afterSummary: string | null;
  errorCode: number | null;
  errorType: string | null;
  createdAt: string;
  completedAt: string | null;
}

interface AuditPage {
  items: AuditEvent[];
  total: number;
}

const PAGE_SIZE = 50;
const ACTIONS = [
  "TENANT_STATUS_CHANGED", "TENANT_TRIAL_EXTENDED", "TRIAL_TENANT_DELETED",
  "OWNER_RESET_ISSUED", "OWNER_REINVITED",
  "PEOPLE_PASSWORD_RESET_SENT", "PEOPLE_SESSIONS_REVOKED", "PEOPLE_PASSWORD_CHANGE_REQUIRED",
  "PLATFORM_OPERATOR_GRANTED", "PLATFORM_OPERATOR_UPDATED",
  "ODOO_PROVISION_RETRIED", "ODOO_BINDING_CHANGED", "ALERT_ACKNOWLEDGED", "ALERT_RESOLVED",
];

type Filters = { q: string; tenantId: string; action: string; outcome: string; from: string; to: string };
type Applied = Omit<Filters, "from" | "to"> & { from?: string; to?: string };

function iso(value: string): string | undefined {
  if (!value) return undefined;
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? undefined : date.toISOString();
}

function summary(value: string | null): string {
  if (!value) return "—";
  try { return JSON.stringify(JSON.parse(value)); } catch { return value; }
}

function outcomeTone(outcome: string): string {
  if (outcome === "SUCCEEDED") return "is-success";
  if (outcome === "FAILED") return "is-danger";
  return "is-warning";
}

export default function PlatformAuditPage() {
  const { user, ready } = useAuth();
  const [filters, setFilters] = useState<Filters>({ q: "", tenantId: "", action: "", outcome: "", from: "", to: "" });
  const [applied, setApplied] = useState<Applied>({ q: "", tenantId: "", action: "", outcome: "" });
  const [page, setPage] = useState(1);
  const canView = ready && Boolean(user?.platformOperator)
    && Boolean(user?.platformPermissions?.includes("platform.audit.read"));
  const audit = useApi<AuditPage>(canView ? "/api/admin/audit/events" : null, {
    q: applied.q || undefined,
    tenantId: applied.tenantId || undefined,
    action: applied.action || undefined,
    outcome: applied.outcome || undefined,
    from: applied.from,
    to: applied.to,
    page,
    size: PAGE_SIZE,
  });
  const data = audit.data;
  const total = data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  const hasFilters = Boolean(applied.q || applied.tenantId || applied.action || applied.outcome || applied.from || applied.to);

  function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (filters.from && filters.to && new Date(filters.from).getTime() > new Date(filters.to).getTime()) return;
    setPage(1);
    setApplied({
      q: filters.q.trim(), tenantId: filters.tenantId.trim(), action: filters.action,
      outcome: filters.outcome, from: iso(filters.from), to: iso(filters.to),
    });
  }

  function clear() {
    setFilters({ q: "", tenantId: "", action: "", outcome: "", from: "", to: "" });
    setApplied({ q: "", tenantId: "", action: "", outcome: "" });
    setPage(1);
  }

  const invalidRange = Boolean(filters.from && filters.to && new Date(filters.from).getTime() > new Date(filters.to).getTime());

  if (!ready) return null;
  if (!canView) return <div className="pf-panel"><PlatformEmpty title="You cannot view the audit log" description="Your platform role does not include audit read access." /></div>;

  return (
    <>
      <PlatformPageHeader
        title="Audit log"
        description="Platform actions across stores and operator access. Business transactions stay in the store ledger."
        actions={(
          <button type="button" className="pf-btn pf-btn-secondary" onClick={() => audit.reload()} disabled={audit.loading}>
            <RefreshCw size={14} className={audit.loading ? "animate-spin" : ""} aria-hidden="true" />
            {audit.loading ? "Refreshing…" : "Refresh"}
          </button>
        )}
      />

      <form className="pf-panel" onSubmit={apply} style={{ marginBottom: 14, padding: 14 }}>
        <div className="pf-inline" style={{ alignItems: "flex-end" }}>
          <label className="pf-field" style={{ flex: "1 1 220px", minWidth: 180 }}>
            <span className="pf-label">Search actor, store or request ID</span>
            <div className="pf-search" style={{ maxWidth: "none" }}>
              <Search size={15} aria-hidden="true" />
              <input className="pf-input" value={filters.q} onChange={(event) => setFilters((current) => ({ ...current, q: event.target.value }))} placeholder="Name, username, request ID" />
            </div>
          </label>
          <label className="pf-field" style={{ flex: "0 1 110px" }}>
            <span className="pf-label">Store ID</span>
            <input className="pf-input" inputMode="numeric" value={filters.tenantId} onChange={(event) => setFilters((current) => ({ ...current, tenantId: event.target.value.replace(/\D/g, "") }))} placeholder="All" />
          </label>
          <label className="pf-field" style={{ flex: "1 1 180px", minWidth: 170 }}>
            <span className="pf-label">Action</span>
            <select className="pf-select" style={{ width: "100%" }} value={filters.action} onChange={(event) => setFilters((current) => ({ ...current, action: event.target.value }))}>
              <option value="">All actions</option>
              {ACTIONS.map((action) => <option key={action} value={action}>{humanizePlatformAction(action)}</option>)}
            </select>
          </label>
          <label className="pf-field" style={{ flex: "0 1 130px" }}>
            <span className="pf-label">Result</span>
            <select className="pf-select" style={{ width: "100%" }} value={filters.outcome} onChange={(event) => setFilters((current) => ({ ...current, outcome: event.target.value }))}>
              <option value="">All results</option>
              <option value="SUCCEEDED">Succeeded</option>
              <option value="FAILED">Failed</option>
              <option value="IN_PROGRESS">In progress</option>
            </select>
          </label>
          <label className="pf-field" style={{ flex: "0 1 186px" }}>
            <span className="pf-label">From (local)</span>
            <input className="pf-input" type="datetime-local" value={filters.from} onChange={(event) => setFilters((current) => ({ ...current, from: event.target.value }))} aria-invalid={invalidRange} />
          </label>
          <label className="pf-field" style={{ flex: "0 1 186px" }}>
            <span className="pf-label">To (local)</span>
            <input className="pf-input" type="datetime-local" value={filters.to} onChange={(event) => setFilters((current) => ({ ...current, to: event.target.value }))} aria-invalid={invalidRange} />
          </label>
          <button type="submit" className="pf-btn pf-btn-primary" disabled={invalidRange}><Search size={14} aria-hidden="true" /> Apply filters</button>
          {hasFilters || filters.q || filters.from || filters.to || filters.tenantId ? (
            <button type="button" className="pf-btn pf-btn-ghost" onClick={clear}><X size={14} aria-hidden="true" /> Clear</button>
          ) : null}
        </div>
        {invalidRange ? <p className="pf-error-text" role="alert" style={{ marginTop: 10 }}>The start of the range must be before the end.</p> : null}
        <p className="pf-help" style={{ marginTop: 10 }}>Times are displayed in Australian Eastern time. The range you enter is interpreted in your browser&apos;s local time.</p>
      </form>

      {audit.error ? (
        <div role="alert" className="pf-callout is-danger" style={{ marginBottom: 14 }}>
          <span>{audit.error}</span><span className="pf-spacer" /><button type="button" className="pf-row-action-link" onClick={() => audit.reload()}>Try again</button>
        </div>
      ) : null}

      {audit.loading && !data ? (
        <div className="pf-table-wrap" role="status" aria-label="Loading audit log" style={{ padding: 16, display: "grid", gap: 10 }}>{[0, 1, 2, 3, 4].map((row) => <div key={row} className="pf-skeleton pf-skeleton-row" />)}</div>
      ) : !data || data.items.length === 0 ? (
        <div className="pf-panel"><PlatformEmpty title={hasFilters ? "No audit events match these filters" : "No platform actions recorded"} description={hasFilters ? "Try a broader date range or clear the filters." : "Privileged actions will be recorded here with actor, reason and outcome."} action={hasFilters ? <button type="button" className="pf-btn pf-btn-secondary" onClick={clear}>Clear filters</button> : undefined} /></div>
      ) : (
        <>
          <div className="pf-inline" style={{ marginBottom: 8 }}>
            <span className="pf-small pf-muted" aria-live="polite">{total.toLocaleString("en-AU")} event{total === 1 ? "" : "s"}</span>
            <span className="pf-spacer" />
            <span className="pf-small pf-faint">Newest first · read-only</span>
          </div>
          <div className="pf-table-wrap pf-responsive-table">
            <table className="pf-table" style={{ minWidth: 1020 }}>
              <caption className="sr-only">Platform audit events</caption>
              <thead><tr><th scope="col">Time</th><th scope="col">Store</th><th scope="col">Action / target</th><th scope="col">Actor</th><th scope="col">Result</th><th scope="col">Request ID</th><th scope="col">Details</th></tr></thead>
              <tbody>
                {data.items.map((event) => (
                  <tr key={event.eventId} style={{ verticalAlign: "top" }}>
                    <td className="pf-col-narrow pf-small pf-muted">{formatPlatformDateTime(event.createdAt)}</td>
                    <td>{event.tenantId ? <><Link href={`/platform/stores/${event.tenantId}`} className="pf-store-link">{event.tenantName || event.tenantSlug || `Store ${event.tenantId}`}</Link><span className="pf-subline pf-mono">{event.tenantSlug || ""}</span></> : <span className="pf-faint">Platform</span>}</td>
                    <td><span className="pf-person-name">{humanizePlatformAction(event.action)}</span><span className="pf-subline">{event.targetType}{event.targetId ? ` #${event.targetId}` : ""}</span></td>
                    <td>{event.actorUsername || `User ${event.actorId ?? "unknown"}`}</td>
                    <td><span className={`pf-badge ${outcomeTone(event.outcome)}`}>{event.outcome.toLowerCase()}</span>{event.errorCode ? <span className="pf-subline pf-error-text">Code {event.errorCode}</span> : null}</td>
                    <td className="pf-mono" style={{ maxWidth: 180 }}>{event.correlationId ? <Link href={`/platform/failures?q=${encodeURIComponent(event.correlationId)}`} className="pf-id-link" style={{ overflowWrap: "anywhere" }} title="View failures for this request">{event.correlationId}</Link> : "—"}</td>
                    <td style={{ minWidth: 240 }}>
                      <details>
                        <summary className="pf-row-action-link" style={{ cursor: "pointer" }}>Reason & changes</summary>
                        <p className="pf-help" style={{ marginTop: 8 }}>Reason: {event.reason || "—"}</p>
                        <p className="pf-help" style={{ overflowWrap: "anywhere" }}>Before: {summary(event.beforeSummary)}</p>
                        <p className="pf-help" style={{ overflowWrap: "anywhere" }}>After: {summary(event.afterSummary)}</p>
                      </details>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className="pf-mobile-cards" aria-label="Audit events">
            {data.items.map((event) => (
              <article className="pf-mobile-card" key={event.eventId}>
                <div className="pf-mobile-card-head">
                  <div><h2 className="pf-mobile-card-title">{humanizePlatformAction(event.action)}</h2><span className="pf-subline">{formatPlatformDateTime(event.createdAt)}</span></div>
                  <span className={`pf-badge ${outcomeTone(event.outcome)}`}>{event.outcome.toLowerCase()}</span>
                </div>
                <dl className="pf-mobile-card-grid">
                  <div><dt>Store</dt><dd>{event.tenantId ? event.tenantName || `Store ${event.tenantId}` : "Platform"}</dd></div>
                  <div><dt>Actor</dt><dd>{event.actorUsername || `User ${event.actorId ?? "unknown"}`}</dd></div>
                  <div><dt>Target</dt><dd>{event.targetType}{event.targetId ? ` #${event.targetId}` : ""}</dd></div>
                  <div><dt>Request ID</dt><dd className="pf-mono" style={{ overflowWrap: "anywhere" }}>{event.correlationId ? <Link href={`/platform/failures?q=${encodeURIComponent(event.correlationId)}`} className="pf-id-link" title="View failures for this request">{event.correlationId}</Link> : "—"}</dd></div>
                </dl>
                <details style={{ marginTop: 10 }}>
                  <summary className="pf-row-action-link" style={{ cursor: "pointer" }}>Reason & changes</summary>
                  <p className="pf-help" style={{ marginTop: 8 }}>Reason: {event.reason || "—"}</p>
                  <p className="pf-help" style={{ overflowWrap: "anywhere" }}>Before: {summary(event.beforeSummary)}</p>
                  <p className="pf-help" style={{ overflowWrap: "anywhere" }}>After: {summary(event.afterSummary)}</p>
                </details>
              </article>
            ))}
          </div>
          <div className="pf-pagination">
            <span>Page {page} of {pages} · read-only audit history</span>
            <div className="pf-inline">
              <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" disabled={page <= 1 || audit.loading} onClick={() => setPage((value) => Math.max(1, value - 1))}>Previous</button>
              <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" disabled={page >= pages || audit.loading} onClick={() => setPage((value) => Math.min(pages, value + 1))}>Next</button>
            </div>
          </div>
        </>
      )}
    </>
  );
}
