"use client";

import { useEffect, useMemo, useState } from "react";
import { KeyRound, ShieldCheck, UserPlus, X } from "lucide-react";
import { UserSettingsScaffold } from "@/components/admin/UserSettingsScaffold";
import { AsyncState } from "@/components/admin/AsyncState";
import { api, apiFailureMessage } from "@/lib/api";
import { useApi } from "@/hooks/useApi";
import { useDialogFocus } from "@/hooks/useDialogFocus";
import { useAuth } from "@/lib/auth";

type StaffUser = { id: number; name?: string; username: string; email?: string; isAdmin?: boolean; roleId?: number | null; pendingPasswordReset?: boolean; deletedAt?: string | null };
type Role = { id: number; name: string; managedId?: string | null };
type Permission = { id: number; name: string; safeName: string; section?: string };
type ResetLinkResult = { resetUrl: string; emailSent?: boolean; mailConfigured?: boolean };
type Panel = "create" | "edit" | null;

const sectionOrder = ["Sell", "Stock", "Customers", "Reports", "AI", "Settings"];

/** Mirrors the backend policy: at least 8 characters and no more than 72 UTF-8 bytes. */
function passwordProblem(password: string, confirmation: string): string | null {
  if (password !== confirmation) return "The new passwords do not match.";
  if (password.length < 8) return "Use at least 8 characters for the new password.";
  if (new TextEncoder().encode(password).length > 72) {
    return "Use no more than 72 UTF-8 bytes. Long emoji or accented text can use more than one byte per character.";
  }
  return null;
}

