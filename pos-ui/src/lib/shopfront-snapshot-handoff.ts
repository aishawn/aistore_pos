import { shopfrontStage, type ShopfrontSyncStatus } from "./shopfront-sync-status";

/**
 * One-time handoff from the Shopfront connection page to AI Today when the
 * first snapshot finishes. Sales-history stages keep running on the server in
 * the background; the browser only passes the completion notice across the
 * route change.
 */
export const SNAPSHOT_READY_NOTICE_KEY = "orithos.snapshotReadyNotice.v1";

export function snapshotReady(sync: ShopfrontSyncStatus | null | undefined): boolean {
  return shopfrontStage(sync, "snapshot")?.state === "ready";
}

/**
 * Auto-handoff only when this page observed the stage finish. If the snapshot
 * was already ready before the page opened, the page offers an explicit link
 * instead of redirecting the owner away from connection settings.
 */
export function shouldHandoffSnapshotReady(
  previouslyReady: boolean | null,
  nextReady: boolean,
): boolean {
  return previouslyReady === false && nextReady === true;
}

export function markSnapshotReadyNotice(): void {
  if (typeof window === "undefined") return;
  try {
    window.sessionStorage.setItem(SNAPSHOT_READY_NOTICE_KEY, "1");
  } catch {
    // Storage can be blocked in a private browser; AI Today still opens.
  }
}

export function consumeSnapshotReadyNotice(): boolean {
  if (typeof window === "undefined") return false;
  try {
    const pending = window.sessionStorage.getItem(SNAPSHOT_READY_NOTICE_KEY) === "1";
    if (pending) window.sessionStorage.removeItem(SNAPSHOT_READY_NOTICE_KEY);
    return pending;
  } catch {
    return false;
  }
}
