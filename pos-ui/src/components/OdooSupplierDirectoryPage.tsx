"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import {
  AlertCircle,
  Check,
  Eye,
  GitMerge,
  LoaderCircle,
  Pencil,
  Plus,
  RefreshCw,
  Store,
  Trash2,
  UserPlus,
  X,
} from "lucide-react";
import { api, type Page } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { useDialogFocus } from "@/hooks/useDialogFocus";
import { Sparkline } from "@/components/admin/Sparkline";
import {
  AdminPageLayout,
  AdminPrimaryButton,
  AdminSearchInput,
  AdminSecondaryButton,
} from "@/components/admin/AdminPageLayout";
import { ListPagination } from "@/components/admin/Pagination";

const PAGE_SIZE = 40;

interface SupplierRecord {
  id: string | number;
  name: string;
  phone?: string | null;
  email?: string | null;
  businessNumber?: string | null;
  accountNumber?: string | null;
  productCount?: number | null;
  performance30d?: number[] | null;
}

function SupplierEmptyState({ hasSearch, onClear, onAdd }: { hasSearch: boolean; onClear: () => void; onAdd: () => void }) {
  return (
    <div role="status" className="flex min-h-64 flex-col items-center justify-center px-5 py-12 text-center">
      <span className="grid h-11 w-11 place-items-center rounded-full bg-[var(--oh-orange-light)] text-[var(--oh-primary)]"><Store size={20} aria-hidden="true" /></span>
      <h2 className="mt-4 text-sm font-semibold text-[var(--oh-text)]">{hasSearch ? "No suppliers found" : "No suppliers yet"}</h2>
      <p className="mt-1 max-w-sm text-sm leading-5 text-[var(--oh-muted)]">{hasSearch ? "Try a different name, phone, email or reference." : "Add a distributor to use it when preparing purchase requests."}</p>
      {hasSearch ? (
        <button type="button" onClick={onClear} className="mt-4 inline-flex min-h-11 items-center rounded-lg border border-[var(--oh-border)] bg-white px-3 text-sm font-semibold text-[var(--oh-primary)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">Clear search</button>
      ) : (
        <button type="button" onClick={onAdd} className="mt-4 inline-flex min-h-11 items-center gap-1.5 rounded-lg bg-[var(--oh-primary)] px-3 text-sm font-semibold text-white transition-colors hover:bg-[var(--oh-primary-hover)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"><Plus size={15} /> Add supplier</button>
      )}
    </div>
  );
}

function ActionLink({
  href,
  label,
  icon: Icon,
}: {
  href: string;
  label: string;
  icon: typeof Eye;
}) {
  return (
    <Link
      href={href}
      className="inline-flex min-h-11 items-center gap-1.5 rounded-lg border border-[var(--oh-border)] bg-white px-3 text-sm font-medium text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
    >
      <Icon size={14} aria-hidden="true" />
      {label}
    </Link>
  );
}

export function SupplierDirectoryPage() {
  return <SupplierDirectory />;
}

