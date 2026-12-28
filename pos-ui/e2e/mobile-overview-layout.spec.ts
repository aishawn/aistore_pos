import { expect, test, type Page } from "@playwright/test";

/**
 * Phone overview regression guards.
 *
 * The brand, outlet control and avatar used to share one grid row. At phone
 * width the auto-sized toolbar track squeezed the brand box below its painted
 * wordmark, so "Orithos" overlapped the location pin and label. The loading
 * radial also rendered with desktop geometry until effects ran, and the right
 * rail shrank to its skeleton content. These checks pin the final header,
 * the loading geometry and the absence of a shift when location data arrives.
 */

test.use({ viewport: { width: 393, height: 864 }, isMobile: true, hasTouch: true });

const PULSE_CACHE_KEY = "orithos-dashboard-pulse-native-v3";

const seededPulse = {
  company: "Cellarbrations at St Kilda Road",
  currency: "AUD",
  timezone: "Australia/Melbourne",
  revenue: 120.5,
  transactions: 4,
  yesterdaySales: 6327.67,
  yesterdaySalesAvailable: true,
  yesterdayGrossMargin: 0.2244,
  grossMarginCoverage: 1,
  grossMarginStatus: "complete",
  inventoryAvailable: true,
  inventoryStatus: "complete",
  inventoryCaseLevel: 3023,
  inventoryItemLevel: 15744,
  lowStockCount: 12,
  newCustomers: 3,
  shopfrontReportsMode: "orithos",
};

const overviewFixture = {
  source: "orithos_ledger",
  from: "2026-12-20",
  to: "2026-12-26",
  revenue: 120.5,
  cost: 80,
  tax: 10.95,
  discount: 0,
  grossProfit: 40.5,
  profitMargin: 0.336,
  averageSale: 30.13,
  costAvailable: true,
  taxAvailable: true,
  transactions: 4,
  dailyTrend: [],
  topProducts: [],
  inventoryAvailable: true,
  inventoryUnits: 18767,
  inventoryCaseLevel: 3023,
  inventoryItemLevel: 15744,
  inventoryStatus: "complete",
  negativeStockProducts: 0,
};

type Box = { x: number; y: number; width: number; height: number };

function overlaps(a: Box, b: Box) {
  return a.x < b.x + b.width && b.x < a.x + a.width
    && a.y < b.y + b.height && b.y < a.y + a.height;
}

async function box(page: Page, selector: string): Promise<Box> {
  const locator = page.locator(selector).first();
  await expect(locator).toBeVisible();
  const bounds = await locator.boundingBox();
  expect(bounds, `${selector} should have a bounding box`).not.toBeNull();
  return bounds!;
}

async function useOverviewPreview(
  page: Page,
  options: { seedPulse?: boolean; outletsGate?: Promise<void>; overviewGate?: Promise<void> } = {},
) {
  const { seedPulse = true, outletsGate, overviewGate } = options;
  await page.addInitScript(({ pulseKey, seed, pulse }) => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "e2e-mobile-overview",
      name: "E2E Mobile Overview",
      username: "e2e-mobile",
      isAdmin: true,
      roleCode: "ADMIN",
      vendorId: 55,
      outletId: 1,
      permissions: [],
    }));
    if (seed) {
      localStorage.setItem(pulseKey, JSON.stringify({
        scope: `${window.location.hostname}:55:1`,
        at: Date.now(),
        data: pulse,
      }));
    }
  }, { pulseKey: PULSE_CACHE_KEY, seed: seedPulse, pulse: seededPulse });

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
    const path = new URL(route.request().url()).pathname;
    const reply = (data: unknown) => route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({ code: 0, message: "ok", data }),
    });
    if (path === "/api/outlets") {
      await outletsGate;
      return reply([{ id: 1, name: "Cellarbrations at St Kilda Road" }]);
    }
    if (path === "/api/registers") return reply([]);
    if (path === "/api/reports/native-overview") {
      await overviewGate;
      return reply(overviewFixture);
    }
    if (path === "/api/ai/config/client") return reply({ enabled: false, assistantAvailable: false });
    if (path === "/api/sell/parked") return reply([]);
    if (path === "/api/ai/manager/daily-brief" || path === "/api/ai/retail/shadow") return reply(null);
    if (path === "/api/auth/refresh") {
      return route.fulfill({ status: 401, json: { code: 40100, message: "No test session" } });
    }
    return route.abort("failed");
  });
}

