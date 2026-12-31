"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import {
  AlertCircle,
  ArrowDown,
  ArrowUp,
  ArrowUpDown,
  Download,
  LoaderCircle,
  Printer,
  RefreshCw,
  Save,
  Search,
  Sparkles,
  X,
} from "lucide-react";
import { useApi } from "@/hooks/useApi";
import { type AiReportSnapshot } from "@/lib/api";
import { formatReportColumnHeader } from "@/lib/utils";
import { ReportColumnChooser, type ReportColumn } from "@/components/admin/ReportColumnChooser";

const INTENT_LABELS: Record<string, string> = {
  report_stock: "Inventory",
  report_stock_summary: "Inventory summary",
  report_stock_value: "Stock value",
  report_inventory_health: "Inventory health",
  report_sales: "Sales",
  report_sales_by_day: "Daily sales",
  report_sales_adjustments: "Sales adjustments",
  report_payment_mix: "Payment mix",
  report_qty: "Quantity",
  report_aov: "Average Ticket",
  report_dead_stock: "Dead Stock",
  report_cost: "Cost",
  report_purchase_summary: "Purchase summary",
  report_register_closures: "Register closures",
  report_top_category: "Top category",
  report_top_product: "Top product",
  report_adhoc: "Custom",
};

/** Human-readable report type used in the snapshot header. */
function intentLabel(intent: string | null | undefined): string {
  if (!intent) return "Report";
  return INTENT_LABELS[intent] ?? formatReportColumnHeader(intent);
}

const DATA_SOURCE_LABELS: Record<string, string> = {
  orithos_ledger: "Orithos ledger",
  orithos: "Orithos",
  shopfront: "Shopfront",
};

function dataSourceLabel(source: string): string {
  return DATA_SOURCE_LABELS[source.toLowerCase()] ?? formatReportColumnHeader(source);
}

const DATA_STATUS: Record<string, { label: string; tone: string }> = {
  available: {
    label: "Data complete",
    tone: "border-emerald-200 bg-emerald-50 text-emerald-900",
  },
  incomplete: {
    label: "Data incomplete",
    tone: "border-amber-200 bg-amber-50 text-amber-950",
  },
  no_data: {
    label: "No sales",
    tone: "border-[var(--oh-border)] bg-[var(--oh-surface-muted)] text-[var(--oh-muted)]",
  },
};

/** Display an ISO instant (or ISO string without offset) in the report's time zone. */
function formatDateTimeInZone(value: string, timeZone: string): string {
  if (!value) return "";
  const parsed = Date.parse(value);
  if (!Number.isFinite(parsed)) return value;
  const options: Intl.DateTimeFormatOptions = { dateStyle: "medium", timeStyle: "short" };
  try {
    return new Intl.DateTimeFormat("en-AU", { ...options, timeZone }).format(new Date(parsed));
  } catch {
    return new Intl.DateTimeFormat("en-AU", options).format(new Date(parsed));
  }
}

const EMPTY_COLUMNS: string[] = [];
const EMPTY_ROWS: Record<string, unknown>[] = [];

const TOOL_BUTTON =
  "inline-flex min-h-11 items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50";

function layoutStorageKey(reportId: string): string {
  return `orithos.ai-report-layout.v1.${reportId}`;
}

/** Hidden columns saved for this report on this device (validated against the report's columns at render). */
function readSavedHiddenColumns(reportId: string): Set<string> {
  if (!reportId || typeof window === "undefined") return new Set();
  try {
    const raw = window.localStorage.getItem(layoutStorageKey(reportId));
    if (!raw) return new Set();
    const parsed = JSON.parse(raw) as { hidden?: unknown } | null;
    const hidden: unknown[] = parsed && Array.isArray(parsed.hidden) ? parsed.hidden : [];
    return new Set(hidden.filter((column): column is string => typeof column === "string"));
  } catch {
    return new Set();
  }
}

/** Identifier-like columns (ids, codes, phone numbers) sort as text and never sum. */
function isIdentifierColumn(column: string): boolean {
  const key = column.replace(/[\s-]+/g, "_");
  return (
    /(^|_)id$/i.test(key) ||
    /Id$/.test(column) ||
    /^(sku|barcode|ean|gtin|upc|phone|postcode|zip)($|_)/i.test(key)
  );
}

