"use client";

import { useEffect, useState } from "react";
import { KeyRound, LoaderCircle, RefreshCw, Search, ShieldOff, UserRoundCheck } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { useApi, useDebouncedValue } from "@/hooks/useApi";
import { useAuth } from "@/lib/auth";
import {
  formatPlatformDate,
  PlatformEmpty,
  PlatformModal,
} from "@/components/platform/PlatformBits";

interface Person {
  id: number;
  name: string | null;
  username: string;
  email: string | null;
  isOwner: boolean;
  pendingPasswordReset: boolean;
  createdAt: string | null;
  hasEmail: boolean;
}

interface PeopleResponse {
  items: Person[];
  total: number;
  emailConfigured: boolean;
}

type ActionKind = "reset" | "revoke" | "change";

type PendingAction = { kind: ActionKind; person: Person } | null;

const ACTION_COPY: Record<ActionKind, { title: string; endpoint: string; confirm: string; description: (person: Person) => string }> = {
  reset: {
    title: "Send password reset email",
    endpoint: "password-reset",
    confirm: "Send reset email",
    description: (person) => `Orithos will email a single-use reset link to ${person.email || "the address on this account"}. The link is never shown in this console. Existing sessions are signed out when the password changes.`,
  },
  revoke: {
    title: "Revoke all sessions",
    endpoint: "revoke-sessions",
    confirm: "Revoke sessions",
    description: (person) => `${person.name || person.username} will be signed out on every device and must sign in again. The password does not change.`,
  },
  change: {
    title: "Require a password change",
    endpoint: "require-password-change",
    confirm: "Require password change",
    description: (person) => `${person.name || person.username} will be signed out and must choose a new password at the next sign-in.`,
  },
};