for (const variant of [
  { path: "/dashboard", label: "radial" },
  { path: "/dashboard/workspace", label: "workspace" },
]) {
  test(`phone ${variant.label} header keeps brand, store context and title separate`, async ({ page }) => {
    await useOverviewPreview(page);
    await page.goto(variant.path);

    const brand = await box(page, ".ov-brand .oh-brand-mark");
    const location = await box(page, "#location-header");
    const title = await box(page, ".ov-header-title");
    const viewport = page.viewportSize()!;

    expect(overlaps(brand, location), "brand must not paint over the location control").toBe(false);
    expect(location.y, "location gets its own row below the brand").toBeGreaterThanOrEqual(brand.y + brand.height);
    expect(location.x, "location aligns with the page gutter").toBeCloseTo(brand.x, 0);
    expect(location.width, "location control spans the content width").toBeGreaterThan(viewport.width - 48);
    expect(location.x + location.width).toBeLessThanOrEqual(viewport.width);
    expect(title.y, "headline follows the store context row").toBeGreaterThanOrEqual(location.y + location.height);
    expect(overlaps(title, location)).toBe(false);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(viewport.width);
    await expect(page.getByText("Cellarbrations at St Kilda Road", { exact: true })).toBeVisible();
  });
}

test("phone radial keeps its geometry while loading and reserves the location row", async ({ page }) => {
  let releaseOutlets!: () => void;
  let releaseOverview!: () => void;
  const outletsGate = new Promise<void>((resolve) => { releaseOutlets = resolve; });
  const overviewGate = new Promise<void>((resolve) => { releaseOverview = resolve; });
  await useOverviewPreview(page, { seedPulse: false, outletsGate, overviewGate });

  await page.goto("/dashboard");
  await expect(page.locator(".ov-pulse-loading")).toBeVisible();
  await expect(page.locator(".ov-ring-node")).toHaveCount(5);
  const locationButton = page.locator("#location-header");
  await expect(locationButton).toBeVisible();
  await expect(locationButton).toHaveText("Location");

  const measure = () => page.evaluate(() => {
    const rect = (selector: string) => {
      const node = document.querySelector(selector);
      if (!node) return null;
      const bounds = node.getBoundingClientRect();
      return { x: bounds.x, y: bounds.y, width: bounds.width, height: bounds.height, bottom: bounds.bottom, right: bounds.right };
    };
    return {
      title: rect(".ov-header-title"),
      tagline: rect(".ov-tagline"),
      center: rect(".ov-ring-center"),
      ring: rect(".ov-ring"),
      rail: rect(".ov-radial-side"),
      main: rect(".ov-radial-main"),
      locationRow: rect(".ov-location-control"),
      locationButton: rect("#location-header"),
    };
  });

  const before = await measure();
  expect(before.rail).not.toBeNull();
  expect(before.main).not.toBeNull();
  expect(before.rail!.width, "loading rail fills the available column").toBeCloseTo(before.main!.width, 0);
  expect(before.rail!.x).toBeCloseTo(before.main!.x, 0);
  expect(before.locationRow!.height, "location row is reserved before the label resolves").toBeGreaterThanOrEqual(44);
  expect(before.center!.y, "the mobile orb must start below the hero copy").toBeGreaterThan(before.tagline!.bottom);
  expect(before.center!.y).toBeGreaterThanOrEqual(before.ring!.y);
  expect(before.center!.bottom).toBeLessThanOrEqual(before.ring!.bottom);
  expect(before.center!.x).toBeGreaterThanOrEqual(before.ring!.x);
  expect(before.center!.right).toBeLessThanOrEqual(before.ring!.right);

  releaseOutlets();
  await expect(page.locator("#location-header")).toBeVisible();
  const afterLocation = await measure();
  expect(afterLocation.title!.y, "resolving the location must not push the headline down").toBeCloseTo(before.title!.y, 0);
  expect(afterLocation.ring!.y, "resolving the location must not push the radial down").toBeCloseTo(before.ring!.y, 0);
  expect(afterLocation.center!.y).toBeCloseTo(before.center!.y, 0);

  releaseOverview();
  await expect(page.locator(".ov-pulse-loading")).toHaveCount(0);
});