/**
 * Unwrap Jackson's `{value: ...}` date/timestamp wrappers (or ISO strings) when the
 * backend has no Jackson JavaTimeModule. Falls back to the raw value otherwise.
 */
function unwrapJacksonDate(value: unknown): unknown {
  const asString = (raw: unknown): string | null => {
    if (typeof raw === "string") return raw;
    if (typeof raw === "number" || typeof raw === "boolean") return String(raw);
    return null;
  };
  if (value && typeof value === "object" && "value" in value) {
    return asString((value as { value?: unknown }).value);
  }
  return value;
}

function unwrapNumeric(value: unknown): number | null {
  const v = unwrapJacksonDate(value);
  if (typeof v === "number" && Number.isFinite(v)) return v;
  if (typeof v === "string" && v.trim() !== "" && !Number.isNaN(Number(v))) return Number(v);
  return null;
}

function cellText(value: unknown): string {
  const v = unwrapJacksonDate(value);
  if (v == null) return "";
  if (typeof v === "number") {
    return Number.isInteger(v) ? String(v) : v.toFixed(2);
  }
  return String(v);
}

/** A column counts as numeric when it holds at least one number and nothing non-numeric. */
function isNumericColumn(rows: Record<string, unknown>[], column: string): boolean {
  let seen = false;
  for (const row of rows) {
    const value = unwrapJacksonDate(row[column]);
    if (value == null || value === "") continue;
    if (typeof value === "number") {
      seen = true;
      continue;
    }
    if (typeof value === "string" && value.trim() !== "" && !Number.isNaN(Number(value))) {
      seen = true;
      continue;
    }
    return false;
  }
  return seen;
}

/** Grouped quantity formatting: whole numbers stay whole (3098 -> "3,098"), decimals keep 2dp. */
function formatQuantity(value: number): string {
  const whole = Number.isInteger(value);
  return value.toLocaleString("en-AU", {
    minimumFractionDigits: whole ? 0 : 2,
    maximumFractionDigits: whole ? 0 : 2,
  });
}

function formatCell(value: unknown, column: string, numeric: boolean): string {
  const v = unwrapJacksonDate(value);
  if (v == null || v === "") return "—";
  if (numeric && !isIdentifierColumn(column)) {
    const n = unwrapNumeric(v);
    if (n != null) return formatQuantity(n);
  }
  return cellText(v) || "—";
}

function columnTotal(
  rows: Record<string, unknown>[],
  column: string,
  numericColumns: Set<string>,
): string | null {
  if (!numericColumns.has(column) || isIdentifierColumn(column)) return null;
  let sum = 0;
  for (const row of rows) {
    const n = unwrapNumeric(row[column]);
    if (n != null) sum += n;
  }
  return formatQuantity(sum);
}

function sortValue(value: unknown): number | string {
  const v = unwrapJacksonDate(value);
  if (typeof v === "number" && Number.isFinite(v)) return v;
  if (v == null) return "";
  if (typeof v === "string") {
    const trimmed = v.trim();
    if (trimmed !== "" && !Number.isNaN(Number(trimmed))) return Number(trimmed);
    return trimmed.toLowerCase();
  }
  return cellText(v).toLowerCase();
}

/** Sorts ascending/descending with empty cells always last. */
function compareRows(
  a: Record<string, unknown>,
  b: Record<string, unknown>,
  column: string,
  direction: "asc" | "desc",
): number {
  const av = unwrapJacksonDate(a[column]);
  const bv = unwrapJacksonDate(b[column]);
  const aEmpty = av == null || av === "";
  const bEmpty = bv == null || bv === "";
  if (aEmpty && bEmpty) return 0;
  if (aEmpty) return 1;
  if (bEmpty) return -1;
  const ak = sortValue(av);
  const bk = sortValue(bv);
  let cmp: number;
  if (typeof ak === "number" && typeof bk === "number") {
    cmp = ak - bk;
  } else {
    cmp = String(ak).localeCompare(String(bk), "en-AU", { numeric: true, sensitivity: "base" });
  }
  return direction === "asc" ? cmp : -cmp;
}

