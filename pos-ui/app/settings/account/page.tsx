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
import { InfoDisclosure } from "@/components/InfoDisclosure";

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
    <SettingsPage title="Account" subtitle="Profile, security and service access." activeHref="/settings/account" subTabs={<SettingsSubTabs label="Account sections" tabs={tabs.map(([key, label]) => ({ label, href: `/settings/account?tab=${key}`, active: activeTab === key }))} />}>

      {activeTab === "billing" && (
        <section className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[var(--oh-shadow-card)] sm:p-6">
          <h2 className="text-base font-semibold text-[var(--oh-text)]">Orithos billing</h2>
          <p className="mt-2 text-sm leading-6 text-[var(--oh-muted)]">
            Billing and invoices aren&apos;t available here yet. Until then, your administrator manages account access.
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
          <p className="mt-1.5 text-sm leading-6 text-[var(--oh-muted)]">
            Call this store&apos;s API from scripts, integrations or mobile clients. Store scope applies to every
            request; replace <code className="text-[var(--oh-text)]">&lt;store-host&gt;</code> with the host in your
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

      <InfoDisclosure summary="Short-lived session tokens" className="mt-5 bg-[var(--oh-surface)]">
        <p>
          For user-facing scripts that need the signed-in user&apos;s role permissions. Use a scoped API token for
          long-running integrations.
        </p>
        <ol className="mt-3 list-decimal space-y-2 pl-5 text-sm leading-6">
          <li>
            Sign in as the owner, or create a dedicated store user in{" "}
            <Link href="/settings/users" className="font-semibold text-[var(--oh-primary)] underline">
              Settings → Users
            </Link>{" "}
            with the smallest suitable role from{" "}
            <Link href="/settings/roles" className="font-semibold text-[var(--oh-primary)] underline">
              Settings → Roles
            </Link>
            .
          </li>
          <li>
            Call <code className="text-[var(--oh-text)]">POST /api/auth/token</code> with that user&apos;s username
            and password. The response contains <code className="text-[var(--oh-text)]">data.accessToken</code> and{" "}
            <code className="text-[var(--oh-text)]">data.refreshToken</code>.
          </li>
          <li>
            Send <code className="text-[var(--oh-text)]">Authorization: Bearer &lt;accessToken&gt;</code> with each
            request. Access tokens expire; <code className="text-[var(--oh-text)]">expiresIn</code> is the lifetime
            in seconds. Refresh with <code className="text-[var(--oh-text)]">POST /api/auth/token/refresh</code> and
            replace the stored refresh token. Revoke with{" "}
            <code className="text-[var(--oh-text)]">POST /api/auth/token/logout</code> using the access token as a
            Bearer credential.
          </li>
        </ol>
        <div className="mt-4 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3 text-[13px] leading-5">
          <p className="font-semibold text-[var(--oh-text)]">Permissions and limits</p>
          <ul className="mt-2 list-disc space-y-1 pl-4">
            <li>
              Session tokens keep the user&apos;s role permissions. API tokens use module scopes and act with
              store-administrator authority inside each granted module.
            </li>
            <li>
              API tokens are bound to this store and current outlet. They can be revoked immediately and default to
              120 requests per minute and 10,000 per day.
            </li>
            <li>
              API tokens never cover platform or tenant administration, token management, or sign-in lifecycle routes
              (error 40302). Staff management is available through the{" "}
              <strong className="font-semibold text-[var(--oh-text)]">Users, roles &amp; sign-in</strong> scope.
            </li>
            <li>
              The browser sign-in route <code className="text-[var(--oh-text)]">POST /api/auth/login</code> sets
              HttpOnly cookies and returns no tokens in JSON. Use{" "}
              <code className="text-[var(--oh-text)]">POST /api/auth/token</code> for user session tokens.
            </li>
            <li>
              Server-side calls need no browser origin. Cross-origin browser calls require the origin to be allowed by
              the deployment&apos;s CORS configuration.
            </li>
          </ul>
        </div>
        <div className="mt-4 grid gap-3">
          <div>
            <div className="text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">
              1. Exchange user credentials for a token
            </div>
            <pre className="mt-1 overflow-x-auto rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3 text-xs leading-5 text-[var(--oh-text)]">
              <code>{loginExample}</code>
            </pre>
          </div>
          <div>
            <div className="text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">
              2. Call an endpoint with the returned accessToken
            </div>
            <pre className="mt-1 overflow-x-auto rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3 text-xs leading-5 text-[var(--oh-text)]">
              <code>{callExample}</code>
            </pre>
          </div>
        </div>
      </InfoDisclosure>
    </section>
  );
}
