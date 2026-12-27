import assert from "node:assert/strict";
import { test } from "node:test";
import { getSidebarNavigation } from "./sidebar-navigation.ts";
import { isAiOnlyPathAllowed } from "./workspace-route-policy.ts";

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

test("AI-only keeps read-only AI reports reachable from deep links and assistant CTAs", () => {
  for (const path of [
    "/ai",
    "/assistant",
    "/reports/ai",
    "/reports/ai/42",
    "/reports/ai/42?from=assistant",
    "/reports/ai/metrics",
    "/stock/replenishment",
    "/stock/price-suggestions/42",
  ]) {
    assert.equal(isAiOnlyPathAllowed(path), true, path);
  }
});

test("AI-only route policy still gates checkout and other POS workspaces", () => {
  for (const path of [
    "/",
    "/sell",
    "/dashboard",
    "/products",
    "/purchases",
    "/reports",
    "/reports/sales",
    "/reports/ai-extra",
    "/stock/replenishment-extra",
    "/settings/users",
    "/reports/ai/../products",
    "/settings/store-mode/../users",
    "//evil.example/reports/ai",
    "https://orithos.example/reports/ai",
  ]) {
    assert.equal(isAiOnlyPathAllowed(path), false, path);
  }
});

test("every AI-only sidebar destination stays within the route policy", () => {
  const hrefs = collectHrefs(
    getSidebarNavigation({ isAdmin: true, workspaceMode: "AI_ONLY", hasPermission: () => true }),
  );
  assert.ok(hrefs.length > 0);
  for (const href of hrefs) {
    assert.equal(isAiOnlyPathAllowed(href), true, href);
  }
});
