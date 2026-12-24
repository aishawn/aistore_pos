import assert from "node:assert/strict";
import test from "node:test";
import {
  PRODUCTS_INVENTORY_RETURN_KEY,
  clearProductsInventoryReturnState,
  readProductsInventoryReturnState,
  saveProductsInventoryReturnState,
} from "./products-inventory-return";

function memoryStorage() {
  const values = new Map<string, string>();
  return {
    getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => { values.set(key, value); },
    removeItem: (key: string) => { values.delete(key); },
  };
}

test("Products -> Inventory return state round-trips all filters and scroll position", () => {
  const storage = memoryStorage();
  const now = 1_800_000_000_000;
  saveProductsInventoryReturnState({
    query: "beer",
    categoryId: 42,
    statusFilters: ["ACTIVE", "NOT_SELLING"],
    catalogueView: "low-stock",
    scrollTop: 321,
  }, storage, now);

  assert.deepEqual(readProductsInventoryReturnState(storage, now + 1000), {
    query: "beer",
    categoryId: 42,
    statusFilters: ["ACTIVE", "NOT_SELLING"],
    catalogueView: "low-stock",
    scrollTop: 321,
    savedAt: now,
  });
});

test("expired or future-dated return state is ignored and can be cleared", () => {
  const storage = memoryStorage();
  const now = 1_800_000_000_000;
  saveProductsInventoryReturnState({ query: "", categoryId: null, statusFilters: [], catalogueView: "all", scrollTop: 0 }, storage, now);
  assert.equal(readProductsInventoryReturnState(storage, now + 31 * 60 * 1000), null);
  assert.ok(readProductsInventoryReturnState(storage, now + 60_000));
  clearProductsInventoryReturnState(storage);
  assert.equal(readProductsInventoryReturnState(storage, now), null);
});

test("malformed values do not break the catalogue and are sanitized", () => {
  const storage = memoryStorage();
  storage.setItem(PRODUCTS_INVENTORY_RETURN_KEY, "{not json");
  assert.equal(readProductsInventoryReturnState(storage, 1000), null);

  storage.setItem(PRODUCTS_INVENTORY_RETURN_KEY, JSON.stringify({
    savedAt: 1000,
    query: 123,
    categoryId: -9,
    statusFilters: ["ACTIVE", 4, "", null],
    catalogueView: null,
    scrollTop: -12,
  }));
  assert.deepEqual(readProductsInventoryReturnState(storage, 2000), {
    query: "",
    categoryId: null,
    statusFilters: ["ACTIVE"],
    catalogueView: "all",
    scrollTop: 0,
    savedAt: 1000,
  });
});

test("missing storage is harmless", () => {
  assert.doesNotThrow(() => saveProductsInventoryReturnState({ query: "x", categoryId: null, statusFilters: [], catalogueView: "all", scrollTop: 0 }, null, 1));
  assert.equal(readProductsInventoryReturnState(null, 1), null);
  assert.doesNotThrow(() => clearProductsInventoryReturnState(undefined));
});