export function PlatformStorePeople({ storeId }: { storeId: number }) {
  const { user } = useAuth();
  const permissions = new Set(user?.platformPermissions ?? []);
  const canReset = permissions.has("platform.support.reset");
  const canSessions = permissions.has("platform.support.sessions");
  const [query, setQuery] = useState("");
  const debouncedQuery = useDebouncedValue(query, 300);
  const people = useApi<PeopleResponse>(
    Number.isSafeInteger(storeId) && storeId > 0 ? `/api/platform/stores/${storeId}/people` : null,
    { q: debouncedQuery || undefined },
  );
  const [pending, setPending] = useState<PendingAction>(null);
  const [reason, setReason] = useState("");
  const [currentPassword, setCurrentPassword] = useState("");
  const [ticketRef, setTicketRef] = useState("");
  const [busy, setBusy] = useState(false);
  const [modalError, setModalError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    if (!notice) return;
    const timer = window.setTimeout(() => setNotice(null), 7000);
    return () => window.clearTimeout(timer);
  }, [notice]);

  function openAction(kind: ActionKind, person: Person) {
    setPending({ kind, person });
    setReason("");
    setCurrentPassword("");
    setTicketRef("");
    setModalError(null);
  }

  async function submitAction() {
    if (!pending || busy) return;
    if (reason.trim().length < 4) {
      setModalError("Add a short reason (at least 4 characters).");
      return;
    }
    if (!currentPassword.trim()) {
      setModalError("Confirm your own password to continue.");
      return;
    }
    setBusy(true);
    setModalError(null);
    try {
      const copy = ACTION_COPY[pending.kind];
      const result = await api.post<{ message?: string }>(
        `/api/platform/stores/${storeId}/people/${pending.person.id}/${copy.endpoint}`,
        { reason: reason.trim(), ticketRef: ticketRef.trim() || undefined, currentPassword },
      );
      setNotice(result.message || `${copy.confirm} completed.`);
      setPending(null);
      people.reload();
    } catch (cause) {
      setModalError(cause instanceof ApiError ? cause.message : "The action could not be completed.");
    } finally {
      setBusy(false);
    }
  }

  const rows = people.data?.items ?? [];
  const isRefreshing = people.loading && people.data !== null;
  const actionCopy = pending ? ACTION_COPY[pending.kind] : null;
  const hasRowActions = canReset || canSessions;

  return (
    <section className="pf-panel" aria-labelledby="people-panel-title">
      <div className="pf-panel-head">
        <div>
          <h2 id="people-panel-title" className="pf-section-title">People & access</h2>
          <p className="pf-section-desc">Support store owners and staff without ever seeing or choosing their password.</p>
        </div>
        <button type="button" className="pf-btn pf-btn-ghost pf-btn-sm" onClick={() => people.reload()} disabled={people.loading}>
          <RefreshCw size={13} className={people.loading ? "animate-spin" : ""} aria-hidden="true" />
          {isRefreshing ? "Refreshing…" : "Refresh"}
        </button>
      </div>
      <div className="pf-panel-body" style={{ paddingTop: 14 }}>
        {notice ? <p className="pf-callout is-info" role="status" style={{ marginBottom: 12 }}>{notice}</p> : null}
        {people.data && !people.data.emailConfigured && canReset ? (
          <p className="pf-callout is-warning" style={{ marginBottom: 12 }}>
            Email delivery is not configured for this environment. Password reset emails cannot be sent yet; no reset link will be shown as a workaround.
          </p>
        ) : null}
        <div className="pf-callout" style={{ marginBottom: 14 }}>
          <KeyRound size={15} aria-hidden="true" />
          <span>Password resets go to the verified email address only. For security, links and one-time sign-in tokens are not displayed here.</span>
        </div>

        <div className="pf-inline" style={{ marginBottom: 12 }}>
          <div className="pf-search">
            <Search size={15} aria-hidden="true" />
            <input
              className="pf-input"
              type="search"
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Search name, username or email"
              aria-label="Search this store's staff accounts"
            />
          </div>
          <span className="pf-spacer" />
          <span className="pf-small pf-muted">{people.data ? `${people.data.total} account${people.data.total === 1 ? "" : "s"}` : ""}</span>
        </div>

        {people.error ? (
          <div role="alert" className="pf-callout is-danger" style={{ marginBottom: 12 }}>
            <span>{people.error}</span><span className="pf-spacer" /><button type="button" className="pf-row-action-link" onClick={() => people.reload()}>Try again</button>
          </div>
        ) : null}

        {people.loading && !people.data ? (
          <div role="status" aria-label="Loading staff accounts" style={{ display: "grid", gap: 10 }}>
            {[0, 1, 2].map((row) => <div className="pf-skeleton pf-skeleton-row" key={row} />)}
          </div>
        ) : rows.length === 0 ? (
          <PlatformEmpty
            title={query ? "No staff match this search" : "No staff accounts in this store"}
            description={query ? "Try a shorter search or clear the search field." : "The store owner account will appear here once it exists."}
            action={query ? <button type="button" className="pf-btn pf-btn-secondary" onClick={() => setQuery("")}>Clear search</button> : undefined}
          />
        ) : (
          <>
            <div className="pf-table-wrap pf-responsive-table" style={{ border: 0, margin: 0 }}>
              <table className="pf-table" style={{ minWidth: 640 }}>
                <caption className="sr-only">Staff accounts for this store</caption>
                <thead>
                  <tr>
                    <th scope="col">Person</th>
                    <th scope="col">Store access</th>
                    <th scope="col">Account</th>
                    <th scope="col">Created</th>
                    {hasRowActions ? <th scope="col" className="pf-col-actions">Support actions</th> : null}
                  </tr>
                </thead>
                <tbody>
                  {rows.map((person) => (
                    <tr key={person.id}>
                      <td className="pf-person-cell">
                        <span className="pf-person-name">{person.name || person.username}</span>
                        <span className="pf-subline">@{person.username}{person.email ? ` · ${person.email}` : ""}</span>
                      </td>
                      <td><span className={`pf-badge ${person.isOwner ? "is-warning" : "is-neutral"}`}>{person.isOwner ? "Owner" : "Staff"}</span></td>
                      <td>{person.pendingPasswordReset ? <span className="pf-badge is-warning">Password change pending</span> : <span className="pf-badge is-success">Active</span>}</td>
                      <td className="pf-col-narrow">{formatPlatformDate(person.createdAt)}</td>
                      {hasRowActions ? (
                        <td className="pf-col-actions">
                          <div className="pf-actions-cell">
                            {canReset ? (
                              <button
                                type="button"
                                className="pf-btn pf-btn-secondary pf-btn-sm"
                                onClick={() => openAction("reset", person)}
                                disabled={!person.hasEmail || !people.data?.emailConfigured}
                                title={!person.hasEmail ? "This account has no email address" : !people.data?.emailConfigured ? "Email delivery is not configured" : undefined}
                              >
                                Reset password
                              </button>
                            ) : null}
                            {canSessions ? (
                              <>
                                <button type="button" className="pf-btn pf-btn-ghost pf-btn-sm" onClick={() => openAction("revoke", person)}>
                                  Revoke sessions
                                </button>
                                <button type="button" className="pf-btn pf-btn-ghost pf-btn-sm" onClick={() => openAction("change", person)}>
                                  Require change
                                </button>
                              </>
                            ) : null}
                          </div>
                        </td>
                      ) : null}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="pf-mobile-cards" aria-label="Staff accounts">
              {rows.map((person) => (
                <article className="pf-mobile-card" key={person.id}>
                  <div className="pf-mobile-card-head">
                    <div>
                      <h3 className="pf-mobile-card-title">{person.name || person.username}</h3>
                      <span className="pf-subline">@{person.username}{person.email ? ` · ${person.email}` : ""}</span>
                    </div>
                    <span className={`pf-badge ${person.isOwner ? "is-warning" : "is-neutral"}`}>{person.isOwner ? "Owner" : "Staff"}</span>
                  </div>
                  <dl className="pf-mobile-card-grid">
                    <div><dt>Account</dt><dd>{person.pendingPasswordReset ? "Password change pending" : "Active"}</dd></div>
                    <div><dt>Created</dt><dd>{formatPlatformDate(person.createdAt)}</dd></div>
                  </dl>
                  {hasRowActions ? (
                    <div className="pf-inline" style={{ marginTop: 12 }}>
                      {canReset ? <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" onClick={() => openAction("reset", person)} disabled={!person.hasEmail || !people.data?.emailConfigured} title={!person.hasEmail ? "This account has no email address" : !people.data?.emailConfigured ? "Email delivery is not configured" : undefined}>Reset password</button> : null}
                      {canSessions ? <button type="button" className="pf-btn pf-btn-ghost pf-btn-sm" onClick={() => openAction("revoke", person)}>Revoke sessions</button> : null}
                      {canSessions ? <button type="button" className="pf-btn pf-btn-ghost pf-btn-sm" onClick={() => openAction("change", person)}>Require change</button> : null}
                    </div>
                  ) : null}
                </article>
              ))}
            </div>
          </>
        )}
      </div>

      <PlatformModal
        open={Boolean(pending)}
        title={actionCopy?.title || ""}
        description={pending && actionCopy ? actionCopy.description(pending.person) : undefined}
        onClose={() => { if (!busy) setPending(null); }}
        busy={busy}
        footer={(
          <>
            <button type="button" className="pf-btn pf-btn-ghost" onClick={() => setPending(null)} disabled={busy}>Cancel</button>
            <button
              type="button"
              className={`pf-btn ${pending?.kind === "revoke" ? "pf-btn-danger-solid" : "pf-btn-primary"}`}
              onClick={() => void submitAction()}
              disabled={busy || (pending?.kind === "reset" && !people.data?.emailConfigured)}
            >
              {busy ? <LoaderCircle size={14} className="animate-spin" aria-hidden="true" /> : pending?.kind === "reset" ? <UserRoundCheck size={14} aria-hidden="true" /> : <ShieldOff size={14} aria-hidden="true" />}
              {busy ? "Working…" : actionCopy?.confirm || "Confirm"}
            </button>
          </>
        )}
      >
        {pending ? (
          <>
            <div className="pf-callout is-warning">
              <span>This action is recorded in the platform audit log with your name, reason and ticket reference.</span>
            </div>
            <label className="pf-field">
              <span className="pf-label">Reason <span aria-hidden="true">*</span></span>
              <textarea
                className="pf-textarea"
                value={reason}
                onChange={(event) => setReason(event.target.value)}
                placeholder="Example: Owner requested sign-in help after replacing their phone."
                required
                minLength={4}
                maxLength={500}
                aria-describedby="pf-people-reason-help"
              />
              <span id="pf-people-reason-help" className="pf-help">Required. Describe why this account needs help; do not include passwords.</span>
            </label>
            <label className="pf-field">
              <span className="pf-label">Support ticket / reference</span>
              <input
                className="pf-input"
                value={ticketRef}
                onChange={(event) => setTicketRef(event.target.value)}
                maxLength={80}
                placeholder="Optional, e.g. SUPPORT-1428"
              />
            </label>
            <label className="pf-field">
              <span className="pf-label">Confirm your password <span aria-hidden="true">*</span></span>
              <input
                className="pf-input"
                type="password"
                value={currentPassword}
                onChange={(event) => setCurrentPassword(event.target.value)}
                autoComplete="current-password"
                required
                placeholder="Your own Orithos password"
              />
              <span className="pf-help">Account-support actions require your own password. It is checked once, never stored or written to the audit log.</span>
            </label>
            {modalError ? <p className="pf-error-text" role="alert">{modalError}</p> : null}
          </>
        ) : null}
      </PlatformModal>
    </section>
  );
}
