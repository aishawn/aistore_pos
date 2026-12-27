import { expect, test, type Page } from "@playwright/test";

test.use({ viewport: { width: 1440, height: 1000 } });

const TODAY = "2026-12-23";
const DAILY_BRIEF = {
  id: 7001,
  businessDate: TODAY,
  timezone: "Australia/Melbourne",
  dataAsOf: "2026-12-23T18:05:00Z",
  dataQuality: {
    status: "FRESH",
    expectedProducts: 1200,
    capturedProducts: 1200,
    productCoverage: 1,
    observedDays: 30,
    gapDays: 0,
    invalidSnapshots: 0,
  },
  revision: 2,
  modelStatus: "TEMPLATE",
  summaryEn: "2 items need review.",
  summaryZh: "",
  createdAt: "2026-12-23T18:06:00Z",
  cards: [
    {
      id: "stock-1",
      type: "RECENT_SALES_NO_STOCK",
      priority: 2,
      titleEn: "Recent sales, no stock",
      titleZh: "",
      summaryEn: "Recent sales exist while the recorded on-hand quantity is zero.",
      summaryZh: "",
      productId: 1,
      productName: "Pale Ale",
      evidence: { onHand: 0, recentSalesUnits: 17 },
      detailsHref: "/products",
      actionEn: "Review in POS",
      actionZh: "",
      requiresReview: true,
    },
    {
      id: "quality-1",
      type: "INVENTORY_DATA_QUALITY",
      priority: 0,
      titleEn: "Inventory data needs review",
      titleZh: "",
      summaryEn: "Inventory coverage or freshness is below the verified threshold.",
      summaryZh: "",
      productId: null,
      productName: null,
      evidence: { coverage: 0.96 },
      detailsHref: "/stock/replenishment",
      actionEn: "Review inventory data",
      actionZh: "",
      requiresReview: true,
    },
  ],
};

const readiness = {
  inventoryAdvice: { ready: true, level: "ready" },
  pricingAdvice: { ready: true, level: "ready", reasons: [] },
  sales: { importedSales: 400, coverageDays: 60, lastBusinessDate: TODAY },
  inventory: { stockRows: 1200, imported: true },
};

const REPORT = {
  id: 7001,
  intent: "report_sales",
  question: "Which products sell best?",
  title: "Top products",
  table: {
    columns: ["Product", "Units"],
    rows: [{ Product: "Pale Ale", Units: 42 }],
  },
  slots: { from: "2026-12-01", to: TODAY },
  createdAt: "2026-12-23T18:10:00Z",
};

