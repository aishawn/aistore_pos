import { expect, test, type Page, type Route } from "@playwright/test";
import fs from "node:fs";
import path from "node:path";

const answer = (
  intent: string,
  text: string,
  extra: Record<string, unknown> = {},
) => ({
  threadId: `mock-${intent}`,
  intent,
  intentSummary: intent,
  answer: text,
  slots: {},
  ui: null,
  cards: [],
  writeRequests: [],
  source: "deterministic",
  llmFallback: false,
  ...extra,
});

const salesColumns = ["reportDataStatus", "costAvailable", "grossSales", "dataAsOf", "refundTransactions", "transactions", "dataSource", "sales", "grossProfit", "refunds"];
const salesReport = answer("report_sales", "2026-12-24营业额 AUD 8413.62，毛利 AUD 1274.37（税前营业额减成本）。数据来源：Orithos POS 报表。", {
  table: {
    columns: salesColumns,
    rows: [{
      reportDataStatus: "available",
      costAvailable: true,
      grossSales: 8413.62,
      dataAsOf: "2026-12-24T22:40:41.472684+11:00",
      refundTransactions: 0,
      transactions: 148,
      dataSource: "orithos_ledger",
      sales: 8413.62,
      grossProfit: 1274.37,
      refunds: 0,
    }],
  },
  dataSource: "orithos_ledger",
  storeScope: "current_authenticated_store",
  reportPeriodFrom: "2026-12-24",
  reportPeriodTo: "2026-12-24",
  reportTimeZone: "Australia/Melbourne",
  reportDataStatus: "available",
  dataAsOf: "2026-12-24T22:40:41.472684+11:00",
  reportId: 21741,
});

const topProductResponse = answer("report_top_product", [
  "2026-12-01 至 2026-12-25单品销量排名（按售出件数，前 1 名）：",
  "1. CARLTON DRAUGHT CAN 375ML：售出 407 件，销售额 AUD 1215.68",
  "数据来源：Orithos POS 已完成销售记录；按销量排序，销售额含 GST。",
].join("\n"), {
  table: {
    columns: ["id", "name", "units_sold", "sales_amount", "dataAsOf"],
    rows: [{
      id: 1395,
      name: "CARLTON DRAUGHT CAN 375ML",
      units_sold: 407,
      sales_amount: 1215.68,
      dataAsOf: "2026-12-24T18:55:17Z",
    }],
  },
  reportId: 21742,
  dataSource: "orithos_ledger",
  storeScope: "current_authenticated_store",
  reportPeriodFrom: "2026-12-01",
  reportPeriodTo: "2026-12-25",
  reportTimeZone: "Australia/Melbourne",
  reportDataStatus: "available",
  dataAsOf: "2026-12-24T18:55:17Z",
});

const pricingResponse = answer("navigate", "以下价格需要复核（目标净毛利约 30%）：", {
  ui: { route: "/stock/price-suggestions", action: "navigate" },
  cards: [{
    type: "pricing",
    title: "价格复核建议",
    summary: "以下价格需要复核（目标净毛利约 30%）：",
    status: "ready",
    items: [
      { label: "C/DRY 330ML — $4.00（库存需复核）" },
      { label: "C/DRY CAN 375ML — $4.00 → 建议 $5.00" },
      { label: "CORONA CHINA BROWN BX 6P 330ML .330 — $5.00（库存需复核）" },
    ],
    ctaLabel: "打开价格建议",
    ctaRoute: "/stock/price-suggestions",
    cta: { label: "打开价格建议", route: "/stock/price-suggestions" },
  }],
});

