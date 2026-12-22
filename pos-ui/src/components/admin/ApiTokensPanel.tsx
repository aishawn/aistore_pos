"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { LoaderCircle } from "lucide-react";
import { api } from "@/lib/api";
import { useAuth } from "@/lib/auth";

interface ScopeGroup {
  key: string;
  label: string;
  description: string;
  readScope: string;
  writeScope: string;
}

interface ApiTokenView {
  id: number;
  name: string;
  tokenPrefix: string | null;
  scopes: string[];
  status: string;
  expiresAt: string | null;
  revokedAt: string | null;
  lastUsedAt: string | null;
  createdAt: string | null;
  rateLimitPerMinute: number;
  dailyQuota: number;
}

interface CreatedToken {
  view: ApiTokenView;
  token: string;
}

interface AuditEntry {
  id: number;
  tokenId: number | null;
  action: string;
  method: string | null;
  path: string | null;
  statusCode: number | null;
  ip: string | null;
  correlationId: string | null;
  durationMs: number | null;
  detail: string | null;
  createdAt: string | null;
}

const EXPIRY_OPTIONS = [
  { value: "30", label: "30 days" },
  { value: "90", label: "90 days" },
  { value: "365", label: "1 year" },
  { value: "0", label: "No expiry" },
];

function formatDate(value: string | null): string {
  if (!value) return "—";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString();
}

function statusClass(status: string): string {
  if (status === "active") return "bg-[var(--oh-tile-green-bg)] text-[var(--oh-tile-green-text)]";
  if (status === "expired") return "bg-[var(--oh-orange-light)] text-[var(--oh-orange)]";
  return "bg-[var(--oh-surface)] text-[var(--oh-muted)]";
}

