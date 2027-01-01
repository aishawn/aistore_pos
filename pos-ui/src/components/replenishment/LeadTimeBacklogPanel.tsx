"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { Clock3, RefreshCw } from "lucide-react";
import {
  backlogNeedsAction,
  fetchLeadTimeBacklog,
  leadTimeSupplierEditHref,
  unresolvedLeadTimeSuppliers,
  type LeadTimeBacklog,
} from "@/lib/lead-time-backlog";

function formatAsOf(value: string | null): string {
  if (!value) return "";
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return value;
  return new Intl.DateTimeFormat("en-AU", { dateStyle: "medium", timeStyle: "short" }).format(date);
}

/**
 * Supplier lead-time backlog exported by the AI retail platform. The panel is
 * read-only and links each unmapped gap to the existing supplier edit page,
 * where the operator records the real lead time (source MANUAL).
 */
export function LeadTimeBacklogPanel() {
  const [backlog, setBacklog] = useState<LeadTimeBacklog | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = async () => {
    if (loading) return;
    setLoading(true);
    setError(null);
    try {
      setBacklog(await fetchLeadTimeBacklog());
    } catch (cause) {
      setError(cause instanceof Error && cause.message ? cause.message : "Could not load the supplier lead-time backlog.");
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    let active = true;
    fetchLeadTimeBacklog()
      .then((value) => {
        if (active) {
          setBacklog(value);
        }
      })
      .catch((cause: unknown) => {
        if (active) setError(cause instanceof Error && cause.message ? cause.message : "Could not load the supplier lead-time backlog.");
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, []);

  if (!backlog) {
    if (!error) return null;
    return (
      <section aria-labelledby="lead-time-backlog-title" className="rounded-lg border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-950">
        <h2 id="lead-time-backlog-title" className="font-semibold">Supplier lead times</h2>
        <p role="alert" className="mt-1">{error}</p>
      </section>
    );
  }
  if (!backlogNeedsAction(backlog) && !error) return null;

  const suppliers = unresolvedLeadTimeSuppliers(backlog);
  const summary = backlog.summary;
  if (!summary) return null;

  return (
    <section id="supplier-lead-times" aria-labelledby="lead-time-backlog-title" aria-busy={loading} className="rounded-lg border border-amber-200 bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]">
      <header className="flex flex-wrap items-start justify-between gap-3 px-4 py-3">
        <div className="min-w-0">
          <div className="flex items-center gap-2">
            <Clock3 size={16} className="shrink-0 text-amber-700" aria-hidden="true" />
            <h2 id="lead-time-backlog-title" className="text-sm font-semibold text-[var(--oh-text)]">Supplier lead times to confirm</h2>
          </div>
          <p className="mt-1 text-sm leading-6 text-[var(--oh-text-secondary)]">
            {summary.unresolvedSupplierCount} supplier{summary.unresolvedSupplierCount === 1 ? "" : "s"} have product terms without a confirmed lead time · {summary.recentlySoldUnresolvedProductTerms} recently sold product{summary.recentlySoldUnresolvedProductTerms === 1 ? "" : "s"} affected. Enter the real lead time on the supplier page; it is recorded as MANUAL and exported to AI replenishment at its next refresh.
          </p>
          {backlog.generatedAt && <p className="mt-1 text-xs text-[var(--oh-muted)]">As of {formatAsOf(backlog.generatedAt)} · Read-only AI platform export</p>}
        </div>
        <button type="button" onClick={() => void load()} disabled={loading} className="inline-flex h-9 shrink-0 items-center gap-1.5 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-2.5 text-xs font-medium text-[var(--oh-text)] hover:bg-[var(--oh-surface)] disabled:opacity-60">
          <RefreshCw size={14} className={loading ? "animate-spin" : ""} aria-hidden="true" />
          Refresh
        </button>
      </header>

      {error && <p role="alert" className="mx-4 mb-3 rounded-md border border-amber-300 bg-amber-50 px-3 py-2 text-sm text-amber-950">{error}</p>}

      {suppliers.length > 0 && (
        <div className="overflow-x-auto border-t border-amber-200">
          <table className="w-full min-w-[700px] border-collapse text-left text-sm">
            <thead className="bg-amber-50/60 text-xs uppercase tracking-wide text-amber-900">
              <tr>
                <th scope="col" className="px-4 py-2 font-semibold">Supplier</th>
                <th scope="col" className="px-4 py-2 text-right font-semibold">Unconfirmed terms</th>
                <th scope="col" className="px-4 py-2 text-right font-semibold">Missing terms</th>
                <th scope="col" className="px-4 py-2 text-right font-semibold">Recently sold affected</th>
                <th scope="col" className="px-4 py-2 font-semibold">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-amber-100 bg-[var(--oh-surface-elevated)]">
              {suppliers.map((supplier) => {
                const href = leadTimeSupplierEditHref(supplier);
                const label = supplier.supplierName ?? `Supplier ${supplier.supplierId}`;
                return (
                  <tr key={supplier.supplierId}>
                    <td className="px-4 py-2 align-top">
                      <span className="block font-medium text-[var(--oh-text)]">{label}</span>
                      {supplier.sampleUnresolvedSkus && supplier.sampleUnresolvedSkus.length > 0 && (
                        <span className="block text-xs text-[var(--oh-muted)]">e.g. {supplier.sampleUnresolvedSkus.slice(0, 3).join(", ")}</span>
                      )}
                    </td>
                    <td className="px-4 py-2 text-right align-top tabular-nums text-[var(--oh-text)]">{supplier.unconfirmedProductTerms}</td>
                    <td className="px-4 py-2 text-right align-top tabular-nums text-[var(--oh-text)]">{supplier.missingLeadTimeProductTerms}</td>
                    <td className="px-4 py-2 text-right align-top tabular-nums text-[var(--oh-text)]">{supplier.recentlySoldUnresolvedProductTerms} of {supplier.recentlySoldProductTerms}</td>
                    <td className="px-4 py-2 align-top">
                      {href ? (
                        <Link href={href} className="font-semibold text-[var(--oh-primary)] underline underline-offset-2 hover:text-[var(--oh-primary-hover)]">Set lead time</Link>
                      ) : (
                        <span className="text-xs text-[var(--oh-muted)]">Not mapped to a POS supplier</span>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
      {backlog.suppliersTruncated && <p className="border-t border-amber-100 px-4 py-2 text-xs text-[var(--oh-muted)]">Showing the first {suppliers.length} suppliers with unresolved terms. Refresh after recording lead times to see the next set.</p>}
      {suppliers.length === 0 && <p className="border-t border-amber-200 px-4 py-3 text-sm text-[var(--oh-text-secondary)]">No supplier terms need review.</p>}
    </section>
  );
}
