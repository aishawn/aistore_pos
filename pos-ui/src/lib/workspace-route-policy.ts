/**
 * Routes that stay reachable while an outlet is in AI-only mode.
 *
 * AI-only is a read-only boundary, not a "sidebar pages only" boundary:
 * advice pages and read-only AI reports must be openable directly (for
 * example the assistant's "View full report" call to action). Checkout and
 * other POS workspaces stay gated. The API write guard remains the authority
 * for whether an action is allowed; this list only decides what the UI shows.
 */
export const AI_ONLY_ALLOWED_PATH_PREFIXES = [
  "/ai",
  "/assistant",
  "/connections",
  "/activate-pos",
  "/settings/account",
  "/settings/store-mode",
  "/settings/workspace",
  "/stock/replenishment",
  "/stock/price-suggestions",
  "/reports/ai",
] as const;

/**
 * Path-boundary match with URL dot-segment/query normalization, so
 * `/reports/ai-extra` and `/reports/ai/../products` do not slip through.
 */
export function isAiOnlyPathAllowed(pathname: string): boolean {
  const pathnameOnly = pathname.split(/[?#]/, 1)[0] ?? "";
  if (!pathnameOnly.startsWith("/") || pathnameOnly.startsWith("//")) return false;

  let normalized: string;
  try {
    normalized = new URL(pathnameOnly, "https://orithos.invalid").pathname;
  } catch {
    return false;
  }
  const path = normalized.replace(/\/+$/, "") || "/";
  return AI_ONLY_ALLOWED_PATH_PREFIXES.some(
    (prefix) => path === prefix || path.startsWith(`${prefix}/`),
  );
}
