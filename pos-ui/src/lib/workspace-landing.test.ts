import assert from "node:assert/strict";
import { test } from "node:test";
import { storeLandingPath } from "./tenant-host.ts";
import { getSidebarNavigation } from "./sidebar-navigation.ts";

test("AI-only users land on the AI workspace instead of the POS dashboard", () => {
  assert.equal(storeLandingPath(null, { isAdmin: true, roleCode: "ADMIN", workspaceMode: "AI_ONLY" }), "/ai");
  assert.equal(storeLandingPath(null, { isAdmin: false, roleCode: "CLERK", workspaceMode: "AI_ONLY" }), "/ai");
});

test("POS stores keep their existing landing rules", () => {
  assert.equal(storeLandingPath(null, { isAdmin: true, roleCode: "ADMIN", workspaceMode: "POS_ENABLED" }), "/dashboard");
  assert.equal(storeLandingPath(null, { isAdmin: false, roleCode: "CLERK", workspaceMode: "POS_ENABLED" }), "/sell");
  assert.equal(storeLandingPath("/stock/replenishment", { isAdmin: true, workspaceMode: "AI_ONLY" }), "/stock/replenishment");
});

test("AI-only navigation exposes only AI, connection and account destinations", () => {
  const nav = getSidebarNavigation({ isAdmin: true, workspaceMode: "AI_ONLY", hasPermission: () => true });
  const hrefs: string[] = [];
  for (const entry of nav) {
    if ("items" in entry) {
      for (const item of entry.items) {
        if ("items" in item) hrefs.push(...item.items.map((child) => child.href));
        else hrefs.push(item.href);
      }
    } else {
      hrefs.push(entry.href);
    }
  }
  assert.ok(hrefs.includes("/ai"));
  assert.ok(hrefs.includes("/connections"));
  for (const posPath of ["/", "/sell", "/products", "/purchases", "/close", "/manage-cash", "/orders"]) {
    assert.ok(!hrefs.includes(posPath), `AI-only navigation must not expose ${posPath}`);
  }
});

test("POS navigation is unchanged when no workspace mode is supplied", () => {
  const nav = getSidebarNavigation({ isAdmin: true, hasPermission: () => true });
  assert.ok(nav.some((entry) => entry.label === "Sell" || entry.label === "Stock"));
});
