import { expect, test, type Page, type Route } from "@playwright/test";

/**
 * Recommendation workspace regression guard.
 *
 * Pins the merged page: a preset reaches real results in one tap, the URL carries
 * the profile (so Back undoes a filter instead of leaving the page), and an AI
 * chat CTA deep-link lands on the same result. The API is mocked; no store data
 * is read.
 */

test.use({ viewport: { width: 1440, height: 900 } });

const wineCards = [
  wineCard(101, "Red One", "Great Value", 18.5, 84),
  wineCard(102, "Red Two", "Best Match", 24.9, 92),
  wineCard(103, "Red Three", "Premium Choice", 34, 78),
];

function wineCard(productId: number, name: string, badge: string, sellPrice: number, matchPct: number) {
  return {
    productId,
    name,
    tier: badge.toLowerCase(),
    badge,
    listPrice: sellPrice,
    sellPrice,
    onPromotion: false,
    stockQuantity: 12,
    caseQuantity: 6,
    matchPct,
    drynessPct: 78,
    bodyPct: 82,
    foodPct: 0,
    businessFitPct: 60,
    confidencePct: 70,
    wineType: "red",
    varietal: "Shiraz",
    drynessLabel: "Dry",
    bodyLabel: "Full body",
    aromaTags: ["Cherry"],
    palateTags: ["Spice"],
    foodTags: ["Steak"],
    finishNote: null,
    pitch: "A generous red for a steak dinner.",
    whyUpgrade: null,
    inferred: false,
    promotionEndsAt: null,
    promotionEndDateStatus: "UNVERIFIED",
  };
}

function groceryCard(productId: number, name: string, badge: string, sellPrice: number, saleQuantity = 1) {
  return {
    productId,
    name,
    tier: "value",
    badge,
    category: "beer",
    listPrice: sellPrice,
    sellPrice,
    stockQuantity: 24,
    saleQuantity,
    caseQuantity: 6,
    matchPct: 100,
    reason: "Beer with positive available stock at A$" + sellPrice + " (AUD, GST-inclusive) within your budget.",
    promotionName: null,
    promotionEndsAt: null,
  };
}

