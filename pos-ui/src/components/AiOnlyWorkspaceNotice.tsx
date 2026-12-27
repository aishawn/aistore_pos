"use client";

import { useEffect, useState, useSyncExternalStore } from "react";
import { X } from "lucide-react";
import {
  AI_ONLY_NOTICE_AUTO_HIDE_MS,
  AI_ONLY_NOTICE_STORAGE_KEY,
  hasSeenAiOnlyNotice,
  isAiOnlyNoticePath,
  markAiOnlyNoticeSeen,
} from "@/lib/ai-only-workspace-notice";

function noticeStorage(): Storage | null {
  try {
    return window.localStorage;
  } catch {
    return null;
  }
}

function readNoticeSeen(): boolean {
  return hasSeenAiOnlyNotice(noticeStorage());
}

const noticeListeners = new Set<() => void>();

function subscribeNotice(listener: () => void): () => void {
  noticeListeners.add(listener);
  const onStorage = (event: StorageEvent) => {
    if (event.key === null || event.key === AI_ONLY_NOTICE_STORAGE_KEY) listener();
  };
  window.addEventListener("storage", onStorage);
  return () => {
    noticeListeners.delete(listener);
    window.removeEventListener("storage", onStorage);
  };
}

/** Remember the notice was shown and let every notice on this page re-read that. */
function rememberNoticeSeen(): void {
  markAiOnlyNoticeSeen(noticeStorage());
  for (const listener of noticeListeners) listener();
}

/**
 * Introduces the AI-only read-only boundary once per browser, then gets out of
 * the way. Eligible pages show it for ten seconds or until it is dismissed;
 * the account menu can always bring it back for a longer read.
 */
export function AiOnlyWorkspaceNotice({
  pathname,
  replaySignal = 0,
}: {
  pathname: string;
  replaySignal?: number;
}) {
  const seen = useSyncExternalStore(subscribeNotice, readNoticeSeen, () => true);
  const [replayDismissedAt, setReplayDismissedAt] = useState(0);
  const [locallyDismissed, setLocallyDismissed] = useState(false);

  const replayOpen = replaySignal > replayDismissedAt;
  const introOpen = !seen && !locallyDismissed && isAiOnlyNoticePath(pathname);

  useEffect(() => {
    if (!introOpen) return;
    const timer = window.setTimeout(() => {
      rememberNoticeSeen();
      // Hide even if this browser refused the storage write.
      setLocallyDismissed(true);
    }, AI_ONLY_NOTICE_AUTO_HIDE_MS);
    return () => window.clearTimeout(timer);
  }, [introOpen]);

  if (!replayOpen && !introOpen) return null;

  const dismiss = () => {
    setReplayDismissedAt(replaySignal);
    setLocallyDismissed(true);
    rememberNoticeSeen();
  };

  return (
    <div className="flex items-center justify-center gap-1 border-b border-[var(--oh-border)] bg-[var(--oh-orange-light,var(--oh-surface))] px-4 py-2 text-center text-xs font-medium text-[var(--oh-text-secondary)] print:hidden">
      <span role="status">
        AI-only workspace · read-only AI advice · checkout is not available here
      </span>
      <button
        type="button"
        onClick={dismiss}
        aria-label="Dismiss AI-only workspace notice"
        title="Dismiss"
        className="inline-flex h-6 w-6 shrink-0 items-center justify-center rounded text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
      >
        <X size={14} aria-hidden="true" />
      </button>
    </div>
  );
}
