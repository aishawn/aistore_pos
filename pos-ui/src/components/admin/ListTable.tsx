"use client";

import { useMemo, useState, type ReactElement } from "react";
import { ArrowDown, ArrowUp, ArrowUpDown } from "lucide-react";
import { cn } from "@/lib/utils";
import { naturalCompare } from "@/lib/natural-sort";

export interface ListColumn {
  label: React.ReactNode;
  align?: "left" | "right" | "center";
  /** Tailwind width class, e.g. "w-[120px]". */
  width?: string;
  sortable?: boolean;
  sortValue?: (row: React.ReactNode[]) => string | number | null | undefined;
}

type SortState = { column: number; direction: "asc" | "desc" };

function cellText(value: React.ReactNode): string {
  if (typeof value === "string" || typeof value === "number") return String(value);
  if (Array.isArray(value)) return value.map(cellText).join(" ");
  if (value && typeof value === "object" && "props" in value) {
    return cellText((value as ReactElement<{ children?: React.ReactNode }>).props.children);
  }
  return "";
}

/**
 * Orithos admin list table — light header, clear row dividers and responsive
 * horizontal scrolling for dense tables.
 */
export function ListTable({
  columns,
  rows,
  compact = false,
  headerClassName,
  headerRight,
  rowClassName,
  ariaLabel = "Data table",
  defaultSort,
  rowSortValues,
  tableMinWidth: tableMinWidthOverride,
}: {
  columns: ListColumn[];
  rows: React.ReactNode[][];
  compact?: boolean;
  headerClassName?: string;
  /** Extra label pinned to the right of the black header (e.g. "Total 96"). */
  headerRight?: React.ReactNode;
  rowClassName?: string;
  ariaLabel?: string;
  /** Set false when the rows intentionally arrive in a meaningful time order. */
  defaultSort?: false | { column: number; direction?: "asc" | "desc" };
  /** Optional sort keys aligned with `rows`, used instead of the visible cell text. */
  rowSortValues?: (string | number | null | undefined)[][];
  /** Override the default minimum table width (e.g. 0 for narrow two-column tables). */
  tableMinWidth?: number;
}) {
  const [sort, setSort] = useState<SortState | null>(() => defaultSort === false
    ? null
    : { column: defaultSort?.column ?? 0, direction: defaultSort?.direction ?? "asc" });
  const sortedRows = useMemo(() => {
    if (!sort) return rows;
    const column = columns[sort.column];
    if (!column || column.sortable === false) return rows;
    const direction = sort.direction === "asc" ? 1 : -1;
    return rows.map((row, index) => ({ row, index })).sort((a, b) => {
      const sortableText = (row: React.ReactNode[], index: number) => {
        const override = rowSortValues?.[index]?.[sort.column];
        if (override !== undefined) return override;
        return column.sortValue ? column.sortValue(row) : cellText(row[sort.column]);
      };
      const aValue = sortableText(a.row, a.index);
      const bValue = sortableText(b.row, b.index);
      const compared = naturalCompare(aValue, bValue);
      const eitherMissing = aValue == null || aValue === "" || bValue == null || bValue === "";
      return (eitherMissing ? compared : compared * direction) || a.index - b.index;
    }).map(({ row }) => row);
  }, [columns, rows, rowSortValues, sort]);

  const align = (a?: ListColumn["align"]) =>
    a === "right" ? "text-right" : a === "center" ? "text-center" : "text-left";

  const equalColumns = columns.every((c) => !c.width);
  const gridStyle = equalColumns
    ? { gridTemplateColumns: `repeat(${columns.length}, minmax(0, 1fr))` }
    : undefined;
  const rowLayout = equalColumns ? "grid" : "flex";
  const tableMinWidth = tableMinWidthOverride ?? Math.max(720, columns.length * 112);

  return (
    <div className="overflow-x-auto rounded-lg" role="table" aria-label={ariaLabel} aria-colcount={columns.length} aria-rowcount={rows.length + 1}>
    <div className="font-sans text-[13px]" style={{ minWidth: `${tableMinWidth}px` }}>
      {/* Header */}
      <div
        className={cn(
          rowLayout,
          "relative items-center border-b border-[var(--oh-border)] bg-[var(--oh-paper)] px-3 font-semibold text-[var(--oh-muted)]",
          compact ? "py-1.5 text-xs" : "py-2.5 text-xs uppercase tracking-wide",
          headerRight && "pr-24",
          headerClassName,
        )}
        style={gridStyle}
        role="row"
        aria-rowindex={1}
      >
        {columns.map((c, i) => (
          <div key={i} role="columnheader" aria-colindex={i + 1} aria-sort={sort?.column === i ? (sort.direction === "asc" ? "ascending" : "descending") : "none"} className={cn("px-1.5", c.width ?? "min-w-0", !equalColumns && !c.width && "flex-1 basis-0", align(c.align))}>
            {c.sortable === false ? c.label : (
              <button
                type="button"
                onClick={() => setSort((current) => current?.column === i
                  ? { column: i, direction: current.direction === "asc" ? "desc" : "asc" }
                  : { column: i, direction: "asc" })}
                title={`Sort by ${typeof c.label === "string" ? c.label : `column ${i + 1}`}`}
                className="inline-flex min-h-8 max-w-full items-center gap-1 text-inherit hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
              >
                <span className="truncate">{c.label}</span>
                {sort?.column === i
                  ? sort.direction === "asc" ? <ArrowUp size={13} aria-hidden="true" /> : <ArrowDown size={13} aria-hidden="true" />
                  : <ArrowUpDown size={13} aria-hidden="true" />}
              </button>
            )}
          </div>
        ))}
        {headerRight != null && (
          <div className="absolute right-3 top-1/2 -translate-y-1/2 whitespace-nowrap font-bold">
            {headerRight}
          </div>
        )}
      </div>
      {/* Rows */}
      <div role="rowgroup">
        {sortedRows.map((row, r) => (
          <div
            key={r}
            className={cn(
              rowLayout,
              "items-center border-b border-[var(--oh-border)] px-3 transition-colors hover:bg-[var(--oh-paper)]",
              compact ? "py-1.5" : "py-2.5",
r % 2 === 1 ? "bg-[var(--oh-surface)]" : "bg-[var(--oh-surface-elevated)]",
              headerRight && "pr-24",
              rowClassName,
            )}
            style={gridStyle}
            role="row"
            aria-rowindex={r + 2}
          >
            {row.map((cell, c) => (
              <div
                key={c}
                role="cell"
                aria-colindex={c + 1}
                className={cn(
                  "min-w-0 overflow-hidden px-1.5 text-[var(--oh-text-secondary)]",
                  columns[c]?.width ?? "min-w-0",
                  !equalColumns && !columns[c]?.width && "flex-1 basis-0",
                  align(columns[c]?.align),
                )}
              >
                {cell}
              </div>
            ))}
          </div>
        ))}
      </div>
    </div>
    </div>
  );
}
