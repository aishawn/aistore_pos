/**
 * Session-scoped return state for the Products -> More -> Inventory round trip.
 * The inventory report is a separate route, so Products remounts without its
 * local search/category/status/view state. Keep only the user's working view,
 * not business data, for a short time and restore it when the catalogue mounts.
 */
export const PRODUCTS_INVENTORY_RETURN_KEY = "orithos.products.inventory-return.v1";
export const PRODUCTS_INVENTORY_RETURN_TTL_MS = 30 * 60 * 1000;

export type ProductsInventoryReturnState = {
  query: string;
  categoryId: number | null;
  statusFilters: string[];
  catalogueView: string;
  scrollTop: number;
  savedAt: number;
};

type ReturnStorage = Pick<Storage, "getItem" | "setItem" | "removeItem">;

export function saveProductsInventoryReturnState(
  state: Omit<ProductsInventoryReturnState, "savedAt">,
  storage: ReturnStorage | null | undefined,
  now = Date.now(),
): void {
  if (!storage) return;
  try {
    storage.setItem(
      PRODUCTS_INVENTORY_RETURN_KEY,
      JSON.stringify({ ...state, savedAt: now }),
    );
  } catch {
    // Storage can be unavailable in private browsing; navigation still works.
  }
}

export function readProductsInventoryReturnState(
  storage: Pick<Storage, "getItem"> | null | undefined,
  now = Date.now(),
): ProductsInventoryReturnState | null {
  if (!storage) return null;
  try {
    const raw = storage.getItem(PRODUCTS_INVENTORY_RETURN_KEY);
    if (!raw) return null;
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== "object") return null;
    const value = parsed as Record<string, unknown>;
    const savedAt = typeof value.savedAt === "number" ? value.savedAt : NaN;
    if (!Number.isFinite(savedAt) || savedAt > now + 60_000 || now - savedAt > PRODUCTS_INVENTORY_RETURN_TTL_MS) return null;
    const query = typeof value.query === "string" ? value.query : "";
    const categoryId = typeof value.categoryId === "number" && Number.isSafeInteger(value.categoryId) && value.categoryId > 0
      ? value.categoryId
      : null;
    const statusFilters = Array.isArray(value.statusFilters)
      ? value.statusFilters.filter((entry): entry is string => typeof entry === "string" && entry.trim().length > 0)
      : [];
    const catalogueView = typeof value.catalogueView === "string" ? value.catalogueView : "all";
    const scrollTop = typeof value.scrollTop === "number" && Number.isFinite(value.scrollTop) && value.scrollTop >= 0
      ? value.scrollTop
      : 0;
    return { query, categoryId, statusFilters, catalogueView, scrollTop, savedAt };
  } catch {
    return null;
  }
}

export function clearProductsInventoryReturnState(storage: Pick<Storage, "removeItem"> | null | undefined): void {
  if (!storage) return;
  try {
    storage.removeItem(PRODUCTS_INVENTORY_RETURN_KEY);
  } catch {
    // Nothing to clear when session storage is unavailable.
  }
}