const wineResponse = answer("navigate", "为你推荐以下酒款（红葡萄酒）（缺货商品已标注）：", {
  ui: { route: "/recommend?kind=wine&type=red", action: "navigate" },
  cards: [{
    type: "sommelier",
    title: "品鉴推荐",
    summary: "本店有库存的推荐酒款。",
    status: "ready",
    items: [
      { productId: 79063, name: "ANGOVES ORGANIC MERLOT", badge: "高性价比", price: 0, stockQuantity: 6, matchPct: 91, wineType: "red", varietal: "Merlot", label: "高性价比 — ANGOVES ORGANIC MERLOT — A$0.00" },
      { productId: 77150, name: "FIRST DROP UNDER THE GUN BARBERA", badge: "优选", price: 24.99, stockQuantity: 6, matchPct: 94, wineType: "red", varietal: "Barbera", label: "优选 — FIRST DROP UNDER THE GUN BARBERA — A$24.99" },
      { productId: 77554, name: "CLARENDON HILL BROOKMAN MERLOT", badge: "升级之选", price: 50, stockQuantity: 20, matchPct: 91, wineType: "red", varietal: "Merlot", label: "升级之选 — CLARENDON HILL BROOKMAN MERLOT — A$50.00" },
    ],
    ctaLabel: "查看完整结果",
    ctaRoute: "/recommend?kind=wine&type=red",
    cta: { label: "查看完整结果", route: "/recommend?kind=wine&type=red" },
  }],
});

const productCountResponse = answer("product_count", "本店商品目录共有 5073 个可售商品。", {
  ui: { route: "/products", action: "navigate" },
  cards: [{
    type: "product_count",
    title: "商品目录",
    summary: "本店商品目录共有 5073 个可售商品。",
    status: "ready",
    items: [],
    ctaLabel: "打开商品目录",
    ctaRoute: "/products",
    cta: { label: "打开商品目录", route: "/products" },
  }],
});

const markdownReply = answer("unknown", [
  "## 本周经营概览",
  "",
  "本周门店保持稳健增长，**销售额较上周提升 6.2%**，其中 *葡萄酒* 贡献主要增量。",
  "",
  "> 关键提醒：周末客流集中，建议提前安排热门商品补货。",
  "",
  "### 值得关注",
  "- **销售额**：A$19,594.81",
  "- **交易笔数**：409 笔",
  "- **平均客单价**：A$47.91",
  "",
  "| 指标 | 本周 | 环比 |",
  "| :--- | ---: | ---: |",
  "| 销售额 | A$19,594.81 | +6.2% |",
  "| 毛利 | A$2,846.49 | +4.1% |",
  "| 数据截至 | 2026-12-24T18:55:17Z | — |",
  "",
  "![门店经营周报示意](/images/ai-report-entry.png)",
  "",
  "查看 [完整销售报表](/reports/dashboard) 了解更多。",
  "",
  "```sql",
  "SELECT category, SUM(net_sales) AS sales",
  "FROM sales GROUP BY category;",
  "```",
].join("\n"), { source: "llm", reportTimeZone: "Australia/Melbourne" });

const unsafeMarkdown = answer("unknown", "## <b>不是HTML</b>\n\n[危险链接](javascript:alert(1)) <img src=x onerror=window.__xss=1> **未闭合", { source: "llm" });

const responses: Record<string, unknown> = {
  "昨天卖了多少钱": salesReport,
  "这个月哪个卖最好？": topProductResponse,
  "哪些价格需要复核": pricingResponse,
  "推荐一款红葡萄酒": wineResponse,
  "门店有多少商品": productCountResponse,
  "给我一份门店经营周报": markdownReply,
  "安全测试": unsafeMarkdown,
};

const weeklySales = {
  source: "orithos_ledger",
  dataSource: "orithos_ledger",
  revenue: 19594.81,
  transactions: 409,
  from: "2026-12-21",
  to: "2026-12-25",
  timeZone: "Australia/Melbourne",
  dataAsOf: "2026-12-24T11:40:41.472684Z",
  storeScope: "current_authenticated_store",
  reportPeriodFrom: "2026-12-21",
  reportPeriodTo: "2026-12-25",
  reportTimeZone: "Australia/Melbourne",
  reportDataStatus: "available",
};