async function useAiOnlySession(page: Page, { transcriptionAvailable = false }: { transcriptionAvailable?: boolean } = {}) {
  await page.addInitScript(() => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "e2e-ai-only",
      name: "Avery Owner",
      username: "avery",
      isAdmin: true,
      roleCode: "ADMIN",
      vendorId: 55,
      outletId: 7,
      workspaceMode: "AI_ONLY",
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
    if (url.pathname === "/api/workspace/state") {
      await route.fulfill({
        status: 200,
        json: {
          code: 0,
          data: {
            trial: {
              status: "TRIAL",
              daysRemaining: 9,
              trialEndsAt: "2027-01-01T13:00:00Z",
              canUseAi: true,
              previewActive: false,
            },
          },
        },
      });
      return;
    }
    if (url.pathname === "/api/pos-activation/guidance") {
      await route.fulfill({
        status: 200,
        json: { code: 0, data: { eligible: false, recommended: false, answersReceived: 0, requiredAnswers: 5, deepDataReady: false, coverageDays: 60, why: [] } },
      });
      return;
    }
    if (url.pathname === "/api/integrations/connectors/sources") {
      await route.fulfill({ status: 200, json: { code: 0, data: [{ id: 1, name: "Existing POS" }] } });
      return;
    }
    if (url.pathname === "/api/integrations/connectors/sources/1/readiness") {
      await route.fulfill({ status: 200, json: { code: 0, data: readiness } });
      return;
    }
    if (url.pathname === "/api/reports/native-overview") {
      const from = url.searchParams.get("from");
      const to = url.searchParams.get("to");
      const weeklyCurrent = from === "2026-12-17" && to === TODAY;
      const weeklyPrior = from === "2026-12-10" && to === "2026-12-16";
      const data = weeklyCurrent
        ? { revenue: 17338, transactions: 386, averageSale: 44.92, grossProfit: 3600, dataAsOf: "2026-12-23T18:05:00Z" }
        : weeklyPrior
          ? { revenue: 17048, transactions: 381, averageSale: 44.75, grossProfit: 3500 }
          : { revenue: 50000, transactions: 1000, averageSale: 50, grossProfit: 9000 };
      await route.fulfill({ status: 200, json: { code: 0, data } });
      return;
    }
    if (url.pathname === "/api/ai/reports/7001") {
      await route.fulfill({ status: 200, json: { code: 0, data: REPORT } });
      return;
    }
    if (url.pathname === "/api/ai/manager/daily-brief") {
      await route.fulfill({ status: 200, json: { code: 0, data: DAILY_BRIEF } });
      return;
    }
    if (url.pathname === "/api/ai/config/client") {
      await route.fulfill({
        status: 200,
        json: {
          code: 0,
          data: {
            enabled: true,
            assistantAvailable: true,
            transcriptionAvailable,
            aiTriggerKeywords: [],
          },
        },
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

test("AI-only Today leads with this week and evidence-backed attention, not POS setup", async ({ page }) => {
  await useAiOnlySession(page);
  await page.goto("/ai");

  await expect(page.getByRole("heading", { name: "Welcome back, Avery" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "What changed in the last 7 recorded days" })).toBeVisible();
  await expect(page.getByText("Takings", { exact: true })).toBeVisible();
  await expect(page.getByText("$17,338.00", { exact: true })).toBeVisible();
  await expect(page.getByRole("heading", { name: /2 items to look at/ })).toBeVisible();
  await expect(page.getByText("Recent sales, no stock · Pale Ale")).toBeVisible();
  await expect(page.getByText("On hand:", { exact: false })).toBeVisible();
  await expect(page.getByText("Get useful advice from your existing POS")).toHaveCount(0);
  await expect(page.getByRole("link", { name: /Ask Orithos why takings changed/ })).toHaveAttribute("href", /\/assistant\?ask=/);
  await page.getByRole("link", { name: /Ask Orithos about Pale Ale/ }).click();
  const box = page.getByRole("textbox", { name: /Ask Orithos AI/i });
  await expect(box).toHaveValue(/Recent sales, no stock — Pale Ale/);
  await expect(page.getByRole("link", { name: /^AI Today$/ })).toBeVisible();
  await expect(page.getByRole("link", { name: /^Sell$/ })).toHaveCount(0);
  await expect(page.getByText("Create purchase order")).toHaveCount(0);
  await expect(page.getByRole("button", { name: /^Daily store brief\. 2 items to review/ })).toBeVisible();
});

test("AI-only assistant exposes voice input and the daily-brief entry", async ({ page }) => {
  await useAiOnlySession(page, { transcriptionAvailable: true });
  await page.goto("/assistant");

  await expect(page.getByRole("textbox", { name: /Ask Orithos AI/i })).toBeVisible();
  await expect(page.getByRole("button", { name: /^Voice input$/ })).toBeEnabled();
  await expect(page.getByRole("button", { name: /^Daily store brief\. 2 items to review/ })).toBeVisible();
});

test("AI-only opens a read-only report at its own URL instead of redirecting to Today", async ({ page }) => {
  await useAiOnlySession(page);
  await page.goto("/reports/ai/7001?from=assistant");

  await expect(page.getByText("Which products sell best?", { exact: true })).toBeVisible();
  await expect(page.getByText("Report Type", { exact: true })).toBeVisible();
  await expect(page.getByRole("cell", { name: "Pale Ale", exact: true })).toBeVisible();
  await expect(page.locator("tbody").getByRole("cell", { name: "42", exact: true })).toBeVisible();
  await expect(page).toHaveURL(/\/reports\/ai\/7001\?from=assistant$/);
});

test("AI-only keeps a POS page URL and offers an explicit path to store mode", async ({ page }) => {
  await useAiOnlySession(page);
  await page.goto("/products?q=pale");

  await expect(page.getByRole("heading", { name: "This page needs Orithos POS" })).toBeVisible();
  await expect(page.getByText(/Nothing has been changed\./)).toBeVisible();
  await expect(page).toHaveURL(/\/products\?q=pale$/);
  await expect(page.getByRole("link", { name: "Back to AI Today" })).toHaveAttribute("href", "/ai");

  const gateStoreModeLink = page.getByRole("link", { name: "Review store mode" });
  await expect(gateStoreModeLink).toHaveAttribute(
    "href",
    "/settings/store-mode?next=%2Fproducts%3Fq%3Dpale",
  );
  await gateStoreModeLink.click();

  await expect(page).toHaveURL(/\/settings\/store-mode\?next=%2Fproducts%3Fq%3Dpale$/);
  const activateLink = page.getByRole("link", { name: "Review switch to Orithos POS" });
  await expect(activateLink).toHaveAttribute("href", "/activate-pos?next=%2Fproducts%3Fq%3Dpale");
  await activateLink.click();

  await expect(page).toHaveURL(/\/activate-pos\?next=%2Fproducts%3Fq%3Dpale$/);
  await expect(page.getByRole("heading", { name: "Use Orithos for checkout" })).toBeVisible();
});
