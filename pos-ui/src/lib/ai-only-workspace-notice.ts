/**
 * First-run orientation for the AI-only workspace banner.
 *
 * The banner used to sit above every AI-only page forever. It now introduces
 * the read-only boundary once per browser (until it is dismissed or times
 * out), then stays hidden by default. Setup and settings pages hand the
 * boundary their own context and never show it implicitly. The account menu
 * offers an explicit replay for anyone who wants the notice again.
 */
export const AI_ONLY_NOTICE_STORAGE_KEY = "orithos.ai-only-workspace-notice.v1";
export const AI_ONLY_NOTICE_AUTO_HIDE_MS = 10_000;

/** Only the read-only advice and report pages introduce the boundary. */
const NOTICE_PATH_PREFIXES = [
  "/stock/replenishment",
  "/stock/price-suggestions",
  "/reports/ai",
] as const;

type NoticeStorage = Pick<Storage, "getItem" | "setItem">;

export function isAiOnlyNoticePath(pathname: string): boolean {
  const pathnameOnly = pathname.split(/[?#]/, 1)[0] ?? "";
  if (!pathnameOnly.startsWith("/") || pathnameOnly.startsWith("//")) return false;

  let normalized: string;
  try {
    normalized = new URL(pathnameOnly, "https://orithos.invalid").pathname;
  } catch {
    return false;
  }
  const path = normalized.replace(/\/+$/, "") || "/";
  return NOTICE_PATH_PREFIXES.some((prefix) => path === prefix || path.startsWith(`${prefix}/`));
}

/** An unavailable storage means "already seen": never risk a stuck banner. */
export function hasSeenAiOnlyNotice(storage?: NoticeStorage | null): boolean {
  if (!storage) return true;
  try {
    return storage.getItem(AI_ONLY_NOTICE_STORAGE_KEY) !== null;
  } catch {
    return true;
  }
}

/**
 * Remember that the notice was shown. A failed write is ignored so storage
 * restrictions cannot break the page; the banner simply stays dismissed for
 * this render and may introduce itself again on the next visit.
 */
export function markAiOnlyNoticeSeen(storage?: NoticeStorage | null, now: Date = new Date()): void {
  if (!storage) return;
  try {
    storage.setItem(AI_ONLY_NOTICE_STORAGE_KEY, now.toISOString());
  } catch {
    /* Storage is optional; the caller already hid the notice for this view. */
  }
}
