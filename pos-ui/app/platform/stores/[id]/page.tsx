"use client";

import { useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import {
  ArrowLeft,
  ArrowUpRight,
  Clock3,
  Database,
  LoaderCircle,
  RefreshCw,
  ShieldCheck,
  TriangleAlert,
  Users,
  Activity,
} from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { useApi } from "@/hooks/useApi";
import { useAuth } from "@/lib/auth";
import { PlatformStorePeople } from "@/components/platform/PlatformStorePeople";
import { PlatformStoreDataLifecycle } from "@/components/platform/PlatformStoreDataLifecycle";
import {
  formatPlatformDate,
  formatPlatformDateTime,
  humanizePlatformAction,
  PlatformEmpty,
  PlatformModal,
  StatusBadge,
} from "@/components/platform/PlatformBits";

interface StoreUsage {
  windowDays: number;
  completedSales: number;
  sellingStaff: number;
  lastSaleAt: string | null;
}

interface StoreDetail {
  id: number;
  name: string;
  subdomain: string;
  status: string;
  contactName?: string | null;
  storeUrl?: string | null;
  trialEndsAt?: string | null;
  createdAt?: string | null;
  platformOperator?: boolean;
  outletId?: number | null;
  owner?: { id: number; username: string; name?: string | null; email?: string | null; isAdmin?: boolean } | null;
  usage?: StoreUsage;
}

interface AiKpi {
  vendorId: number;
  windowHours: number;
  requests: number;
  allowedRate: number;
  p95LatencyMs: number | null;
  lastSeenAt: string | null;
}

interface AuditEvent {
  id: number;
  eventId: string;
  tenantId: number;
  actorId: number | null;
  actorUsername: string | null;
  action: string;
  targetType: string;
  targetId: string | null;
  reason: string;
  outcome: "IN_PROGRESS" | "SUCCEEDED" | "FAILED" | string;
  beforeSummary: string | null;
  afterSummary: string | null;
  errorType: string | null;
  errorCode: number | null;
  correlationId: string | null;
  createdAt: string;
  completedAt: string | null;
}

interface ProvisionStep {
  stepId: string;
  stepName: string;
  outcome: string;
  resourceRef: string | null;
  errorType: string | null;
  errorSummary: string | null;
  startedAt: string;
  completedAt: string | null;
}

interface ProvisionAttempt {
  attemptId: string;
  triggerType: string;
  actorUsername: string | null;
  outcome: string;
  currentStep: string | null;
  errorType: string | null;
  errorSummary: string | null;
  startedAt: string;
  completedAt: string | null;
  steps: ProvisionStep[];
}

type TabKey = "overview" | "usage" | "people" | "data" | "activity";

type ConfirmRequest =
  | { kind: "status"; status: string; title: string; message: string; danger?: boolean }
  | { kind: "trial"; title: string; message: string }
  | { kind: "delete"; title: string; message: string };

const TABS: Array<{ key: TabKey; label: string; icon: typeof Activity }> = [
  { key: "overview", label: "Overview", icon: Activity },
  { key: "usage", label: "Usage", icon: Clock3 },
  { key: "people", label: "People & access", icon: Users },
  { key: "data", label: "Data & retention", icon: Database },
  { key: "activity", label: "Activity", icon: ShieldCheck },
];

function formatSummary(value: string | null): string {
  if (!value) return "—";
  try {
    const parsed = JSON.parse(value) as Record<string, unknown>;
    const entries = Object.entries(parsed);
    return entries.length ? entries.map(([key, item]) => `${key.replaceAll("_", " ")}: ${String(item ?? "—")}`).join(" · ") : "No change details";
  } catch {
    return "Recorded";
  }
}

function errorMessage(cause: unknown): string {
  if (cause instanceof ApiError) {
    return `${cause.message}${cause.correlationId ? ` · Request ID ${cause.correlationId}` : ""}`;
  }
  return "The action could not be completed.";
}

export default function PlatformStoreDetailPage() {
  const params = useParams<{ id: string }>();
  const id = Number(params.id);
  const validId = Number.isSafeInteger(id) && id > 0;
  const { user, ready } = useAuth();
  const permissions = useMemo(() => new Set(user?.platformPermissions ?? []), [user?.platformPermissions]);
  const canView = ready && Boolean(user?.platformOperator) && permissions.has("platform.store.read");
  const [tab, setTab] = useState<TabKey>("overview");
  const [confirm, setConfirm] = useState<ConfirmRequest | null>(null);
  const [reason, setReason] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [typedName, setTypedName] = useState("");
  const [actionError, setActionError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [auditPage, setAuditPage] = useState(1);
  const [provisionPage, setProvisionPage] = useState(1);

  useEffect(() => {
    const requested = new URLSearchParams(window.location.search).get("tab");
    if (requested && TABS.some((item) => item.key === requested)) setTab(requested as TabKey);
  }, []);

  useEffect(() => {
    if (!notice) return;
    const timer = window.setTimeout(() => setNotice(null), 7000);
    return () => window.clearTimeout(timer);
  }, [notice]);

  const store = useApi<StoreDetail>(canView && validId ? `/api/admin/tenants/${id}` : null);
  const ai = useApi<AiKpi>(canView && validId ? `/api/platform/metrics/ai/stores/${id}` : null, { hours: 24 });
  const activity = useApi<{ items: AuditEvent[]; total: number }>(
    canView && validId && tab === "activity" ? `/api/admin/tenants/${id}/audit` : null,
    { page: auditPage, size: 20 },
  );
  const provisioning = useApi<{ items: ProvisionAttempt[]; total: number }>(
    canView && validId && tab === "activity" ? `/api/admin/tenants/${id}/provision-attempts` : null,
    { page: provisionPage, size: 10 },
  );

  function switchTab(next: TabKey) {
    setTab(next);
    const url = new URL(window.location.href);
    if (next === "overview") url.searchParams.delete("tab");
    else url.searchParams.set("tab", next);
    window.history.replaceState(null, "", `${url.pathname}${url.search}`);
  }

  function ask(request: ConfirmRequest) {
    setConfirm(request);
    setReason("");
    setConfirmPassword("");
    setTypedName("");
    setActionError(null);
  }

  async function runConfirmed() {
    if (!confirm || !store.data || busy) return;
    if (reason.trim().length < 4) {
      setActionError("Add a short reason (at least 4 characters).");
      return;
    }
    if (!confirmPassword.trim()) {
      setActionError("Confirm your own password to continue.");
      return;
    }
    if (confirm.kind === "delete" && typedName.trim() !== store.data.subdomain) {
      setActionError(`Type ${store.data.subdomain} exactly to confirm.`);
      return;
    }
    setBusy(true);
    setActionError(null);
    try {
      if (confirm.kind === "status") {
        await api.patch(`/api/admin/tenants/${id}/status`, {
          status: confirm.status, reason: reason.trim(), currentPassword: confirmPassword,
        });
      } else if (confirm.kind === "trial") {
        await api.patch(`/api/admin/tenants/${id}/trial`, {
          days: 14, reason: reason.trim(), currentPassword: confirmPassword,
        });
      } else {
        await api.del(`/api/admin/tenants/${id}`, {
          reason: reason.trim(), currentPassword: confirmPassword,
        });
      }
      setConfirm(null);
      setNotice(confirm.kind === "delete" ? "Trial store access removed." : "Store updated.");
      store.reload();
      ai.reload();
      activity.reload();
      provisioning.reload();
    } catch (cause) {
      setActionError(errorMessage(cause));
    } finally {
      setBusy(false);
    }
  }

  if (!ready) return null;
  if (!canView) {
    return (
      <div className="pf-panel">
        <PlatformEmpty title="You cannot view stores" description="Your platform role does not include store read access." />
      </div>
    );
  }

  if (!validId) {
    return (
      <>
        <Link href="/platform/stores" className="pf-backlink"><ArrowLeft size={14} aria-hidden="true" /> All stores</Link>
        <div className="pf-panel"><PlatformEmpty title="Invalid store id" description="Open Stores and choose a store from the list." /></div>
      </>
    );
  }

  if (store.loading && !store.data) {
    return (
      <div className="pf-stack" role="status" aria-label="Loading store">
        <div className="pf-skeleton pf-skeleton-line" style={{ width: 90 }} />
        <div className="pf-skeleton" style={{ height: 46, width: "38%", maxWidth: 420 }} />
        <div className="pf-skeleton" style={{ height: 42, width: "65%", maxWidth: 700 }} />
        <div className="pf-panel" style={{ height: 290, marginTop: 12 }} />
      </div>
    );
  }

  if (store.error && !store.data) {
    return (
      <>
        <Link href="/platform/stores" className="pf-backlink"><ArrowLeft size={14} aria-hidden="true" /> All stores</Link>
        <div role="alert" className="pf-callout is-danger">
          <TriangleAlert size={15} aria-hidden="true" />
          <span>{store.error}</span><span className="pf-spacer" />
          <button type="button" className="pf-row-action-link" onClick={() => store.reload()}>Try again</button>
        </div>
      </>
    );
  }

  const data = store.data;
  if (!data) return null;

  const status = (data.status || "").toLowerCase();
  const canWrite = permissions.has("platform.store.write");
  const deleted = status === "deleted";
  const refreshing = store.loading || ai.loading;
  const refresh = () => {
    store.reload();
    ai.reload();
    if (tab === "activity") {
      activity.reload();
      provisioning.reload();
    }
  };

  const overview = (
    <div className="pf-grid-sidebar">
      <div className="pf-stack">
        <section className="pf-panel" aria-labelledby="store-summary-title">
          <div className="pf-panel-head">
            <div>
              <h2 id="store-summary-title" className="pf-section-title">Store summary</h2>
              <p className="pf-section-desc">The facts that identify this store and its owner.</p>
            </div>
            <StatusBadge status={data.status} />
          </div>
          <div className="pf-panel-body">
            <dl className="pf-dl">
              <div><dt>Owner</dt><dd>{data.owner ? <>{data.owner.name || data.owner.username}<span className="pf-subline">@{data.owner.username}{data.owner.email ? ` · ${data.owner.email}` : ""}</span></> : <span className="pf-faint">No owner linked</span>}</dd></div>
              <div><dt>Contact on store</dt><dd>{data.contactName || <span className="pf-faint">—</span>}</dd></div>
              <div><dt>Trial ends</dt><dd>{formatPlatformDateTime(data.trialEndsAt)}</dd></div>
              <div><dt>Created</dt><dd>{formatPlatformDateTime(data.createdAt)}</dd></div>
              <div><dt>Store ID</dt><dd className="pf-mono">{data.id}</dd></div>
              <div><dt>Primary outlet ID</dt><dd className="pf-mono">{data.outletId ?? "—"}</dd></div>
            </dl>
            <div className="pf-divider" />
            <dl className="pf-dl">
              <div><dt>Store URL</dt><dd>{data.storeUrl ? <a href={`${data.storeUrl.replace(/\/$/, "")}/login`} target="_blank" rel="noreferrer" className="pf-row-action-link">{data.storeUrl} <ArrowUpRight size={12} aria-hidden="true" style={{ display: "inline", verticalAlign: "-1px" }} /></a> : "—"}</dd></div>
              <div><dt>Subdomain</dt><dd className="pf-mono">{data.subdomain}</dd></div>
            </dl>
            <p className="pf-small pf-faint" style={{ margin: "14px 0 0" }}>“Open store” opens the normal sign-in page in a new tab. It never injects a platform session.</p>
          </div>
        </section>

        <section className="pf-panel" aria-labelledby="store-lifecycle-title">
          <div className="pf-panel-head">
            <div>
              <h2 id="store-lifecycle-title" className="pf-section-title">Lifecycle</h2>
              <p className="pf-section-desc">Changes to access and trial time. Every change is audited with a reason.</p>
            </div>
          </div>
          <div className="pf-panel-body">
            {data.platformOperator ? (
              <p className="pf-callout">Lifecycle changes are blocked on the operator store.</p>
            ) : deleted ? (
              <p className="pf-callout">Tenant access is removed. Retained sales and audit history are still visible for investigation.</p>
            ) : !canWrite ? (
              <p className="pf-callout">Your platform role can view this store but cannot change its lifecycle.</p>
            ) : (
              <div className="pf-action-list">
                {(status === "active" || status === "trial") ? (
                  <div className="pf-action-row">
                    <div><p className="pf-action-name">Suspend store</p><p className="pf-action-help">Block sign-in on this subdomain until reactivated.</p></div>
                    <button type="button" className="pf-btn pf-btn-danger pf-btn-sm" onClick={() => ask({ kind: "status", status: "suspended", title: "Suspend store?", message: "Staff and the owner cannot use this store until it is reactivated. Sales history is not changed.", danger: true })}>Suspend</button>
                  </div>
                ) : null}
                {(status === "suspended" || status === "expired" || status === "trial") ? (
                  <div className="pf-action-row">
                    <div><p className="pf-action-name">Activate store</p><p className="pf-action-help">Restore access for this store URL.</p></div>
                    <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" onClick={() => ask({ kind: "status", status: "active", title: "Activate store?", message: "Access is restored for this store URL. The trial date is preserved." })}>Activate</button>
                  </div>
                ) : null}
                {(status === "active" || status === "trial") ? (
                  <div className="pf-action-row">
                    <div><p className="pf-action-name">Mark expired</p><p className="pf-action-help">Stop access without scheduling a future date.</p></div>
                    <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" onClick={() => ask({ kind: "status", status: "expired", title: "Mark store expired?", message: "The store becomes unavailable. You can reactivate it later.", danger: true })}>Mark expired</button>
                  </div>
                ) : null}
                <div className="pf-action-row">
                  <div><p className="pf-action-name">Extend trial by 14 days</p><p className="pf-action-help">Extends from now. If the store was expired, it returns to Trial.</p></div>
                  <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" onClick={() => ask({ kind: "trial", title: "Extend trial by 14 days?", message: "The trial clock starts again from now. This is recorded with the same reason field." })}>Extend trial</button>
                </div>
              </div>
            )}
          </div>
        </section>
      </div>

      <div className="pf-stack">
        <section className="pf-panel" aria-labelledby="store-usage-preview-title">
          <div className="pf-panel-head">
            <div>
              <h2 id="store-usage-preview-title" className="pf-section-title">Recent usage</h2>
              <p className="pf-section-desc">Completed sale activity, last 30 days.</p>
            </div>
            <button type="button" className="pf-row-action-link" onClick={() => switchTab("usage")}>Details</button>
          </div>
          <div className="pf-panel-body">
            <dl className="pf-dl" style={{ gridTemplateColumns: "1fr 1fr" }}>
              <div><dt>Completed sale records</dt><dd className="pf-num" style={{ fontSize: 20, fontWeight: 600 }}>{data.usage ? data.usage.completedSales.toLocaleString("en-AU") : "—"}</dd></div>
              <div><dt>Selling staff</dt><dd className="pf-num" style={{ fontSize: 20, fontWeight: 600 }}>{data.usage ? data.usage.sellingStaff.toLocaleString("en-AU") : "—"}</dd></div>
            </dl>
            <p className="pf-help" style={{ marginTop: 12 }}>Last completed sale: {formatPlatformDateTime(data.usage?.lastSaleAt)}</p>
            <p className="pf-help" style={{ marginTop: 8 }}>A store is counted only when a completed sale exists. Login and page views are not counted.</p>
          </div>
        </section>

        <section className="pf-panel" aria-labelledby="store-ai-preview-title">
          <div className="pf-panel-head">
            <div>
              <h2 id="store-ai-preview-title" className="pf-section-title">AI usage</h2>
              <p className="pf-section-desc">Allowed requests and latency, last 24 hours.</p>
            </div>
          </div>
          <div className="pf-panel-body">
            {ai.error ? <p className="pf-small pf-muted">AI aggregate is unavailable for this store.</p> : (
              <dl className="pf-dl" style={{ gridTemplateColumns: "1fr 1fr" }}>
                <div><dt>Requests</dt><dd className="pf-num" style={{ fontWeight: 600 }}>{ai.data ? ai.data.requests.toLocaleString("en-AU") : "—"}</dd></div>
                <div><dt>Allowed rate</dt><dd className="pf-num" style={{ fontWeight: 600 }}>{ai.data ? `${ai.data.allowedRate.toFixed(1)}%` : "—"}</dd></div>
                <div><dt>P95 latency</dt><dd className="pf-num" style={{ fontWeight: 600 }}>{ai.data?.p95LatencyMs != null ? `${ai.data.p95LatencyMs} ms` : "—"}</dd></div>
                <div><dt>Last AI activity</dt><dd>{formatPlatformDateTime(ai.data?.lastSeenAt)}</dd></div>
              </dl>
            )}
            <p className="pf-help" style={{ marginTop: 12 }}>Aggregates only. Chat text, prompts and answers are never shown here.</p>
          </div>
        </section>
      </div>
    </div>
  );

  const usage = (
    <div className="pf-stack">
      <div className="pf-metrics" aria-label="Store usage for the rolling 30 day window">
        <article className="pf-metric"><p className="pf-metric-label">Completed sale records</p><p className="pf-metric-value">{data.usage ? data.usage.completedSales.toLocaleString("en-AU") : "—"}</p><p className="pf-metric-detail">rolling 30 days</p></article>
        <article className="pf-metric"><p className="pf-metric-label">Selling staff</p><p className="pf-metric-value">{data.usage ? data.usage.sellingStaff.toLocaleString("en-AU") : "—"}</p><p className="pf-metric-detail">distinct staff with a completed sale</p></article>
        <article className="pf-metric"><p className="pf-metric-label">Last completed sale</p><p className="pf-metric-value" style={{ fontSize: 20, paddingTop: 7 }}>{formatPlatformDate(data.usage?.lastSaleAt)}</p><p className="pf-metric-detail">{data.usage?.lastSaleAt ? formatPlatformDateTime(data.usage.lastSaleAt) : "No completed sale recorded"}</p></article>
        <article className="pf-metric"><p className="pf-metric-label">AI requests · 24 hours</p><p className="pf-metric-value">{ai.data ? ai.data.requests.toLocaleString("en-AU") : "—"}</p><p className="pf-metric-detail">{ai.data ? `${ai.data.allowedRate.toFixed(1)}% allowed` : "AI aggregate unavailable"}</p></article>
      </div>
      <section className="pf-panel">
        <div className="pf-panel-head">
          <div>
            <h2 className="pf-section-title">How these numbers are defined</h2>
            <p className="pf-section-desc">The console reports facts, not a composite health score.</p>
          </div>
          <Link href="/platform/usage" className="pf-row-action-link">All stores <ArrowUpRight size={12} aria-hidden="true" style={{ display: "inline", verticalAlign: "-1px" }} /></Link>
        </div>
        <div className="pf-panel-body">
          <dl className="pf-dl">
            <div><dt>Completed sale records</dt><dd>Records with status Completed. Voided, parked and other non-completed states are excluded.</dd></div>
            <div><dt>Selling staff</dt><dd>Distinct staff user IDs attached to those completed sale records in the same 30-day window.</dd></div>
            <div><dt>Not included</dt><dd>Page views, sign-ins without a sale, system jobs and exported data are not treated as usage.</dd></div>
            <div><dt>AI requests</dt><dd>Request counts from AI audit events. Chat text is kept out of the platform console.</dd></div>
          </dl>
        </div>
      </section>
    </div>
  );

  const dataTab = (
    <div className="pf-stack">
      <PlatformStoreDataLifecycle
        storeId={id}
        subdomain={data.subdomain}
        protectedStore={Boolean(data.platformOperator)}
        onStoreChanged={() => store.reload()}
      />
      <div className="pf-grid-sidebar">
      <section className="pf-panel">
        <div className="pf-panel-head">
          <div>
            <h2 className="pf-section-title">Data & retention</h2>
            <p className="pf-section-desc">Closing a trial is an access change, not a wholesale data erase.</p>
          </div>
        </div>
        <div className="pf-panel-body pf-stack">
          <div className="pf-callout is-info">
            <Database size={15} aria-hidden="true" />
            <span>Sales records are the store&apos;s financial history. Removing a trial from service keeps those records and the platform audit trail available for investigation.</span>
          </div>
          <div>
            <h3 className="pf-action-name">Close trial store access</h3>
            <p className="pf-action-help" style={{ marginTop: 4 }}>Immediately blocks the store URL, removes owner and staff accounts and marks this tenant deleted. Sales history and platform audit records stay available. This action is only offered for stores currently in Trial.</p>
          </div>
          {status === "trial" && canWrite && !data.platformOperator ? (
            <div>
              <button
                type="button"
                className="pf-btn pf-btn-danger"
                onClick={() => ask({
                  kind: "delete",
                  title: "Close this trial store?",
                  message: "This immediately blocks the store, removes its owner and staff accounts and marks the tenant deleted. Sales records and audit history are retained. This is not a data-erasure operation.",
                })}
              >
                Close trial store…
              </button>
            </div>
          ) : (
            <p className="pf-callout">{deleted ? "This store is already closed." : data.platformOperator ? "The operator store is protected." : "Closing a store requires the store-write platform permission and Trial status."}</p>
          )}
        </div>
      </section>
      <section className="pf-panel">
        <div className="pf-panel-head">
          <div>
            <h2 className="pf-section-title">Retention notes</h2>
            <p className="pf-section-desc">What remains after access is removed.</p>
          </div>
        </div>
        <div className="pf-panel-body">
          <dl className="pf-dl" style={{ gridTemplateColumns: "1fr" }}>
            <div><dt>Removed on close</dt><dd>Store access for the subdomain; owner and staff accounts and their active sessions.</dd></div>
            <div><dt>Retained</dt><dd>Completed and non-completed sales records, stock history, and the platform audit log.</dd></div>
            <div><dt>Test-data purge</dt><dd>Only a store explicitly classified as test can enter the governed purge workflow. A second Owner must approve it, and unresolved legacy or object-storage copies block it.</dd></div>
          </dl>
        </div>
      </section>
      </div>
    </div>
  );

  const auditItems = activity.data?.items ?? [];
  const auditTotal = activity.data?.total ?? 0;
  const auditPages = Math.max(1, Math.ceil(auditTotal / 20));
  const provisionItems = provisioning.data?.items ?? [];
  const provisionTotal = provisioning.data?.total ?? 0;
  const provisionPages = Math.max(1, Math.ceil(provisionTotal / 10));

  const activityTab = (
    <div className="pf-stack">
      <section className="pf-panel">
        <div className="pf-panel-head">
          <div>
            <h2 className="pf-section-title">Operation history</h2>
            <p className="pf-section-desc">Platform actions for this store, newest first. Timestamps use Australian Eastern time.</p>
          </div>
          <button type="button" className="pf-icon-btn" onClick={() => activity.reload()} aria-label="Refresh operation history" title="Refresh operation history">
            <RefreshCw size={15} className={activity.loading ? "animate-spin" : ""} aria-hidden="true" />
          </button>
        </div>
        <div className="pf-panel-body" style={{ paddingTop: 8 }}>
          {activity.error ? <p role="alert" className="pf-callout is-danger">{activity.error}</p> : null}
          {activity.loading && auditItems.length === 0 ? (
            <div className="pf-stack" role="status" aria-label="Loading operation history">{[0, 1, 2].map((row) => <div className="pf-skeleton pf-skeleton-row" key={row} />)}</div>
          ) : auditItems.length === 0 ? (
            <PlatformEmpty title="No platform actions recorded" description="Lifecycle changes and account support actions for this store will appear here." />
          ) : (
            <ol style={{ listStyle: "none", margin: 0, padding: 0 }}>
              {auditItems.map((event) => (
                <li key={event.eventId} style={{ padding: "14px 0", borderBottom: "1px solid #ebe9e3" }}>
                  <div className="pf-inline" style={{ justifyContent: "space-between", alignItems: "flex-start" }}>
                    <div style={{ minWidth: 0 }}>
                      <div className="pf-inline">
                        <h3 className="pf-action-name">{humanizePlatformAction(event.action)}</h3>
                        <span className={`pf-badge ${event.outcome === "SUCCEEDED" ? "is-success" : event.outcome === "FAILED" ? "is-danger" : "is-warning"}`}>{event.outcome.toLowerCase()}</span>
                      </div>
                      <p className="pf-action-help" style={{ marginTop: 4 }}>Reason: {event.reason}</p>
                      <p className="pf-action-help">Actor: {event.actorUsername || `User ${event.actorId ?? "unknown"}`} · Target: {event.targetType}{event.targetId ? ` #${event.targetId}` : ""}</p>
                      {event.errorType ? <p className="pf-error-text" style={{ marginTop: 4 }}>{event.errorType}{event.errorCode ? ` · ${event.errorCode}` : ""}</p> : null}
                      {event.correlationId ? <p className="pf-action-help pf-mono" style={{ marginTop: 4 }}>Request ID: {event.correlationId}</p> : null}
                    </div>
                    <time className="pf-small pf-muted" dateTime={event.createdAt} style={{ flex: "none", textAlign: "right" }}>{formatPlatformDateTime(event.createdAt)}</time>
                  </div>
                  {event.beforeSummary || event.afterSummary ? (
                    <details style={{ marginTop: 6 }}>
                      <summary className="pf-small pf-muted" style={{ cursor: "pointer" }}>Change details</summary>
                      <p className="pf-help" style={{ marginTop: 6 }}>Before: {formatSummary(event.beforeSummary)}</p>
                      <p className="pf-help">After: {formatSummary(event.afterSummary)}</p>
                    </details>
                  ) : null}
                </li>
              ))}
            </ol>
          )}
          {auditTotal > 20 ? (
            <div className="pf-pagination" style={{ paddingTop: 12 }}>
              <span>{auditTotal} events</span>
              <div className="pf-inline">
                <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" disabled={auditPage <= 1 || activity.loading} onClick={() => setAuditPage((value) => Math.max(1, value - 1))}>Previous</button>
                <span>Page {auditPage} of {auditPages}</span>
                <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" disabled={auditPage >= auditPages || activity.loading} onClick={() => setAuditPage((value) => value + 1)}>Next</button>
              </div>
            </div>
          ) : null}
        </div>
      </section>

      <section className="pf-panel">
        <div className="pf-panel-head">
          <div>
            <h2 className="pf-section-title">Store setup attempts</h2>
            <p className="pf-section-desc">Provisioning runs with their stages and request identity.</p>
          </div>
        </div>
        <div className="pf-panel-body" style={{ paddingTop: 8 }}>
          {provisioning.error ? <p role="alert" className="pf-callout is-danger">{provisioning.error}</p> : null}
          {provisioning.loading && provisionItems.length === 0 ? <div className="pf-skeleton pf-skeleton-row" /> : provisionItems.length === 0 ? <PlatformEmpty title="No setup attempts recorded" description="Store provisioning attempts are retained with their stage outcomes." /> : (
            <ol style={{ listStyle: "none", margin: 0, padding: 0 }}>
              {provisionItems.map((attempt) => (
                <li key={attempt.attemptId} style={{ padding: "12px 0", borderBottom: "1px solid #ebe9e3" }}>
                  <div className="pf-inline" style={{ justifyContent: "space-between" }}>
                    <div className="pf-inline"><strong className="pf-action-name">{attempt.triggerType === "SIGNUP" ? "Signup setup" : "Platform retry"}</strong><span className={`pf-badge ${attempt.outcome === "SUCCEEDED" ? "is-success" : attempt.outcome === "FAILED" ? "is-danger" : "is-warning"}`}>{attempt.outcome.toLowerCase()}</span></div>
                    <time className="pf-small pf-muted">{formatPlatformDateTime(attempt.startedAt)}</time>
                  </div>
                  <p className="pf-action-help">{attempt.actorUsername || "System-triggered"}{attempt.currentStep ? ` · Current step: ${attempt.currentStep}` : ""}</p>
                  {attempt.errorSummary ? <p className="pf-error-text" style={{ marginTop: 4 }}>{attempt.errorType ? `${attempt.errorType}: ` : ""}{attempt.errorSummary}</p> : null}
                </li>
              ))}
            </ol>
          )}
          {provisionTotal > 10 ? (
            <div className="pf-pagination" style={{ paddingTop: 12 }}>
              <span>{provisionTotal} attempts</span>
              <div className="pf-inline">
                <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" disabled={provisionPage <= 1 || provisioning.loading} onClick={() => setProvisionPage((value) => Math.max(1, value - 1))}>Previous</button>
                <span>Page {provisionPage} of {provisionPages}</span>
                <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" disabled={provisionPage >= provisionPages || provisioning.loading} onClick={() => setProvisionPage((value) => value + 1)}>Next</button>
              </div>
            </div>
          ) : null}
        </div>
      </section>
    </div>
  );

  return (
    <>
      <Link href="/platform/stores" className="pf-backlink"><ArrowLeft size={14} aria-hidden="true" /> All stores</Link>
      <header className="pf-page-head">
        <div style={{ minWidth: 0 }}>
          <div className="pf-identity-title">
            <h1 className="pf-title">{data.name}</h1>
            <StatusBadge status={data.status} />
            {data.platformOperator ? <span className="pf-badge is-warning">Operator store</span> : null}
          </div>
          <div className="pf-identity-meta">
            <span className="pf-mono">{data.subdomain}</span>
            <span>·</span>
            <span>Store ID {data.id}</span>
            {data.storeUrl ? (
              <>
                <span>·</span>
                <a href={`${data.storeUrl.replace(/\/$/, "")}/login`} target="_blank" rel="noreferrer" className="pf-row-action-link">Open store sign-in <ArrowUpRight size={12} aria-hidden="true" style={{ display: "inline", verticalAlign: "-1px" }} /></a>
              </>
            ) : null}
          </div>
        </div>
        <div className="pf-head-actions">
          <button type="button" className="pf-btn pf-btn-secondary" onClick={refresh} disabled={refreshing}>
            <RefreshCw size={14} className={refreshing ? "animate-spin" : ""} aria-hidden="true" />
            {refreshing ? "Refreshing…" : "Refresh"}
          </button>
        </div>
      </header>

      {notice ? <p role="status" className="pf-callout is-info" style={{ marginBottom: 14 }}>{notice}</p> : null}
      {store.error ? <p role="alert" className="pf-callout is-danger" style={{ marginBottom: 14 }}>{store.error}</p> : null}

      <div className="pf-tabs" role="tablist" aria-label="Store sections">
        {TABS.map((item) => {
          const Icon = item.icon;
          return (
            <button
              key={item.key}
              type="button"
              role="tab"
              id={`pf-tab-${item.key}`}
              aria-selected={tab === item.key}
              aria-controls={`pf-panel-${item.key}`}
              className="pf-tab"
              onClick={() => switchTab(item.key)}
            >
              <Icon size={14} aria-hidden="true" />
              {item.label}
            </button>
          );
        })}
      </div>

      <div role="tabpanel" id={`pf-panel-${tab}`} aria-labelledby={`pf-tab-${tab}`}>
        {tab === "overview" ? overview : null}
        {tab === "usage" ? usage : null}
        {tab === "people" ? <PlatformStorePeople storeId={id} /> : null}
        {tab === "data" ? dataTab : null}
        {tab === "activity" ? activityTab : null}
      </div>

      <PlatformModal
        open={Boolean(confirm)}
        title={confirm?.title || ""}
        description={confirm?.message}
        onClose={() => { if (!busy) setConfirm(null); }}
        busy={busy}
        footer={(
          <>
            <button type="button" className="pf-btn pf-btn-ghost" onClick={() => setConfirm(null)} disabled={busy}>Cancel</button>
            <button type="button" className={`pf-btn ${confirm?.kind === "delete" || (confirm?.kind === "status" && confirm.danger) ? "pf-btn-danger-solid" : "pf-btn-primary"}`} onClick={() => void runConfirmed()} disabled={busy || (confirm?.kind === "delete" && typedName.trim() !== data.subdomain)}>
              {busy ? <LoaderCircle size={14} className="animate-spin" aria-hidden="true" /> : null}
              {busy ? "Working…" : confirm?.kind === "delete" ? "Close trial store" : confirm?.kind === "trial" ? "Extend trial" : confirm?.kind === "status" && confirm.status === "active" ? "Activate store" : confirm?.kind === "status" && confirm.status === "expired" ? "Mark expired" : "Suspend store"}
            </button>
          </>
        )}
      >
        {confirm ? (
          <>
            {confirm.kind === "delete" ? (
              <label className="pf-field">
                <span className="pf-label">Type <span className="pf-mono">{data.subdomain}</span> to confirm</span>
                <input className="pf-input" value={typedName} onChange={(event) => setTypedName(event.target.value)} autoComplete="off" spellCheck={false} aria-describedby="pf-delete-store-help" />
                <span id="pf-delete-store-help" className="pf-help">This closes access and removes staff accounts. Sales history is retained.</span>
              </label>
            ) : null}
            <label className="pf-field">
              <span className="pf-label">Reason <span aria-hidden="true">*</span></span>
              <textarea className="pf-textarea" value={reason} onChange={(event) => setReason(event.target.value)} required minLength={4} maxLength={500} placeholder={confirm.kind === "delete" ? "Example: QA trial finished; store no longer needed." : "Example: Customer requested a trial extension."} />
              <span className="pf-help">Required. Written to the platform audit log with your operator account.</span>
            </label>
            <label className="pf-field">
              <span className="pf-label">Confirm your password <span aria-hidden="true">*</span></span>
              <input
                className="pf-input"
                type="password"
                value={confirmPassword}
                onChange={(event) => setConfirmPassword(event.target.value)}
                autoComplete="current-password"
                required
                placeholder="Your own Orithos password"
              />
              <span className="pf-help">High-impact changes ask you to confirm your own password. It is checked once, never stored or written to the audit log.</span>
            </label>
            {actionError ? <p role="alert" className="pf-error-text">{actionError}</p> : null}
          </>
        ) : null}
      </PlatformModal>
    </>
  );
}