async function mockAssistant(page: Page, options: { dark?: boolean } = {}) {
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
  await page.context().grantPermissions(["clipboard-read", "clipboard-write"]).catch(() => undefined);
  await page.addInitScript(({ dark }) => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "e2e-assistant",
      name: "E2E Assistant",
      username: "e2e-assistant",
      isAdmin: false,
      roleCode: "MANAGER",
      vendorId: 55,
      outletId: 1,
      permissions: ["ai.assistant", "stock.replenishment"],
    }));
    localStorage.setItem("orithos-theme", dark ? "dark" : "light");
  }, { dark: options.dark === true });
  await page.route("**/api/**", async (route: Route) => {
    const url = new URL(route.request().url());
    if (url.pathname === "/api/ai/config/client") {
      await route.fulfill({ json: { code: 0, message: "ok", data: {
        enabled: true,
        assistantAvailable: true,
        transcriptionAvailable: true,
        labelVisionAvailable: false,
        invoiceVisionAvailable: false,
        aiTriggerKeywords: [],
      } } });
      return;
    }
    if (url.pathname === "/api/reports/native-overview" && url.searchParams.get("period") === "this_week") {
      await route.fulfill({ json: { data: weeklySales } });
      return;
    }
    if (url.pathname === "/api/ai/assistant" && route.request().method() === "POST") {
      const question = JSON.parse(route.request().postData() || "{}").question as string;
      const response = responses[question];
      if (response) {
        await route.fulfill({ json: { code: 0, message: "ok", data: response } });
      } else {
        await route.fulfill({ json: { code: 0, message: "ok", data: answer("unknown", "暂时无法回答这个问题，请尝试换一种问法。") } });
      }
      return;
    }
    if (url.pathname === "/api/auth/refresh") {
      await route.fulfill({ status: 401, json: { code: 40100, message: "No test session" } });
      return;
    }
    await route.abort("failed");
  });
}

async function ask(page: Page, question: string, selector: string) {
  await page.goto("/assistant", { waitUntil: "domcontentloaded" });
  const input = page.getByRole("textbox", { name: /Ask Orithos AI/i });
  const send = page.getByRole("button", { name: "Send message" });
  await expect(page.getByRole("button", { name: "Voice input" })).toBeEnabled({ timeout: 30_000 });
  await input.fill(question);
  await expect(send).toBeEnabled();
  await send.click();
  const target = page.locator(selector).last();
  await expect(target).toBeVisible({ timeout: 30_000 });
  return target;
}

async function saveEvidence(page: Page, name: string) {
  const directory = process.env.AI_UI_EVIDENCE_DIR;
  if (!directory) return;
  fs.mkdirSync(directory, { recursive: true });
  await page.screenshot({ path: path.join(directory, name), fullPage: false });
}

test.use({ viewport: { width: 1440, height: 1000 } });

test("weekly sales card leads with revenue, transactions and average ticket", async ({ page }) => {
  await mockAssistant(page);
  const brief = await ask(page, "本周销售额", '[data-assistant-brief="sales"]');
  await expect(brief.getByRole("heading", { name: "本周销售" })).toBeVisible();
  await expect(brief).toContainText("A$19,594.81");
  await expect(brief).toContainText("409");
  await expect(brief).toContainText("A$47.91");
  await expect(brief).toContainText("平均客单价");
  await expect(brief).toContainText("包含已退销售金额，含适用 GST。");
  await expect(brief).toContainText("2026.12.21 – 2026.12.25");
  await expect(brief).toContainText("2026.12.24 22:40");
  await expect(brief).toContainText("墨尔本时间");
  await expect(brief.getByRole("button", { name: "打开销售报表" })).toBeVisible();
  await expect(page.getByText("Response details", { exact: true })).toHaveCount(0);
  await expect(page.getByText(/AI session ·/)).toHaveCount(0);
  await saveEvidence(page, "brief-sales-weekly.png");
});

test("report_sales becomes a snapshot with gross profit and no duplicate raw table", async ({ page }) => {
  await mockAssistant(page);
  const brief = await ask(page, "昨天卖了多少钱", '[data-assistant-brief="sales"]');
  await expect(brief.getByRole("heading", { name: "销售快报" })).toBeVisible();
  await expect(brief).toContainText("A$8,413.62");
  await expect(brief).toContainText("A$1,274.37");
  await expect(brief).toContainText("税前营业额 − 成本");
  await expect(brief).toContainText("148");
  await expect(brief).toContainText("A$56.85");
  await expect(brief).toContainText("2026.12.24 22:40");
  await expect(page.locator('table[aria-label="Assistant result table"]')).toHaveCount(0);
  await expect(page.getByRole("link", { name: "查看完整报表" })).toHaveAttribute("href", "/reports/ai/21741");
  await saveEvidence(page, "brief-sales-report.png");
});

