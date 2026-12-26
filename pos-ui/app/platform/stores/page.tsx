"use client";

import { useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { RefreshCw, Search, X } from "lucide-react";
import { useApiList, useDebouncedValue } from "@/hooks/useApi";
import { useAuth } from "@/lib/auth";
import { DEFAULT_PAGE_SIZE } from "@/lib/pagination";
import {
  formatPlatformDate,
  formatPlatformDateTime,
  PlatformEmpty,
  PlatformPageHeader,
  StatusBadge,
} from "@/components/platform/PlatformBits";

const PAGE_SIZE = DEFAULT_PAGE_SIZE;

interface StoreUsage {
  windowDays: number;
  completedSales: number;
  sellingStaff: number;
  lastSaleAt: string | null;
}

interface StoreRow {
  id: number;
  name: string;
  subdomain: string;
  status: string;
  contactName?: string | null;
  storeUrl?: string | null;
  trialEndsAt?: string | null;
  createdAt?: string | null;
  platformOperator?: boolean;
  usage?: StoreUsage;
}

function UsageCell({ usage }: { usage?: StoreUsage }) {
  if (!usage) return <span className="pf-faint">—</span>;
  return (
    <span>
      <span className="pf-num">{usage.sellingStaff.toLocaleString("en-AU")}</span> staff
      <span className="pf-subline pf-num">{usage.completedSales.toLocaleString("en-AU")} completed sales</span>
    </span>
  );
}

export default function PlatformStoresPage() {
  const { user, ready } = useAuth();
  const [search, setSearch] = useState("");
  const [status, setStatus] = useState("");
  const [page, setPage] = useState(1);
  const [urlReady, setUrlReady] = useState(false);
  const debouncedSearch = useDebouncedValue(search, 300);
  const hasFilters = Boolean(search.trim() || status);

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    setSearch(params.get("q") ?? "");
    setStatus(params.get("status") ?? "");
    setUrlReady(true);
  }, []);

  useEffect(() => {
    if (!urlReady) return;
    const params = new URLSearchParams();
    if (debouncedSearch.trim()) params.set("q", debouncedSearch.trim());
    if (status) params.set("status", status);
    const next = params.toString();
    window.history.replaceState(null, "", next ? `/platform/stores?${next}` : "/platform/stores");
  }, [debouncedSearch, status, urlReady]);

  const canView = ready && Boolean(user?.platformOperator)
    && Boolean(user?.platformPermissions?.includes("platform.store.read"));
  const { items, total, loading, error, reload } = useApiList<StoreRow>(
    canView ? "/api/admin/tenants" : null,
    { q: debouncedSearch || undefined, status: status || undefined, page, size: PAGE_SIZE },
  );

  const pageCount = Math.max(1, Math.ceil(total / PAGE_SIZE));
  const from = total === 0 ? 0 : (page - 1) * PAGE_SIZE + 1;
  const to = Math.min(total, page * PAGE_SIZE);

  function clearFilters() {
    setSearch("");
    setStatus("");
    setPage(1);
  }

  const loadingRows = useMemo(() => Array.from({ length: 6 }, (_, index) => index), []);

  return (
    <>
      <PlatformPageHeader
        title="Stores"
        description="Every Orithos store, its lifecycle and recent activity. Open a store for people, data and lifecycle actions."
        actions={(
          <button type="button" className="pf-btn pf-btn-secondary" onClick={() => reload()} disabled={loading}>
            <RefreshCw size={14} className={loading ? "animate-spin" : ""} aria-hidden="true" />
            {loading ? "Refreshing…" : "Refresh"}
          </button>
        )}
      />

      {error ? (
        <div role="alert" className="pf-callout is-danger" style={{ marginBottom: 14 }}>
          <span>{error}</span>
          <span className="pf-spacer" />
          <button type="button" className="pf-row-action-link" onClick={() => reload()}>Try again</button>
        </div>
      ) : null}

      <div className="pf-toolbar" role="search" aria-label="Filter stores">
        <div className="pf-search">
          <Search size={15} aria-hidden="true" />
          <input
            className="pf-input"
            type="search"
            value={search}
            onChange={(event) => { setSearch(event.target.value); setPage(1); }}
            placeholder="Search store, subdomain, contact"
            aria-label="Search stores"
          />
        </div>
        <select
          className="pf-select"
          value={status}
          onChange={(event) => { setStatus(event.target.value); setPage(1); }}
          aria-label="Filter by lifecycle status"
        >
          <option value="">All statuses</option>
          <option value="trial">Trial</option>
          <option value="active">Active</option>
          <option value="suspended">Suspended</option>
          <option value="expired">Expired</option>
          <option value="deleted">Deleted</option>
        </select>
        {hasFilters ? (
          <button type="button" className="pf-btn pf-btn-ghost" onClick={clearFilters}>
            <X size={14} aria-hidden="true" /> Clear
          </button>
        ) : null}
        <span className="pf-spacer" />
        <span className="pf-small pf-muted" aria-live="polite">{total.toLocaleString("en-AU")} store{total === 1 ? "" : "s"}</span>
      </div>

      {loading && items.length === 0 ? (
        <div className="pf-table-wrap" role="status" aria-label="Loading stores">
          <div style={{ minHeight: 304, padding: "14px 16px" }} className="pf-stack">
            {loadingRows.map((row) => (
              <div key={row} className="pf-skeleton pf-skeleton-row" aria-hidden="true" />
            ))}
          </div>
        </div>
      ) : items.length === 0 ? (
        <div className="pf-panel" style={{ borderTopLeftRadius: 0, borderTopRightRadius: 0 }}>
          <PlatformEmpty
            title={hasFilters ? "No stores match these filters" : "No stores found"}
            description={hasFilters ? "Try a different search or clear the filters." : "Stores created through Orithos onboarding will appear here."}
            action={hasFilters ? <button type="button" className="pf-btn pf-btn-secondary" onClick={clearFilters}>Clear filters</button> : undefined}
          />
        </div>
      ) : (
        <>
          <div className="pf-table-wrap pf-responsive-table" style={{ borderTopLeftRadius: 0, borderTopRightRadius: 0 }}>
            <table className="pf-table">
              <caption className="sr-only">Orithos stores with lifecycle, contact and last 30 days of sales activity</caption>
              <thead>
                <tr>
                  <th scope="col">Store</th>
                  <th scope="col">Status</th>
                  <th scope="col">Contact</th>
                  <th scope="col">Trial ends</th>
                  <th scope="col">Usage · 30 days</th>
                  <th scope="col">Last completed sale</th>
                  <th scope="col">Created</th>
                  <th scope="col" className="pf-col-actions"><span className="sr-only">Open store</span></th>
                </tr>
              </thead>
              <tbody>
                {items.map((store) => (
                  <tr key={store.id}>
                    <td className="pf-store-cell">
                      <Link href={`/platform/stores/${store.id}`} className="pf-store-link">{store.name}</Link>
                      <span className="pf-subline pf-mono">{store.subdomain}</span>
                      {store.platformOperator ? <span className="pf-subline">Operator store</span> : null}
                    </td>
                    <td><StatusBadge status={store.status} /></td>
                    <td>{store.contactName || <span className="pf-faint">—</span>}</td>
                    <td className="pf-col-narrow">{formatPlatformDate(store.trialEndsAt)}</td>
                    <td><UsageCell usage={store.usage} /></td>
                    <td className="pf-col-narrow">{formatPlatformDateTime(store.usage?.lastSaleAt)}</td>
                    <td className="pf-col-narrow">{formatPlatformDate(store.createdAt)}</td>
                    <td className="pf-col-actions">
                      <Link href={`/platform/stores/${store.id}`} className="pf-btn pf-btn-ghost pf-btn-sm">Open</Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className="pf-mobile-cards" aria-label="Stores">
            {items.map((store) => (
              <article className="pf-mobile-card" key={store.id}>
                <div className="pf-mobile-card-head">
                  <div style={{ minWidth: 0 }}>
                    <h2 className="pf-mobile-card-title"><Link href={`/platform/stores/${store.id}`} className="pf-store-link">{store.name}</Link></h2>
                    <span className="pf-subline pf-mono">{store.subdomain}</span>
                  </div>
                  <StatusBadge status={store.status} />
                </div>
                <dl className="pf-mobile-card-grid">
                  <div><dt>Contact</dt><dd>{store.contactName || "—"}</dd></div>
                  <div><dt>Trial ends</dt><dd>{formatPlatformDate(store.trialEndsAt)}</dd></div>
                  <div><dt>Usage · 30 days</dt><dd>{store.usage ? `${store.usage.sellingStaff} staff · ${store.usage.completedSales} sales` : "—"}</dd></div>
                  <div><dt>Last sale</dt><dd>{formatPlatformDateTime(store.usage?.lastSaleAt)}</dd></div>
                  <div><dt>Created</dt><dd>{formatPlatformDate(store.createdAt)}</dd></div>
                </dl>
                <div style={{ marginTop: 12 }}>
                  <Link href={`/platform/stores/${store.id}`} className="pf-btn pf-btn-secondary" style={{ width: "100%" }}>Open store</Link>
                </div>
              </article>
            ))}
          </div>

          <div className="pf-pagination">
            <span>Showing {from}–{to} of {total.toLocaleString("en-AU")} · Usage = completed sale records, not page views</span>
            <div className="pf-inline">
              <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" disabled={page <= 1 || loading} onClick={() => setPage((current) => Math.max(1, current - 1))}>Previous</button>
              <span>Page {page} of {pageCount}</span>
              <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" disabled={page >= pageCount || loading} onClick={() => setPage((current) => Math.min(pageCount, current + 1))}>Next</button>
            </div>
          </div>
        </>
      )}
    </>
  );
}
