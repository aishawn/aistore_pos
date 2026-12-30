import { sanitizeOrithosRoute } from "./format.js";
import { storeOrigin } from "./store.js";

// Mirrors the assistant's route menu (see AiConfigInitializer / AiEntityCrudSeeder),
// minus write-destructive flows such as closing the register or the sell screen.
const ALLOWED_PATHS = new Set([
  "/ai",
  "/assistant",
  "/connections",
  "/dashboard",
  "/products",
  "/products/new",
  "/products/merge",
  "/customers",
  "/customers/new",
  "/customers/merge",
  "/customers/balances",
  "/customers/balances/statements",
  "/customer-groups",
  "/pricelists",
  "/classifications",
  "/suppliers",
  "/suppliers/new",
  "/orders",
  "/orders/new",
  "/orders/transfer/new",
  "/orders/receive/new",
  "/orders/return/new",
  "/orders/credit/new",
  "/purchases",
  "/invoices",
  "/stock",
  "/stock/list",
  "/stock/more",
  "/stock/replenishment",
  "/stock/capped-pricing",
  "/stock/price-suggestions",
  "/stock/competitor-prices",
  "/stock/bulk-price-edit",
  "/stock/import-supplier-products",
  "/stock/buying-periods",
  "/stock/external-stocktake",
  "/stocktake",
  "/stocktake/express",
  "/history",
  "/giftcards",
  "/giftcards/import",
  "/promotions",
  "/sommelier",
  "/recommend",
  "/recommend/grocery",
  "/reports/dashboard",
  "/reports/sales",
  "/reports/inventory",
  "/reports/purchases",
  "/reports/customers",
  "/reports/staff",
]);

// Generated AI reports live under /reports/ai/<id> on every store; only that
// exact shape is allowed (no traversal, no arbitrary report "ids").
const ALLOWED_PATTERNS = [
  /^\/reports\/ai\/\d{1,12}$/,
];

// Only display/navigation parameters are allowed. Arbitrary query values from a
// model response never flow through to a store URL.
const ALLOWED_PARAMS = new Set([
  "from",
  "to",
  "days",
  "view",
  "tab",
  "date",
  "range",
  "focus",
  "highlight",
  "productId",
  "q",
  "query",
  "filter",
  "search",
]);

export function resolveStoreAction(session, route, label = null) {
  const safe = sanitizeOrithosRoute(route);
  if (!safe || !session?.store) return null;
  let parsed;
  try {
    parsed = new URL(safe, "https://action-check.orithos.com.au");
  } catch {
    return null;
  }
  const pathname = parsed.pathname.length > 1 ? parsed.pathname.replace(/\/+$/, "") : parsed.pathname;
  if (!ALLOWED_PATHS.has(pathname) && !ALLOWED_PATTERNS.some((pattern) => pattern.test(pathname))) return null;

  const params = new URLSearchParams();
  for (const [key, value] of parsed.searchParams.entries()) {
    if (!ALLOWED_PARAMS.has(key) || value.length > 120 || /[\u0000-\u001f\u007f]/.test(value)) continue;
    params.append(key, value);
  }
  const query = params.toString();
  const hash = parsed.hash && /^#[A-Za-z0-9_-]{1,64}$/.test(parsed.hash) ? parsed.hash : "";
  let origin;
  try {
    origin = storeOrigin(session.store);
  } catch {
    return null;
  }
  return {
    id: "open_orithos",
    routeId: pathname,
    path: `${pathname}${query ? `?${query}` : ""}${hash}`,
    url: `${origin}${pathname}${query ? `?${query}` : ""}${hash}`,
    label: typeof label === "string" && label.trim() ? label.trim().slice(0, 120) : null,
  };
}
