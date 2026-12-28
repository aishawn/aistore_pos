"use client";

import { cn } from "@/lib/utils";

/**
 * Unified server-side pagination footer used by every list page:
 * "Showing X–Y of N <items> · Page p of P · <size> per page" + Previous / Next.
 */
export function ListPagination({
  page,
  size,
  total,
  onPage,
  itemLabel = "records",
  disabled = false,
  ariaLabel = "Pagination",
  className,
}: {
  page: number;
  size: number;
  total: number;
  onPage: (page: number) => void;
  /** Plural noun shown after the total, e.g. "orders", "suppliers". */
  itemLabel?: string;
  disabled?: boolean;
  ariaLabel?: string;
  className?: string;
}) {
  const pages = Math.max(1, Math.ceil(total / size));
  const currentPage = Math.min(Math.max(page, 1), pages);
  const outOfRange = page !== currentPage;
  const from = total === 0 ? 0 : (currentPage - 1) * size + 1;
  const to = Math.min(total, currentPage * size);
  const singular = itemLabel.endsWith("s") ? itemLabel.slice(0, -1) : itemLabel;
  const label = total === 1 ? singular : itemLabel;

  if (total === 0) return null;

  return (
    <nav
      aria-label={ariaLabel}
      className={cn(
        "flex flex-col gap-3 font-sans text-[13px] text-[var(--oh-text-secondary)] sm:flex-row sm:items-center sm:justify-between",
        className,
      )}
    >
      <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
        <span aria-live="polite">
          Showing {from}–{to} of {total} {label} · Page {currentPage} of {pages} · {size} per page
        </span>
        {outOfRange && (
          <button
            type="button"
            onClick={() => onPage(currentPage)}
            className="font-semibold text-[var(--oh-primary)] underline-offset-2 hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            Go to page {currentPage}
          </button>
        )}
      </div>
      <div className="flex items-center gap-2 self-stretch sm:self-auto">
        <button
          type="button"
          disabled={disabled || currentPage <= 1}
          aria-label="Go to previous page"
          onClick={() => onPage(currentPage - 1)}
          className="inline-flex min-h-10 flex-1 items-center justify-center rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm text-[var(--oh-text)] outline-none transition-colors hover:bg-[var(--oh-surface-muted)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-40 sm:flex-none"
        >
          Previous
        </button>
        <button
          type="button"
          disabled={disabled || currentPage >= pages}
          aria-label="Go to next page"
          onClick={() => onPage(currentPage + 1)}
          className="inline-flex min-h-10 flex-1 items-center justify-center rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm text-[var(--oh-text)] outline-none transition-colors hover:bg-[var(--oh-surface-muted)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-40 sm:flex-none"
        >
          Next
        </button>
      </div>
    </nav>
  );
}

/** Backwards-compatible pagination control for the existing merge/bulk pages. */
export function Pagination({
  page,
  size,
  total,
  onPage,
}: {
  page: number;
  size: number;
  total: number;
  onPage: (page: number) => void;
}) {
  return (
    <ListPagination
      page={page}
      size={size}
      total={total}
      onPage={onPage}
      itemLabel="records"
      className="mt-3"
    />
  );
}
