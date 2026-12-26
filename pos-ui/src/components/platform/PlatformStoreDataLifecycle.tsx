"use client";

import { useState } from "react";
import { Database, LoaderCircle, RefreshCw, ShieldAlert, ShieldCheck } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { useApi } from "@/hooks/useApi";
import { useAuth } from "@/lib/auth";
import {
  formatPlatformDateTime,
  PlatformEmpty,
  PlatformModal,
} from "@/components/platform/PlatformBits";

interface DataOperation {
  id: number;
  tenantId: number;
  kind: string;
  status: "PENDING_APPROVAL" | "APPROVED" | "RUNNING" | "SUCCEEDED" | "FAILED" | "REJECTED" | "CANCELLED";
  requestedBy: number;
  requestedByName: string | null;
  requestedAt: string | null;
  reason: string;
  ticketRef: string | null;
  approvedBy: number | null;
  approvedByName: string | null;
  approvedAt: string | null;
  decisionNote: string | null;
  startedAt: string | null;
  completedAt: string | null;
  summary: Record<string, unknown> | null;
  errorSummary: string | null;
}

interface Preview {
  storeId: number;
  accountKind: "customer" | "test" | string;
  eligible: boolean;
  blockers: string[];
  counts: {
    staffAccounts: number;
    completedSaleRecords: number;
    products: number;
    customers: number;
    outlets: number;
  };
  operations: DataOperation[];
}

type ModalState =
  | { kind: "classify"; nextKind: "test" | "customer" }
  | { kind: "request" }
  | { kind: "approve" | "reject"; operation: DataOperation }
  | null;

const STATUS_TONE: Record<string, string> = {
  PENDING_APPROVAL: "is-warning",
  APPROVED: "is-info",
  RUNNING: "is-info",
  SUCCEEDED: "is-success",
  FAILED: "is-danger",
  REJECTED: "is-neutral",
  CANCELLED: "is-neutral",
};

function statusLabel(status: string): string {
  return status.replaceAll("_", " ").toLowerCase();
}

function errorMessage(cause: unknown): string {
  if (cause instanceof ApiError) {
    return `${cause.message}${cause.correlationId ? ` · Request ID ${cause.correlationId}` : ""}`;
  }
  return "The data operation could not be completed.";
}