function downloadCsv(filename: string, columns: string[], rows: Record<string, unknown>[]) {
  const csvCell = (value: string) => (/[",\r\n]/.test(value) ? `"${value.replace(/"/g, '""')}"` : value);
  const header = columns.map((column) => csvCell(formatReportColumnHeader(column))).join(",");
  const body = rows.map((row) => columns.map((column) => csvCell(cellText(row[column]))).join(","));
  // BOM keeps Excel from mangling non-ASCII product names.
  const blob = new Blob(["\uFEFF" + [header, ...body].join("\n")], { type: "text/csv;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

export function AiReportResultPage({ reportId }: { reportId: string }) {
  const { data, loading, error, reload } = useApi<AiReportSnapshot>(
    reportId ? `/api/ai/reports/${reportId}` : null,
  );
  const [search, setSearch] = useState("");
  // Read the saved layout lazily on the client; the initial markup is the loading
  // state so there is no server/client hydration difference.
  const [hiddenColumns, setHiddenColumns] = useState<Set<string>>(() =>
    readSavedHiddenColumns(reportId),
  );
  const [sort, setSort] = useState<{ column: string; direction: "asc" | "desc" } | null>(null);
  const [notice, setNotice] = useState<{ text: string; tone: "success" | "error" } | null>(null);
  const noticeTimer = useRef<number | null>(null);

  const columns = data?.table?.columns ?? EMPTY_COLUMNS;
  const allRows = data?.table?.rows ?? EMPTY_ROWS;

  const numericColumns = useMemo(
    () => new Set(columns.filter((column) => isNumericColumn(allRows, column))),
    [columns, allRows],
  );

  // Prefer a descriptive text column to absorb the spare width; fall back to any
  // non-numeric column. The first column is never hidden.
  const flexibleColumn = useMemo(
    () =>
      columns.find((column) => /^(name|product|product_name|item|description|title)$/i.test(column)) ??
      columns.find((column) => !numericColumns.has(column)) ??
      null,
    [columns, numericColumns],
  );

  // Keep the saved layout honest: ignore columns this report does not have and never
  // let the primary text column disappear.
  const safeHiddenColumns = useMemo(() => {
    if (hiddenColumns.size === 0) return hiddenColumns;
    const next = new Set<string>();
    for (const column of hiddenColumns) {
      if (columns.includes(column) && column !== flexibleColumn) next.add(column);
    }
    return next;
  }, [hiddenColumns, columns, flexibleColumn]);

  const visibleColumns = useMemo(() => {
    const visible = columns.filter((column) => !safeHiddenColumns.has(column));
    return visible.length > 0 ? visible : columns;
  }, [columns, safeHiddenColumns]);

  useEffect(
    () => () => {
      if (noticeTimer.current != null) window.clearTimeout(noticeTimer.current);
    },
    [],
  );

  const filteredRows = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!q) return allRows;
    return allRows.filter((row) =>
      columns.some((column) => cellText(row[column]).toLowerCase().includes(q)),
    );
  }, [allRows, columns, search]);

  const rows = useMemo(() => {
    if (!sort) return filteredRows;
    const sorted = [...filteredRows];
    sorted.sort((a, b) => compareRows(a, b, sort.column, sort.direction));
    return sorted;
  }, [filteredRows, sort]);

  const totals = useMemo(
    () => visibleColumns.map((column) => columnTotal(rows, column, numericColumns)),
    [rows, visibleColumns, numericColumns],
  );
  const hasTotals = totals.some((total) => total !== null);
  const totalLabelIndex = totals.findIndex((total) => total === null);

  function showNotice(text: string, tone: "success" | "error") {
    if (noticeTimer.current != null) window.clearTimeout(noticeTimer.current);
    setNotice({ text, tone });
    noticeTimer.current = window.setTimeout(() => {
      setNotice(null);
      noticeTimer.current = null;
    }, 2400);
  }

  function toggleColumn(column: string) {
    if (column === flexibleColumn) return;
    setHiddenColumns(() => {
      const next = new Set(safeHiddenColumns);
      if (next.has(column)) {
        next.delete(column);
      } else if (visibleColumns.length > 1) {
        next.add(column);
      }
      return next;
    });
  }

  function toggleSort(column: string) {
    setSort((current) => {
      if (current?.column === column) {
        return { column, direction: current.direction === "asc" ? "desc" : "asc" };
      }
      const numeric = numericColumns.has(column) && !isIdentifierColumn(column);
      return { column, direction: numeric ? "desc" : "asc" };
    });
  }

  function saveLayout() {
    try {
      window.localStorage.setItem(
        layoutStorageKey(reportId),
        JSON.stringify({ hidden: Array.from(safeHiddenColumns) }),
      );
      showNotice("Report layout saved on this device.", "success");
    } catch {
      showNotice("Could not save the layout on this device.", "error");
    }
  }

  if (loading && !data) {
    return (
      <main aria-label="Loading AI report" className="grid h-full place-items-center bg-[var(--oh-surface)]">
        <p role="status" aria-live="polite" className="flex flex-col items-center gap-2 text-sm text-[var(--oh-muted)]">
          <LoaderCircle size={22} className="animate-spin text-[var(--oh-primary)]" aria-hidden="true" />
          Loading report…
        </p>
      </main>
    );
  }

  if (!data) {
    return (
      <main aria-label="AI report unavailable" className="grid h-full place-items-center bg-[var(--oh-surface)] px-4">
        <div className="w-full max-w-sm rounded-[var(--oh-radius)] border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-6 text-center shadow-[var(--oh-shadow-card)]">
          <span className="mx-auto grid h-10 w-10 place-items-center rounded-full bg-[var(--oh-orange-light)] text-[var(--oh-primary)]">
            <AlertCircle size={20} aria-hidden="true" />
          </span>
          <h1 className="mt-3 text-base font-semibold text-[var(--oh-text)]">Report unavailable</h1>
          <p role="alert" className="mt-1 text-sm text-[var(--oh-muted)]">
            {error || "This report could not be found."}
          </p>
          {error ? (
            <button type="button" onClick={reload} className={`${TOOL_BUTTON} mt-4`}>
              <RefreshCw size={15} aria-hidden="true" /> Try again
            </button>
          ) : null}
        </div>
      </main>
    );
  }

  const slots = data.slots ?? {};
  const question = data.question?.trim() ?? "";
  const title = data.title?.trim() ?? "";
  const heading = question || title || "AI report";
  const rawSummary = slots.ctx_answer?.trim() || title;
  const summaryBody = rawSummary && rawSummary !== heading ? rawSummary : "";
  const summaryHeading = title && title !== rawSummary && title !== heading ? title : "";
  const hasNarrative = Boolean(summaryHeading || summaryBody);
  const intent = intentLabel(data.intent);

  const periodFrom = (slots.ctx_period_from || slots.from || "").trim();
  const periodTo = (slots.ctx_period_to || slots.to || "").trim();
  const periodRange =
    periodFrom && periodTo
      ? periodFrom === periodTo
        ? periodFrom
        : `${periodFrom} → ${periodTo}`
      : periodFrom || periodTo;
  const days = slots.days?.trim() ?? "";
  const periodValue = [periodRange, days ? `${days} days` : ""].filter(Boolean).join(" · ");
  const timeZone = slots.ctx_time_zone?.trim() ?? "";
  const dataAsOf = formatDateTimeInZone(slots.ctx_data_as_of ?? "", timeZone || "Australia/Melbourne");
  const sourceRaw = slots.ctx_data_source?.trim() ?? "";
  const dataSource = sourceRaw ? dataSourceLabel(sourceRaw) : "";
  const statusKey = (slots.ctx_data_status ?? "").trim().toLowerCase();
  const statusBadge =
    DATA_STATUS[statusKey] ??
    (statusKey
      ? {
          label: formatReportColumnHeader(statusKey),
          tone: "border-[var(--oh-border)] bg-[var(--oh-surface-muted)] text-[var(--oh-muted)]",
        }
      : null);

  const meta: Array<{ label: string; value: string }> = [{ label: "Report Type", value: intent }];
  if (periodValue) meta.push({ label: "Period", value: periodValue });
  if (timeZone) meta.push({ label: "Time zone", value: timeZone });
  if (dataAsOf) meta.push({ label: "Data as of", value: dataAsOf });
  if (dataSource) meta.push({ label: "Source", value: dataSource });

  // Header KPI chips: row count plus up to three summable column totals.
  const heroStats: Array<{ label: string; value: string }> = [
    { label: "Rows", value: allRows.length.toLocaleString("en-AU") },
  ];
  for (const column of columns) {
    if (heroStats.length >= 4) break;
    const total = columnTotal(allRows, column, numericColumns);
    if (total != null) heroStats.push({ label: formatReportColumnHeader(column), value: total });
  }

  const chooserColumns: ReportColumn[] = columns.map((column) => ({
    key: column,
    label: formatReportColumnHeader(column),
  }));

  return (
    <main className="flex h-full min-h-0 flex-col bg-[var(--oh-surface)] print:block print:h-auto">
      <header className="shrink-0 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] print:border-b-0">
        <div className="flex flex-wrap items-end justify-between gap-x-4 gap-y-3 border-b border-[var(--oh-border)] bg-[var(--oh-surface)] px-4 py-3 md:px-6">
          <div className="min-w-0">
            <p className="mb-1 flex flex-wrap items-center gap-2">
              <span className="inline-flex items-center gap-1.5 rounded-md bg-[var(--oh-orange-light)] px-2 py-0.5 text-[11px] font-semibold text-[var(--oh-primary)]">
                <Sparkles size={12} aria-hidden="true" /> Orithos AI
              </span>
              <span className="text-xs font-medium text-[var(--oh-muted)]">Read-only report snapshot</span>
            </p>
            <h1 className="break-words text-xl font-semibold tracking-tight text-[var(--oh-text)]">
              {heading}
            </h1>
            <p className="mt-1 text-sm text-[var(--oh-muted)]">AI-generated report from your store data</p>
          </div>
          <dl className="flex flex-wrap items-stretch gap-2 text-sm">
            {heroStats.map((stat) => (
              <div
                key={stat.label}
                className="min-w-[6.5rem] rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-1.5"
              >
                <dt className="text-[11px] font-medium text-[var(--oh-muted)]">{stat.label}</dt>
                <dd className="font-semibold tabular-nums text-[var(--oh-text)]">{stat.value}</dd>
              </div>
            ))}
          </dl>
        </div>

        <div className="flex flex-wrap items-center gap-2 px-4 py-3 md:px-6 print:hidden">
          <div className="flex min-h-11 min-w-[12rem] flex-1 items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 transition-colors focus-within:border-[var(--oh-primary)] focus-within:ring-2 focus-within:ring-[var(--oh-primary)]/15">
            <Search size={16} className="shrink-0 text-[var(--oh-muted)]" aria-hidden="true" />
            <input
              aria-label="Search report results"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder="Search report rows"
              className="min-w-0 flex-1 bg-transparent text-sm text-[var(--oh-text)] outline-none placeholder:text-[var(--oh-placeholder)]"
            />
            {search ? (
              <button
                type="button"
                aria-label="Clear search"
                onClick={() => setSearch("")}
                className="grid h-8 w-8 shrink-0 place-items-center rounded-md text-[var(--oh-muted)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
              >
                <X size={15} aria-hidden="true" />
              </button>
            ) : null}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() =>
                downloadCsv(`orithos-ai-report-${data.id}.csv`, visibleColumns, rows)
              }
              disabled={rows.length === 0}
              className={TOOL_BUTTON}
            >
              <Download size={15} aria-hidden="true" /> Export
            </button>
            <button type="button" onClick={() => window.print()} className={TOOL_BUTTON}>
              <Printer size={15} aria-hidden="true" /> Print
            </button>
            <button
              type="button"
              onClick={saveLayout}
              title="Save this column layout on this device"
              className={TOOL_BUTTON}
            >
              <Save size={15} aria-hidden="true" /> Save
            </button>
            {columns.length > 0 ? (
              <ReportColumnChooser
                columns={chooserColumns}
                selected={visibleColumns}
                required={flexibleColumn ? [flexibleColumn] : []}
                onChange={toggleColumn}
              />
            ) : null}
          </div>
        </div>

        {notice ? (
          <div
            role="status"
            className="shrink-0 border-t border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-2.5 text-sm md:px-6"
          >
            <p className={notice.tone === "success" ? "text-emerald-800" : "text-red-800"}>
              {notice.text}
            </p>
          </div>
        ) : null}
      </header>

      <div className="min-h-0 flex-1 overflow-auto print:overflow-visible">
        <div className="mx-auto flex w-full max-w-[1680px] flex-col gap-4 p-4 md:p-6">
          <section
            aria-label="AI report summary"
            className="rounded-[var(--oh-radius)] border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)] print:shadow-none"
          >
            <div className="border-l-[3px] border-l-[var(--oh-primary)] p-4 md:p-5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <p className="text-xs font-medium text-[var(--oh-muted)]">
                  {hasNarrative ? "AI summary" : "Report details"}
                </p>
                {statusBadge ? (
                  <span
                    className={`shrink-0 rounded-md border px-2 py-0.5 text-xs font-semibold ${statusBadge.tone}`}
                  >
                    {statusBadge.label}
                  </span>
                ) : null}
              </div>
              {hasNarrative ? (
                <div className="mt-1.5 flex items-start gap-3">
                  <span className="grid h-9 w-9 shrink-0 place-items-center rounded-lg bg-[var(--oh-orange-light)] text-[var(--oh-primary)]">
                    <Sparkles size={17} aria-hidden="true" />
                  </span>
                  <div className="min-w-0">
                    {summaryHeading ? (
                      <p className="text-sm font-semibold text-[var(--oh-text)]">{summaryHeading}</p>
                    ) : null}
                    {summaryBody ? (
                      <p className="text-sm leading-relaxed text-[var(--oh-text-secondary)]">
                        {summaryBody}
                      </p>
                    ) : null}
                  </div>
                </div>
              ) : null}
              <dl className="mt-3 grid grid-cols-2 gap-x-4 gap-y-2 border-t border-[var(--oh-border)] pt-3 sm:grid-cols-3 xl:grid-cols-5">
                {meta.map((item) => (
                  <div key={item.label} className="min-w-0">
                    <dt className="text-xs font-medium text-[var(--oh-muted)]">{item.label}</dt>
                    <dd className="text-sm font-semibold tabular-nums text-[var(--oh-text)]">
                      {item.value}
                    </dd>
                  </div>
                ))}
              </dl>
            </div>
          </section>

          <section
            aria-label="Report results"
            className="rounded-[var(--oh-radius)] border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)] print:border-0 print:shadow-none"
          >
            {columns.length === 0 || visibleColumns.length === 0 ? (
              <div className="flex flex-col items-center gap-2 px-4 py-16 text-center text-[var(--oh-muted)]">
                <Search size={22} aria-hidden="true" />
                <p className="text-sm">This report has no columns to display.</p>
              </div>
            ) : (
              <>
                <div className="overflow-x-auto print:overflow-visible">
                  <table
                    aria-label="AI report results"
                    className="w-full min-w-[720px] border-collapse text-left text-sm print:min-w-0"
                  >
                    <thead className="border-b border-[var(--oh-border-strong)]">
                      <tr>
                        {visibleColumns.map((column) => {
                          const numeric = numericColumns.has(column) && !isIdentifierColumn(column);
                          const active = sort?.column === column;
                          const align = numeric ? "text-right" : "text-left";
                          return (
                            <th
                              key={column}
                              scope="col"
                              aria-sort={
                                active ? (sort?.direction === "asc" ? "ascending" : "descending") : undefined
                              }
                              className={`whitespace-nowrap px-4 py-2.5 text-[13px] font-semibold text-[var(--oh-muted)] ${align} ${
                                column === flexibleColumn ? "w-full" : ""
                              }`}
                            >
                              <button
                                type="button"
                                onClick={() => toggleSort(column)}
                                title={`Sort by ${formatReportColumnHeader(column)}`}
                                className={`inline-flex items-center gap-1.5 rounded-md px-1 py-0.5 transition-colors hover:text-[var(--oh-text)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] ${
                                  active ? "text-[var(--oh-primary)]" : "text-[var(--oh-muted)]"
                                }`}
                              >
                                {formatReportColumnHeader(column)}
                                {active ? (
                                  sort?.direction === "asc" ? (
                                    <ArrowUp size={12} aria-hidden="true" />
                                  ) : (
                                    <ArrowDown size={12} aria-hidden="true" />
                                  )
                                ) : (
                                  <ArrowUpDown size={12} className="opacity-60" aria-hidden="true" />
                                )}
                              </button>
                            </th>
                          );
                        })}
                      </tr>
                    </thead>
                    <tbody>
                      {rows.length === 0 ? (
                        <tr>
                          <td colSpan={visibleColumns.length} className="px-4 py-16 text-center">
                            <div className="flex flex-col items-center gap-2 text-[var(--oh-muted)]">
                              <Search size={22} aria-hidden="true" />
                              <p className="text-sm">
                                {allRows.length === 0
                                  ? "This report has no rows to display."
                                  : `No rows match “${search.trim()}”.`}
                              </p>
                              {allRows.length > 0 && search ? (
                                <button
                                  type="button"
                                  onClick={() => setSearch("")}
                                  className="min-h-9 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                                >
                                  Clear search
                                </button>
                              ) : null}
                            </div>
                          </td>
                        </tr>
                      ) : (
                        rows.map((row, rowIndex) => (
                          <tr
                            key={rowIndex}
                            className="border-b border-[var(--oh-border)] transition-colors last:border-b-0 hover:bg-[var(--oh-surface-muted)]"
                          >
                            {visibleColumns.map((column) => {
                              const identifier = isIdentifierColumn(column);
                              const numeric = numericColumns.has(column) && !identifier;
                              const value = formatCell(row[column], column, numeric);
                              const tone =
                                column === flexibleColumn
                                  ? "font-medium text-[var(--oh-text)]"
                                  : identifier
                                    ? "tabular-nums text-[var(--oh-text-secondary)]"
                                    : numeric
                                      ? "text-right tabular-nums text-[var(--oh-text)]"
                                      : "text-[var(--oh-text-secondary)]";
                              return (
                                <td key={column} className={`px-4 py-2.5 ${tone}`}>
                                  {value}
                                </td>
                              );
                            })}
                          </tr>
                        ))
                      )}
                    </tbody>
                    {hasTotals && rows.length > 0 ? (
                      <tfoot
                        aria-label="Totals for the rows shown"
                        className="border-t-2 border-[var(--oh-border-strong)] bg-[var(--oh-surface-muted)]"
                      >
                        <tr>
                          {visibleColumns.map((column, index) => {
                            const total = totals[index];
                            const numeric = numericColumns.has(column) && !isIdentifierColumn(column);
                            return (
                              <td
                                key={column}
                                className={`px-4 py-3 text-sm font-semibold text-[var(--oh-text)] ${
                                  numeric ? "text-right tabular-nums" : ""
                                }`}
                              >
                                {total ?? (index === totalLabelIndex ? "Total" : "")}
                              </td>
                            );
                          })}
                        </tr>
                      </tfoot>
                    ) : null}
                  </table>
                </div>
                <div className="flex flex-wrap items-center justify-between gap-2 border-t border-[var(--oh-border)] px-4 py-2.5 text-xs text-[var(--oh-muted)]">
                  <span>
                    Showing {rows.length.toLocaleString("en-AU")}
                    {filteredRows.length !== allRows.length
                      ? ` of ${allRows.length.toLocaleString("en-AU")}`
                      : ""}{" "}
                    rows{hasTotals && rows.length > 0 ? " · Totals reflect the rows shown" : ""}
                  </span>
                  <span>Snapshot #{data.id}</span>
                </div>
              </>
            )}
          </section>
        </div>
      </div>
    </main>
  );
}
