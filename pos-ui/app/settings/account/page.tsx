"use client";

import { useState } from "react";
import { useSearchParams } from "next/navigation";
import Link from "next/link";
import { KeyRound, LoaderCircle, ShieldCheck } from "lucide-react";
import { useAuth } from "@/lib/auth";
import { StoreConnectionStatus } from "@/components/admin/StoreConnectionStatus";
import { StoreOutletsSummary } from "@/components/StoreOutletsSummary";
import { SettingsPage, SettingsSubTabs } from "@/components/admin/SettingsPage";
import { ApiTokensPanel } from "@/components/admin/ApiTokensPanel";

export default function AccountSecurityPage() {
  const params = useSearchParams();
  const requestedTab = params.get("tab");
  const { user, changePassword } = useAuth();
  const [currentPassword, setCurrentPassword] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  async function submit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    setNotice(null);
    if (newPassword !== confirmPassword) {
      setError("The new passwords do not match.");
      return;
    }
    if (newPassword.length < 12) {
      setError("Use at least 12 characters for your new password.");
      return;
    }
    if (new TextEncoder().encode(newPassword).length > 72) {
      setError("Use no more than 72 UTF-8 bytes. Long emoji or accented text can use more than one byte per character.");
      return;
    }

    setBusy(true);
    try {
      await changePassword(currentPassword, newPassword);
      setCurrentPassword("");
      setNewPassword("");
      setConfirmPassword("");
      setNotice("Your password has been updated. Other devices will need to sign in again when their current access token expires.");
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not update your password.");
    } finally {
      setBusy(false);
    }
  }

  const tabs = [
    ["security", "Security"],
    ["stores", "Stores & outlets"],
    ["billing", "Billing"],
    ["developer", "Developer & API"],
    ["connection", "Connection status"],
  ] as const;
  const activeTab = requestedTab === "developer" || requestedTab === "connection" || requestedTab === "billing"
    || requestedTab === "stores"
    ? requestedTab
    : "security";
  return (
    <SettingsPage title="Account" subtitle="Manage your Orithos profile, security and service access." activeHref="/settings/account" subTabs={<SettingsSubTabs label="Account sections" tabs={tabs.map(([key, label]) => ({ label, href: `/settings/account?tab=${key}`, active: activeTab === key }))} />}>

      {activeTab === "billing" && (
        <section className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[var(--oh-shadow-card)] sm:p-6">
          <h2 className="text-base font-semibold text-[var(--oh-text)]">Orithos billing</h2>
          <p className="mt-2 text-sm leading-6 text-[var(--oh-muted)]">
            Legacy subscription billing is not cloned. Orithos billing and invoices will appear here later. Until then, account access is managed by your Orithos administrator.
          </p>
          <div className="mt-4 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-3 text-sm text-[var(--oh-muted)]">
            Coming later — Orithos billing
          </div>
        </section>
      )}
      {activeTab === "developer" && <DeveloperApiPanel />}
      {activeTab === "connection" && <StoreConnectionStatus />}

      {activeTab === "stores" && <StoreOutletsSummary />}

      {activeTab !== "security" ? null : <>

      {user?.pendingPasswordReset && <div role="status" className="rounded-lg border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-950 dark:border-amber-800 dark:bg-amber-950/50 dark:text-amber-200">Your administrator asked you to change your password before continuing.</div>}

      <section className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[var(--oh-shadow-card)] sm:p-6">
        <div className="flex items-start gap-3">
          <span className="grid h-10 w-10 shrink-0 place-items-center rounded-lg bg-[var(--brand-info-tint)] text-[var(--sf-tab-blue)]"><ShieldCheck size={20} /></span>
          <div>
            <h2 className="text-base font-semibold text-[var(--oh-text)]">Account details</h2>
            <p className="mt-1 text-sm text-[var(--oh-muted)]">Your administrator manages account name, email and store access.</p>
          </div>
        </div>
        <dl className="mt-5 grid gap-4 border-t border-[var(--oh-border)] pt-4 sm:grid-cols-3">
          <div><dt className="text-xs font-medium uppercase tracking-wide text-[var(--oh-muted)]">Name</dt><dd className="mt-1 break-words text-sm font-medium text-[var(--oh-text)]">{user?.name || "—"}</dd></div>
          <div><dt className="text-xs font-medium uppercase tracking-wide text-[var(--oh-muted)]">Username</dt><dd className="mt-1 break-words text-sm font-medium text-[var(--oh-text)]">{user?.username || "—"}</dd></div>
          <div><dt className="text-xs font-medium uppercase tracking-wide text-[var(--oh-muted)]">Email</dt><dd className="mt-1 break-all text-sm font-medium text-[var(--oh-text)]">{user?.email || "Not set"}</dd></div>
        </dl>
      </section>

      <section className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[var(--oh-shadow-card)] sm:p-6">
        <div className="flex items-start gap-3">
          <span className="grid h-10 w-10 shrink-0 place-items-center rounded-lg bg-[var(--brand-warning-tint)] text-[var(--oh-warning)]"><KeyRound size={20} /></span>
          <div>
            <h2 className="text-base font-semibold text-[var(--oh-text)]">Change password</h2>
            <p className="mt-1 text-sm text-[var(--oh-muted)]">Use at least 12 characters. Your current password is required to confirm this change.</p>
          </div>
        </div>

        <form onSubmit={submit} className="mt-5 grid max-w-2xl gap-4 border-t border-[var(--oh-border)] pt-5">
          <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text-secondary)]">Current password
            <input type="password" autoComplete="current-password" value={currentPassword} onChange={(event) => setCurrentPassword(event.target.value)} required maxLength={256} className="h-11 rounded-md border border-[var(--oh-border-strong)] bg-[var(--oh-surface-elevated)] px-3 text-base text-[var(--oh-text)] outline-none focus:border-[var(--oh-orange-dark)] focus:ring-2 focus:ring-[var(--oh-primary)]/20" />
          </label>
          <div className="grid gap-4 sm:grid-cols-2">
            <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text-secondary)]">New password
              <input type="password" autoComplete="new-password" value={newPassword} onChange={(event) => setNewPassword(event.target.value)} required minLength={12} maxLength={72} className="h-11 rounded-md border border-[var(--oh-border-strong)] bg-[var(--oh-surface-elevated)] px-3 text-base text-[var(--oh-text)] outline-none focus:border-[var(--oh-orange-dark)] focus:ring-2 focus:ring-[var(--oh-primary)]/20" />
            </label>
            <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text-secondary)]">Confirm new password
              <input type="password" autoComplete="new-password" value={confirmPassword} onChange={(event) => setConfirmPassword(event.target.value)} required minLength={12} maxLength={72} className="h-11 rounded-md border border-[var(--oh-border-strong)] bg-[var(--oh-surface-elevated)] px-3 text-base text-[var(--oh-text)] outline-none focus:border-[var(--oh-orange-dark)] focus:ring-2 focus:ring-[var(--oh-primary)]/20" />
            </label>
          </div>

          {error && <p role="alert" className="rounded-md border border-red-200 bg-red-50 px-3 py-2.5 text-sm text-red-900 dark:border-red-800 dark:bg-red-950/50 dark:text-red-200">{error}</p>}
          {notice && <p role="status" className="rounded-md border border-emerald-200 bg-emerald-50 px-3 py-2.5 text-sm text-emerald-900 dark:border-emerald-800 dark:bg-emerald-950/50 dark:text-emerald-200">{notice}</p>}
          <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
            <p className="max-w-xl text-xs leading-5 text-[var(--oh-muted)]">Forgot your current password? Use Forgot password on the sign-in page, or ask an administrator for a reset link.</p>
        <button type="submit" disabled={busy} className="inline-flex h-11 w-full shrink-0 whitespace-nowrap items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-5 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-60 sm:w-auto">
              {busy && <LoaderCircle size={16} className="animate-spin" />}{busy ? "Updating…" : "Update password"}
            </button>
          </div>
        </form>
      </section>
      </>}
    </SettingsPage>
  );
}

