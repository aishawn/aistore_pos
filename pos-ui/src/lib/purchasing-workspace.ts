export const PURCHASING_VIEWS = [
  { key: "orders", label: "Purchase Orders", permission: "stock.purchases" },
  { key: "expiry-review", label: "Expiry review", permission: "stock.purchases" },
  { key: "invoices", label: "Invoice scans", permission: "stock.invoices" },
  { key: "suppliers", label: "Suppliers", permission: "stock.suppliers" },
] as const;

/**
 * Old Purchasing tabs and assistant links pointed at the embedded replenishment
 * view. Send those bookmarks to the single replenishment workspace while
 * keeping product/review filters that the native page understands.
 */
export function legacyReplenishmentDestination(params: URLSearchParams): string | null {
  if (params.get("tab") !== "replenishment") return null;
  const next = new URLSearchParams(params);
  next.delete("tab");
  next.delete("view");
  const query = next.toString();
  return `/stock/replenishment${query ? `?${query}` : ""}`;
}
