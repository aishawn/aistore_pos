import assert from "node:assert/strict";
import test from "node:test";
import { parseStocktakeDraft, stocktakeDraftKey } from "./stocktake-draft.ts";
import { getSidebarNavigation } from "./sidebar-navigation.ts";
test("stocktake drafts are isolated by tenant, employee, host and location", () => {
  const key = stocktakeDraftKey("demo.localhost", 1, "23", "45");
  assert.notEqual(key, stocktakeDraftKey("other.localhost", 1, "23", "45"));
  assert.notEqual(key, stocktakeDraftKey("demo.localhost", 2, "23", "45"));
  assert.notEqual(key, stocktakeDraftKey("demo.localhost", 1, "24", "45"));
  assert.notEqual(key, stocktakeDraftKey("demo.localhost", 1, "23", "46"));
});

test("draft restore preserves uncertain results and rejects malformed/duplicate/oversized drafts", () => {
  const draft = { version: 1, updatedAt: new Date().toISOString(), uncertain: true, lines: [{ id: 1, expectedQty: 5, countedQty: "3" }] };
  assert.deepEqual(parseStocktakeDraft(JSON.stringify(draft)), draft);
  assert.equal(parseStocktakeDraft("broken"), null);
  assert.equal(parseStocktakeDraft(JSON.stringify({ ...draft, version: 2 })), null);
  assert.equal(parseStocktakeDraft(JSON.stringify({ ...draft, lines: [draft.lines[0], draft.lines[0]] })), null);
  assert.equal(parseStocktakeDraft(JSON.stringify({ ...draft, lines: Array.from({ length: 41 }, (_, i) => ({ ...draft.lines[0], id: i + 1 })) })), null);
});

test("Stock exposes its current workspaces and Purchasing is visible with any one of its permissions", () => {
  const admin = getSidebarNavigation({ isAdmin: true });
  const group = admin.find((entry) => entry.label === "Stock");
  assert.ok(group && "items" in group);
  assert.deepEqual(group.items.map((item) => item.label), ["Products", "Purchasing", "Replenishment", "Price suggestions"]);
  const priceSuggestions = group.items.find((item) => item.label === "Price suggestions");
  assert.ok(priceSuggestions && "href" in priceSuggestions);
  assert.equal(priceSuggestions.href, "/stock/price-suggestions");
  assert.equal(
    group.items.some((item) => "href" in item && item.href === "/stock/competitor-prices"),
    false,
  );
  assert.equal(
    group.items.some((item) => "href" in item && item.href === "/stock/pricing-suggestions"),
    false,
  );
  for (const permission of ["stock.purchases", "stock.replenishment", "stock.invoices"]) {
    const navigation = getSidebarNavigation({ hasPermission: (key) => key === permission });
    const stock = navigation.find((entry) => entry.label === "Stock");
    assert.ok(stock && "items" in stock);
    const expected = permission === "stock.replenishment" ? ["Replenishment", "Price suggestions"] : ["Purchasing"];
    assert.deepEqual(stock.items.map((item) => item.label), expected);
  }
  assert.equal(getSidebarNavigation({ hasPermission: () => false }).some((entry) => entry.label === "Stock"), false);
});

test("Customers sidebar includes Pricelists after Gift Cards", () => {
  const admin = getSidebarNavigation({ isAdmin: true });
  const group = admin.find((entry) => entry.label === "Customers");
  assert.ok(group && "items" in group);
  assert.deepEqual(
    group.items.map((item) => ("href" in item ? { label: item.label, href: item.href } : item.label)),
    [
      { label: "Customers", href: "/customers" },
      { label: "Balances", href: "/customers/balances" },
      { label: "Gift Cards", href: "/giftcards" },
      { label: "Pricelists", href: "/pricelists" },
    ],
  );
  const pricelistsOnly = getSidebarNavigation({ hasPermission: (key) => key === "customers.pricelists" });
  const customers = pricelistsOnly.find((entry) => entry.label === "Customers");
  assert.ok(customers && "items" in customers);
  assert.deepEqual(customers.items.map((item) => item.label), ["Pricelists"]);
});