test("ranked-product answers show one ranking card instead of a duplicated list and table", async ({ page }) => {
  await mockAssistant(page);
  const message = await ask(
    page,
    "这个月哪个卖最好？",
    '[data-assistant-message-index]:has([data-assistant-brief="ranking"])',
  );
  await expect(message.getByRole("heading", { name: "单品销量排行" })).toBeVisible();
  await expect(message).toContainText("CARLTON DRAUGHT CAN 375ML");
  await expect(message).toContainText("407");
  await expect(message).toContainText("A$1,215.68");
  await expect(message).toContainText("按售出件数排序，销售额含 GST。");
  await expect(message).toContainText("Orithos 门店账本");
  await expect(message).toContainText("2026.12.25 05:55");
  await expect(message).toContainText("墨尔本时间");
  await expect(message).not.toContainText("1. CARLTON DRAUGHT CAN 375ML：售出 407 件");
  await expect(message).not.toContainText("数据来源：Orithos POS 已完成销售记录");
  await expect(message).not.toContainText("2026-12-24T18:55:17Z");
  await expect(message.locator('table[aria-label="Assistant result table"]')).toHaveCount(0);
  const reportLink = message.getByRole("link", { name: "查看完整报表" });
  await expect(reportLink).toHaveAttribute("href", "/reports/ai/21742");
  await expect(reportLink).toHaveCount(1);
  await saveEvidence(page, "top-product-ranking-card.png");
});

test("price review card shows margin target, price movement and guardrail", async ({ page }) => {
  await mockAssistant(page);
  const brief = await ask(page, "哪些价格需要复核", '[data-assistant-brief="pricing"]');
  await expect(brief.getByRole("heading", { name: "价格复核建议" })).toBeVisible();
  await expect(brief).toContainText("目标净毛利约 30%");
  await expect(brief).toContainText("C/DRY 330ML");
  await expect(brief).toContainText("A$4.00");
  await expect(brief).toContainText("库存需复核");
  await expect(brief).toContainText("A$5.00");
  await expect(brief).toContainText("+25%");
  await expect(brief).toContainText("不含竞品或市场价");
  await expect(brief.getByRole("button", { name: "打开价格建议" })).toBeVisible();
  await saveEvidence(page, "brief-pricing.png");
});

test("recommendation cards present badge, varietal, price, stock and match visually", async ({ page }) => {
  await mockAssistant(page);
  const brief = await ask(page, "推荐一款红葡萄酒", '[data-assistant-brief="recommendations"]');
  await expect(brief.getByRole("heading", { name: "品鉴推荐" })).toBeVisible();
  await expect(brief).toContainText("ANGOVES ORGANIC MERLOT");
  await expect(brief).toContainText("高性价比");
  await expect(brief).toContainText("红葡萄酒 · Merlot");
  await expect(brief).toContainText("匹配度 91%");
  await expect(brief).toContainText("A$0.00");
  await expect(brief).toContainText("库存 6");
  await expect(brief).toContainText("CLARENDON HILL BROOKMAN MERLOT");
  await expect(brief).toContainText("A$50.00");
  await expect(brief.locator('[style*="width: 94%"]')).toHaveCount(1);
  await expect(brief.getByRole("button", { name: "查看完整结果" })).toBeVisible();
  await saveEvidence(page, "brief-recommendations.png");
});

test("product-count answer becomes a calm, focused fact card", async ({ page }) => {
  await mockAssistant(page);
  const brief = await ask(page, "门店有多少商品", '[data-assistant-brief="product-count"]');
  await expect(brief.getByRole("heading", { name: "商品目录" })).toBeVisible();
  await expect(brief).toContainText("5,073");
  await expect(brief).toContainText("个商品");
  await expect(brief.getByRole("button", { name: "打开商品目录" })).toBeVisible();
  await saveEvidence(page, "brief-product-count.png");
});

