"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { ArrowRight, RefreshCw, Sparkles, X } from "lucide-react";
import { useAuth } from "@/lib/auth";
import {
  fetchRetailShadow,
  formatShadowDate,
  shadowInsightRow,
  type ShadowInsightRow,
  type ShadowSnapshot,
} from "@/lib/ai-retail-shadow";
import { ModalOverlay } from "@/components/ModalOverlay";
import { RetailShadowDetail } from "./RetailShadowDetail";

/**
 * AI replenishment inside Quick insights.
 *
 * <p>The dashboard rail already carries Store pulse plus the insight list; a third card
 * pushed the list under the composer. So the shadow run is one compact row and the detail
 * opens in a read-only dialog. Nothing here approves, orders, or reprices — the full page
 * at /stock/replenishment/ai-shadow stays the deep-dive surface.
 */
export function RetailShadowInsight() {
  const { ready, hasPermission } = useAuth();
  const allowed = ready && hasPermission("stock.replenishment");
  const [snapshot, setSnapshot] = useState<ShadowSnapshot | null>(null);
  const [loading, setLoading] = useState(false);
  const [failed, setFailed] = useState(false);
  const [open, setOpen] = useState(false);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const closeRef = useRef<HTMLButtonElement>(null);
  const mountedRef = useRef(true);

  useEffect(() => {
    mountedRef.current = true;
    return () => { mountedRef.current = false; };
  }, []);

  const load = useCallback((refresh: boolean) => {
    if (!allowed) return;
    setLoading(true);
    setFailed(false);
    fetchRetailShadow(refresh)
      .then((value) => { if (mountedRef.current) setSnapshot(value); })
      .catch(() => { if (mountedRef.current) setFailed(true); })
      .finally(() => { if (mountedRef.current) setLoading(false); });
  }, [allowed]);

  useEffect(() => {
    if (allowed) load(false);
  }, [allowed, load]);

  const close = useCallback(() => {
    setOpen(false);
    triggerRef.current?.focus();
  }, []);

  useEffect(() => {
    if (!open) return;
    const onKey = (event: KeyboardEvent) => { if (event.key === "Escape") close(); };
    window.addEventListener("keydown", onKey);
    closeRef.current?.focus();
    return () => window.removeEventListener("keydown", onKey);
  }, [open, close]);

  if (!allowed) return null;

  let display: ShadowInsightRow | null = shadowInsightRow(snapshot);
  if (!display && !snapshot && failed && !loading) {
    display = { detail: "Shadow data is temporarily unavailable. Open to retry.", tone: "muted", warning: false };
  }

  const asOf = snapshot && snapshot.state === "READY" && snapshot.asOf ? formatShadowDate(snapshot.asOf) : null;
  const meta = asOf && asOf !== "—" ? `Read-only · As of ${asOf}` : "Read-only";

  return (
    <>
      {display ? (
        <li className={`ov-insight-violet ov-insight-tier-${display.tone}`}>
          <button
            ref={triggerRef}
            type="button"
            className="ov-insight-button"
            aria-haspopup="dialog"
            aria-expanded={open}
            onClick={() => {
              setOpen(true);
              if (!snapshot) load(true);
            }}
          >
            <span className="ov-insight-bullet"><Sparkles size={15} /></span>
            <span>
              <strong>
                AI replenishment <span className="ov-shadow-badge">Shadow</span>
              </strong>
              <small>{display.detail}</small>
              {display.warning ? <small className="ov-insight-warning">A recommendation is no longer a draft.</small> : null}
            </span>
            <ArrowRight size={16} />
          </button>
        </li>
      ) : !snapshot && loading ? (
        <li className="ov-insight-skeleton" aria-hidden="true"><span className="ov-skeleton" /></li>
      ) : null}

      {open ? (
        <ModalOverlay
          className="fixed inset-0 z-[9000] flex items-start justify-center overflow-y-auto bg-slate-950/45 p-3 backdrop-blur-sm sm:p-6"
          onMouseDown={(event) => { if (event.target === event.currentTarget) close(); }}
        >
          <section
            role="dialog"
            aria-modal="true"
            aria-labelledby="ov-shadow-dialog-title"
            className="mt-6 flex w-full max-w-[720px] flex-col overflow-hidden rounded-2xl border border-white/80 bg-[var(--oh-surface-elevated)] shadow-[0_24px_80px_rgba(20,34,57,.28)]"
          >
            <header className="ov-shadow-head border-b border-[var(--oh-border)] p-4 sm:p-5">
              <span className="ov-shadow-icon" aria-hidden="true"><Sparkles size={17} /></span>
              <div className="ov-shadow-title-group">
                <h2 id="ov-shadow-dialog-title">
                  AI replenishment <span className="ov-shadow-badge">Shadow</span>
                </h2>
                <p className="ov-shadow-meta">{meta}</p>
              </div>
              <button
                type="button"
                className="ov-shadow-refresh"
                onClick={() => load(true)}
                disabled={loading}
                aria-label="Refresh AI shadow data"
              >
                <RefreshCw size={15} aria-hidden="true" className={loading ? "is-spinning" : undefined} />
              </button>
              <button
                ref={closeRef}
                type="button"
                aria-label="Close AI replenishment"
                onClick={close}
                className="ov-shadow-close"
              >
                <X size={16} />
              </button>
            </header>
            <div className="ov-shadow-dialog-body flex flex-col gap-2.5 p-4 sm:p-5">
              <RetailShadowDetail snapshot={snapshot} onRefresh={() => load(true)} />
            </div>
          </section>
        </ModalOverlay>
      ) : null}
    </>
  );
}
