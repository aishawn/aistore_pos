import type { ShopfrontSyncStage } from "./shopfront-sync-status";

/**
 * A one-time, passive signal that the 90-day sales history is ready. The
 * completion itself never opens a modal, toast or banner; the owner sees a
 * small dot beside the AI entry and it clears when they choose that entry.
 */
export const SALES_HISTORY_READY_ACK_KEY = "orithos.salesHistoryReadyAck.v1";
const SALES_HISTORY_READY_ACK_EVENT = "orithos:sales-history-ready-ack";

export function salesHistoryReadyToken(stage: ShopfrontSyncStage | null | undefined): string | null {
  if (stage?.state !== "ready") return null;
  return stage.completedAt || "ready";
}

export function subscribeSalesHistoryReadyAck(onChange: () => void): () => void {
  if (typeof window === "undefined") return () => {};
  window.addEventListener("storage", onChange);
  window.addEventListener(SALES_HISTORY_READY_ACK_EVENT, onChange);
  return () => {
    window.removeEventListener("storage", onChange);
    window.removeEventListener(SALES_HISTORY_READY_ACK_EVENT, onChange);
  };
}

export function salesHistoryReadyAcknowledged(token: string | null): boolean {
  if (!token || typeof window === "undefined") return true;
  try {
    return window.localStorage.getItem(SALES_HISTORY_READY_ACK_KEY) === token;
  } catch {
    // Storage can be blocked in a private browser. Hiding the optional dot is
    // safer than showing it on every page load with no way to acknowledge it.
    return true;
  }
}

export function acknowledgeSalesHistoryReady(token: string | null): void {
  if (!token || typeof window === "undefined") return;
  try {
    window.localStorage.setItem(SALES_HISTORY_READY_ACK_KEY, token);
    window.dispatchEvent(new Event(SALES_HISTORY_READY_ACK_EVENT));
  } catch {
    // Best effort only. Entering the assistant must work even without storage.
  }
}