test("free-form answers fall back to rich Markdown with lists, tables, images and copyable code", async ({ page }) => {
  await mockAssistant(page);
  await ask(page, "给我一份门店经营周报", "[data-assistant-rich-text]");
  const rich = page.locator(".ai-message-assistant [data-assistant-rich-text]").last();
  await expect(rich.getByRole("heading", { name: "本周经营概览" })).toBeVisible();
  await expect(rich.locator("strong").filter({ hasText: "销售额较上周提升 6.2%" })).toBeVisible();
  await expect(rich.locator("blockquote")).toContainText("关键提醒");
  await expect(rich.locator("li")).toHaveCount(3);
  await expect(rich.getByRole("table")).toContainText("A$19,594.81");
  await expect(rich.getByRole("table")).toContainText("+4.1%");
  await expect(rich.getByRole("table")).toContainText("2026年12月25日 05:55");
  await expect(rich.getByRole("table")).not.toContainText("2026-12-24T18:55:17Z");
  await expect(rich.getByRole("link", { name: "完整销售报表" })).toHaveAttribute("href", "/reports/dashboard");
  await expect(rich.getByRole("img", { name: "门店经营周报示意" })).toBeVisible();
  await expect(rich.locator("pre code")).toContainText("SELECT category");

  const copy = rich.getByRole("button", { name: "复制代码" });
  await copy.click();
  await expect(copy).toContainText("已复制");
  expect(await page.evaluate(() => navigator.clipboard.readText())).toContain("SELECT category");
  await saveEvidence(page, "fallback-markdown.png");
});

test("fallback renderer never interprets raw HTML or unsafe links", async ({ page }) => {
  await mockAssistant(page);
  await ask(page, "安全测试", "[data-assistant-rich-text]");
  const rich = page.locator(".ai-message-assistant [data-assistant-rich-text]").last();
  await expect(rich).toContainText("<b>不是HTML</b>");
  await expect(rich).toContainText("<img src=x onerror=window.__xss=1>");
  await expect(rich.locator("script, b, img")).toHaveCount(0);
  await expect(rich.locator('a[href^="javascript"]')).toHaveCount(0);
  expect(await page.evaluate(() => (window as unknown as { __xss?: unknown }).__xss)).toBeUndefined();
});

test("new answer cards fit a phone without horizontal overflow", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await mockAssistant(page);
  const brief = await ask(page, "哪些价格需要复核", '[data-assistant-brief="pricing"]');
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1)).toBe(true);
  expect(await brief.evaluate((element) => element.scrollWidth <= element.clientWidth + 1)).toBe(true);
  const button = brief.getByRole("button", { name: "打开价格建议" });
  const box = await button.boundingBox();
  expect(box).not.toBeNull();
  expect(box!.height).toBeGreaterThanOrEqual(44);
  expect(box!.width).toBeGreaterThanOrEqual(44);
  await saveEvidence(page, "brief-pricing-mobile.png");
});

test("sales card keeps readable surfaces and a high-contrast action in dark mode", async ({ page }) => {
  await mockAssistant(page, { dark: true });
  const brief = await ask(page, "本周销售额", '[data-assistant-brief="sales"]');
  expect(await brief.evaluate((element) => element.closest("html")?.classList.contains("dark"))).toBe(true);
  const colors = await brief.evaluate((element) => ({
    surface: getComputedStyle(element).backgroundColor,
    text: getComputedStyle(element.querySelector("h3")!).color,
    actionBg: getComputedStyle(element.querySelector("button")!).backgroundColor,
    actionText: getComputedStyle(element.querySelector("button")!).color,
  }));
  expect(colors.surface).not.toBe("rgb(255, 255, 255)");
  expect(colors.text).not.toBe("rgb(0, 0, 0)");
  expect(colors.actionBg).not.toBe(colors.surface);
  expect(colors.actionText).not.toBe(colors.text);
  await saveEvidence(page, "brief-sales-weekly-dark.png");
});
