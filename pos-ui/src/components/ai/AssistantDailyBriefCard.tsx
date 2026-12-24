"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { ChevronRight, Sparkles, X } from "lucide-react";
import { fetchAiManagerDailyBrief, type AiManagerDailyBrief } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { cn } from "@/lib/utils";
import { useDialogFocus } from "@/hooks/useDialogFocus";
import { groupManagerDailyBriefCards } from "@/lib/manager-daily-brief-groups";
import { ManagerDailyBriefPanel } from "@/components/ai/ManagerDailyBriefPanel";
import { loadAssistantPreferences, type AssistantResponseLanguage } from "@/lib/assistant-preferences";

/**
 * Compact daily-brief entry for the assistant header. The assistant landing shows one small
 * chip (counts only); the full category list stays in a dialog so it never pushes the chat
 * hero and quick actions out of the viewport.
 */
export function AssistantDailyBriefCard({ responseLanguage }: { responseLanguage?: AssistantResponseLanguage }) {
  const { ready, hasPermission } = useAuth();
  const allowed = ready && hasPermission("ai.manager.brief.read");
  // The assistant header mounts this without a language prop fallback of its own; read the saved
  // preference once. Nothing renders until auth is ready, so this cannot cause a hydration mismatch.
  const [savedLanguage] = useState<AssistantResponseLanguage>(() => loadAssistantPreferences().responseLanguage);
  const chinese = (responseLanguage ?? savedLanguage) === "zh";
  const [brief, setBrief] = useState<AiManagerDailyBrief | null>(null);
  const [failed, setFailed] = useState(false);
  const [reloadToken, setReloadToken] = useState(0);
  const [open, setOpen] = useState(false);
  const closeRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!allowed) return;
    let active = true;
    fetchAiManagerDailyBrief()
      .then((value) => { if (active) { setBrief(value); setFailed(false); } })
      .catch(() => { if (active) setFailed(true); });
    return () => { active = false; };
  }, [allowed, reloadToken]);

  const close = useCallback(() => {
    setOpen(false);
    // The dialog can refresh the brief; re-read the counts so the chip never shows stale numbers.
    setReloadToken((token) => token + 1);
  }, []);

  useDialogFocus(open, close, open, closeRef);

  if (!allowed) return null;

  const groups = brief ? groupManagerDailyBriefCards(brief.cards) : [];
  const count = brief ? brief.cards.length : null;
  const unavailable = failed && !brief;
  const title = chinese ? "每日经营摘要" : "Daily store brief";
  const summary = unavailable
    ? (chinese ? "暂时不可用 · 点击重试" : "Unavailable · tap to retry")
    : count == null
      ? (chinese ? "正在读取今日异常…" : "Loading today’s exceptions…")
      : count === 0
        ? (chinese ? "今天没有需要核对的事项" : "Nothing needs review today")
        : chinese
          ? `${count} 项待核对 · ${groups.length} 类`
          : `${count} items to review · ${groups.length} ${groups.length === 1 ? "category" : "categories"}`;

  return (
    <>
      <button
        type="button"
        onClick={() => setOpen(true)}
        aria-haspopup="dialog"
        aria-label={`${title}. ${summary}`}
        className="ai-daily-brief group"
      >
        <span className={cn("ai-daily-brief-icon", unavailable && "ai-daily-brief-icon--error")} aria-hidden="true">
          <Sparkles size={15} strokeWidth={1.8} />
        </span>
        <span className="ai-daily-brief-copy">
          <span className="ai-daily-brief-title">{title}.</span>
          <span className={cn(
            "ai-daily-brief-summary",
            unavailable ? "ai-daily-brief-summary--error" : count === 0 ? "ai-daily-brief-summary--clear" : "",
          )}>
            {summary}
          </span>
        </span>
        <ChevronRight size={16} className="ai-daily-brief-chevron" aria-hidden="true" />
      </button>

      {open ? createPortal(
        <div
          className="ai-daily-brief-scrim fixed inset-0 z-[9000] flex items-start justify-center overflow-y-auto bg-slate-950/45 p-3 backdrop-blur-sm sm:p-6"
          onMouseDown={(event) => { if (event.target === event.currentTarget) close(); }}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-label={title}
            className="ai-daily-brief-dialog mt-6 w-full max-w-[980px] rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4 shadow-[0_28px_80px_rgba(20,34,57,.26)] sm:p-6"
          >
            <div className="mb-2 flex justify-end">
              <button
                ref={closeRef}
                type="button"
                aria-label={chinese ? "关闭每日经营摘要" : "Close daily store brief"}
                onClick={close}
                className="flex h-9 w-9 items-center justify-center rounded-full text-[var(--oh-muted)] transition hover:bg-[var(--oh-surface-elevated)] hover:text-[var(--oh-text)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
              >
                <X size={18} />
              </button>
            </div>
            <ManagerDailyBriefPanel embedded responseLanguage={responseLanguage} />
          </div>
        </div>,
        document.body,
      ) : null}
    </>
  );
}