export function ApiTokensPanel() {
  const { hasPermission } = useAuth();
  const allowed = hasPermission("settings.integrations");

  const [groups, setGroups] = useState<ScopeGroup[]>([]);
  const [tokens, setTokens] = useState<ApiTokenView[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const [name, setName] = useState("");
  const [selectedScopes, setSelectedScopes] = useState<Set<string>>(new Set());
  const [expiresInDays, setExpiresInDays] = useState("365");
  const [rateLimitPerMinute, setRateLimitPerMinute] = useState("");
  const [dailyQuota, setDailyQuota] = useState("");
  const [creating, setCreating] = useState(false);
  const [created, setCreated] = useState<CreatedToken | null>(null);
  const [copied, setCopied] = useState(false);
  const createdPanelRef = useRef<HTMLDivElement | null>(null);

  const [auditTokenId, setAuditTokenId] = useState<number | null>(null);
  const [auditEntries, setAuditEntries] = useState<AuditEntry[]>([]);
  const [auditLoading, setAuditLoading] = useState(false);
  const [auditError, setAuditError] = useState<string | null>(null);

  const refreshTokens = useCallback(async () => {
    const list = await api.get<ApiTokenView[]>("/api/api-tokens");
    setTokens(list);
  }, []);

  useEffect(() => {
    if (!created) return;
    const panel = createdPanelRef.current;
    if (!panel) return;
    try {
      panel.scrollIntoView({ behavior: "smooth", block: "center" });
      panel.focus({ preventScroll: true });
    } catch {
      // The token has already been created. Browser focus or scroll support
      // problems must not replace the confirmation with an error page.
    }
  }, [created]);

  useEffect(() => {
    if (!allowed) return;
    let cancelled = false;
    Promise.all([
      api.get<ScopeGroup[]>("/api/api-tokens/scopes"),
      api.get<ApiTokenView[]>("/api/api-tokens"),
    ])
      .then(([scopeGroups, tokenList]) => {
        if (cancelled) return;
        setGroups(scopeGroups);
        setTokens(tokenList);
      })
      .catch((cause) => {
        if (!cancelled) {
          setError(cause instanceof Error ? cause.message : "Could not load API tokens.");
        }
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [allowed]);

  function toggleScope(scope: string) {
    setSelectedScopes((previous) => {
      const next = new Set(previous);
      if (next.has(scope)) next.delete(scope);
      else next.add(scope);
      return next;
    });
  }

  function selectAllScopes() {
    setSelectedScopes(new Set(groups.flatMap((group) => [group.readScope, group.writeScope])));
  }

  function clearScopes() {
    setSelectedScopes(new Set());
  }

  async function createToken(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!name.trim()) {
      setError("Give the token a name so you can identify it later.");
      return;
    }
    if (selectedScopes.size === 0) {
      setError("Select at least one scope.");
      return;
    }
    const minuteLimit = rateLimitPerMinute.trim()
      ? Number(rateLimitPerMinute)
      : undefined;
    const quota = dailyQuota.trim() ? Number(dailyQuota) : undefined;
    if (minuteLimit !== undefined && (!Number.isInteger(minuteLimit) || minuteLimit < 1)) {
      setError("Requests per minute must be a positive whole number, or left blank for the store default.");
      return;
    }
    if (quota !== undefined && (!Number.isInteger(quota) || quota < 1)) {
      setError("Daily quota must be a positive whole number, or left blank for the store default.");
      return;
    }
    setCreating(true);
    setError(null);
    setNotice(null);
    setCopied(false);
    let result: CreatedToken;
    try {
      const payload: {
        name: string;
        scopes: string[];
        expiresInDays: number;
        rateLimitPerMinute?: number;
        dailyQuota?: number;
      } = {
        name: name.trim(),
        scopes: Array.from(selectedScopes),
        expiresInDays: Number.parseInt(expiresInDays, 10),
      };
      if (minuteLimit !== undefined) payload.rateLimitPerMinute = minuteLimit;
      if (quota !== undefined) payload.dailyQuota = quota;
      result = await api.post<CreatedToken>("/api/api-tokens", payload);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not create the API token.");
      setCreating(false);
      return;
    }
    setCreated(result);
    setName("");
    setSelectedScopes(new Set());
    setExpiresInDays("365");
    setRateLimitPerMinute("");
    setDailyQuota("");
    setCreating(false);
    try {
      await refreshTokens();
    } catch {
      // The token exists and its secret is still in the confirmation panel, so
      // a list reload failure must not look like a failed creation attempt.
      setNotice("The token was created, but the token list could not be reloaded. Use Refresh to reload it.");
    }
  }

  async function revokeToken(token: ApiTokenView) {
    if (!window.confirm(`Revoke "${token.name}"? Requests using it will fail immediately.`)) {
      return;
    }
    setError(null);
    setNotice(null);
    try {
      await api.post(`/api/api-tokens/${token.id}/revoke`);
      if (created?.view.id === token.id) setCreated(null);
      await refreshTokens();
      setNotice(`Revoked "${token.name}".`);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not revoke the API token.");
    }
  }

  async function toggleAudit(token: ApiTokenView) {
    if (auditTokenId === token.id) {
      setAuditTokenId(null);
      setAuditEntries([]);
      setAuditError(null);
      return;
    }
    setAuditTokenId(token.id);
    setAuditEntries([]);
    setAuditError(null);
    setAuditLoading(true);
    try {
      const entries = await api.get<AuditEntry[]>(`/api/api-tokens/${token.id}/audit`, { limit: 50 });
      setAuditEntries(entries);
    } catch (cause) {
      setAuditError(cause instanceof Error ? cause.message : "Could not load token activity.");
    } finally {
      setAuditLoading(false);
    }
  }

  async function copyToken() {
    if (!created) return;
    try {
      await navigator.clipboard.writeText(created.token);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 2000);
    } catch {
      setError("Could not copy automatically. Select the token and copy it manually.");
    }
  }

  if (!allowed) {
    return (
      <div className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4 text-sm leading-6 text-[var(--oh-muted)]">
        API tokens are managed by a store administrator or a role with the integrations permission.
      </div>
    );
  }

  return (
    <div className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4 sm:p-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="max-w-2xl">
          <h3 className="text-sm font-semibold text-[var(--oh-text)]">Scoped API tokens</h3>
          <p className="mt-1 text-sm leading-6 text-[var(--oh-muted)]">
            Long-running integrations can use a dedicated token instead of a user password. Each token is
            bound to this store and your current outlet, can be limited by scope, and can be revoked at
            any time. The full value is shown once. Inside a module you grant, the token acts with
            store-administrator authority, so give it only the scopes it needs.
          </p>
        </div>
        <span className="rounded-full bg-[var(--oh-surface-elevated)] px-2.5 py-1 text-xs font-semibold text-[var(--oh-muted)]">
          120 req/min · 10,000 req/day default
        </span>
      </div>

      {error && (
        <p role="alert" className="mt-4 rounded-md border border-[var(--oh-orange)] bg-[var(--oh-orange-light)] px-3 py-2 text-sm text-[var(--oh-orange)]">
          {error}
        </p>
      )}
      {notice && (
        <p role="status" className="mt-4 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-2 text-sm text-[var(--oh-text)]">
          {notice}
        </p>
      )}

      <form onSubmit={createToken} className="mt-5 grid gap-4 border-t border-[var(--oh-border)] pt-5">
        <div className="grid gap-3 sm:grid-cols-[minmax(0,1fr)_170px]">
          <label className="block text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">
            Token name
            <input
              value={name}
              onChange={(event) => setName(event.target.value)}
              maxLength={120}
              placeholder="e.g. Warehouse sync"
              className="mt-1 min-h-10 w-full rounded border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-normal normal-case tracking-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)]"
            />
          </label>
          <label className="block text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">
            Expires
            <select
              value={expiresInDays}
              onChange={(event) => setExpiresInDays(event.target.value)}
              className="mt-1 min-h-10 w-full rounded border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-normal normal-case tracking-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)]"
            >
              {EXPIRY_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>{option.label}</option>
              ))}
            </select>
          </label>
        </div>
        <div className="grid gap-3 sm:grid-cols-2">
          <label className="block text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">
            Requests per minute (optional)
            <input
              type="number"
              min={1}
              value={rateLimitPerMinute}
              onChange={(event) => setRateLimitPerMinute(event.target.value)}
              placeholder="Store default (120)"
              className="mt-1 min-h-10 w-full rounded border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-normal normal-case tracking-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)]"
            />
          </label>
          <label className="block text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">
            Daily quota (optional)
            <input
              type="number"
              min={1}
              value={dailyQuota}
              onChange={(event) => setDailyQuota(event.target.value)}
              placeholder="Store default (10,000)"
              className="mt-1 min-h-10 w-full rounded border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-normal normal-case tracking-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)]"
            />
          </label>
        </div>

        <fieldset>
          <legend className="text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">
            Scopes
          </legend>
          <p className="mt-1 text-xs leading-5 text-[var(--oh-muted)]">
            Write includes read. Select only the modules this integration needs, or use{" "}
            <button
              type="button"
              onClick={selectAllScopes}
              className="font-semibold text-[var(--oh-primary)] underline"
            >
              Select all permissions
            </button>{" "}
            for a development client.{" "}
            <button
              type="button"
              onClick={clearScopes}
              className="font-semibold text-[var(--oh-primary)] underline"
            >
              Clear
            </button>
            . API tokens never cover platform or tenant administration, API-token management, or the
            sign-in lifecycle routes (work context, password change, logout) — those need a signed-in user
            session token.
          </p>
          <div className="mt-3 grid gap-2 sm:grid-cols-2 xl:grid-cols-3">
            {groups.map((group) => (
              <div key={group.key} className="rounded-md border border-[var(--oh-border)] p-3">
                <div className="text-sm font-semibold text-[var(--oh-text)]">{group.label}</div>
                <p className="mt-1 text-xs leading-5 text-[var(--oh-muted)]">{group.description}</p>
                <div className="mt-2 flex flex-wrap gap-3 text-xs text-[var(--oh-text)]">
                  <label className="inline-flex items-center gap-1.5">
                    <input
                      type="checkbox"
                      checked={selectedScopes.has(group.readScope)}
                      onChange={() => toggleScope(group.readScope)}
                    />
                    Read
                  </label>
                  <label className="inline-flex items-center gap-1.5">
                    <input
                      type="checkbox"
                      checked={selectedScopes.has(group.writeScope)}
                      onChange={() => toggleScope(group.writeScope)}
                    />
                    Write
                  </label>
                </div>
              </div>
            ))}
          </div>
        </fieldset>

        <div>
          <button
            type="submit"
            disabled={creating}
            className="inline-flex min-h-10 items-center gap-2 rounded bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white disabled:cursor-not-allowed disabled:opacity-60"
          >
            {creating && <LoaderCircle className="h-4 w-4 animate-spin" />}
            Create token
          </button>
        </div>
      </form>

      {created && (
        <div
          ref={createdPanelRef}
          role="status"
          aria-live="polite"
          tabIndex={-1}
          className="mt-5 rounded-lg border border-[var(--oh-primary)] bg-[var(--oh-surface-elevated)] p-4 outline-none"
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="text-sm font-semibold text-[var(--oh-text)]">
              Token created — copy “{created.view.name}” now
            </div>
            <button
              type="button"
              onClick={copyToken}
              className="inline-flex min-h-9 items-center rounded border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 text-xs font-semibold text-[var(--oh-text)] hover:border-[var(--oh-primary)]"
            >
              {copied ? "Copied" : "Copy token"}
            </button>
          </div>
          <code className="mt-3 block break-all rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface)] p-3 text-xs leading-5 text-[var(--oh-text)]">
            {created.token}
          </code>
          <p className="mt-2 text-xs leading-5 text-[var(--oh-muted)]">
            This is the only time the full token is displayed. Store it in your integration&apos;s secret
            manager. Send it as <code className="text-[var(--oh-text)]">Authorization: Bearer &lt;token&gt;</code>.
          </p>
        </div>
      )}

      <div className="mt-5 border-t border-[var(--oh-border)] pt-5">
        <div className="flex items-center justify-between gap-2">
          <h3 className="text-sm font-semibold text-[var(--oh-text)]">Your tokens</h3>
          <button
            type="button"
            onClick={() => refreshTokens().catch((cause) => setError(cause instanceof Error ? cause.message : "Could not reload tokens."))}
            className="text-xs font-semibold text-[var(--oh-primary)] underline"
          >
            Refresh
          </button>
        </div>
        {loading ? (
          <p className="mt-3 flex items-center gap-2 text-sm text-[var(--oh-muted)]">
            <LoaderCircle className="h-4 w-4 animate-spin" /> Loading tokens…
          </p>
        ) : tokens.length === 0 ? (
          <p className="mt-3 text-sm text-[var(--oh-muted)]">No API tokens yet.</p>
        ) : (
          <div className="mt-3 space-y-3">
            {tokens.map((token) => (
              <div key={token.id} className="rounded-md border border-[var(--oh-border)] p-3">
                <div className="flex flex-wrap items-start justify-between gap-2">
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-sm font-semibold text-[var(--oh-text)]">{token.name}</span>
                      <span className={`rounded-full px-2 py-0.5 text-[11px] font-semibold capitalize ${statusClass(token.status)}`}>
                        {token.status}
                      </span>
                    </div>
                    <code className="mt-1 block break-all text-xs text-[var(--oh-muted)]">
                      orithos_sk_{token.tokenPrefix}…
                    </code>
                  </div>
                  <button
                    type="button"
                    onClick={() => revokeToken(token)}
                    disabled={token.status === "revoked"}
                    className="min-h-8 rounded border border-[var(--oh-border)] px-2.5 text-xs font-semibold text-[var(--oh-text)] hover:border-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50"
                  >
                    Revoke
                  </button>
                </div>
                <div className="mt-2 grid gap-1 text-xs leading-5 text-[var(--oh-muted)] sm:grid-cols-2">
                  <div>
                    <span className="font-semibold text-[var(--oh-text-secondary)]">Scopes:</span>{" "}
                    <span className="break-words">{token.scopes.join(", ") || "—"}</span>
                  </div>
                  <div>
                    <span className="font-semibold text-[var(--oh-text-secondary)]">Last used:</span>{" "}
                    {formatDate(token.lastUsedAt)}
                  </div>
                  <div>
                    <span className="font-semibold text-[var(--oh-text-secondary)]">Expires:</span>{" "}
                    {formatDate(token.expiresAt)}
                  </div>
                  <div>
                    <span className="font-semibold text-[var(--oh-text-secondary)]">Limits:</span>{" "}
                    {token.rateLimitPerMinute}/min · {token.dailyQuota}/day
                  </div>
                </div>
                <div className="mt-2">
                  <button
                    type="button"
                    onClick={() => toggleAudit(token)}
                    className="text-xs font-semibold text-[var(--oh-primary)] underline"
                  >
                    {auditTokenId === token.id ? "Hide activity" : "Activity"}
                  </button>
                  {auditTokenId === token.id && (
                    <div className="mt-2 rounded border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3">
                      {auditLoading ? (
                        <p className="flex items-center gap-2 text-xs text-[var(--oh-muted)]">
                          <LoaderCircle className="h-3.5 w-3.5 animate-spin" /> Loading activity…
                        </p>
                      ) : auditError ? (
                        <p className="text-xs text-[var(--oh-muted)]">{auditError}</p>
                      ) : auditEntries.length === 0 ? (
                        <p className="text-xs text-[var(--oh-muted)]">No activity recorded yet.</p>
                      ) : (
                        <ul className="space-y-1.5">
                          {auditEntries.map((entry) => (
                            <li key={entry.id} className="text-xs leading-5 text-[var(--oh-muted)]">
                              <span className="font-semibold text-[var(--oh-text-secondary)]">
                                {entry.action}
                              </span>
                              {entry.method && entry.path ? (
                                <span> · {entry.method} {entry.path}</span>
                              ) : null}
                              {entry.statusCode != null ? <span> · {entry.statusCode}</span> : null}
                              <span> · {formatDate(entry.createdAt)}</span>
                              {entry.detail ? <span> · {entry.detail}</span> : null}
                            </li>
                          ))}
                        </ul>
                      )}
                    </div>
                  )}
                </div>
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}
