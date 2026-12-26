"use client";

import { useState } from "react";
import Link from "next/link";
import { ArrowUpRight, KeyRound, LoaderCircle, ShieldCheck, SlidersHorizontal } from "lucide-react";
import { useApi } from "@/hooks/useApi";
import { useAuth } from "@/lib/auth";
import { api, ApiError } from "@/lib/api";
import {
  formatPlatformDateTime,
  PlatformEmpty,
  PlatformModal,
  PlatformPageHeader,
} from "@/components/platform/PlatformBits";

interface OperatorRow {
  userId: number;
  role: string;
  active: boolean;
  name: string | null;
  username: string;
  email: string | null;
  createdAt: string | null;
  updatedAt: string | null;
}

const ROLE_COPY: Record<string, string> = {
  OWNER: "All platform capabilities, including approving data operations and managing operator access.",
  ADMIN: "Stores, account support, usage, operations and audit. Cannot approve data operations or manage operator roles.",
  SUPPORT: "Read-only store context plus password reset email support. Cannot suspend, close or erase a store.",
  AUDITOR: "Read-only stores, usage, operations and audit log. No account-support actions.",
};

const ASSIGNABLE_ROLES = ["OWNER", "ADMIN", "SUPPORT", "AUDITOR"] as const;

export default function PlatformSettingsPage() {
  const { user, ready } = useAuth();
  const canManage = ready && Boolean(user?.platformPermissions?.includes("platform.operators.manage"));
  const roster = useApi<{ items: OperatorRow[] }>(canManage ? "/api/platform/operators" : null);
  const role = user?.platformRole || null;
  const [notice, setNotice] = useState<string | null>(null);
  const [grantOpen, setGrantOpen] = useState(false);
  const [grantIdentifier, setGrantIdentifier] = useState("");
  const [grantRole, setGrantRole] = useState("SUPPORT");
  const [grantReason, setGrantReason] = useState("");
  const [grantPassword, setGrantPassword] = useState("");
  const [grantBusy, setGrantBusy] = useState(false);
  const [grantError, setGrantError] = useState<string | null>(null);
  const [editing, setEditing] = useState<OperatorRow | null>(null);
  const [editRole, setEditRole] = useState("SUPPORT");
  const [editActive, setEditActive] = useState(true);
  const [editReason, setEditReason] = useState("");
  const [editPassword, setEditPassword] = useState("");
  const [editBusy, setEditBusy] = useState(false);
  const [editError, setEditError] = useState<string | null>(null);

  function openGrant() {
    setGrantIdentifier("");
    setGrantRole("SUPPORT");
    setGrantReason("");
    setGrantPassword("");
    setGrantError(null);
    setGrantOpen(true);
  }

  function openEdit(operator: OperatorRow) {
    setEditing(operator);
    setEditRole(operator.role);
    setEditActive(operator.active);
    setEditReason("");
    setEditPassword("");
    setEditError(null);
  }

  async function submitGrant() {
    if (grantBusy) return;
    if (!grantIdentifier.trim() || !grantReason.trim()) {
      setGrantError("Username or email and a reason are required.");
      return;
    }
    if (!grantPassword.trim()) {
      setGrantError("Confirm your own password to continue.");
      return;
    }
    setGrantBusy(true);
    setGrantError(null);
    try {
      await api.post("/api/platform/operators", {
        identifier: grantIdentifier.trim(), role: grantRole, reason: grantReason.trim(),
        currentPassword: grantPassword,
      });
      setGrantOpen(false);
      setNotice("Platform access granted. The change is in the audit log.");
      roster.reload();
    } catch (cause) {
      setGrantError(cause instanceof ApiError ? cause.message : "Could not grant platform access.");
    } finally {
      setGrantBusy(false);
    }
  }

  async function submitEdit() {
    if (!editing || editBusy) return;
    if (editReason.trim().length < 4) {
      setEditError("Add a short reason (at least 4 characters).");
      return;
    }
    if (!editPassword.trim()) {
      setEditError("Confirm your own password to continue.");
      return;
    }
    setEditBusy(true);
    setEditError(null);
    try {
      await api.patch(`/api/platform/operators/${editing.userId}`, {
        role: editRole, active: editActive, reason: editReason.trim(), currentPassword: editPassword,
      });
      setEditing(null);
      setNotice("Operator access updated.");
      roster.reload();
    } catch (cause) {
      setEditError(cause instanceof ApiError ? cause.message : "Could not update operator access.");
    } finally {
      setEditBusy(false);
    }
  }

  return (
    <>
      <PlatformPageHeader
        title="Settings"
        description="Your platform access, the operator roster, and tools that sit outside day-to-day store work."
      />

      <div className="pf-stack">
        {notice ? <p role="status" className="pf-callout is-info">{notice}</p> : null}
        <section className="pf-panel" aria-labelledby="your-access-title">
          <div className="pf-panel-head">
            <div>
              <h2 id="your-access-title" className="pf-section-title">Your platform access</h2>
              <p className="pf-section-desc">Roles are explicit grants. Store-admin status alone does not open this console.</p>
            </div>
            <span className="pf-badge is-info"><ShieldCheck size={12} aria-hidden="true" /> {role ? role.toLowerCase() : "operator"}</span>
          </div>
          <div className="pf-panel-body">
            <dl className="pf-dl">
              <div><dt>Signed in as</dt><dd>{user?.name || user?.username} <span className="pf-subline">{user?.email || "No email on account"}</span></dd></div>
              <div><dt>Role</dt><dd>{role || "Not assigned"}</dd></div>
            </dl>
            <div className="pf-divider" />
            <p className="pf-help">{role ? ROLE_COPY[role] || "Platform access is granted by role." : "Ask a platform Owner to grant your account a role."}</p>
            <p className="pf-help" style={{ marginTop: 8 }}>Capabilities are checked again on the server for every request. Actions hidden in this UI are not available through the API either.</p>
          </div>
        </section>

        {canManage ? (
          <section className="pf-panel" aria-labelledby="operator-roster-title">
            <div className="pf-panel-head">
              <div>
                <h2 id="operator-roster-title" className="pf-section-title">Platform operator roster</h2>
                <p className="pf-section-desc">The people who can enter this console. This list does not include store owners or staff.</p>
              </div>
              <span className="pf-badge is-neutral">{roster.data?.items.length ?? "—"} operator{roster.data?.items.length === 1 ? "" : "s"}</span>
            </div>
            <div className="pf-panel-body" style={{ paddingTop: 12 }}>
              {roster.error ? (
                <div role="alert" className="pf-callout is-danger"><span>{roster.error}</span><span className="pf-spacer" /><button type="button" className="pf-row-action-link" onClick={() => roster.reload()}>Try again</button></div>
              ) : roster.loading && !roster.data ? (
                <div className="pf-stack" role="status" aria-label="Loading platform operators">{[0, 1, 2].map((row) => <div className="pf-skeleton pf-skeleton-row" key={row} />)}</div>
              ) : (roster.data?.items.length ?? 0) === 0 ? (
                <PlatformEmpty title="No platform operators found" description="The migration seeds existing platform operators as Owners on first start." />
              ) : (
                <div className="pf-table-wrap pf-responsive-table" style={{ border: 0 }}>
                  <table className="pf-table" style={{ minWidth: 720 }}>
                    <caption className="sr-only">Platform operators and their roles</caption>
                    <thead><tr><th scope="col">Operator</th><th scope="col">Role</th><th scope="col">State</th><th scope="col">Granted</th><th scope="col" className="pf-col-actions"><span className="sr-only">Edit access</span></th></tr></thead>
                    <tbody>
                      {roster.data?.items.map((operator) => (
                        <tr key={operator.userId}>
                          <td className="pf-person-cell">
                            <span className="pf-person-name">{operator.name || operator.username}</span>
                            <span className="pf-subline">@{operator.username}{operator.email ? ` · ${operator.email}` : ""}</span>
                          </td>
                          <td><span className={`pf-badge ${operator.role === "OWNER" ? "is-warning" : operator.role === "AUDITOR" ? "is-neutral" : "is-info"}`}>{operator.role.toLowerCase()}</span></td>
                          <td>{operator.active ? <span className="pf-badge is-success">Active</span> : <span className="pf-badge is-neutral">Disabled</span>}</td>
                          <td className="pf-col-narrow">{formatPlatformDateTime(operator.createdAt)}</td>
                          <td className="pf-col-actions">
                            {Number(user?.id) === operator.userId ? (
                              <span className="pf-small pf-faint">Your account</span>
                            ) : (
                              <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" onClick={() => openEdit(operator)}>Edit access</button>
                            )}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
              <div className="pf-inline" style={{ marginTop: 12 }}>
                <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" onClick={openGrant}>Grant operator access</button>
                <span className="pf-help">The person needs an existing account on the operator store. Every grant and change is audited with a reason.</span>
              </div>
            </div>
          </section>
        ) : null}

        <section className="pf-panel" aria-labelledby="tools-title">
          <div className="pf-panel-head">
            <div>
              <h2 id="tools-title" className="pf-section-title">Tools and data sources</h2>
              <p className="pf-section-desc">Specialised surfaces that are not part of the daily operator workflow.</p>
            </div>
          </div>
          <div className="pf-panel-body">
            <div className="pf-action-list">
              <div className="pf-action-row">
                <div>
                  <p className="pf-action-name"><SlidersHorizontal size={13} aria-hidden="true" style={{ display: "inline", verticalAlign: "-2px", marginRight: 5 }} /> Demo sandbox</p>
                  <p className="pf-action-help">Review and reset sample data for the demo environment.</p>
                </div>
                <Link href="/platform/demo-reset" className="pf-btn pf-btn-secondary pf-btn-sm">Open demo tools <ArrowUpRight size={13} aria-hidden="true" /></Link>
              </div>
              <div className="pf-action-row">
                <div>
                  <p className="pf-action-name"><KeyRound size={13} aria-hidden="true" style={{ display: "inline", verticalAlign: "-2px", marginRight: 5 }} /> Competitor sources</p>
                  <p className="pf-action-help">Review source access terms and permitted fields.</p>
                </div>
                <Link href="/platform/pricing/competitor-sources" className="pf-btn pf-btn-secondary pf-btn-sm">Open sources <ArrowUpRight size={13} aria-hidden="true" /></Link>
              </div>
            </div>
          </div>
        </section>
      </div>

      <PlatformModal
        open={grantOpen}
        title="Grant platform access"
        description="Grant one of the four platform roles to an existing account on the operator store. This is separate from store ownership."
        onClose={() => { if (!grantBusy) setGrantOpen(false); }}
        busy={grantBusy}
        footer={(
          <>
            <button type="button" className="pf-btn pf-btn-ghost" onClick={() => setGrantOpen(false)} disabled={grantBusy}>Cancel</button>
            <button type="button" className="pf-btn pf-btn-primary" onClick={() => void submitGrant()} disabled={grantBusy}>
              {grantBusy ? <LoaderCircle size={14} className="animate-spin" aria-hidden="true" /> : null}
              {grantBusy ? "Granting…" : "Grant access"}
            </button>
          </>
        )}
      >
        <label className="pf-field">
          <span className="pf-label">Operator-store username or email <span aria-hidden="true">*</span></span>
          <input className="pf-input" value={grantIdentifier} onChange={(event) => setGrantIdentifier(event.target.value)} autoComplete="off" placeholder="name@example.com" />
        </label>
        <label className="pf-field">
          <span className="pf-label">Platform role</span>
          <select className="pf-select" style={{ width: "100%" }} value={grantRole} onChange={(event) => setGrantRole(event.target.value)}>
            {ASSIGNABLE_ROLES.map((option) => <option key={option} value={option}>{option.toLowerCase()} — {ROLE_COPY[option]}</option>)}
          </select>
        </label>
        <label className="pf-field">
          <span className="pf-label">Reason <span aria-hidden="true">*</span></span>
          <textarea className="pf-textarea" value={grantReason} onChange={(event) => setGrantReason(event.target.value)} placeholder="Why does this person need platform access?" maxLength={500} />
        </label>
        <label className="pf-field">
          <span className="pf-label">Confirm your password <span aria-hidden="true">*</span></span>
          <input className="pf-input" type="password" value={grantPassword} onChange={(event) => setGrantPassword(event.target.value)} autoComplete="current-password" placeholder="Your own Orithos password" />
          <span className="pf-help">Required for access changes. Your password is checked once and never stored or audited.</span>
        </label>
        {grantError ? <p className="pf-error-text" role="alert">{grantError}</p> : null}
      </PlatformModal>

      <PlatformModal
        open={Boolean(editing)}
        title={editing ? `Change access for ${editing.name || editing.username}` : "Change operator access"}
        description="You cannot change your own operator role or active state. Ask another Owner to make that change."
        onClose={() => { if (!editBusy) setEditing(null); }}
        busy={editBusy}
        footer={(
          <>
            <button type="button" className="pf-btn pf-btn-ghost" onClick={() => setEditing(null)} disabled={editBusy}>Cancel</button>
            <button type="button" className="pf-btn pf-btn-primary" onClick={() => void submitEdit()} disabled={editBusy}>
              {editBusy ? <LoaderCircle size={14} className="animate-spin" aria-hidden="true" /> : null}
              {editBusy ? "Saving…" : "Save access"}
            </button>
          </>
        )}
      >
        <label className="pf-field">
          <span className="pf-label">Platform role</span>
          <select className="pf-select" style={{ width: "100%" }} value={editRole} onChange={(event) => setEditRole(event.target.value)}>
            {ASSIGNABLE_ROLES.map((option) => <option key={option} value={option}>{option.toLowerCase()}</option>)}
          </select>
        </label>
        <label className="pf-inline" style={{ gap: 8 }}>
          <input type="checkbox" className="pf-checkbox" checked={editActive} onChange={(event) => setEditActive(event.target.checked)} />
          <span className="pf-label">Platform access active</span>
        </label>
        <p className="pf-help">Disabling access preserves the grant record and the audit trail; it does not delete the account.</p>
        <label className="pf-field">
          <span className="pf-label">Reason <span aria-hidden="true">*</span></span>
          <textarea className="pf-textarea" value={editReason} onChange={(event) => setEditReason(event.target.value)} placeholder="Example: Role changed after support rota update." maxLength={500} />
          <span className="pf-help">Required and kept in the platform audit log.</span>
        </label>
        <label className="pf-field">
          <span className="pf-label">Confirm your password <span aria-hidden="true">*</span></span>
          <input className="pf-input" type="password" value={editPassword} onChange={(event) => setEditPassword(event.target.value)} autoComplete="current-password" placeholder="Your own Orithos password" />
          <span className="pf-help">Required for access changes. Your password is checked once and never stored or audited.</span>
        </label>
        {editError ? <p className="pf-error-text" role="alert">{editError}</p> : null}
      </PlatformModal>
    </>
  );
}