function SupplierDirectory() {
  const searchParams = useSearchParams();
  const { hasPermission } = useAuth();
  const canManage = hasPermission("stock.suppliers");
  const [connected, setConnected] = useState<boolean | null>(null);
  const [connectionRetryKey, setConnectionRetryKey] = useState(0);
  const [checkingConnection, setCheckingConnection] = useState(true);
  const [items, setItems] = useState<SupplierRecord[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [query, setQuery] = useState("");
  const [debouncedQuery, setDebouncedQuery] = useState("");
  const loadedFilters = useRef("");
  const [loading, setLoading] = useState(true);
  const [lastLoadedAt, setLastLoadedAt] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [refreshKey, setRefreshKey] = useState(0);
  const [deletingId, setDeletingId] = useState<string | number | null>(null);
  const [mergeOpen, setMergeOpen] = useState(false);
  const [mergeTargetId, setMergeTargetId] = useState("");
  const [mergeSourceIds, setMergeSourceIds] = useState<string[]>([]);
  const [merging, setMerging] = useState(false);
  const [mergeError, setMergeError] = useState<string | null>(null);

  useEffect(() => {
    const initialQuery = searchParams.get("q");
    if (initialQuery !== null) setQuery(initialQuery);
  }, [searchParams]);
  const [createOpen, setCreateOpen] = useState(false);
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);
  const [createForm, setCreateForm] = useState({ name: "", phone: "", email: "", vat: "", ref: "" });
  const requestRevision = useRef(0);
  const supplierNameInputRef = useRef<HTMLInputElement>(null);
  useDialogFocus(createOpen, () => {
    if (!creating) setCreateOpen(false);
  }, undefined, supplierNameInputRef);
  useDialogFocus(mergeOpen, () => {
    if (!merging) setMergeOpen(false);
  });

  useEffect(() => {
    const timer = window.setTimeout(() => {
      const next = query.trim();
      setDebouncedQuery((current) => (current === next ? current : next));
      setPage(1);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [query]);

  useEffect(() => {
    let cancelled = false;
    setCheckingConnection(true);
    void api.get<unknown>("/api/auth/me").then(() => {
      if (!cancelled) setConnected(true);
    }).catch((cause) => {
      if (!cancelled) {
        setConnected(false);
        setError(cause instanceof Error ? cause.message : "Could not check your Orithos session.");
      }
    }).finally(() => {
      if (!cancelled) setCheckingConnection(false);
    });
    return () => { cancelled = true; };
  }, [connectionRetryKey]);

  const loadSuppliers = useCallback(async (pageNumber: number) => {
    if (connected !== true) return;
    const revision = ++requestRevision.current;
    setLoading(true);
    setError(null);
    try {
      const result = await api.get<Page<SupplierRecord>>("/api/suppliers", {
        name: debouncedQuery || undefined,
        page: pageNumber,
        size: PAGE_SIZE,
      });
      if (revision !== requestRevision.current) return;
      const lastPage = Math.max(1, Math.ceil(result.total / PAGE_SIZE));
      if (!result.items.length && result.total > 0 && pageNumber > lastPage) {
        // Rows on this page were removed (delete/merge); fall back to the last page that still has rows.
        setPage(lastPage);
        return;
      }
      setItems(result.items);
      setTotal(result.total);
      setLastLoadedAt(Date.now());
    } catch (cause) {
      if (revision === requestRevision.current) setError(cause instanceof Error ? cause.message : "Could not load Orithos suppliers.");
    } finally {
      if (revision === requestRevision.current) setLoading(false);
    }
  }, [connected, debouncedQuery]);

  useEffect(() => {
    const filters = JSON.stringify([connected, debouncedQuery]);
    if (loadedFilters.current !== filters) { setItems([]); setTotal(0); loadedFilters.current = filters; }
    void loadSuppliers(page);
    return () => { requestRevision.current += 1; };
  }, [loadSuppliers, refreshKey, connected, debouncedQuery, page]);

  async function createSupplier(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setCreating(true);
    setCreateError(null);
    try {
      await api.post("/api/suppliers", {
        name: createForm.name,
        phone: createForm.phone || null,
        email: createForm.email || null,
        businessNumber: createForm.vat || null,
        accountNumber: createForm.ref || null,
      });
      setCreateOpen(false);
      setCreateForm({ name: "", phone: "", email: "", vat: "", ref: "" });
      setQuery("");
      setDebouncedQuery("");
      setPage(1);
      setRefreshKey((value) => value + 1);
    } catch (cause) {
      setCreateError(cause instanceof Error ? cause.message : "Could not create the supplier.");
    } finally {
      setCreating(false);
    }
  }

  async function deleteSupplier(supplier: SupplierRecord) {
    if (!canManage) return;
    const confirmed = window.confirm(`Delete supplier “${supplier.name}”? This soft-deletes the supplier record.`);
    if (!confirmed) return;
    setDeletingId(supplier.id);
    setError(null);
    try {
      await api.del(`/api/suppliers/${supplier.id}`);
      setRefreshKey((value) => value + 1);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not delete the supplier.");
    } finally {
      setDeletingId(null);
    }
  }

  async function mergeSuppliers(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!mergeTargetId || mergeSourceIds.length === 0) {
      setMergeError("Choose a keep-supplier and at least one supplier to merge.");
      return;
    }
    setMerging(true);
    setMergeError(null);
    try {
      await api.put(`/api/suppliers/${mergeTargetId}/merge`, {
        sourceIds: mergeSourceIds.map((id) => Number(id)).filter((id) => Number.isFinite(id)),
      });
      setMergeOpen(false);
      setMergeTargetId("");
      setMergeSourceIds([]);
      setRefreshKey((value) => value + 1);
    } catch (cause) {
      setMergeError(cause instanceof Error ? cause.message : "Could not merge suppliers.");
    } finally {
      setMerging(false);
    }
  }

  function openCreateSupplier() {
    setCreateError(null);
    setCreateOpen(true);
  }

  function clearSearch() {
    setQuery("");
    setDebouncedQuery("");
  }

  const mergeCandidates = useMemo(
    () => items.filter((supplier) => String(supplier.id) !== mergeTargetId),
    [items, mergeTargetId],
  );

  return (
    <div data-testid="supplier-results-scroll" className="h-full min-h-0">
      <AdminPageLayout
        compact
        title="Suppliers"
        subtitle={`Supplier contacts available to your Orithos staff account.${lastLoadedAt !== null ? ` Last refreshed ${new Date(lastLoadedAt).toLocaleTimeString()}.` : ""}`}
        count={connected === false || (loading && items.length === 0) ? undefined : total}
        countLabel="Results"
        actions={
          <>
            <AdminSecondaryButton onClick={() => setRefreshKey((value) => value + 1)} disabled={connected !== true || loading} title="Refresh suppliers">
              {loading ? <LoaderCircle size={16} className="animate-spin" /> : <RefreshCw size={16} />} Refresh
            </AdminSecondaryButton>
            {canManage && (
              <AdminSecondaryButton onClick={() => { setMergeError(null); setMergeOpen(true); }} disabled={connected !== true || items.length < 2}>
                <GitMerge size={16} /> Merge Suppliers
              </AdminSecondaryButton>
            )}
            {canManage && (
              <AdminPrimaryButton onClick={openCreateSupplier} disabled={connected !== true}>
                <Plus size={16} /> Add Supplier
              </AdminPrimaryButton>
            )}
          </>
        }
        search={connected === false ? undefined : (
          <AdminSearchInput
            label="Search suppliers"
            value={query}
            onChange={setQuery}
            placeholder="Search by name, phone, email, ABN or reference"
          />
        )}
        fullBleed
      >
      {connected === false ? (
        <section className="grid min-h-64 place-items-center rounded-lg border border-[var(--oh-border)] bg-white p-8 text-center">
          <div className="max-w-md">
            <AlertCircle className="mx-auto text-amber-600" size={28} />
            <h2 className="mt-3 text-lg font-semibold text-[var(--oh-text)]">Supplier service unavailable</h2>
            <p className="mt-2 text-sm leading-6 text-[var(--oh-muted)]">Your signed-in Orithos account could not load suppliers. Retry the connection.</p>
            <div className="mt-4 flex flex-wrap justify-center gap-2">
              <button type="button" onClick={() => setConnectionRetryKey((value) => value + 1)} disabled={checkingConnection} className="inline-flex min-h-11 items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-white px-4 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-60">{checkingConnection ? <LoaderCircle size={15} className="animate-spin" /> : <RefreshCw size={15} />} {checkingConnection ? "Retrying…" : "Retry connection"}</button>
            </div>
          </div>
        </section>
      ) : (
        <div className="flex flex-col gap-3">
          {error && <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-rose-200 bg-rose-50 px-3 py-2.5 text-sm leading-5 text-rose-800"><span>{error}{items.length > 0 && " The list below is the last successful result and may be out of date."}</span><button type="button" onClick={() => void loadSuppliers(page)} disabled={loading} className="inline-flex min-h-11 items-center gap-2 rounded-md border border-rose-300 bg-white px-3 font-semibold text-rose-900 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60">{loading ? <LoaderCircle size={14} className="animate-spin" /> : <RefreshCw size={14} />} Retry</button></div>}

          <section className="shrink-0 overflow-visible rounded-lg border border-[var(--oh-border)] bg-white shadow-[var(--oh-shadow-card)]">
            <table aria-label="Orithos suppliers" className="hidden w-full min-w-[860px] border-collapse text-left text-sm xl:table">
              <thead className="sticky top-0 z-10 bg-[var(--oh-surface)] text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)] shadow-[0_1px_0_var(--oh-border)]">
                <tr>
                  <th scope="col" className="px-4 py-3">Name</th>
                  <th scope="col" className="px-4 py-3 text-center">Product Count</th>
                  <th scope="col" className="px-4 py-3 text-center">Performance</th>
                  <th scope="col" className="px-4 py-3 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--oh-border)]">
                {loading && items.length === 0 ? Array.from({ length: 6 }, (_, index) => <tr key={`supplier-skeleton-${index}`} aria-hidden="true">
                  <td colSpan={4} className="px-4 py-3"><div className="grid grid-cols-[1.6fr_.7fr_1fr_1.4fr] items-center gap-4">
                    <span className="h-4 animate-pulse rounded bg-[var(--oh-border)]" /><span className="mx-auto h-4 w-10 animate-pulse rounded bg-[var(--oh-border)]" /><span className="mx-auto h-8 w-36 animate-pulse rounded bg-[var(--oh-border)]" /><span className="ml-auto h-4 w-48 animate-pulse rounded bg-[var(--oh-border)]" />
                  </div></td>
                </tr>) : items.length === 0 ? (
                  <tr><td colSpan={4} className="p-0"><SupplierEmptyState hasSearch={Boolean(debouncedQuery)} onClear={clearSearch} onAdd={openCreateSupplier} /></td></tr>
                ) : items.map((supplier) => {
                  const points = supplier.performance30d ?? [];
                  const units = points.reduce((sum, point) => sum + (Number(point) || 0), 0);
                  return (
                    <tr key={supplier.id} className="transition-colors hover:bg-[var(--oh-surface)]/70">
                      <td className="px-4 py-3">
                        <Link href={`/suppliers/${supplier.id}/edit`} className="inline-flex min-h-11 items-center font-semibold text-[var(--oh-primary)] hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
                          {supplier.name}
                        </Link>
                      </td>
                      <td className="px-4 py-3 text-center tabular-nums text-[var(--oh-text)]">{Number(supplier.productCount ?? 0).toLocaleString("en-AU")}</td>
                      <td className="px-4 py-3">
                        <div className="mx-auto flex min-w-[140px] max-w-[180px] flex-col items-center gap-1" title="Units sold per day over the past 30 business days">
                          <Sparkline points={points} width={140} height={36} />
                          <span className="text-[11px] tabular-nums text-[var(--oh-muted)]">{points.length ? `${units.toLocaleString("en-AU")} units · 30d` : "Performance unavailable"}</span>
                        </div>
                      </td>
                      <td className="px-4 py-3">
                        <div className="flex flex-wrap items-center justify-end gap-2">
                          <ActionLink href={`/suppliers/${supplier.id}/edit`} label="View" icon={Eye} />
                          {canManage && <ActionLink href={`/suppliers/${supplier.id}/edit`} label="Edit" icon={Pencil} />}
                          {canManage && <ActionLink href={`/suppliers/${supplier.id}/assign`} label="Assign" icon={UserPlus} />}
                          {canManage && (
                            <button
                              type="button"
                              onClick={() => void deleteSupplier(supplier)}
                              disabled={deletingId === supplier.id}
                              className="inline-flex min-h-11 items-center gap-1.5 rounded-lg border border-rose-200 bg-white px-3 text-sm font-medium text-rose-800 transition-colors hover:bg-rose-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60"
                            >
                              {deletingId === supplier.id ? <LoaderCircle size={14} className="animate-spin" /> : <Trash2 size={14} aria-hidden="true" />}
                              Delete
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
            <div className="divide-y divide-[var(--oh-border)] xl:hidden">
              {loading && items.length === 0 ? (
                <div role="status" aria-label="Loading suppliers" className="divide-y divide-[var(--oh-border)]">
                  {Array.from({ length: 6 }, (_, index) => <div key={`supplier-mobile-skeleton-${index}`} aria-hidden="true" className="px-4 py-4">
                    <div className="h-4 w-44 animate-pulse rounded bg-[var(--oh-border)]" />
                    <div className="mt-3 grid gap-2 sm:grid-cols-2"><span className="h-11 animate-pulse rounded-lg bg-[var(--oh-surface)]" /><span className="h-11 animate-pulse rounded-lg bg-[var(--oh-surface)]" /></div>
                  </div>)}
                  <p className="flex items-center justify-center gap-2 px-4 py-3 text-sm text-[var(--oh-muted)]"><LoaderCircle size={15} className="animate-spin" />Loading suppliers…</p>
                </div>
              ) : items.length === 0 ? (
                <SupplierEmptyState hasSearch={Boolean(debouncedQuery)} onClear={clearSearch} onAdd={openCreateSupplier} />
              ) : items.map((supplier) => {
                const points = supplier.performance30d ?? [];
                const units = points.reduce((sum, point) => sum + (Number(point) || 0), 0);
                return (
                  <article key={supplier.id} className="px-4 py-3.5">
                    <header className="flex items-start justify-between gap-3">
                      <div className="min-w-0">
                        <Link href={`/suppliers/${supplier.id}/edit`} className="break-words text-sm font-semibold text-[var(--oh-primary)] hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
                          {supplier.name}
                        </Link>
                        <p className="mt-1 text-xs text-[var(--oh-muted)]">{Number(supplier.productCount ?? 0).toLocaleString("en-AU")} products</p>
                      </div>
                      <div className="shrink-0 text-right">
                        <Sparkline points={points} width={96} height={28} />
                        <p className="mt-1 text-[11px] tabular-nums text-[var(--oh-muted)]">{points.length ? `${units.toLocaleString("en-AU")} · 30d` : "No performance"}</p>
                      </div>
                    </header>
                    <footer className="mt-3 flex flex-wrap justify-end gap-2 border-t border-[var(--oh-border)] pt-3">
                      <ActionLink href={`/suppliers/${supplier.id}/edit`} label="View" icon={Eye} />
                      {canManage && <ActionLink href={`/suppliers/${supplier.id}/edit`} label="Edit" icon={Pencil} />}
                      {canManage && <ActionLink href={`/suppliers/${supplier.id}/assign`} label="Assign" icon={UserPlus} />}
                      {canManage && (
                        <button
                          type="button"
                          onClick={() => void deleteSupplier(supplier)}
                          disabled={deletingId === supplier.id}
                          aria-label={`Delete ${supplier.name}`}
                          title="Delete supplier"
                          className="inline-flex h-11 w-11 items-center justify-center rounded-lg border border-rose-200 text-rose-800 transition-colors hover:bg-rose-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60"
                        >
                          {deletingId === supplier.id ? <LoaderCircle size={15} className="animate-spin" /> : <Trash2 size={15} aria-hidden="true" />}
                        </button>
                      )}
                    </footer>
                  </article>
                );
              })}
            </div>
          </section>

          <ListPagination
            page={page}
            size={PAGE_SIZE}
            total={total}
            onPage={setPage}
            itemLabel="suppliers"
            disabled={loading}
            ariaLabel="Suppliers pagination"
            className="shrink-0"
          />
        </div>
      )}
      {createOpen && <div className="fixed inset-0 z-50 grid place-items-center overflow-y-auto bg-slate-950/50 p-4" onMouseDown={(event) => { if (event.target === event.currentTarget && !creating) setCreateOpen(false); }}>
        <section role="dialog" aria-modal="true" aria-labelledby="supplier-create-title" className="my-auto max-h-[calc(100dvh-2rem)] w-full max-w-xl overflow-y-auto rounded-xl border border-[var(--oh-border)] bg-white shadow-2xl">
          <header className="flex items-start justify-between gap-4 border-b border-[var(--oh-border)] p-4 sm:p-5"><div><h2 id="supplier-create-title" className="text-lg font-semibold text-[var(--oh-text)]">Add supplier to Orithos</h2><p className="mt-1 text-sm text-[var(--oh-muted)]">Use the distributor’s real business details. This creates a company contact in Orithos.</p></div><button type="button" onClick={() => setCreateOpen(false)} disabled={creating} aria-label="Close" className="grid h-11 w-11 shrink-0 place-items-center rounded-lg text-[var(--oh-muted)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50"><X size={18} /></button></header>
          <form onSubmit={(event) => void createSupplier(event)} className="grid gap-3 p-4 sm:gap-4 sm:p-5">
            <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]"><span>Business name <span className="text-red-700">*</span></span><input ref={supplierNameInputRef} required maxLength={120} value={createForm.name} onChange={(event) => setCreateForm((form) => ({ ...form, name: event.target.value }))} className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15" /></label>
            <div className="grid gap-3 sm:grid-cols-2 sm:gap-4"><label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]">Phone<input maxLength={32} type="tel" autoComplete="tel" value={createForm.phone} onChange={(event) => setCreateForm((form) => ({ ...form, phone: event.target.value }))} className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15" /></label><label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]">Email<input maxLength={254} type="email" autoComplete="email" value={createForm.email} onChange={(event) => setCreateForm((form) => ({ ...form, email: event.target.value }))} className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15" /></label></div>
            <div className="grid gap-3 sm:grid-cols-2 sm:gap-4"><label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]">ABN / Tax ID<input maxLength={32} value={createForm.vat} onChange={(event) => setCreateForm((form) => ({ ...form, vat: event.target.value }))} className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15" /></label><label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]">Internal reference<input maxLength={64} value={createForm.ref} onChange={(event) => setCreateForm((form) => ({ ...form, ref: event.target.value }))} className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15" /></label></div>
            {createError && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2.5 text-sm leading-5 text-rose-800">{createError}</p>}
            <div className="flex flex-col-reverse gap-2 border-t border-[var(--oh-border)] pt-4 sm:flex-row sm:justify-end"><button type="button" onClick={() => setCreateOpen(false)} disabled={creating} className="min-h-11 w-full rounded-lg border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50 sm:w-auto">Cancel</button><button type="submit" disabled={creating} className="inline-flex min-h-11 w-full items-center justify-center gap-2 rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white transition-colors hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-60 sm:w-auto">{creating ? <LoaderCircle size={15} className="animate-spin" /> : <Check size={15} />}{creating ? "Saving…" : "Create supplier"}</button></div>
          </form>
        </section>
      </div>}
      {mergeOpen && (
        <div className="fixed inset-0 z-50 grid place-items-center overflow-y-auto bg-slate-950/50 p-4" onMouseDown={(event) => { if (event.target === event.currentTarget && !merging) setMergeOpen(false); }}>
          <section role="dialog" aria-modal="true" aria-labelledby="supplier-merge-title" className="my-auto max-h-[calc(100dvh-2rem)] w-full max-w-xl overflow-y-auto rounded-xl border border-[var(--oh-border)] bg-white shadow-2xl">
            <header className="flex items-start justify-between gap-4 border-b border-[var(--oh-border)] p-4 sm:p-5">
              <div>
                <h2 id="supplier-merge-title" className="text-lg font-semibold text-[var(--oh-text)]">Merge suppliers</h2>
                <p className="mt-1 text-sm text-[var(--oh-muted)]">Keep one supplier and move product, order, and cost links from the selected duplicates into it.</p>
              </div>
              <button type="button" onClick={() => setMergeOpen(false)} disabled={merging} aria-label="Close" className="grid h-11 w-11 shrink-0 place-items-center rounded-lg text-[var(--oh-muted)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50"><X size={18} /></button>
            </header>
            <form onSubmit={(event) => void mergeSuppliers(event)} className="grid gap-4 p-4 sm:p-5">
              <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]">
                Keep this supplier
                <select required value={mergeTargetId} onChange={(event) => { setMergeTargetId(event.target.value); setMergeSourceIds((ids) => ids.filter((id) => id !== event.target.value)); }} className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15">
                  <option value="">Select supplier</option>
                  {items.map((supplier) => <option key={supplier.id} value={String(supplier.id)}>{supplier.name}</option>)}
                </select>
              </label>
              <fieldset className="grid gap-2">
                <legend className="text-sm font-medium text-[var(--oh-text)]">Merge these suppliers into it</legend>
                <div className="max-h-64 space-y-1 overflow-y-auto rounded-lg border border-[var(--oh-border)] p-2">
                  {mergeCandidates.length === 0 ? (
                    <p className="px-2 py-3 text-sm text-[var(--oh-muted)]">Load or search suppliers first, then choose duplicates to merge.</p>
                  ) : mergeCandidates.map((supplier) => {
                    const id = String(supplier.id);
                    const checked = mergeSourceIds.includes(id);
                    return (
                      <label key={id} className="flex min-h-11 items-center gap-2 rounded-md px-2 text-sm text-[var(--oh-text)] hover:bg-[var(--oh-surface)]">
                        <input
                          type="checkbox"
                          checked={checked}
                          onChange={(event) => {
                            setMergeSourceIds((ids) => event.target.checked ? [...ids, id] : ids.filter((value) => value !== id));
                          }}
                        />
                        <span className="min-w-0 flex-1 truncate">{supplier.name}</span>
                        <span className="tabular-nums text-[var(--oh-muted)]">{Number(supplier.productCount ?? 0)}</span>
                      </label>
                    );
                  })}
                </div>
              </fieldset>
              {mergeError && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2.5 text-sm leading-5 text-rose-800">{mergeError}</p>}
              <div className="flex flex-col-reverse gap-2 border-t border-[var(--oh-border)] pt-4 sm:flex-row sm:justify-end">
                <button type="button" onClick={() => setMergeOpen(false)} disabled={merging} className="min-h-11 w-full rounded-lg border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50 sm:w-auto">Cancel</button>
                <button type="submit" disabled={merging || !mergeTargetId || mergeSourceIds.length === 0} className="inline-flex min-h-11 w-full items-center justify-center gap-2 rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white transition-colors hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-60 sm:w-auto">
                  {merging ? <LoaderCircle size={15} className="animate-spin" /> : <GitMerge size={15} />}
                  {merging ? "Merging…" : "Merge suppliers"}
                </button>
              </div>
            </form>
          </section>
        </div>
      )}
      </AdminPageLayout>
    </div>
  );
}