function DeveloperApiPanel() {
  const base = "https://<store-host>";
  const loginExample = `curl -s -X POST "${base}/api/auth/token" \\
  -H "Content-Type: application/json" \\
  -d '{"username":"api-user","password":"<password>"}'`;
  const callExample = `curl -s "${base}/api/products?page=1&size=20" \\
  -H "Authorization: Bearer <accessToken>"`;

  return (
    <section className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[var(--oh-shadow-card)] sm:p-6">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="max-w-2xl">
          <h2 className="text-base font-semibold text-[var(--oh-text)]">Developer &amp; API</h2>
          <p className="mt-2 text-sm leading-6 text-[var(--oh-muted)]">
            Call this store&apos;s internal API from a script, integration or mobile client. Long-running
            integrations should use a scoped API token; scripts and user-facing clients that need the
            signed-in user&apos;s own role exchange an existing store user&apos;s credentials for a
            short-lived session token at <code className="text-[var(--oh-text)]">POST /api/auth/token</code>.
            Store scope applies to every request; session tokens keep role permissions, while API tokens
            use their module scopes. Inside a module an API token is granted, it acts with
            store-administrator authority. Replace{" "}
            <code className="text-[var(--oh-text)]">&lt;store-host&gt;</code> with the host shown in your
            browser&apos;s address bar.
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <Link href={process.env.NEXT_PUBLIC_API_DOCS_URL || "https://orithos.com.au/api-docs"} target="_blank" rel="noreferrer" className="inline-flex min-h-10 items-center rounded border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 text-sm font-semibold text-[var(--oh-text)] no-underline hover:border-[var(--oh-primary)] hover:text-[var(--oh-primary)]">
            API documentation
          </Link>
          <a href="/openapi.json" target="_blank" rel="noreferrer" className="inline-flex min-h-10 items-center rounded border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 text-sm font-semibold text-[var(--oh-text)] no-underline hover:border-[var(--oh-primary)] hover:text-[var(--oh-primary)]">
            OpenAPI JSON
          </a>
        </div>
      </div>

      <div className="mt-5">
        <ApiTokensPanel />
      </div>

      <div className="mt-5 grid gap-5 border-t border-[var(--oh-border)] pt-5 lg:grid-cols-2">
        <div>
          <h3 className="text-sm font-semibold text-[var(--oh-text)]">Get a short-lived session token</h3>
          <ol className="mt-2 list-decimal space-y-2 pl-5 text-sm leading-6 text-[var(--oh-muted)]">
            <li>
              Every store already has an owner account from sign-up or provisioning — sign in as that user
              first. Create a dedicated store user in{" "}
              <Link href="/settings/users" className="font-semibold text-[var(--oh-primary)] underline">
                Settings → Users
              </Link>{" "}
              and give it the smallest role that covers the integration in{" "}
              <Link href="/settings/roles" className="font-semibold text-[var(--oh-primary)] underline">
                Settings → Roles
              </Link>
              . Ask an administrator if you cannot manage users.
            </li>
            <li>
              Call <code className="text-[var(--oh-text)]">POST /api/auth/token</code> with that user&apos;s
              username and password. The response includes{" "}
              <code className="text-[var(--oh-text)]">data.accessToken</code> and{" "}
              <code className="text-[var(--oh-text)]">data.refreshToken</code>.
            </li>
            <li>
              Send{" "}
              <code className="text-[var(--oh-text)]">Authorization: Bearer &lt;accessToken&gt;</code> on
              every store API request.
            </li>
            <li>
              Access tokens expire; the token response&apos;s{" "}
              <code className="text-[var(--oh-text)]">expiresIn</code> gives the lifetime in seconds. Use{" "}
              <code className="text-[var(--oh-text)]">POST /api/auth/token/refresh</code> with the{" "}
              <code className="text-[var(--oh-text)]">refreshToken</code> in the request body to get a new pair.
              Store the new refresh token after each refresh. Revoke the session with{" "}
              <code className="text-[var(--oh-text)]">POST /api/auth/token/logout</code> and the access token as a
              Bearer credential.
            </li>
          </ol>
        </div>
        <div>
          <h3 className="text-sm font-semibold text-[var(--oh-text)]">Current limits</h3>
          <ul className="mt-2 list-disc space-y-2 pl-5 text-sm leading-6 text-[var(--oh-muted)]">
            <li>
              Use a scoped API token for long-running integrations. Do not use a shared administrator
              account for an integration.
            </li>
            <li>
              API tokens are bound to this store and your current outlet, use module-level read/write
              scopes, and can be revoked immediately. Each token defaults to 120 requests per minute and
              10,000 requests per day.
            </li>
            <li>
              Staff management is available to API tokens through the{" "}
              <strong className="font-semibold">Users, roles &amp; sign-in</strong> scope. Platform and tenant
              administration, API-token management and the sign-in lifecycle routes (work context, change
              password, logout) require a signed-in user session token; an API token receives 40302 there.
            </li>
            <li>
              The browser sign-in route <code className="text-[var(--oh-text)]">POST /api/auth/login</code> sets
              HttpOnly session cookies and does not return tokens in JSON. Scripts that need user session tokens
              should use <code className="text-[var(--oh-text)]">POST /api/auth/token</code>; long-running
              integrations should use a scoped API token above.
            </li>
            <li>
              Server-side calls need no browser origin. If a browser client on another origin calls the API,
              that origin must be allowed by the deployment&apos;s CORS configuration.
            </li>
          </ul>
        </div>
      </div>

      <div className="mt-5 grid gap-3 border-t border-[var(--oh-border)] pt-5">
        <div className="text-sm font-semibold text-[var(--oh-text)]">Short-lived user session examples</div>
        <div>
          <div className="text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">
            1. Exchange user credentials for a token
          </div>
          <pre className="mt-1 overflow-x-auto rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface)] p-3 text-xs leading-5 text-[var(--oh-text)]">
            <code>{loginExample}</code>
          </pre>
        </div>
        <div>
          <div className="text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">
            2. Call an endpoint with the returned accessToken
          </div>
          <pre className="mt-1 overflow-x-auto rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface)] p-3 text-xs leading-5 text-[var(--oh-text)]">
            <code>{callExample}</code>
          </pre>
        </div>
      </div>
    </section>
  );
}