export default function StaffSettingsPage() {
  const { user, ready, hasPermission } = useAuth();
  const canManage = ready && hasPermission("settings.users");
  const canReadRoles = ready && hasPermission("settings.permissions");
  const users = useApi<StaffUser[]>(canManage ? "/api/users" : null);
  const roles = useApi<Role[]>(canManage && canReadRoles ? "/api/roles" : null);
  const [query, setQuery] = useState("");
  const [panel, setPanel] = useState<Panel>(null);
  const [selected, setSelected] = useState<StaffUser | null>(null);
  const [roleId, setRoleId] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [resetLink, setResetLink] = useState<ResetLinkResult | null>(null);
  const [resetBusy, setResetBusy] = useState(false);
  const [copied, setCopied] = useState(false);

  const [permissionResult, setPermissionResult] = useState<{ role: string; data: Permission[]; error: string | null } | null>(null);
  const [permissionRetry, setPermissionRetry] = useState(0);
  const permissionRole = panel && canReadRoles ? roleId : "";
  useEffect(() => {
    if (!permissionRole) return;
    let active = true;
    api.get<Permission[]>(`/api/roles/${permissionRole}/permissions`).then((data) => {
      if (active) setPermissionResult({ role: permissionRole, data, error: null });
    }).catch((cause) => {
      if (active) setPermissionResult({ role: permissionRole, data: [], error: apiFailureMessage(cause, "Could not load role permissions.", "Session expired") });
    });
    return () => { active = false; };
  }, [permissionRole, permissionRetry]);
  const currentPermissions = permissionResult?.role === permissionRole ? permissionResult : null;
  const permissions = {
    data: currentPermissions?.data ?? [],
    error: currentPermissions?.error ?? null,
    loading: Boolean(permissionRole && !currentPermissions),
    reload: () => { setPermissionResult(null); setPermissionRetry((value) => value + 1); },
  };
  useDialogFocus(panel !== null, () => { if (!busy) setPanel(null); });

  const visible = useMemo(() => (users.data ?? []).filter((row) => {
    const text = `${row.name ?? ""} ${row.username} ${row.email ?? ""}`.toLowerCase();
    return text.includes(query.toLowerCase());
  }), [users.data, query]);

  const selectedRole = roles.data?.find((role) => String(role.id) === roleId);
  const grouped = useMemo(() => {
    const map = new Map<string, Permission[]>();
    for (const permission of permissions.data ?? []) {
      const key = permission.section || "Other";
      map.set(key, [...(map.get(key) ?? []), permission]);
    }
    return [...map.keys()].sort((a, b) => {
      const rank = (key: string) => { const i = sectionOrder.findIndex(section => section.toLowerCase() === key.toLowerCase()); return i < 0 ? sectionOrder.length : i; };
      return rank(a) - rank(b) || a.localeCompare(b);
    }).map((key) => [key, map.get(key)!] as const);
  }, [permissions.data]);

  function resetPanelState() {
    setError(null); setNotice(null); setResetLink(null); setCopied(false); setPermissionResult(null);
  }
  function openCreate() {
    resetPanelState();
    setSelected(null); setRoleId(roles.data?.find((r) => r.managedId === "CLERK") ? String(roles.data.find((r) => r.managedId === "CLERK")!.id) : ""); setPanel("create");
  }
  function openEdit(row: StaffUser) {
    resetPanelState();
    setSelected(row); setRoleId(row.roleId ? String(row.roleId) : ""); setPanel("edit");
  }
  async function submit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setError(null);
    const fd = new FormData(event.currentTarget);
    const name = String(fd.get("name") || "").trim();
    const email = String(fd.get("email") || "").trim();
    const newPassword = String(fd.get("newPassword") || "");
    const confirmPassword = String(fd.get("confirmPassword") || "");
    const requireChange = fd.get("requireChange") !== null;
    try {
      if (panel === "create") {
        await api.post("/api/users", { name, username: String(fd.get("username") || "").trim(), email: email || undefined, password: String(fd.get("password") || ""), roleId: roleId ? Number(roleId) : undefined, isAdmin: false });
        setNotice(`Staff account created for ${name || "the new staff member"}.`);
      } else if (selected) {
        // Validate the optional new password before any request so a mismatch cannot half-save the profile.
        const passwordError = newPassword || confirmPassword ? passwordProblem(newPassword, confirmPassword) : null;
        if (passwordError) throw new Error(passwordError);
        await api.put(`/api/users/${selected.id}`, { name, email: email || undefined, roleId: roleId ? Number(roleId) : null });
        if (newPassword) {
          await api.put(`/api/users/${selected.id}/password`, { password: newPassword, requireChange });
          setNotice(requireChange
            ? `Password updated. ${name || "This staff member"} must choose a new password at next sign-in.`
            : `Password updated for ${name || "this staff member"}.`);
        } else {
          setNotice(`Saved changes for ${name || "this staff member"}.`);
        }
      }
      setPanel(null); await users.reload();
    } catch (cause) { setError(apiFailureMessage(cause, "Could not save staff account.", "Session expired")); }
    finally { setBusy(false); }
  }
  async function createResetLink() {
    if (!selected) return;
    setResetBusy(true); setError(null); setResetLink(null); setCopied(false);
    try {
      const result = await api.post<ResetLinkResult>(`/api/auth/users/${selected.id}/reset-link`);
      setResetLink(result);
      await users.reload();
    } catch (cause) { setError(apiFailureMessage(cause, "Could not create a password reset link.", "Session expired")); }
    finally { setResetBusy(false); }
  }
  async function copyResetLink() {
    if (!resetLink) return;
    try { await navigator.clipboard.writeText(resetLink.resetUrl); setCopied(true); } catch { setError("Could not copy the link. Select it and copy manually."); }
  }

  if (ready && !canManage) return <UserSettingsScaffold><div className="rounded-xl border border-amber-200 bg-amber-50 p-5 text-sm text-amber-950">You do not have permission to manage staff. Contact your store administrator.</div></UserSettingsScaffold>;

  return <UserSettingsScaffold>
    <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
      <div><p className="text-sm text-[var(--oh-muted)]">Create staff accounts, assign a role template and set a new password when someone is locked out. Permissions are inherited from the selected role.</p></div>
      <button type="button" onClick={openCreate} disabled={!canManage || !canReadRoles || roles.loading || !roles.data?.length || Boolean(roles.error)} className="inline-flex min-h-11 items-center justify-center gap-2 rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)]"><UserPlus size={17} /> Add staff</button>
    </div>
    <div className="mt-5 flex flex-col gap-3 sm:flex-row"><input aria-label="Search staff" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Search name, username or email" className="h-11 w-full max-w-md rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 text-sm outline-none focus:border-[var(--oh-primary)]" /></div>
    {roles.error && <p role="alert" className="mt-4 text-sm text-[var(--brand-danger)]">Role templates could not be loaded. <button type="button" onClick={roles.reload} className="min-h-11 underline">Retry roles</button></p>}
    {notice && <p role="status" className="mt-4 rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2 text-sm text-emerald-900">{notice}</p>}
    <AsyncState loading={users.loading} error={users.error} empty={!visible.length} emptyText="No staff accounts found." onRetry={users.reload}>
      <div className="mt-4 overflow-x-auto rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]"><table className="w-full text-left text-sm"><thead className="bg-[var(--oh-surface)] text-xs uppercase tracking-wide text-[var(--oh-muted)]"><tr><th className="px-4 py-3">Staff member</th><th className="px-4 py-3">Role</th><th className="px-4 py-3">Status</th><th className="px-4 py-3 text-right">Action</th></tr></thead><tbody className="divide-y divide-[var(--oh-border)]">{visible.map((row) => <tr key={row.id} className="hover:bg-sky-50/40"><td className="px-4 py-3"><p className="font-semibold text-[var(--oh-text)]">{row.name || row.username}</p><p className="text-xs text-[var(--oh-muted)]">{row.email || row.username}</p></td><td className="px-4 py-3 text-[var(--oh-text-secondary)]">{row.isAdmin ? "Administrator" : roles.data?.find((role) => role.id === row.roleId)?.name || "Staff"}</td><td className="px-4 py-3">{row.pendingPasswordReset ? <span className="rounded-full bg-amber-50 px-2 py-1 text-xs font-medium text-amber-800">Password change required</span> : <span className="rounded-full bg-emerald-50 px-2 py-1 text-xs font-medium text-emerald-800">Active</span>}</td><td className="px-4 py-3 text-right"><button type="button" onClick={() => openEdit(row)} disabled={row.isAdmin || !canReadRoles || roles.loading || Boolean(roles.error)} className="min-h-10 rounded-md border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-primary)]">Configure</button></td></tr>)}</tbody></table></div>
    </AsyncState>

    {panel && <div role="presentation" className="fixed inset-0 z-[100] flex items-end justify-center bg-slate-950/50 p-0 sm:items-center sm:p-4" onMouseDown={(e) => { if (e.currentTarget === e.target && !busy) setPanel(null); }}>
      <div role="dialog" aria-modal="true" aria-labelledby="staff-dialog-title" className="max-h-[90dvh] w-full max-w-2xl overflow-y-auto rounded-t-2xl bg-[var(--oh-surface-elevated)] p-5 shadow-2xl sm:rounded-2xl sm:p-6">
        <div className="flex items-start justify-between gap-4">
          <div>
            <h2 id="staff-dialog-title" className="text-xl font-semibold text-[var(--oh-text)]">{panel === "create" ? "Add staff account" : "Configure staff"}</h2>
            <p className="mt-1 text-sm text-[var(--oh-muted)]">Role templates keep access consistent across the store.</p>
          </div>
          <button type="button" aria-label="Close" onClick={() => !busy && setPanel(null)} className="grid size-10 place-items-center rounded-lg hover:bg-[var(--oh-surface)]"><X size={18} /></button>
        </div>
        <form onSubmit={submit} className="mt-5 grid gap-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <label className="grid gap-1.5 text-sm font-medium">Name<input name="name" required defaultValue={selected?.name || ""} className="h-11 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3" /></label>
            <label className="grid gap-1.5 text-sm font-medium">Email<input name="email" type="email" defaultValue={selected?.email || ""} className="h-11 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3" /></label>
          </div>
          {panel === "create" && <div className="grid gap-4 sm:grid-cols-2">
            <label className="grid gap-1.5 text-sm font-medium">Username<input name="username" required autoCapitalize="none" className="h-11 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3" /></label>
            <label className="grid gap-1.5 text-sm font-medium">Temporary password<input name="password" required minLength={8} maxLength={72} autoComplete="new-password" type="password" className="h-11 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3" /><span className="text-xs font-normal text-[var(--oh-muted)]">At least 8 characters.</span></label>
          </div>}
          <label className="grid gap-1.5 text-sm font-medium">Role template<select value={roleId} onChange={(e) => { setPermissionResult(null); setRoleId(e.target.value); }} required className="h-11 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3"><option value="">Select a role</option>{(roles.data ?? []).filter((role) => role.managedId !== "ADMIN" && (user?.isAdmin || role.managedId === "CLERK")).map((role) => <option key={role.id} value={role.id}>{role.name}</option>)}</select></label>
          {panel === "edit" && <section aria-labelledby="staff-password-title" className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
            <div className="flex items-center gap-2">
              <KeyRound size={17} className="text-[var(--oh-primary)]" />
              <h3 id="staff-password-title" className="font-semibold text-[var(--oh-text)]">Set a new password</h3>
            </div>
            <p className="mt-1 text-xs text-[var(--oh-muted)]">Optional. Leave both fields blank to keep the current password. Setting one signs the staff member out on other devices when their current session expires.</p>
            <div className="mt-3 grid gap-4 sm:grid-cols-2">
              <label className="grid gap-1.5 text-sm font-medium">New password<input name="newPassword" type="password" autoComplete="new-password" minLength={8} maxLength={72} className="h-11 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3" /></label>
              <label className="grid gap-1.5 text-sm font-medium">Confirm new password<input name="confirmPassword" type="password" autoComplete="new-password" minLength={8} maxLength={72} className="h-11 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3" /></label>
            </div>
            <label className="mt-3 flex items-start gap-2 text-sm font-medium"><input type="checkbox" name="requireChange" defaultChecked className="mt-1 size-4" /><span>Require a password change at next sign-in<span className="block text-xs font-normal text-[var(--oh-muted)]">Applies only when a new password is set. The staff member is sent to Account settings before continuing.</span></span></label>
            <div className="mt-4 border-t border-[var(--oh-border)] pt-3">
              <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
                <p className="text-xs text-[var(--oh-muted)]">Or email a one-time reset link the staff member can use to choose their own password.</p>
                <button type="button" onClick={createResetLink} disabled={resetBusy || busy} className="inline-flex min-h-10 shrink-0 items-center justify-center gap-2 rounded-lg border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-primary)] disabled:opacity-50">{resetBusy ? "Creating link…" : "Send reset link"}</button>
              </div>
              {resetLink && <div role="status" className="mt-3 rounded-lg border border-sky-200 bg-sky-50 p-3 text-sm text-sky-950">
                <p>{resetLink.emailSent ? "Reset link emailed to the staff member. It expires in 2 hours." : "Email is not configured, so copy this one-time link and send it to the staff member. It expires in 2 hours."}</p>
                <div className="mt-2 flex flex-col gap-2 sm:flex-row">
                  <input readOnly aria-label="Password reset link" value={resetLink.resetUrl} onFocus={(event) => event.currentTarget.select()} className="h-10 w-full rounded-md border border-sky-200 bg-white px-2 text-xs text-sky-950" />
                  <button type="button" onClick={copyResetLink} className="inline-flex min-h-10 shrink-0 items-center justify-center rounded-md border border-sky-300 bg-white px-3 text-sm font-semibold text-sky-900">{copied ? "Copied" : "Copy link"}</button>
                </div>
              </div>}
            </div>
          </section>}
          {selectedRole && <section className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
            <div className="flex items-center gap-2">
              <ShieldCheck size={17} className="text-[var(--oh-primary)]" />
              <h3 className="font-semibold text-[var(--oh-text)]">Inherited permissions · {selectedRole.name}</h3>
            </div>
            <p className="mt-1 text-xs text-[var(--oh-muted)]">These permissions come from the role and apply to every staff member assigned to it.</p>
            {permissions.loading && <p role="status" className="mt-3 text-sm">Loading role permissions…</p>}
            {permissions.error && <p role="alert" className="mt-3 text-sm text-[var(--brand-danger)]">Could not load this role’s permissions. <button type="button" onClick={permissions.reload} className="min-h-11 underline">Retry</button></p>}
            {!permissions.loading && !permissions.error && permissions.data?.length === 0 && <p className="mt-3 text-sm">No permissions are assigned to this role.</p>}
            <div className="mt-3 grid gap-3 sm:grid-cols-2">{grouped.map(([section, items]) => <div key={section}><p className="text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">{section}</p><ul className="mt-1 space-y-1">{items.map((item) => <li key={item.id} className="text-sm text-[var(--oh-text-secondary)]">{item.name}</li>)}</ul></div>)}</div>
          </section>}
          {error && <p role="alert" className="rounded-lg border border-red-200 bg-red-50 p-3 text-sm text-red-900">{error}</p>}
          <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
            <button type="button" onClick={() => setPanel(null)} disabled={busy} className="min-h-11 rounded-lg border border-[var(--oh-border)] px-4 text-sm font-semibold">Cancel</button>
            <button type="submit" disabled={busy || !roleId || permissions.loading || Boolean(permissions.error)} className="min-h-11 rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white disabled:opacity-50">{busy ? "Saving…" : "Save staff"}</button>
          </div>
        </form>
      </div>
    </div>}
  </UserSettingsScaffold>;
}
