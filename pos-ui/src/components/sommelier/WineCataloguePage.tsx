"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { AlertCircle, Download, Search } from "lucide-react";
import { SommelierShell } from "@/components/sommelier/SommelierShell";
import {
  apiFailureMessage,
  downloadWineCatalogueCsv,
  sommelierCatalogue,
  type WineCatalogueResponse,
  type WineCatalogueRow,
} from "@/lib/api";

const PAGE_SIZE = 50;

const FILTERS = [
  { id: "", label: "All wines" },
  { id: "abv", label: "Missing ABV" },
  { id: "region", label: "Missing region" },
  { id: "vintage", label: "Missing vintage" },
  { id: "varietal", label: "Generic only" },
  { id: "profile", label: "No profile" },
  { id: "source:curated", label: "Curated only" },
  { id: "source:parsed", label: "Parsed only" },
] as const;

type FilterId = (typeof FILTERS)[number]["id"];

/** Chips map to either a missing-field filter or a profile-source filter. */
function filterParams(id: FilterId): { missing?: string; source?: string } {
  if (id.startsWith("source:")) return { source: id.slice("source:".length) };
  return id ? { missing: id } : {};
}

const GENERIC_VARIETALS = new Set([
  "Red Wine",
  "White Wine",
  "Rosé",
  "Sparkling",
  "Champagne",
  "Fortified",
  "Orange Wine",
  "Skin Contact",
  "Port",
  "Sherry",
]);

const EMPTY: WineCatalogueResponse = {
  items: [],
  total: 0,
  limit: PAGE_SIZE,
  offset: 0,
  summary: { wineLike: 0, withProfile: 0, curated: 0, withAbv: 0, withOrigin: 0, genericOnly: 0 },
};

