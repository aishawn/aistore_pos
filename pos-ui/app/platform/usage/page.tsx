"use client";

import { useState, type KeyboardEvent } from "react";
import Link from "next/link";
import { Clock3, RefreshCw, Search } from "lucide-react";
import { useApi, useApiList, useDebouncedValue } from "@/hooks/useApi";
import { useAuth } from "@/lib/auth";
import {
  formatPlatformDateTime,
  PlatformEmpty,
  PlatformPageHeader,
  StatusBadge,
} from "@/components/platform/PlatformBits";

interface OverviewResponse {
  summary: {
    stores: { total: number };
    activity: { completedSales: number; storesWithSales: number; sellingStaff: number };
  };
}

interface StoreRow {
  id: number;
  name: string;
  subdomain: string;
  status: string;
  usage?: { completedSales: number; sellingStaff: number; lastSaleAt: string | null };
}

interface AiStore {
  vendorId: number;
  storeName: string;
  subdomain: string;
  status: string;
  requests: number;
  allowed: number;
  rejected: number;
  allowedRate: number;
  averageLatencyMs: number;
  p95LatencyMs: number | null;
  estimatedTokens: number;
  lastSeenAt: string | null;
}

interface AiResponse {
  windowHours: number;
  generatedAt: string;
  summary: {
    storesWithActivity: number;
    requests: number;
    allowed: number;
    rejected: number;
    allowedRate: number;
    averageLatencyMs: number;
    p95LatencyMs: number | null;
    estimatedTokens: number;
  };
  byStore: AiStore[];
}

type UsageTab = "adoption" | "ai";

const AI_WINDOWS = [
  { hours: 24, label: "Last 24 hours" },
  { hours: 72, label: "Last 3 days" },
  { hours: 168, label: "Last 7 days" },
];

