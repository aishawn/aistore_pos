import { expect, test, type Page } from "@playwright/test";

/**
 * Regression guard for the dashboard rail composition.
 *
 * The radial dashboard stacks Store pulse and Quick insights in the right rail. When AI
 * replenishment was a third card the rail overflowed the viewport and the card sat under
 * the AI composer. It is now one Quick insights row that opens a read-only dialog, so this
 * spec pins both halves: the rail fits above the composer, and the dialog opens/closes with
 * focus restored to the row.
 */

test.use({ viewport: { width: 1353, height: 960 } });

const PULSE_CACHE_KEY = "orithos-dashboard-pulse-native-v3";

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
    recommendationId: "e2e-dashboard-fixture",
    status: "DRAFT",
    asOf: "2026-12-04",
    mode: "ADVISORY",
    summary: {
      skusToOrder: 3,
      unitsToOrder: 36,
      orderValueExGst: "1620.00",
      highRisk: 1,
      noSupplier: 0,
      noCost: 0,
      draftReady: 3,
      reviewData: 0,
      skusSkipped: 0,
      uncoveredSkus: 0,
      issueCounts: {},
    },
    lines: Array.from({ length: 3 }, (_, index) => ({
      skuId: `SKU-${index + 1}`,
      name: `E2E Fixture Product ${index + 1}`,
      status: "ACTIVE",
      risk: index === 0 ? "HIGH" : "MEDIUM",
      suggestedUnits: 12,
      orderValueExGst: "540.00",
      daysOfStock: 2.5,
      demandPerDay: 1.4,
      supplierName: "Fixture Supplier",
      confidence: "HIGH",
      dataQuality: "OK",
      issues: [] as string[],
      draftAllowed: false,
      posProductId: index + 1,
      onHand: 3,
      onOrder: 0,
      leadTimeDays: 5,
    })),
  },
  pricing: null,
  recentRuns: [],
  warnings: [] as string[],
};

async function useDashboardPreviewSession(page: Page) {
  await page.addInitScript(({ pulseKey }) => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "e2e-dashboard",
      name: "E2E Dashboard",
      username: "e2e-dashboard",
      isAdmin: false,
      roleCode: "MANAGER",
      vendorId: 55,
      outletId: 1,
      permissions: ["stock.replenishment", "ai.manager.brief.read", "ai.assistant"],
    }));
    // Seed the dashboard pulse cache so the layout renders without the reports API;
    // the scope key mirrors pulseScope(hostname, vendorId, outletId) in useOverview.
    localStorage.setItem(pulseKey, JSON.stringify({
      scope: `${window.location.hostname}:55:1`,
      at: Date.now(),
      data: {
        company: "Cellarbrations at St Kilda Road",
        currency: "AUD",
        timezone: "Australia/Melbourne",
        revenue: 6327.67,
        transactions: 189,
        yesterdaySales: 6327.67,
        yesterdaySalesAvailable: true,
        yesterdayGrossMargin: 0.2244,
        grossMarginCoverage: 1,
        grossMarginStatus: "complete",
        lowStockCount: 12,
        newCustomers: 3,
        inventoryUnits: 3023,
        inventoryAvailable: true,
        inventoryStatus: "complete",
        shopfrontReportsMode: "orithos",
      },
    }));
  }, { pulseKey: PULSE_CACHE_KEY });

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

test("AI replenishment is a Quick insights row above the composer", async ({ page }) => {
  await useDashboardPreviewSession(page);
  await page.goto("/dashboard");

  await expect(page.getByRole("heading", { name: "Quick insights" })).toBeVisible();

  // No separate rail card any more.
  await expect(page.locator(".ov-shadow-panel")).toHaveCount(0);

  const row = page.getByRole("button", { name: /AI replenishment/i });
  await expect(row).toBeVisible();
  await expect(row).toContainText("Shadow");
  await expect(row).toContainText("3 SKUs · 36 units · $1,620.00 ex GST · As of 04 Dec");

  // The insight panel has to end above the composer, not under it.
  const panel = await page.locator(".ov-insights-panel").boundingBox();
  const composer = await page.locator(".ov-ai-bar").boundingBox();
  expect(panel, "Quick insights panel must be laid out").not.toBeNull();
  expect(composer, "AI composer must be laid out").not.toBeNull();
  expect(panel!.y + panel!.height, "Quick insights must sit above the AI composer")
    .toBeLessThanOrEqual(composer!.y);
  expect(panel!.y + panel!.height, "Quick insights must fit the viewport")
    .toBeLessThanOrEqual(960);
});

test("the row opens a read-only dialog and returns focus on close", async ({ page }) => {
  await useDashboardPreviewSession(page);
  await page.goto("/dashboard");

  const row = page.getByRole("button", { name: /AI replenishment/i });
  await expect(row).toBeVisible();
  await row.click();

  const dialog = page.getByRole("dialog", { name: /AI replenishment/i });
  await expect(dialog).toBeVisible();
  await expect(dialog).toContainText("SKUs to order");
  await expect(dialog).toContainText("Shadow mode · no purchase orders or price changes.");
  await expect(dialog.getByRole("link", { name: /View all suggestions/i }))
    .toHaveAttribute("href", "/stock/replenishment/ai-shadow");

  await page.keyboard.press("Escape");
  await expect(dialog).toBeHidden();
  await expect(row).toBeFocused();
});