export function WineCataloguePage() {
  const [query, setQuery] = useState("");
  const [submitted, setSubmitted] = useState("");
  const [filter, setFilter] = useState<FilterId>("");
  const [data, setData] = useState<WineCatalogueResponse>(EMPTY);
  const [busy, setBusy] = useState(true);
  const [exporting, setExporting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const requestId = useRef(0);

  const load = useCallback(
    async (nextFilter: FilterId, nextQuery: string, offset: number) => {
      const id = ++requestId.current;
      setBusy(true);
      setError(null);
      try {
        const response = await sommelierCatalogue({
          q: nextQuery.trim() || undefined,
          ...filterParams(nextFilter),
          limit: PAGE_SIZE,
          offset,
        });
        if (id !== requestId.current) return;
        setData((current) => ({
          ...response,
          items: offset === 0 ? response.items : [...current.items, ...response.items],
        }));
      } catch (e) {
        if (id !== requestId.current) return;
        setError(apiFailureMessage(e, "Could not load the wine catalogue.", "Please sign in again."));
      } finally {
        if (id === requestId.current) setBusy(false);
      }
    },
    [],
  );

  useEffect(() => {
    // Debounced so typing does not fire a request per keystroke, and so the
    // fetch starts outside the effect body instead of cascading renders.
    const timer = setTimeout(() => void load(filter, submitted, 0), 120);
    return () => clearTimeout(timer);
  }, [filter, submitted, load]);

  const summary = data.summary;
  const coverage = useMemo(
    () => (summary.wineLike > 0 ? Math.round((summary.withProfile / summary.wineLike) * 100) : 0),
    [summary],
  );

  function submit(event: React.FormEvent) {
    event.preventDefault();
    setSubmitted(query);
  }

  async function exportCsv() {
    setExporting(true);
    setError(null);
    try {
      const blob = await downloadWineCatalogueCsv({
        q: submitted.trim() || undefined,
        ...filterParams(filter),
      });
      const url = URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = url;
      link.download = `wine-catalogue-${filter ? filter.replace(":", "-") : "all"}.csv`;
      document.body.appendChild(link);
      link.click();
      link.remove();
      URL.revokeObjectURL(url);
    } catch (e) {
      setError(apiFailureMessage(e, "Could not export the CSV.", "Please sign in again."));
    } finally {
      setExporting(false);
    }
  }

  return (
    <SommelierShell
      title="Wine catalogue"
      subtitle="What this store knows about each bottle, and what is still missing. Read-only."
    >
      <div className="grid gap-4">
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
          <Stat label="Wine SKUs" value={summary.wineLike} />
          <Stat label="With profile" value={`${summary.withProfile} · ${coverage}%`} />
          <Stat label="With ABV" value={summary.withAbv} tone={summary.withAbv === 0 ? "warn" : "ok"} />
          <Stat label="Curated" value={summary.curated} tone={summary.curated === 0 ? "warn" : "ok"} />
        </div>

        <p className="text-[12px] leading-5 text-[var(--oh-muted)]">
          Profiles are inferred from the bottle name unless curated; &quot;parsed&quot; means the varietal was read from the
          name. {summary.genericOnly.toLocaleString()} wine SKUs only know their type, and {summary.withOrigin.toLocaleString()}{" "}
          have a region or vintage.
        </p>

        <form onSubmit={submit} className="flex gap-2" role="search">
          <label className="sr-only" htmlFor="catalogue-search">
            Search wines by name, brand, varietal, region or barcode
          </label>
          <input
            id="catalogue-search"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder="Search name, brand, varietal, region or barcode"
            className="min-h-11 w-full rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-[14px] text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)]"
          />
          <button
            type="submit"
            className="grid size-11 shrink-0 place-items-center rounded-lg bg-[var(--oh-primary)] text-white disabled:opacity-50"
            disabled={busy}
            aria-label="Search wines"
            title="Search wines"
          >
            <Search size={18} />
          </button>
        </form>

        <div className="flex flex-wrap gap-2">
          {FILTERS.map((item) => (
            <button
              key={item.id || "all"}
              type="button"
              onClick={() => setFilter(item.id)}
              aria-pressed={filter === item.id}
              className={`min-h-9 rounded-full border px-3 text-[13px] transition ${
                filter === item.id
                  ? "border-[var(--oh-primary)] bg-[var(--oh-primary)] text-white"
                  : "border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] text-[var(--oh-text)] hover:border-[var(--oh-primary)]"
              }`}
            >
              {item.label}
            </button>
          ))}
        </div>

        {error ? (
          <div className="flex items-start gap-2 rounded-lg border border-red-200 bg-red-50 px-3 py-2.5 text-[13px] text-red-900">
            <AlertCircle size={16} className="mt-0.5 shrink-0" />
            <span>{error}</span>
          </div>
        ) : null}

        <div className="flex flex-wrap items-center justify-between gap-2">
          <p className="text-[13px] text-[var(--oh-muted)]" role="status">
            {busy && data.items.length === 0
              ? "Loading wines…"
              : `${data.total.toLocaleString()} matching wine${data.total === 1 ? "" : "s"}`}
          </p>
          <button
            type="button"
            onClick={() => void exportCsv()}
            disabled={busy || exporting || data.total === 0}
            className="inline-flex min-h-9 items-center gap-1.5 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-[13px] font-medium text-[var(--oh-text)] disabled:opacity-50"
            title="Download the filtered rows as CSV"
          >
            <Download size={15} />
            {exporting ? "Exporting…" : "Export CSV"}
          </button>
        </div>

        <ul className="grid gap-3">
          {data.items.map((row) => (
            <li key={row.productId}>
              <CatalogueItem row={row} />
            </li>
          ))}
        </ul>

        {!busy && !error && data.items.length === 0 ? (
          <p className="rounded-lg border border-[var(--oh-border)] px-3 py-4 text-[13px] text-[var(--oh-muted)]">
            No wine matches this search. Try a shorter name, a barcode, or clear the filters.
          </p>
        ) : null}

        {data.items.length < data.total ? (
          <button
            type="button"
            disabled={busy}
            onClick={() => void load(filter, submitted, data.items.length)}
            className="min-h-11 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 text-[14px] font-medium text-[var(--oh-text)] disabled:opacity-50"
          >
            {busy ? "Loading…" : `Load ${Math.min(PAGE_SIZE, data.total - data.items.length)} more`}
          </button>
        ) : null}
      </div>
    </SommelierShell>
  );
}

function Stat({ label, value, tone }: { label: string; value: number | string; tone?: "ok" | "warn" }) {
  const toneClass = tone === "warn" ? "text-amber-700" : "text-[var(--oh-text)]";
  return (
    <div className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-3">
      <p className="text-[11px] font-medium uppercase tracking-wide text-[var(--oh-muted)]">{label}</p>
      <p className={`mt-1 text-[20px] font-semibold leading-none ${toneClass}`}>
        {typeof value === "number" ? value.toLocaleString() : value}
      </p>
    </div>
  );
}

function CatalogueItem({ row }: { row: WineCatalogueRow }) {
  const varietal = row.varietal && !GENERIC_VARIETALS.has(row.varietal) ? row.varietal : null;
  const missing: string[] = [];
  if (row.abv == null) missing.push("ABV");
  if (!row.region) missing.push("region");
  if (!row.vintage) missing.push("vintage");
  if (!varietal) missing.push("varietal");

  return (
    <article className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3.5">
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0">
          <p className="break-words text-[14px] font-semibold leading-5 text-[var(--oh-text)]">{row.name}</p>
          <p className="mt-1 break-words text-[12px] text-[var(--oh-muted)]">
            {[row.brandName, row.categoryName].filter(Boolean).join(" · ") || "No brand or category"}
          </p>
        </div>
        <div className="shrink-0 text-right">
          <p className="text-[14px] font-semibold text-[var(--oh-text)]">
            {row.price != null ? `A$${Number(row.price).toFixed(2)}` : "No price"}
          </p>
          <p className={`mt-1 text-[11px] ${row.inStock ? "text-emerald-700" : "text-[var(--oh-muted)]"}`}>
            {row.inStock ? "In stock" : "Out of stock"}
          </p>
        </div>
      </div>

      <p className="mt-2 flex flex-wrap gap-x-2 gap-y-1 text-[13px] text-[var(--oh-text)]">
        <span className="font-medium">{varietal ?? "Varietal unknown"}</span>
        <span className="text-[var(--oh-muted)]">{row.wineType ?? "type unknown"}</span>
        {row.region ? <span className="text-[var(--oh-muted)]">· {row.region}</span> : null}
        {row.vintage ? <span className="text-[var(--oh-muted)]">· {row.vintage}</span> : null}
        <span className={row.abv != null ? "text-[var(--oh-muted)]" : "font-medium text-amber-700"}>
          · {row.abv != null ? `${Number(row.abv).toFixed(1)}% ABV` : "ABV missing"}
        </span>
      </p>

      <div className="mt-2 flex flex-wrap gap-1.5">
        <Badge tone={row.profileSource === "curated" ? "good" : row.profileSource ? "info" : "warn"}>
          {row.profileSource === "curated" ? "Curated" : row.profileSource ? `Source: ${row.profileSource}` : "No profile row"}
        </Badge>
        {row.inferred ? <Badge tone="info">Inferred</Badge> : null}
        {missing.length > 0 ? <Badge tone="warn">Missing {missing.join(", ")}</Badge> : <Badge tone="good">Complete</Badge>}
      </div>

      <dl className="mt-2 grid grid-cols-5 gap-2 text-center">
        <Metric label="Dry" value={row.dryness} />
        <Metric label="Body" value={row.body} />
        <Metric label="Tannin" value={row.tannin} />
        <Metric label="Oak" value={row.oak} />
        <Metric label="Fruit" value={row.fruitiness} />
      </dl>

      {row.foodTags.length > 0 ? (
        <p className="mt-2 text-[12px] leading-5 text-[var(--oh-muted)]">
          Pairs with {row.foodTags.slice(0, 6).join(", ")}
          {row.foodTags.length > 6 ? "…" : ""}
        </p>
      ) : null}

      <div className="mt-2 flex items-center justify-between gap-3 text-[12px]">
        <span className="text-[var(--oh-muted)]">{row.updatedOn ? `Profile updated ${row.updatedOn}` : "Not profiled yet"}</span>
        <span className="flex shrink-0 items-center gap-3">
          <Link
            href={`/sommelier/profiles?q=${encodeURIComponent(row.name)}`}
            className="font-medium text-[var(--oh-muted)] underline"
          >
            Add details
          </Link>
          <Link href={`/sommelier/wine/${row.productId}`} className="font-semibold text-[var(--oh-primary)]">
            Details →
          </Link>
        </span>
      </div>
    </article>
  );
}

function Metric({ label, value }: { label: string; value: number | null }) {
  const pct = value == null ? null : Math.round(Math.max(0, Math.min(1, value)) * 100);
  return (
    <div>
      <dt className="text-[10px] uppercase tracking-wide text-[var(--oh-muted)]">{label}</dt>
      <dd className={`text-[13px] font-semibold ${pct == null ? "text-[var(--oh-muted)]" : "text-[var(--oh-text)]"}`}>
        {pct == null ? "—" : pct}
      </dd>
    </div>
  );
}

function Badge({ children, tone }: { children: React.ReactNode; tone: "good" | "info" | "warn" }) {
  const classes =
    tone === "good"
      ? "border-emerald-200 bg-emerald-50 text-emerald-900"
      : tone === "warn"
        ? "border-amber-200 bg-amber-50 text-amber-900"
        : "border-[var(--oh-border)] bg-[var(--oh-surface)] text-[var(--oh-muted)]";
  return (
    <span className={`inline-flex min-h-6 items-center rounded-full border px-2 text-[11px] font-medium ${classes}`}>
      {children}
    </span>
  );
}
