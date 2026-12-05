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

test("AI suggestions page scrolls inside the workspace shell", async ({ page }) => {
  await useShadowPreviewSession(page);
  await page.goto("/stock/replenishment/ai-shadow");

  await expect(page.getByRole("heading", { name: /AI suggestions/i })).toBeVisible();

  const scrollport = page.locator(".ai-shadow-page");
  await expect(scrollport).toBeVisible();

  const before = await scrollport.evaluate((element) => ({
    overflowY: getComputedStyle(element).overflowY,
    scrollTop: element.scrollTop,
    scrollHeight: element.scrollHeight,
    clientHeight: element.clientHeight,
  }));

  // The page root, not the clipping shell, must be the scroll container.
  expect(before.overflowY).toBe("auto");
  expect(before.scrollHeight).toBeGreaterThan(before.clientHeight);
  expect(before.scrollTop).toBe(0);

  // A wheel over the page body has to move it; before the fix the clipped
  // shell swallowed the gesture and the page stayed at scrollTop 0 forever.
  await page.mouse.move(420, 160);
  await page.mouse.wheel(0, 900);

  await expect
    .poll(() => scrollport.evaluate((element) => element.scrollTop), { timeout: 5_000 })
    .toBeGreaterThan(0);

  // Keyboard scrolling reaches the same scrollport.
  await scrollport.evaluate((element) => element.focus?.());
  await page.keyboard.press("PageDown");
  await expect
    .poll(() => scrollport.evaluate((element) => element.scrollTop), { timeout: 5_000 })
    .toBeGreaterThan(before.scrollTop);
});