async function mockSession(page: Page, options: { aiEnabled?: boolean; groceryStatus?: number; groceryCode?: number } = {}) {
  await page.addInitScript(() => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "e2e-recommend",
      name: "E2E Recommend",
      username: "e2e-recommend",
      isAdmin: false,
      roleCode: "CLERK",
      vendorId: 55,
      outletId: 1,
      permissions: ["ai.recommend", "ai.sommelier", "ai.grocery", "ai.assistant"],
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

  const wineRequests: Array<Record<string, unknown>> = [];
  const groceryRequests: Array<Record<string, unknown>> = [];

  // Catch-all first: later routes win in Playwright.
  await page.route("**/api/**", async (route) => {
    const url = new URL(route.request().url());
    if (url.pathname === "/api/auth/refresh") {
      await route.fulfill({ status: 401, json: { code: 40100, message: "No test session" } });
      return;
    }
    await route.abort("failed");
  });

  await page.route("**/api/ai/config/client", async (route) => {
    await route.fulfill({
      status: 200,
      json: { code: 0, message: "ok", data: { enabled: options.aiEnabled ?? true, labelVisionAvailable: true } },
    });
  });

  await page.route("**/api/ai/sommelier/recommend", async (route: Route) => {
    const body = (route.request().postDataJSON() ?? {}) as Record<string, unknown>;
    wineRequests.push(body);
    const cards = body.wineType === "white"
      ? [wineCard(201, "White One", "Great Value", 16, 88), wineCard(202, "White Two", "Best Match", 22, 90), wineCard(203, "White Three", "Premium Choice", 31, 74)]
      : wineCards;
    await route.fulfill({
      status: 200,
      json: {
        code: 0,
        message: "ok",
        data: { profile: body, recommendations: cards, emptyReason: null, knowledgeBased: false, verifiedProfileCount: 0 },
      },
    });
  });

  await page.route("**/api/ai/recommend/grocery", async (route: Route) => {
    const body = (route.request().postDataJSON() ?? {}) as Record<string, unknown>;
    groceryRequests.push(body);
    if (options.groceryStatus && options.groceryStatus !== 200) {
      await route.fulfill({
        status: options.groceryStatus,
        json: { code: options.groceryCode ?? -1, message: "You do not have permission to view product recommendations." },
      });
      return;
    }
    await route.fulfill({
      status: 200,
      json: {
        code: 0,
        message: "ok",
        data: {
          profile: body,
          recommendations: [
            groceryCard(301, "Lager Can 375ml", "Lowest price", 4.5),
            groceryCard(302, "Craft Pale Ale", "Mid-range", 9.9),
            groceryCard(303, "Dozen Lager Carton", "Higher price", 27, 12),
          ],
          emptyReason: null,
        },
      },
    });
  });

  return { wineRequests, groceryRequests };
}

test("a preset reaches in-stock picks in one tap and the URL carries the profile", async ({ page }) => {
  const { wineRequests } = await mockSession(page);
  await page.goto("/recommend");

  await expect(page.getByRole("heading", { level: 1, name: "Recommend" })).toBeVisible();
  await page.getByRole("button", { name: "Red under A$25" }).click();

  await expect(page.getByRole("heading", { name: "3 picks" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Red Two" })).toBeVisible();
  await expect(page).toHaveURL(/\/recommend\?kind=wine&type=red&max=25$/);
  expect(wineRequests).toHaveLength(1);
  expect(wineRequests[0]).toMatchObject({ wineType: "red", budgetMax: 25, dryness: null, body: null });
  await expect(page.getByText("For Red · under A$25", { exact: true })).toBeVisible();
});

test("changing a filter pushes one history entry and Back restores the previous result", async ({ page }) => {
  const { wineRequests } = await mockSession(page);
  await page.goto("/recommend?kind=wine&type=red&max=25");
  await expect(page.getByRole("heading", { name: "Red Two" })).toBeVisible();
  expect(wineRequests).toHaveLength(1);

  await page.getByRole("button", { name: "White", exact: true }).click();
  await expect(page.getByRole("heading", { name: "White Two" })).toBeVisible();
  await expect(page).toHaveURL(/type=white/);

  await page.goBack();
  await expect(page).toHaveURL(/type=red/);
  await expect(page.getByRole("heading", { name: "Red Two" })).toBeVisible();
});

test("a shared link lands on the result without asking the cashier again", async ({ page }) => {
  const { wineRequests, groceryRequests } = await mockSession(page);
  await page.goto("/recommend?kind=grocery&cat=beer&max=20");

  await expect(page.getByRole("heading", { name: "3 picks" })).toBeVisible();
  expect(groceryRequests).toHaveLength(1);
  expect(groceryRequests[0]).toEqual({ category: "beer", budgetMin: null, budgetMax: 20 });
  expect(wineRequests).toHaveLength(0);
});

test("grocery picks show the real price band instead of a hardcoded match score", async ({ page }) => {
  await mockSession(page);
  await page.goto("/recommend?kind=grocery&cat=beer&max=20");
  await expect(page.getByRole("heading", { name: "3 picks" })).toBeVisible();

  await expect(page.getByText("Lowest price")).toBeVisible();
  await expect(page.getByText(/Match 100%/)).toHaveCount(0);
  await expect(page.getByText("Multi-buy price point · add at the register")).toBeVisible();
  // A single-unit pick can go straight into the cart.
  await expect(page.locator("article", { hasText: "Lager Can 375ml" }).getByRole("button", { name: "Add to cart" })).toBeVisible();
  // The multi-unit price point is not silently divided into a unit price.
  await expect(page.locator("article", { hasText: "Dozen Lager Carton" }).getByRole("button", { name: "Add to cart" })).toHaveCount(0);
});

test("the grocery permission failure explains itself and leaves the wine tab usable", async ({ page }) => {
  await mockSession(page, { groceryStatus: 403, groceryCode: 40300 });
  await page.goto("/recommend?kind=grocery&cat=beer&max=20");

  await expect(page.getByText(/AI Report Query access/)).toBeVisible();
  await expect(page.getByRole("tab", { name: "Wine" })).toBeEnabled();
});

test("with store AI off, catalogue matching still answers and says what is off", async ({ page }) => {
  await mockSession(page, { aiEnabled: false });
  await page.goto("/recommend?kind=wine&type=red&max=25");

  await expect(page.getByText(/Chat, voice and label photos are off for this store/)).toBeVisible();
  await expect(page.getByRole("heading", { name: "3 picks" })).toBeVisible();
});
