"use client";

import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { ArrowRight, Sparkles, X } from "lucide-react";
import { fetchAiManagerDailyBrief, type AiManagerDailyBrief } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { groupManagerDailyBriefCards } from "@/lib/manager-daily-brief-groups";
import { ManagerDailyBriefPanel } from "@/components/ai/ManagerDailyBriefPanel";

/**
 * Daily brief entry for the Quick insights panel. The dashboard keeps its original layout; the
 * brief opens in a dialog instead of taking a full-width band above the radial grid.
 */
export function DailyBriefInsight() {
  const { ready, hasPermission } = useAuth();
  const allowed = ready && hasPermission("ai.manager.brief.read");
  const [brief, setBrief] = useState<AiManagerDailyBrief | null>(null);
  const [open, setOpen] = useState(false);
  const [mounted, setMounted] = useState(false);
  const closeRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!allowed) return;
    let active = true;
    fetchAiManagerDailyBrief()
      .then((value) => { if (active) setBrief(value); })
      .catch(() => { /* the dialog shows its own error state */ });
    return () => { active = false; };
  }, [allowed]);

  useEffect(() => { setMounted(true); }, []);

  useEffect(() => {
    if (!open) return;
    const onKey = (event: KeyboardEvent) => { if (event.key === "Escape") setOpen(false); };
    window.addEventListener("keydown", onKey);
    closeRef.current?.focus();
    return () => window.removeEventListener("keydown", onKey);
  }, [open]);

  if (!allowed) return null;

  const count = brief ? brief.cards.length : null;
  const categories = brief ? groupManagerDailyBriefCards(brief.cards).length : null;

  return (
    <li className="ov-insight-green">
      <button
        type="button"
        className="ov-insight-button"
        onClick={() => setOpen(true)}
        aria-haspopup="dialog"
      >
        <span className="ov-insight-bullet"><Sparkles size={15} /></span>
        <span>
          <strong>Daily store brief</strong>
          <small>
            {count == null
              ? "Open today's action list."
              : `${count} items to review across ${categories} ${categories === 1 ? "category" : "categories"}.`}
          </small>
        </span>
        <ArrowRight size={16} />
      </button>

      {open && mounted ? createPortal(
        <div
          className="fixed inset-0 z-[9000] flex items-start justify-center overflow-y-auto bg-slate-950/45 p-3 backdrop-blur-sm sm:p-6"
          onMouseDown={(event) => { if (event.target === event.currentTarget) setOpen(false); }}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-label="Daily store brief"
            className="mt-6 w-full max-w-[980px] rounded-2xl border border-white/80 bg-[var(--oh-surface-elevated)] p-4 shadow-[0_24px_80px_rgba(20,34,57,.28)] sm:p-6"
          >
            <div className="mb-2 flex justify-end">
              <button
                ref={closeRef}
                type="button"
                aria-label="Close daily store brief"
                onClick={() => setOpen(false)}
                className="flex h-9 w-9 items-center justify-center rounded-full text-[var(--oh-muted)] transition hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
              >
                <X size={18} />
              </button>
            </div>
            <ManagerDailyBriefPanel embedded />
          </div>
        </div>,
        document.body,
      ) : null}
    </li>
  );
}
