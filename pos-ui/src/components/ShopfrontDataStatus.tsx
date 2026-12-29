"use client";

import { useEffect, useRef, useState } from "react";
import { ChevronDown, RefreshCw, X } from "lucide-react";
import { ShopfrontStageList } from "@/components/ShopfrontStageList";
import { dataUpdatedLabel } from "@/lib/shopfront-sync-status";
import { useShopfrontSyncStatus } from "@/lib/use-shopfront-sync-status";

/**
 * Quiet, always-available owner status. Detail is only one click away and
 * never blocks the report or the rest of the workspace.
 */
export function ShopfrontDataStatus({ className = "" }: { className?: string }) {
  const [open, setOpen] = useState(false);
  const rootRef = useRef<HTMLDivElement>(null);
  const { loading, error, sync, lastBusinessDate, sourceId } = useShopfrontSyncStatus();

  useEffect(() => {
    if (!open) return;
    const onPointerDown = (event: MouseEvent) => {
      if (!rootRef.current?.contains(event.target as Node)) setOpen(false);
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") setOpen(false);
    };
    document.addEventListener("mousedown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("mousedown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open]);

  if (!loading && !sourceId) return null;

  if (error && !sync) {
    return (
      <span className={`inline-flex items-center gap-1.5 text-xs text-[var(--oh-muted)] ${className}`} title="Store data status is temporarily unavailable">
        Data status unavailable
      </span>
    );
  }

  const label = loading && !sync ? "Checking data" : !sync?.stages?.length ? "Data status" : dataUpdatedLabel(sync);
  const updating = !!sync?.stages?.some((stage) => stage.state === "running" || stage.state === "queued");
  const unavailable = !loading && !sync?.stages?.length;

  return (
    <div ref={rootRef} className={`relative ${className}`}>
      <button
        type="button"
        aria-haspopup="dialog"
        aria-expanded={open}
        onClick={() => setOpen((value) => !value)}
        className="inline-flex h-9 items-center gap-1.5 rounded-full border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 text-xs font-medium text-[var(--oh-text-secondary)] transition-colors hover:border-[var(--oh-primary)] hover:text-[var(--oh-text)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
      >
        {updating ? <RefreshCw size={13} className="animate-spin" aria-hidden="true" /> : <span className="h-1.5 w-1.5 rounded-full bg-emerald-600" aria-hidden="true" />}
        <span>{label}</span>
        <ChevronDown size={14} className={`transition-transform ${open ? "rotate-180" : ""}`} aria-hidden="true" />
      </button>
      {open ? (
        <div
          role="dialog"
          aria-label="Store data status"
          className="absolute right-0 top-full z-50 mt-2 w-[min(92vw,380px)] rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4 text-left shadow-xl"
        >
          <div className="mb-3 flex items-start justify-between gap-3">
            <div>
              <p className="text-sm font-semibold text-[var(--oh-text)]">Store data</p>
              <p className="mt-0.5 text-xs text-[var(--oh-muted)]">You can keep working while the remaining data finishes.</p>
            </div>
            <button
              type="button"
              aria-label="Close store data status"
              onClick={() => setOpen(false)}
              className="rounded-full p-1 text-[var(--oh-muted)] hover:bg-[var(--oh-surface-subtle)] hover:text-[var(--oh-text)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)]"
            >
              <X size={15} aria-hidden="true" />
            </button>
          </div>
          {sync?.stages?.length ? (
            <ShopfrontStageList sync={sync} lastBusinessDate={lastBusinessDate} />
          ) : (
            <p className="text-sm leading-5 text-[var(--oh-text-secondary)]">
              {unavailable ? "Store data status is not available for this workspace yet." : "Checking the latest store data status…"}
            </p>
          )}
        </div>
      ) : null}
    </div>
  );
}