export function PlatformStoreDataLifecycle({
  storeId,
  subdomain,
  protectedStore,
  onStoreChanged,
}: {
  storeId: number;
  subdomain: string;
  protectedStore: boolean;
  onStoreChanged: () => void;
}) {
  const { user } = useAuth();
  const permissions = new Set(user?.platformPermissions ?? []);
  const canRequest = permissions.has("platform.data.request");
  const canApprove = permissions.has("platform.data.approve");
  const preview = useApi<Preview>(`/api/platform/stores/${storeId}/data-lifecycle/preview`);
  const [modal, setModal] = useState<ModalState>(null);
  const [reason, setReason] = useState("");
  const [ticketRef, setTicketRef] = useState("");
  const [confirmSubdomain, setConfirmSubdomain] = useState("");
  const [currentPassword, setCurrentPassword] = useState("");
  const [busy, setBusy] = useState(false);
  const [modalError, setModalError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const data = preview.data;
  const accountKind = data?.accountKind === "test" ? "test" : "customer";
  const blockers = data?.blockers ?? [];

  function open(next: ModalState) {
    setModal(next);
    setReason("");
    setTicketRef("");
    setConfirmSubdomain("");
    setCurrentPassword("");
    setModalError(null);
  }

  async function submit() {
    if (!modal || busy) return;
    if (reason.trim().length < 4) {
      setModalError("Add a short note (at least 4 characters).");
      return;
    }
    if (!currentPassword.trim()) {
      setModalError("Confirm your own password to continue.");
      return;
    }
    if (modal.kind === "request" && confirmSubdomain.trim() !== subdomain) {
      setModalError(`Type ${subdomain} exactly to confirm.`);
      return;
    }
    setBusy(true);
    setModalError(null);
    try {
      const base = `/api/platform/stores/${storeId}/data-lifecycle`;
      if (modal.kind === "classify") {
        await api.post(`${base}/classification`, {
          accountKind: modal.nextKind, reason: reason.trim(), currentPassword,
        });
        setNotice(`Store classified as ${modal.nextKind}.`);
      } else if (modal.kind === "request") {
        await api.post(`${base}/purge-requests`, {
          reason: reason.trim(), ticketRef: ticketRef.trim() || undefined,
          confirmSubdomain: confirmSubdomain.trim(), currentPassword,
        });
        setNotice("Purge request created. A different Owner must approve it.");
      } else if (modal.kind === "approve") {
        await api.post(`${base}/purge-requests/${modal.operation.id}/approve`, {
          note: reason.trim(), currentPassword,
        });
        setNotice("Test data purge completed and verified.");
        onStoreChanged();
      } else {
        await api.post(`${base}/purge-requests/${modal.operation.id}/reject`, {
          note: reason.trim(), currentPassword,
        });
        setNotice("Purge request rejected.");
      }
      setModal(null);
      preview.reload();
    } catch (cause) {
      setModalError(errorMessage(cause));
      preview.reload();
    } finally {
      setBusy(false);
    }
  }

  const modalTitle = !modal ? "" : modal.kind === "classify"
    ? (modal.nextKind === "test" ? "Mark this store as test" : "Revert this store to customer")
    : modal.kind === "request" ? "Request test data purge"
      : modal.kind === "approve" ? "Approve and purge test data" : "Reject purge request";

  const modalDescription = !modal ? undefined : modal.kind === "classify"
    ? "Classification controls whether a test-data purge can be requested. Changing it is audited and requires your own password."
    : modal.kind === "request"
      ? "A second, different Owner must approve the request before any data is deleted."
      : modal.kind === "approve"
        ? "Approval immediately starts the database purge. If any verification step fails, all database changes roll back."
        : "Rejecting leaves all store data untouched.";

  return (
    <div className="pf-stack">
      {notice ? <p className="pf-callout is-info" role="status">{notice}</p> : null}
      {preview.error ? (
        <div role="alert" className="pf-callout is-danger">
          <span>{preview.error}</span><span className="pf-spacer" /><button type="button" className="pf-row-action-link" onClick={() => preview.reload()}>Try again</button>
        </div>
      ) : null}

      <section className="pf-panel" aria-labelledby="data-classification-title">
        <div className="pf-panel-head">
          <div>
            <h2 id="data-classification-title" className="pf-section-title">Data classification</h2>
            <p className="pf-section-desc">Only an explicitly classified test store can use the governed purge workflow.</p>
          </div>
          <span className={`pf-badge ${accountKind === "test" ? "is-warning" : "is-neutral"}`}>{accountKind}</span>
        </div>
        <div className="pf-panel-body">
          <div className="pf-callout is-info">
            <Database size={15} aria-hidden="true" />
            <span>
              Classification is not inferred from the store name. Customer stores cannot be hard-purged here; they use close/retention handling instead.
            </span>
          </div>
          {protectedStore ? (
            <p className="pf-help" style={{ marginTop: 12 }}>The operator store is protected from classification changes and purge.</p>
          ) : canApprove && data && !["PENDING_APPROVAL", "RUNNING", "APPROVED"].some((status) => data.operations.some((item) => item.status === status)) ? (
            <div className="pf-inline" style={{ marginTop: 12 }}>
              <button
                type="button"
                className={`pf-btn ${accountKind === "test" ? "pf-btn-secondary" : "pf-btn-primary"}`}
                onClick={() => open({ kind: "classify", nextKind: accountKind === "test" ? "customer" : "test" })}
              >
                {accountKind === "test" ? "Revert to customer" : "Mark as test store"}
              </button>
              <span className="pf-help">Requires your password and a reason. Recorded in the audit log.</span>
            </div>
          ) : !canApprove ? (
            <p className="pf-help" style={{ marginTop: 12 }}>Only a platform Owner can change this store&apos;s data classification.</p>
          ) : null}
        </div>
      </section>

      <section className="pf-panel" aria-labelledby="data-purge-title">
        <div className="pf-panel-head">
          <div>
            <h2 id="data-purge-title" className="pf-section-title">Test-data purge</h2>
            <p className="pf-section-desc">Current tenant-owned database records, removed only after a second Owner approves.</p>
          </div>
          <button type="button" className="pf-icon-btn" onClick={() => preview.reload()} disabled={preview.loading} aria-label="Refresh data lifecycle" title="Refresh data lifecycle">
            <RefreshCw size={15} className={preview.loading ? "animate-spin" : ""} aria-hidden="true" />
          </button>
        </div>
        <div className="pf-panel-body">
          {preview.loading && !data ? (
            <div className="pf-stack" role="status" aria-label="Loading data lifecycle"><div className="pf-skeleton pf-skeleton-row" /><div className="pf-skeleton pf-skeleton-row" /></div>
          ) : data ? (
            <>
              <div className="pf-grid-2" style={{ gap: 10 }}>
                <div className="pf-callout"><span><strong className="pf-num">{data.counts.staffAccounts.toLocaleString("en-AU")}</strong> active staff accounts</span></div>
                <div className="pf-callout"><span><strong className="pf-num">{data.counts.completedSaleRecords.toLocaleString("en-AU")}</strong> completed sale records</span></div>
                <div className="pf-callout"><span><strong className="pf-num">{data.counts.products.toLocaleString("en-AU")}</strong> products</span></div>
                <div className="pf-callout"><span><strong className="pf-num">{data.counts.customers.toLocaleString("en-AU")}</strong> customers</span></div>
                <div className="pf-callout"><span><strong className="pf-num">{data.counts.outlets.toLocaleString("en-AU")}</strong> outlets</span></div>
              </div>

              {blockers.length > 0 ? (
                <div className="pf-callout is-warning" role="status" style={{ marginTop: 12 }}>
                  <ShieldAlert size={15} aria-hidden="true" />
                  <span>
                    <strong>Not eligible yet.</strong> {blockers.join(" ")}
                  </span>
                </div>
              ) : data.eligible ? (
                <div className="pf-callout is-info" style={{ marginTop: 12 }}>
                  <ShieldCheck size={15} aria-hidden="true" />
                  <span>Eligible for a governed test-data purge. The purge covers current tenant-scoped database tables and verified child tables; platform audit history and a non-personal store tombstone are retained.</span>
                </div>
              ) : null}

              <div className="pf-inline" style={{ marginTop: 12 }}>
                {canRequest ? (
                  <button
                    type="button"
                    className="pf-btn pf-btn-danger"
                    disabled={!data.eligible}
                    title={!data.eligible ? "Resolve the blockers and classify the store as test first" : undefined}
                    onClick={() => open({ kind: "request" })}
                  >
                    Request test-data purge…
                  </button>
                ) : null}
                <span className="pf-help">Approval by a different Owner is mandatory. Deletion runs in one transaction and is verified before success is shown.</span>
              </div>

              <div className="pf-divider" />
              <h3 className="pf-action-name">Requests and results</h3>
              {(data.operations.length ?? 0) === 0 ? (
                <PlatformEmpty title="No data operations for this store" description="Purge requests, approvals and verified results will appear here." />
              ) : (
                <div>
                  {data.operations.map((operation) => {
                    const isOwnRequest = Number(user?.id) === operation.requestedBy;
                    return (
                      <div key={operation.id} style={{ padding: "12px 0", borderBottom: "1px solid #ebe9e3" }}>
                        <div className="pf-inline" style={{ justifyContent: "space-between", alignItems: "flex-start" }}>
                          <div className="pf-inline">
                            <span className={`pf-badge ${STATUS_TONE[operation.status] || "is-neutral"}`}>{statusLabel(operation.status)}</span>
                            <span className="pf-small pf-muted">Request #{operation.id}</span>
                          </div>
                          <span className="pf-small pf-muted">{formatPlatformDateTime(operation.requestedAt)}</span>
                        </div>
                        <p className="pf-action-help" style={{ marginTop: 6 }}>Requested by {operation.requestedByName || `user ${operation.requestedBy}`}{operation.ticketRef ? ` · ${operation.ticketRef}` : ""}</p>
                        <p className="pf-action-help">Reason: {operation.reason}</p>
                        {operation.approvedByName ? <p className="pf-action-help">Decision by {operation.approvedByName}: {operation.decisionNote || "No note"}</p> : null}
                        {operation.errorSummary ? <p className="pf-error-text" style={{ marginTop: 5 }}>{operation.errorSummary}</p> : null}
                        {operation.summary ? (
                          <p className="pf-help" style={{ marginTop: 5 }}>
                            Verified: {String(operation.summary.rowsRemoved ?? "—")} rows removed across {String(operation.summary.databaseTenantTables ?? "—")} tenant tables. Platform audit and a non-personal tombstone remain. {String(operation.summary.backupNote || "")}
                          </p>
                        ) : null}
                        {operation.status === "PENDING_APPROVAL" ? (
                          canApprove && !isOwnRequest ? (
                            <div className="pf-inline" style={{ marginTop: 8 }}>
                              <button type="button" className="pf-btn pf-btn-danger-solid pf-btn-sm" onClick={() => open({ kind: "approve", operation })}>Approve &amp; purge…</button>
                              <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" onClick={() => open({ kind: "reject", operation })}>Reject</button>
                            </div>
                          ) : (
                            <p className="pf-help" style={{ marginTop: 6 }}>{isOwnRequest ? "You requested this purge. A different platform Owner must approve it." : "Awaiting a platform Owner. The requester cannot approve their own request."}</p>
                          )
                        ) : null}
                      </div>
                    );
                  })}
                </div>
              )}
            </>
          ) : null}
        </div>
      </section>

      <PlatformModal
        open={Boolean(modal)}
        title={modalTitle}
        description={modalDescription}
        onClose={() => { if (!busy) setModal(null); }}
        busy={busy}
        footer={(
          <>
            <button type="button" className="pf-btn pf-btn-ghost" onClick={() => setModal(null)} disabled={busy}>Cancel</button>
            <button
              type="button"
              className={`pf-btn ${modal?.kind === "approve" ? "pf-btn-danger-solid" : "pf-btn-primary"}`}
              onClick={() => void submit()}
              disabled={busy}
            >
              {busy ? <LoaderCircle size={14} className="animate-spin" aria-hidden="true" /> : null}
              {busy ? "Working…" : modal?.kind === "classify" ? (modal.nextKind === "test" ? "Mark as test" : "Revert to customer")
                : modal?.kind === "request" ? "Create purge request"
                  : modal?.kind === "approve" ? "Approve & purge" : "Reject request"}
            </button>
          </>
        )}
      >
        {modal ? (
          <>
            {modal.kind === "request" ? (
              <label className="pf-field">
                <span className="pf-label">Type <span className="pf-mono">{subdomain}</span> to confirm</span>
                <input className="pf-input" value={confirmSubdomain} onChange={(event) => setConfirmSubdomain(event.target.value)} autoComplete="off" spellCheck={false} />
              </label>
            ) : null}
            <label className="pf-field">
              <span className="pf-label">{modal.kind === "approve" || modal.kind === "reject" ? "Decision note" : "Reason"} <span aria-hidden="true">*</span></span>
              <textarea className="pf-textarea" value={reason} onChange={(event) => setReason(event.target.value)} maxLength={500} placeholder={modal.kind === "approve" ? "Why is this test-data purge safe to run?" : "Describe why this change is needed."} />
              <span className="pf-help">Required. Stored with your operator account in the audit trail.</span>
            </label>
            {modal.kind === "request" ? (
              <label className="pf-field">
                <span className="pf-label">Support ticket / reference</span>
                <input className="pf-input" value={ticketRef} onChange={(event) => setTicketRef(event.target.value)} maxLength={80} placeholder="Optional, e.g. QA-1428" />
              </label>
            ) : null}
            <label className="pf-field">
              <span className="pf-label">Confirm your password <span aria-hidden="true">*</span></span>
              <input className="pf-input" type="password" value={currentPassword} onChange={(event) => setCurrentPassword(event.target.value)} autoComplete="current-password" placeholder="Your own Orithos password" />
              <span className="pf-help">Checked once for this action. Never stored or written to the audit log.</span>
            </label>
            {modalError ? <p className="pf-error-text" role="alert">{modalError}</p> : null}
          </>
        ) : null}
      </PlatformModal>
    </div>
  );
}
