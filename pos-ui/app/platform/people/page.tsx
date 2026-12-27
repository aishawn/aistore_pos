"use client";

import { useState } from "react";
import Link from "next/link";
import { Search, X } from "lucide-react";
import { useApiList, useDebouncedValue } from "@/hooks/useApi";
import { useAuth } from "@/lib/auth";
import {
  formatPlatformDate,
  PlatformEmpty,
  PlatformPageHeader,
  StatusBadge,
} from "@/components/platform/PlatformBits";

interface PersonRow {
  id: number;
  name: string | null;
  username: string;
  email: string | null;
  isOwner: boolean;
  pendingPasswordReset: boolean;
  createdAt: string | null;
  storeId: number;
  storeName: string;
  subdomain: string;
  storeStatus: string;
  platformRole: string | null;
}

const PAGE_SIZE = 25;

export default function PlatformPeoplePage() {
  const { user, ready } = useAuth();
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(1);
  const debouncedSearch = useDebouncedValue(search, 300);
  const canView = ready && Boolean(user?.platformOperator)
    && Boolean(user?.platformPermissions?.includes("platform.user.read"));
  const { items, total, loading, error, reload } = useApiList<PersonRow>(
    canView ? "/api/platform/people" : null,
    { q: debouncedSearch || undefined, page, size: PAGE_SIZE },
  );
  const pageCount = Math.max(1, Math.ceil(total / PAGE_SIZE));
  const from = total === 0 ? 0 : (page - 1) * PAGE_SIZE + 1;
  const to = Math.min(total, page * PAGE_SIZE);

  return (
    <>
      <PlatformPageHeader
        title="People & access"
        description="Staff and owner accounts across stores. POS customers never appear here."
      />

      <div className="pf-callout is-info" style={{ marginBottom: 14 }}>
        <span>
          <strong>Support, not sign-in.</strong> Open a store to send a password reset email, revoke sessions or require a password change. Platform operators cannot view passwords or reset links.
        </span>
      </div>

      {error ? (
        <div role="alert" className="pf-callout is-danger" style={{ marginBottom: 14 }}>
          <span>{error}</span><span className="pf-spacer" /><button type="button" className="pf-row-action-link" onClick={() => reload()}>Try again</button>
        </div>
      ) : null}

      <div className="pf-toolbar" role="search" aria-label="Search people">
        <div className="pf-search">
          <Search size={15} aria-hidden="true" />
          <input
            className="pf-input"
            type="search"
            value={search}
            onChange={(event) => { setSearch(event.target.value); setPage(1); }}
            placeholder="Name, username, email or store"
            aria-label="Search staff accounts"
          />
        </div>
        {search ? (
          <button type="button" className="pf-btn pf-btn-ghost" onClick={() => { setSearch(""); setPage(1); }}>
            <X size={14} aria-hidden="true" /> Clear
          </button>
        ) : null}
        <span className="pf-spacer" />
        <span className="pf-small pf-muted" aria-live="polite">{total.toLocaleString("en-AU")} staff account{total === 1 ? "" : "s"}</span>
      </div>

      {loading && items.length === 0 ? (
        <div className="pf-table-wrap" style={{ borderTopLeftRadius: 0, borderTopRightRadius: 0, minHeight: 280, padding: 16, display: "grid", gap: 10 }} role="status" aria-label="Loading staff accounts">
          {Array.from({ length: 6 }, (_, row) => <div key={row} className="pf-skeleton pf-skeleton-row" />)}
        </div>
      ) : items.length === 0 ? (
        <div className="pf-panel" style={{ borderTopLeftRadius: 0, borderTopRightRadius: 0 }}>
          <PlatformEmpty title={search ? "No staff match this search" : "No staff accounts found"} description="Only active staff accounts from non-deleted stores are listed." action={search ? <button type="button" className="pf-btn pf-btn-secondary" onClick={() => { setSearch(""); setPage(1); }}>Clear search</button> : undefined} />
        </div>
      ) : (
        <>
          <div className="pf-table-wrap pf-responsive-table" style={{ borderTopLeftRadius: 0, borderTopRightRadius: 0 }}>
            <table className="pf-table">
              <caption className="sr-only">Staff and owner accounts across Orithos stores</caption>
              <thead>
                <tr>
                  <th scope="col">Person</th>
                  <th scope="col">Store</th>
                  <th scope="col">Store access</th>
                  <th scope="col">Account</th>
                  <th scope="col">Platform role</th>
                  <th scope="col" className="pf-col-actions"><span className="sr-only">Open</span></th>
                </tr>
              </thead>
              <tbody>
                {items.map((person) => (
                  <tr key={`${person.storeId}-${person.id}`}>
                    <td className="pf-person-cell">
                      <span className="pf-person-name">{person.name || person.username}</span>
                      <span className="pf-subline">@{person.username}{person.email ? ` · ${person.email}` : ""}</span>
                    </td>
                    <td>
                      <Link href={`/platform/stores/${person.storeId}`} className="pf-store-link">{person.storeName}</Link>
                      <span className="pf-subline"><span className="pf-mono">{person.subdomain}</span></span>
                    </td>
                    <td>
                      <span className="pf-inline"><span className={`pf-badge ${person.isOwner ? "is-warning" : "is-neutral"}`}>{person.isOwner ? "Owner" : "Staff"}</span><StatusBadge status={person.storeStatus} /></span>
                    </td>
                    <td>
                      {person.pendingPasswordReset ? <span className="pf-badge is-warning">Password change pending</span> : <span className="pf-badge is-success">Active</span>}
                      <span className="pf-subline">Created {formatPlatformDate(person.createdAt)}</span>
                    </td>
                    <td>{person.platformRole ? <span className="pf-badge is-info">{person.platformRole.toLowerCase()}</span> : <span className="pf-faint">—</span>}</td>
                    <td className="pf-col-actions">
                      <Link href={`/platform/stores/${person.storeId}?tab=people`} className="pf-btn pf-btn-ghost pf-btn-sm">Manage access</Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className="pf-mobile-cards" aria-label="Staff accounts">
            {items.map((person) => (
              <article className="pf-mobile-card" key={`${person.storeId}-${person.id}`}>
                <div className="pf-mobile-card-head">
                  <div>
                    <h2 className="pf-mobile-card-title">{person.name || person.username}</h2>
                    <span className="pf-subline">@{person.username}{person.email ? ` · ${person.email}` : ""}</span>
                  </div>
                  <span className={`pf-badge ${person.isOwner ? "is-warning" : "is-neutral"}`}>{person.isOwner ? "Owner" : "Staff"}</span>
                </div>
                <dl className="pf-mobile-card-grid">
                  <div><dt>Store</dt><dd>{person.storeName}</dd></div>
                  <div><dt>Store status</dt><dd><StatusBadge status={person.storeStatus} /></dd></div>
                  <div><dt>Account</dt><dd>{person.pendingPasswordReset ? <span className="pf-badge is-warning">Password change pending</span> : <span className="pf-badge is-success">Active</span>}</dd></div>
                  <div><dt>Platform role</dt><dd>{person.platformRole ? <span className="pf-badge is-info">{person.platformRole.toLowerCase()}</span> : <span className="pf-faint">—</span>}</dd></div>
                </dl>
                <div style={{ marginTop: 12 }}>
                  <Link href={`/platform/stores/${person.storeId}?tab=people`} className="pf-btn pf-btn-secondary" style={{ width: "100%" }}>Manage access</Link>
                </div>
              </article>
            ))}
          </div>
          <div className="pf-pagination">
            <span>Showing {from}–{to} of {total.toLocaleString("en-AU")}</span>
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
