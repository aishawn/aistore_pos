"use client";

import Link from "next/link";
import { useMemo } from "react";
import { ArrowUpRight, Clock3, RefreshCw, ShieldAlert, TriangleAlert } from "lucide-react";
import { useApi } from "@/hooks/useApi";
import { useAuth } from "@/lib/auth";
import {
  formatPlatformDateTime,
  humanizePlatformAction,
  PlatformEmpty,
  PlatformPageHeader,
} from "@/components/platform/PlatformBits";

interface OverviewResponse {
  asOf: string;
  windowDays: number;
  summary: {
    stores: { total: number; trial: number; suspended: number; active: number; new30d: number };
    activity: { completedSales: number; storesWithSales: number; sellingStaff: number };
  };
  attention: Array<{
    kind: string;
    storeId: number;
    storeName: string;
    subdomain: string;
    trialEndsAt: string | null;
    daysLeft: number;
  }>;
}

interface AiResponse {
  summary: { requests: number; allowedRate: number };
}

interface AuditEvent {
  eventId: string;
  tenantId: number | null;
  actorUsername: string | null;
  action: string;
  targetType: string;
  targetId: string | null;
  outcome: string;
  createdAt: string;
}

export default function PlatformOverviewPage() {
  const { user, ready } = useAuth();
  const canView = ready && Boolean(user?.platformOperator)
    && Boolean(user?.platformPermissions?.includes("platform.store.read"));
  const overview = useApi<OverviewResponse>(canView ? "/api/platform/overview" : null);
  const ai = useApi<AiResponse>(canView ? "/api/platform/metrics/ai" : null, { hours: 24 });
  const audit = useApi<{ items: AuditEvent[]; total: number }>(
    canView ? "/api/admin/audit/events" : null, { page: 1, size: 6 },
  );

  const summary = overview.data?.summary;
  const attention = overview.data?.attention ?? [];
  const suspended = summary?.stores.suspended ?? 0;
  const recent = audit.data?.items ?? [];
  const refreshing = overview.loading || ai.loading || audit.loading;
  const refresh = () => {
    overview.reload();
    ai.reload();
    audit.reload();
  };

  const definitions = useMemo(() => ({
    storesWithSales: "A store counts when at least one completed sale record exists in the last 30 days. Login or page views are not counted.",
    sellingStaff: "Distinct signed-in staff members who completed at least one sale in the last 30 days.",
    completedSales: "Completed sale records in the last 30 days. Non-completed states are excluded.",
    aiAllowed: "Allowed AI requests divided by all AI requests recorded in the last 24 hours.",
  }), []);

  return (
    <>
      <PlatformPageHeader
        title="Overview"
        description="What is happening across Orithos stores, and what needs a person today."
        actions={(
          <>
            <span className="pf-badge is-neutral" title="Activity uses a rolling window; timestamps are shown in Australian Eastern time.">
              <Clock3 size={12} aria-hidden="true" /> Rolling 30 days
            </span>
            <button type="button" className="pf-btn pf-btn-secondary" onClick={refresh} disabled={refreshing}>
              <RefreshCw size={14} className={refreshing ? "animate-spin" : ""} aria-hidden="true" />
              {refreshing ? "Refreshing…" : "Refresh"}
            </button>
          </>
        )}
      />

      {overview.error ? (
        <div role="alert" className="pf-callout is-danger" style={{ marginBottom: 16 }}>
          <TriangleAlert size={15} aria-hidden="true" />
          <span>{overview.error} <button type="button" className="pf-row-action-link" onClick={overview.reload}>Try again</button></span>
        </div>
      ) : null}

      {overview.loading && !overview.data ? (
        <div className="pf-stack" aria-label="Loading overview" role="status">
          <div className="pf-metrics">
            {[0, 1, 2, 3].map((item) => (
              <div className="pf-metric" key={item}>
                <div className="pf-skeleton pf-skeleton-line" style={{ width: "42%" }} />
                <div className="pf-skeleton" style={{ width: "34%", height: 28, marginTop: 12 }} />
                <div className="pf-skeleton pf-skeleton-line" style={{ width: "70%", marginTop: 10 }} />
              </div>
            ))}
          </div>
          <div className="pf-grid-sidebar">
            <div className="pf-panel" style={{ height: 180 }} />
            <div className="pf-panel" style={{ height: 180 }} />
          </div>
        </div>
      ) : summary ? (
        <>
          <div className="pf-metrics" aria-label="Platform activity summary">
            <article className="pf-metric" title={definitions.storesWithSales}>
              <p className="pf-metric-label">Stores with sales</p>
              <p className="pf-metric-value">{summary.activity.storesWithSales.toLocaleString("en-AU")}</p>
              <p className="pf-metric-detail">of {summary.stores.total.toLocaleString("en-AU")} stores · 30 days</p>
            </article>
            <article className="pf-metric" title={definitions.sellingStaff}>
              <p className="pf-metric-label">Selling staff</p>
              <p className="pf-metric-value">{summary.activity.sellingStaff.toLocaleString("en-AU")}</p>
              <p className="pf-metric-detail">distinct staff with a completed sale</p>
            </article>
            <article className="pf-metric" title={definitions.completedSales}>
              <p className="pf-metric-label">Completed sale records</p>
              <p className="pf-metric-value">{summary.activity.completedSales.toLocaleString("en-AU")}</p>
              <p className="pf-metric-detail">last 30 days · non-completed states excluded</p>
            </article>
            <article className="pf-metric" title={definitions.aiAllowed}>
              <p className="pf-metric-label">AI requests allowed</p>
              <p className="pf-metric-value">{ai.data ? `${ai.data.summary.allowedRate.toFixed(1)}%` : "—"}</p>
              <p className="pf-metric-detail">{ai.data ? `${ai.data.summary.requests.toLocaleString("en-AU")} requests · 24 hours` : "AI aggregate unavailable"}</p>
            </article>
          </div>

          <div className="pf-grid-sidebar" style={{ marginTop: 18 }}>
            <section className="pf-panel" aria-labelledby="attention-heading">
              <div className="pf-panel-head">
                <div>
                  <h2 id="attention-heading" className="pf-section-title">Needs attention</h2>
                  <p className="pf-section-desc">Trials ending in the next 7 days. Each item opens the store, not a bulk action.</p>
                </div>
                {attention.length > 0 ? <span className="pf-badge is-warning">{attention.length} trial{attention.length === 1 ? "" : "s"}</span> : null}
              </div>
              <div className="pf-panel-body">
                {attention.length > 0 ? (
                  <div className="pf-attention-list">
                    {attention.map((item) => (
                      <div className="pf-attention-item" key={item.storeId}>
                        <span className="pf-attention-mark" aria-hidden="true"><Clock3 size={14} /></span>
                        <div className="pf-attention-main">
                          <p className="pf-attention-title">
                            <Link href={`/platform/stores/${item.storeId}`} className="pf-store-link">{item.storeName}</Link>
                          </p>
                          <p className="pf-attention-detail">
                            {item.daysLeft <= 0 ? "Trial ends today" : `${item.daysLeft} day${item.daysLeft === 1 ? "" : "s"} left`}
                            {" · "}{formatPlatformDateTime(item.trialEndsAt)}
                          </p>
                        </div>
                        <Link href={`/platform/stores/${item.storeId}`} className="pf-btn pf-btn-ghost pf-btn-sm">
                          Open <ArrowUpRight size={13} aria-hidden="true" />
                        </Link>
                      </div>
                    ))}
                  </div>
                ) : (
                  <PlatformEmpty
                    title="No trials end in the next 7 days"
                    description="This list only includes stores in Trial status with an end date in the next seven days."
                  />
                )}

                {suspended > 0 ? (
                  <div className="pf-callout is-warning" style={{ marginTop: 10 }}>
                    <ShieldAlert size={15} aria-hidden="true" />
                    <span>
                      <strong>{suspended} suspended store{suspended === 1 ? "" : "s"}.</strong>{" "}
                      <Link href="/platform/stores?status=suspended" style={{ fontWeight: 600, textDecoration: "underline" }}>Review suspended stores</Link>
                    </span>
                  </div>
                ) : null}
              </div>
            </section>

            <section className="pf-panel" aria-labelledby="activity-heading">
              <div className="pf-panel-head">
                <div>
                  <h2 id="activity-heading" className="pf-section-title">Recent platform activity</h2>
                  <p className="pf-section-desc">Actions taken by platform operators, newest first.</p>
                </div>
                <Link href="/platform/audit" className="pf-row-action-link">Full audit log</Link>
              </div>
              <div className="pf-panel-body">
                {audit.error ? (
                  <p className="pf-small pf-error-text" role="alert">{audit.error}</p>
                ) : recent.length > 0 ? (
                  <div className="pf-activity-list">
                    {recent.map((event) => (
                      <div className="pf-activity-item" key={event.eventId}>
                        <span className="pf-activity-dot" aria-hidden="true" />
                        <div className="pf-activity-main">
                          <p className="pf-activity-title">{humanizePlatformAction(event.action)}</p>
                          <p className="pf-activity-meta">
                            {event.actorUsername || "Unknown operator"}
                            {event.tenantId ? <> · <Link href={`/platform/stores/${event.tenantId}`} style={{ textDecoration: "underline" }}>store #{event.tenantId}</Link></> : null}
                            {" · "}{formatPlatformDateTime(event.createdAt)}
                          </p>
                        </div>
                        <span className={`pf-badge ${event.outcome === "SUCCEEDED" ? "is-success" : event.outcome === "FAILED" ? "is-danger" : "is-warning"}`}>
                          {event.outcome.toLowerCase()}
                        </span>
                      </div>
                    ))}
                  </div>
                ) : (
                  <PlatformEmpty title="No platform activity yet" description="Privileged actions will appear here with their outcome and operator." />
                )}
              </div>
            </section>
          </div>
          <p className="pf-small pf-faint" style={{ margin: "14px 2px 0" }}>
            Data as of {formatPlatformDateTime(overview.data?.asOf)}. Activity uses a rolling 30-day window; AI uses 24 hours. Displayed times use Australian Eastern time.
          </p>
        </>
      ) : !overview.loading ? (
        <div className="pf-panel"><PlatformEmpty title="Overview data is unavailable" description="The platform API did not return a summary." action={<button type="button" className="pf-btn pf-btn-secondary" onClick={overview.reload}>Try again</button>} /></div>
      ) : null}
    </>
  );
}
