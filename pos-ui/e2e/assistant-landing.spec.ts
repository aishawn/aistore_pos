import { expect, test, type Page } from "@playwright/test";

/**
 * Regression guard for the assistant landing composition.
 *
 * The landing used to render the whole daily brief band above the hero: it pushed the quick
 * actions into the composer and duplicated "Refresh brief" on every visit. The brief is now a
 * compact chip in the page header that opens the category list in a dialog, so this spec pins:
 * the chip and its dialog, the sidebar's full-width brand row, workflows open by default, and
 * the conversation taking over the page once it starts.
 */

test.use({ viewport: { width: 1440, height: 900 } });

const brief = {
  id: 4821,
  businessDate: "2026-12-09",
  timezone: "Australia/Melbourne",
  dataAsOf: "2026-12-08T17:59:00Z",
  dataQuality: {
    status: "PARTIAL",
    expectedProducts: 3023,
    capturedProducts: 3023,
    productCoverage: 1,
    observedDays: 30,
    gapDays: 0,
    invalidSnapshots: 0,
  },
  revision: 3,
  modelStatus: "READY",
  summaryEn: "30 items to review across 7 categories.",
  summaryZh: "30 项待核对，分为 7 类。",
  createdAt: "2026-12-08T18:01:00Z",
  cards: [
    ["INVENTORY_DATA_QUALITY", 1, "Inventory data quality", "Inventory coverage or freshness is below the verified threshold.", null, "/stock/sync-health"],
    ["RECENT_SALES_NO_STOCK", 8, "Sales with no stock", "Sold in the last 7 days with no stock on hand.", "Abbott's Rustic White Bread 700g", "/stock/replenishment"],
    ["SUPPLIER_DATA_MISSING", 8, "Supplier details", "Products sell without a supplier on the record.", "A PLUS PLASTIC FLY SWAT 1EA", "/products"],
    ["COST_DATA_MISSING", 8, "Cost data", "Products have no landed cost on the record.", "BEN & JERRYS VANILLA 100ML", "/products"],
    ["STORE_GROSS_PROFIT", 1, "Gross profit", "Yesterday's gross profit is below the prior-week average.", null, "/reports/dashboard"],
    ["STORE_REVENUE_TREND", 1, "Takings", "Yesterday's takings are well below the prior-week average.", null, "/reports/dashboard"],
    ["COST_ABOVE_PRICE", 3, "Cost above pricing basis", "Cost is above the shelf price before GST.", "CUPASOUP CRT CRMY CHK/CRN 2SRV", "/stock/price-suggestions"],
  ].flatMap(([type, count, title, summary, productName, href], typeIndex) =>
    Array.from({ length: count as number }, (_, index) => ({
      id: `${type}-${index}`,
      type,
      priority: typeIndex + 1,
      titleEn: title,
      titleZh: title,
      summaryEn: summary,
      summaryZh: summary,
      productId: productName ? 1000 + typeIndex * 10 + index : null,
      productName: productName && index === 0 ? productName : productName ? `${title} product ${index + 1}` : null,
      evidence: {},
      detailsHref: href,
      actionEn: "Open review",
      actionZh: "打开核对",
      requiresReview: true,
    })),
  ),
};

async function useAssistantPreviewSession(page: Page) {
  await page.addInitScript(() => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "e2e-assistant",
      name: "E2E Assistant",
      username: "e2e-assistant",
      isAdmin: false,
      roleCode: "MANAGER",
      vendorId: 55,
      outletId: 1,
      permissions: ["ai.manager.brief.read", "ai.assistant", "stock.replenishment"],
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
    if (url.pathname === "/api/ai/manager/daily-brief" || url.pathname === "/api/ai/manager/daily-brief/refresh") {
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({ code: 0, message: "ok", data: brief }),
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

test("the daily brief is one compact chip, not a band above the hero", async ({ page }) => {
  await useAssistantPreviewSession(page);
  await page.goto("/assistant");

  const chip = page.getByRole("button", { name: /^Daily store brief\./ });
  await expect(chip).toBeVisible();
  await expect(chip).toContainText("Daily store brief");
  await expect(chip).toContainText("30 items to review · 7 categories");

  // The category list only exists inside the dialog.
  await expect(page.getByRole("heading", { name: "Daily store brief" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Refresh brief" })).toHaveCount(0);

  // The hero and all four quick actions stay above the composer.
  const hero = await page.getByRole("heading", { name: /Hello, I’m Orithos AI/ }).boundingBox();
  const composer = await page.locator("[data-assistant-composer]").boundingBox();
  expect(hero, "assistant hero must be laid out").not.toBeNull();
  expect(composer, "assistant composer must be laid out").not.toBeNull();
  expect(hero!.y + hero!.height).toBeLessThan(composer!.y);

  const lastCard = await page.getByRole("button", { name: /Find opportunities/ }).boundingBox();
  expect(lastCard!.y + lastCard!.height).toBeLessThan(composer!.y);
});

test("the chip opens the brief details and returns focus when closed", async ({ page }) => {
  await useAssistantPreviewSession(page);
  await page.goto("/assistant");

  const chip = page.getByRole("button", { name: /^Daily store brief\./ });
  await chip.click();

  const dialog = page.getByRole("dialog", { name: "Daily store brief" });
  await expect(dialog).toBeVisible();
  await expect(dialog.getByRole("heading", { name: /Daily store brief/ })).toBeVisible();
  await expect(dialog.getByRole("button", { name: "Refresh brief" })).toBeVisible();

  const category = dialog.getByRole("button", { name: /Supplier details/ });
  await expect(category).toContainText("8 products need review");
  await category.click();
  await expect(page.getByRole("dialog", { name: "Supplier details" })).toBeVisible();
  await page.keyboard.press("Escape");

  await page.keyboard.press("Escape");
  await expect(dialog).toBeHidden();
  await expect(chip).toBeFocused();
});

test("the sidebar brand row spans the full sidebar and workflows start expanded", async ({ page }) => {
  await useAssistantPreviewSession(page);
  await page.goto("/assistant");

  const sidebar = page.locator(".ai-assistant-shell aside").first();
  const logo = sidebar.getByRole("link", { name: "Open Dashboard" });
  const sidebarBox = await sidebar.boundingBox();
  const logoBox = await logo.boundingBox();
  expect(sidebarBox, "sidebar must be visible on desktop").not.toBeNull();
  expect(logoBox, "brand link must be laid out").not.toBeNull();
  // The hover surface is the whole row: no 16px/12px inset from the sidebar padding.
  expect(Math.abs(logoBox!.x - sidebarBox!.x)).toBeLessThanOrEqual(1.5);
  expect(Math.abs(logoBox!.width - sidebarBox!.width)).toBeLessThanOrEqual(1.5);

  const toggle = page.getByRole("button", { name: /Suggested workflows/ });
  await expect(toggle).toHaveAttribute("aria-expanded", "true");
  await expect(page.getByRole("button", { name: "Low stock analysis" })).toBeVisible();
});

test("quick actions give way to the conversation once it starts", async ({ page }) => {
  await useAssistantPreviewSession(page);
  await page.goto("/assistant");

  await expect(page.getByRole("button", { name: /Check stock levels/ })).toBeVisible();
  await page.getByRole("button", { name: /Analyse sales/ }).click();

  await expect(page.getByRole("button", { name: /Check stock levels/ })).toBeHidden();
  await expect(page.getByRole("heading", { name: /Hello, I’m Orithos AI/ })).toBeHidden();
});
