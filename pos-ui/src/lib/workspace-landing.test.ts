import assert from "node:assert/strict";
import { test } from "node:test";
import { storeLandingPath } from "./tenant-host.ts";
import { getSidebarNavigation } from "./sidebar-navigation.ts";

function collectHrefs(entries: unknown): string[] {
  if (!Array.isArray(entries)) return [];
  const hrefs: string[] = [];
  for (const entry of entries) {
    if (!entry || typeof entry !== "object") continue;
    if ("href" in entry && typeof entry.href === "string") hrefs.push(entry.href);
    if ("items" in entry) hrefs.push(...collectHrefs((entry as { items: unknown }).items));
  }
  return hrefs;
}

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
  const hrefs = collectHrefs(nav);
  assert.ok(hrefs.includes("/ai"));
  assert.ok(hrefs.includes("/connections"));
  assert.ok(hrefs.includes("/settings/store-mode"));
  for (const posPath of ["/", "/sell", "/products", "/purchases", "/close", "/manage-cash", "/orders"]) {
    assert.ok(!hrefs.includes(posPath), `AI-only navigation must not expose ${posPath}`);
  }
});

test("AI-only navigation keeps the POS switch entry and workspace page reachable", () => {
  const hrefsFor = (isAdmin: boolean) => collectHrefs(
    getSidebarNavigation({ isAdmin, workspaceMode: "AI_ONLY", hasPermission: () => true }),
  );

  const adminHrefs = hrefsFor(true);
  assert.ok(adminHrefs.includes("/settings/store-mode"));
  assert.ok(adminHrefs.includes("/activate-pos"));

  const staffHrefs = hrefsFor(false);
  assert.ok(staffHrefs.includes("/settings/store-mode"));
  assert.ok(!staffHrefs.includes("/activate-pos"));
});

test("POS navigation is unchanged when no workspace mode is supplied", () => {
  const nav = getSidebarNavigation({ isAdmin: true, hasPermission: () => true });
  assert.ok(nav.some((entry) => entry.label === "Sell" || entry.label === "Stock"));
});

test("POS navigation exposes the workspace status page under Store & checkout", () => {
  const nav = getSidebarNavigation({ isAdmin: true, workspaceMode: "POS_ENABLED", hasPermission: () => true });
  const hrefs = collectHrefs(nav);
  assert.ok(hrefs.includes("/settings/store-mode"));
});