export default function PlatformUsagePage() {
  const { user, ready } = useAuth();
  const canView = ready && Boolean(user?.platformOperator)
    && Boolean(user?.platformPermissions?.includes("platform.usage.read"));
  const [tab, setTab] = useState<UsageTab>("adoption");
  const [hours, setHours] = useState(24);
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(1);
  const debouncedSearch = useDebouncedValue(search, 300);
  const size = 25;

  const overview = useApi<OverviewResponse>(canView ? "/api/platform/overview" : null);
  const ai = useApi<AiResponse>(canView ? "/api/platform/metrics/ai" : null, { hours });
  const stores = useApiList<StoreRow>(canView && tab === "adoption" ? "/api/admin/tenants" : null, {
    q: debouncedSearch || undefined, page, size,
  });
  const refreshing = overview.loading || ai.loading || stores.loading;
  const activity = overview.data?.summary.activity;
  const totalStores = overview.data?.summary.stores.total ?? 0;
  const pages = Math.max(1, Math.ceil(stores.total / size));

  function refresh() {
    overview.reload();
    ai.reload();
    if (tab === "adoption") stores.reload();
  }

  function onTabKeyDown(event: KeyboardEvent<HTMLButtonElement>) {
    const next: UsageTab | null = event.key === "ArrowRight" || event.key === "End"
      ? "ai"
      : event.key === "ArrowLeft" || event.key === "Home"
        ? "adoption"
        : null;
    if (!next) return;
    event.preventDefault();
    setTab(next);
    document.getElementById(`pf-usage-tab-${next}`)?.focus();
  }

  return (
    <>
      <PlatformPageHeader
        title="Usage"
        description="Adoption and consumption across stores. These are activity facts, not page views or a composite health score."
        actions={(
          <>
            <span className="pf-badge is-neutral"><Clock3 size={12} aria-hidden="true" /> Activity · 30 days</span>
            <button type="button" className="pf-btn pf-btn-secondary" onClick={refresh} disabled={refreshing}>
              <RefreshCw size={14} className={refreshing ? "animate-spin" : ""} aria-hidden="true" />
              {refreshing ? "Refreshing…" : "Refresh"}
            </button>
          </>
        )}
      />

      {overview.error || ai.error ? (
        <div role="alert" className="pf-callout is-danger" style={{ marginBottom: 14 }}>
          <span>{overview.error || ai.error}</span><span className="pf-spacer" /><button type="button" className="pf-row-action-link" onClick={refresh}>Try again</button>
        </div>
      ) : null}

      <div className="pf-metrics" aria-label="Usage summary">
        <article className="pf-metric" title="A store counts when at least one completed sale record exists in the last 30 days.">
          <p className="pf-metric-label">Stores with sales · 30 days</p>
          <p className="pf-metric-value">{activity ? activity.storesWithSales.toLocaleString("en-AU") : "—"}</p>
          <p className="pf-metric-detail">of {totalStores.toLocaleString("en-AU")} stores</p>
        </article>
        <article className="pf-metric" title="Distinct staff user IDs attached to completed sale records in the last 30 days.">
          <p className="pf-metric-label">Selling staff · 30 days</p>
          <p className="pf-metric-value">{activity ? activity.sellingStaff.toLocaleString("en-AU") : "—"}</p>
          <p className="pf-metric-detail">distinct staff with a completed sale</p>
        </article>
        <article className="pf-metric" title="Completed sale records in the last 30 days. Non-completed states are excluded.">
          <p className="pf-metric-label">Completed sale records · 30 days</p>
          <p className="pf-metric-value">{activity ? activity.completedSales.toLocaleString("en-AU") : "—"}</p>
          <p className="pf-metric-detail">not page views</p>
        </article>
        <article className="pf-metric" title="Allowed AI requests divided by all AI requests recorded in the selected AI window.">
          <p className="pf-metric-label">AI requests allowed · {hours}h</p>
          <p className="pf-metric-value">{ai.data ? `${ai.data.summary.allowedRate.toFixed(1)}%` : "—"}</p>
          <p className="pf-metric-detail">{ai.data ? `${ai.data.summary.requests.toLocaleString("en-AU")} requests` : "AI aggregate unavailable"}</p>
        </article>
      </div>

      <div className="pf-tabs" role="tablist" aria-label="Usage views" style={{ marginTop: 20 }}>
        <button id="pf-usage-tab-adoption" type="button" role="tab" aria-selected={tab === "adoption"} aria-controls="pf-usage-panel-adoption" tabIndex={tab === "adoption" ? 0 : -1} className="pf-tab" onClick={() => setTab("adoption")} onKeyDown={onTabKeyDown}>Adoption · last 30 days</button>
        <button id="pf-usage-tab-ai" type="button" role="tab" aria-selected={tab === "ai"} aria-controls="pf-usage-panel-ai" tabIndex={tab === "ai" ? 0 : -1} className="pf-tab" onClick={() => setTab("ai")} onKeyDown={onTabKeyDown}>AI consumption</button>
      </div>

      {tab === "adoption" ? (
        <section role="tabpanel" id="pf-usage-panel-adoption" aria-labelledby="pf-usage-tab-adoption" aria-label="Adoption by store">
          <div className="pf-inline" style={{ marginBottom: 10 }}>
            <div className="pf-search">
              <Search size={15} aria-hidden="true" />
              <input
                className="pf-input"
                type="search"
                value={search}
                onChange={(event) => { setSearch(event.target.value); setPage(1); }}
                placeholder="Search store or subdomain"
                aria-label="Search stores in usage table"
              />
            </div>
            <span className="pf-spacer" />
            <span className="pf-small pf-muted" aria-live="polite">{stores.total.toLocaleString("en-AU")} store{stores.total === 1 ? "" : "s"}</span>
          </div>

          {stores.error ? (
            <div role="alert" className="pf-callout is-danger" style={{ marginBottom: 12 }}>
              <span>{stores.error}</span><span className="pf-spacer" /><button type="button" className="pf-row-action-link" onClick={() => stores.reload()}>Try again</button>
            </div>
          ) : null}

          {stores.loading && stores.items.length === 0 ? (
            <div className="pf-table-wrap" role="status" aria-label="Loading store adoption" style={{ padding: 16, display: "grid", gap: 10 }}>{[0, 1, 2, 3].map((row) => <div className="pf-skeleton pf-skeleton-row" key={row} />)}</div>
          ) : stores.items.length === 0 ? (
            <div className="pf-panel"><PlatformEmpty title={search ? "No stores match this search" : "No stores found"} description="Adoption by store appears when a store is available to read." action={search ? <button type="button" className="pf-btn pf-btn-secondary" onClick={() => setSearch("")}>Clear search</button> : undefined} /></div>
          ) : (
            <>
              <div className="pf-table-wrap pf-responsive-table">
                <table className="pf-table">
                  <caption className="sr-only">Completed sale activity by store over the last 30 days</caption>
                  <thead>
                    <tr>
                      <th scope="col">Store</th>
                      <th scope="col">Status</th>
                      <th scope="col" className="pf-col-number">Selling staff</th>
                      <th scope="col" className="pf-col-number">Completed sale records</th>
                      <th scope="col">Last completed sale</th>
                      <th scope="col" className="pf-col-actions"><span className="sr-only">Open</span></th>
                    </tr>
                  </thead>
                  <tbody>
                    {stores.items.map((store) => (
                      <tr key={store.id}>
                        <td className="pf-store-cell">
                          <Link href={`/platform/stores/${store.id}?tab=usage`} className="pf-store-link">{store.name}</Link>
                          <span className="pf-subline pf-mono">{store.subdomain}</span>
                        </td>
                        <td><StatusBadge status={store.status} /></td>
                        <td className="pf-col-number">{store.usage ? store.usage.sellingStaff.toLocaleString("en-AU") : "—"}</td>
                        <td className="pf-col-number">{store.usage ? store.usage.completedSales.toLocaleString("en-AU") : "—"}</td>
                        <td className="pf-col-narrow">{store.usage ? formatPlatformDateTime(store.usage.lastSaleAt) : "—"}</td>
                        <td className="pf-col-actions"><Link href={`/platform/stores/${store.id}?tab=usage`} className="pf-btn pf-btn-ghost pf-btn-sm">View usage</Link></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <div className="pf-mobile-cards" aria-label="Adoption by store">
                {stores.items.map((store) => (
                  <article className="pf-mobile-card" key={store.id}>
                    <div className="pf-mobile-card-head">
                      <div><h2 className="pf-mobile-card-title"><Link href={`/platform/stores/${store.id}?tab=usage`} className="pf-store-link">{store.name}</Link></h2><span className="pf-subline pf-mono">{store.subdomain}</span></div>
                      <StatusBadge status={store.status} />
                    </div>
                    <dl className="pf-mobile-card-grid">
                      <div><dt>Selling staff</dt><dd>{store.usage ? store.usage.sellingStaff.toLocaleString("en-AU") : "—"}</dd></div>
                      <div><dt>Completed sale records</dt><dd>{store.usage ? store.usage.completedSales.toLocaleString("en-AU") : "—"}</dd></div>
                      <div><dt>Last completed sale</dt><dd>{store.usage ? formatPlatformDateTime(store.usage.lastSaleAt) : "—"}</dd></div>
                    </dl>
                  </article>
                ))}
              </div>
              <div className="pf-pagination">
                <span>Page {page} of {pages} · counts are completed sale records, not page views</span>
                <div className="pf-inline">
                  <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" disabled={page <= 1 || stores.loading} onClick={() => setPage((value) => Math.max(1, value - 1))}>Previous</button>
                  <button type="button" className="pf-btn pf-btn-secondary pf-btn-sm" disabled={page >= pages || stores.loading} onClick={() => setPage((value) => Math.min(pages, value + 1))}>Next</button>
                </div>
              </div>
            </>
          )}
        </section>
      ) : (
        <section role="tabpanel" id="pf-usage-panel-ai" aria-labelledby="pf-usage-tab-ai" aria-label="AI consumption">
          <div className="pf-inline" style={{ marginBottom: 12 }}>
            <label className="pf-label" htmlFor="pf-ai-window">AI window</label>
            <select id="pf-ai-window" className="pf-select" value={hours} onChange={(event) => setHours(Number(event.target.value))}>
              {AI_WINDOWS.map((window) => <option key={window.hours} value={window.hours}>{window.label}</option>)}
            </select>
            <span className="pf-spacer" />
            <span className="pf-small pf-muted">Generated {formatPlatformDateTime(ai.data?.generatedAt)} · Token counts are character-based estimates</span>
          </div>

          {ai.loading && !ai.data ? (
            <div className="pf-metrics" role="status" aria-label="Loading AI usage">{[0, 1, 2, 3].map((item) => <div className="pf-metric" key={item}><div className="pf-skeleton pf-skeleton-line" style={{ width: "50%" }} /><div className="pf-skeleton" style={{ height: 26, width: "30%", marginTop: 10 }} /></div>)}</div>
          ) : ai.data ? (
            <>
              <div className="pf-metrics">
                <article className="pf-metric"><p className="pf-metric-label">AI requests</p><p className="pf-metric-value">{ai.data.summary.requests.toLocaleString("en-AU")}</p><p className="pf-metric-detail">{ai.data.summary.allowed.toLocaleString("en-AU")} allowed · {ai.data.summary.rejected.toLocaleString("en-AU")} rejected</p></article>
                <article className="pf-metric"><p className="pf-metric-label">Allowed rate</p><p className="pf-metric-value">{ai.data.summary.allowedRate.toFixed(1)}%</p><p className="pf-metric-detail">allowed ÷ all recorded requests</p></article>
                <article className="pf-metric"><p className="pf-metric-label">P95 latency</p><p className="pf-metric-value">{ai.data.summary.p95LatencyMs != null ? `${ai.data.summary.p95LatencyMs} ms` : "—"}</p><p className="pf-metric-detail">p95 across recorded requests</p></article>
                <article className="pf-metric"><p className="pf-metric-label">Est. tokens</p><p className="pf-metric-value">{ai.data.summary.estimatedTokens.toLocaleString("en-AU")}</p><p className="pf-metric-detail">character-based estimate · not billing grade</p></article>
              </div>

              <div className="pf-panel" style={{ marginTop: 16 }}>
                <div className="pf-panel-head">
                  <div><h2 className="pf-section-title">By store</h2><p className="pf-section-desc">Aggregates only. No prompts, questions or answers are kept in this view.</p></div>
                  <span className="pf-badge is-neutral">{ai.data.summary.storesWithActivity} store{ai.data.summary.storesWithActivity === 1 ? "" : "s"} with activity</span>
                </div>
                <div className="pf-panel-body">
                  {ai.data.byStore.length === 0 ? (
                    <PlatformEmpty title="No AI activity in this window" description="Try a longer window if the store recently started using AI features." />
                  ) : (
                    <>
                      <div className="pf-table-wrap pf-responsive-table" style={{ border: 0 }}>
                        <table className="pf-table" style={{ minWidth: 760 }}>
                          <caption className="sr-only">AI usage by store</caption>
                          <thead><tr><th scope="col">Store</th><th scope="col">Status</th><th scope="col" className="pf-col-number">Requests</th><th scope="col" className="pf-col-number">Allowed rate</th><th scope="col" className="pf-col-number">P95</th><th scope="col">Last seen</th></tr></thead>
                          <tbody>
                            {ai.data.byStore.map((row) => (
                              <tr key={row.vendorId}>
                                <td className="pf-store-cell"><Link href={`/platform/stores/${row.vendorId}?tab=usage`} className="pf-store-link">{row.storeName}</Link><span className="pf-subline pf-mono">{row.subdomain}</span></td>
                                <td><StatusBadge status={row.status} /></td>
                                <td className="pf-col-number">{row.requests.toLocaleString("en-AU")}</td>
                                <td className="pf-col-number">{row.allowedRate.toFixed(1)}%</td>
                                <td className="pf-col-number">{row.p95LatencyMs != null ? `${row.p95LatencyMs} ms` : "—"}</td>
                                <td className="pf-col-narrow">{formatPlatformDateTime(row.lastSeenAt)}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                      <div className="pf-mobile-cards" aria-label="AI usage by store">
                        {ai.data.byStore.map((row) => (
                          <article className="pf-mobile-card" key={row.vendorId}>
                            <div className="pf-mobile-card-head">
                              <div><h3 className="pf-mobile-card-title"><Link href={`/platform/stores/${row.vendorId}?tab=usage`} className="pf-store-link">{row.storeName}</Link></h3><span className="pf-subline pf-mono">{row.subdomain}</span></div>
                              <StatusBadge status={row.status} />
                            </div>
                            <dl className="pf-mobile-card-grid">
                              <div><dt>Requests</dt><dd>{row.requests.toLocaleString("en-AU")}</dd></div>
                              <div><dt>Allowed rate</dt><dd>{row.allowedRate.toFixed(1)}%</dd></div>
                              <div><dt>P95 latency</dt><dd>{row.p95LatencyMs != null ? `${row.p95LatencyMs} ms` : "—"}</dd></div>
                              <div><dt>Last seen</dt><dd>{formatPlatformDateTime(row.lastSeenAt)}</dd></div>
                            </dl>
                          </article>
                        ))}
                      </div>
                    </>
                  )}
                </div>
              </div>
            </>
          ) : (
            <div className="pf-panel"><PlatformEmpty title="AI usage is unavailable" description="The platform metrics endpoint did not return AI aggregates." action={<button type="button" className="pf-btn pf-btn-secondary" onClick={() => ai.reload()}>Try again</button>} /></div>
          )}
        </section>
      )}

      <p className="pf-small pf-faint" style={{ margin: "16px 2px 0" }}>
        Adoption uses completed sale records in a rolling 30-day window. AI uses the selected window. AI token counts are estimates and must not be used as a billing source.
      </p>
    </>
  );
}