const emptyCompetitorOverview = {
  generatedAt: new Date().toISOString(),
  vendorId: 55,
  outletId: 87,
  timezone: "Australia/Melbourne",
  windowDays: 30,
  topN: 40,
  summary: {
    products: 0,
    productsWithQuotes: 0,
    quotes: 0,
    verifiedQuotes: 0,
    pendingQuotes: 0,
    sourcesReporting: 0,
    pendingReview: 0,
    dmBelowCost: 0,
    lastObservedAt: null,
  },
  sources: [],
  runs: [],
  items: [],
  asOfEpochSeconds: Math.floor(Date.now() / 1000),
};

for (const width of [393, 320]) {
  test(`phone competitor-price filters do not overlap at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 864 });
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
      const path = new URL(route.request().url()).pathname;
      if (path === "/api/competition-prices/overview") {
        return route.fulfill({
          status: 200,
          contentType: "application/json",
          body: JSON.stringify({ code: 0, message: "ok", data: emptyCompetitorOverview }),
        });
      }
      return route.abort("failed");
    });

    await page.goto("/stock/competitor-prices");
    const input = page.locator('input[placeholder="Search product"]');
    await expect(input).toBeVisible();
    const controls = await input.evaluate((element) => {
      const bounds = (node: Element) => {
        const rect = node.getBoundingClientRect();
        return { x: rect.x, y: rect.y, width: rect.width, height: rect.height, right: rect.right, bottom: rect.bottom };
      };
      const wrapper = element.closest("label")!.parentElement!;
      const selects = Array.from(wrapper.querySelectorAll("select")).map(bounds);
      const sortButtons = Array.from(
        wrapper.querySelectorAll('[role="group"][aria-label="Sort products"] button'),
      ).map(bounds);
      return {
        input: bounds(element),
        label: bounds(element.closest("label")!),
        selects,
        sortButtons,
        group: bounds(wrapper),
        scrollWidth: document.documentElement.scrollWidth,
        innerWidth,
      };
    });

    expect(controls.input.width, "search field gets usable phone width").toBeGreaterThan(150);
    expect(controls.input.width).toBeLessThanOrEqual(controls.label.width + 1);
    // UI-022: the sort dropdown was replaced by table-header sorting on
    // desktop and a compact button row on phones, so only the source select remains.
    expect(controls.selects, "only the source select is rendered").toHaveLength(1);
    const source = controls.selects[0];
    expect(source.width, "source select remains readable").toBeGreaterThan(100);
    expect(overlaps(controls.input, source), "search must not paint over the source select").toBe(false);
    expect(source.x + source.width).toBeLessThanOrEqual(controls.group.right + 1);
    expect(controls.input.bottom, "search leads the filter stack on phones").toBeLessThanOrEqual(source.y + 1);
    expect(controls.sortButtons, "phone sort row offers Sold 28d, Name and vs market").toHaveLength(3);
    for (const button of controls.sortButtons) {
      expect(button.height, "sort buttons keep a 44px touch target").toBeGreaterThanOrEqual(44);
      expect(button.width).toBeGreaterThanOrEqual(60);
      expect(overlaps(button, controls.input), "sort buttons must not paint over the search field").toBe(false);
      expect(overlaps(button, source), "sort buttons must not paint over the source select").toBe(false);
      expect(button.x + button.width).toBeLessThanOrEqual(controls.innerWidth);
    }
    expect(controls.scrollWidth).toBeLessThanOrEqual(controls.innerWidth);
  });
}
