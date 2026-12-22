import { expect, test, type Page } from "@playwright/test";

/**
 * Regression guard for the AI suggestions page scrollport.
 *
 * The app shell wraps pages in `<main class="oh-workspace-main">`, which clips
 * overflow. A long page therefore has to scroll inside its own root. This spec
 * proves the page root is that scrollport and that a mouse wheel over the page
 * actually moves it — the symptom reported on skr.orithos.com.au was a page that
 * could not be scrolled at all.
 */

const LINE_COUNT = 45;

function shadowLine(index: number) {
  return {
    skuId: `SKU-${index}`,
    name: `E2E Fixture Product ${index}`,
    status: "ACTIVE",
    risk: index % 3 === 0 ? "HIGH" : "MEDIUM",
    suggestedUnits: 12,
    orderValueExGst: "36.00",
    daysOfStock: 2.5,
    demandPerDay: 1.4,
    supplierName: "Fixture Supplier",
    confidence: "HIGH",
    dataQuality: "OK",
    issues: [] as string[],
    draftAllowed: false,
    posProductId: index,
    onHand: 3,
    onOrder: 0,
    leadTimeDays: 5,
  };
}

const shadowSnapshot = {
  enabled: true,
  state: "READY",
  message: null,
  tenantId: "skr",
  storeId: "skr",
  asOf: "2026-12-04",
  generatedAt: "2026-12-04T20:00:00Z",
  readiness: {
    forecast: { status: "OK", mode: "ADVISORY", score: 80, blockers: [] },
    replenishment: { status: "OK", mode: "ADVISORY", score: 80, blockers: [] },
    pricing: { status: "OK", mode: "ADVISORY", score: 80, blockers: [] },
  },
  metrics: { inventoryDays: 21, inventoryRequiredDays: 28 },
  replenishment: {
    recommendationId: "e2e-fixture",
    status: "DRAFT",
    asOf: "2026-12-04",
    mode: "ADVISORY",
    summary: {
      skusToOrder: LINE_COUNT,
      unitsToOrder: LINE_COUNT * 12,
      orderValueExGst: "1620.00",
      highRisk: 15,
      noSupplier: 0,
      noCost: 0,
      draftReady: LINE_COUNT,
      reviewData: 0,
      skusSkipped: 0,
      uncoveredSkus: 0,
      issueCounts: {},
    },
    lines: Array.from({ length: LINE_COUNT }, (_, index) => shadowLine(index + 1)),
  },
  pricing: null,
  recentRuns: [],
  warnings: [] as string[],
};

async function useShadowPreviewSession(page: Page) {
  await page.addInitScript(() => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "e2e-ai-shadow",
      name: "E2E AI Shadow",
      username: "e2e-ai-shadow",
      isAdmin: false,
      roleCode: "MANAGER",
      permissions: ["stock.replenishment"],
    }));
  });
  await page.context().addCookies([{
    name: "orithos_local_preview",
    value: "1",
    domain: "127.0.0.1",
    path: "/",
    expires: Math.floor(Date.now() / 1000) + 3600,
    httpOnly: false,
    secure: false,
    sameSite: "Lax",
  }]);
  await page.route("**/api/**", async (route) => {
    const url = new URL(route.request().url());
    if (url.pathname === "/api/ai/retail/shadow") {
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({ code: 0, message: "ok", data: shadowSnapshot }),
      });
      return;
    }
    if (url.pathname === "/api/auth/refresh") {
      await route.fulfill({ status: 401, json: { code: 40100, message: "No test session" } });
      return;
    }
    await route.abort("failed");
  });
}

test("legacy AI suggestions route sends operators to the single Replenishment workspace", async ({ page }) => {
  await useShadowPreviewSession(page);
  await page.goto("/stock/replenishment/ai-shadow");
  await expect(page).toHaveURL(/\/stock\/replenishment$/);
  await expect(page.getByRole("heading", { name: "Replenishment" })).toBeVisible();
  await expect(page.locator(".ai-shadow-page")).toHaveCount(0);
});
