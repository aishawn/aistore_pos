import { expect, test, type Page, type Route } from "@playwright/test";
import fs from "node:fs";
import path from "node:path";

const QUESTION = "根据今天的营业额，给我一点采购建议";
const SOURCE = "数据来源：Orithos POS 销售与库存账本；商品范围：本店全部纳入库存管理的商品；销售窗口：2026-10-30 至 2026-12-24（最近 28 天与此前 28 天对比；两段均有销量时按 70%/30% 加权，门店时区 Australia/Melbourne）；销售数据更新时间：2026-12-24T12:42:05.859335Z；库存最新更新时间：2026-12-24T01:19:49.949831Z。库存缺失、为负或超过 24 小时未更新的商品不生成订购数量；节假日和门店活动日历未纳入。";
const ITEMS = [
  "PURA LIGHT START 1L — 建议订购 78（当前缺货）；供应商交期未记录，到货时间未知",
  "PURA FULL CREAM 2L — 建议订购 72（当前缺货）；供应商交期未记录，到货时间未知",
  "PURA FULL CREAM 1L — 建议订购 65（当前缺货）；供应商交期未记录，到货时间未知",
];
const SUMMARY = [
  "建议补货（覆盖 21 天）：213 个商品需要补货。",
  SOURCE,
  "",
  "打开补货页面审核数量并确认订单。",
  "",
  "部分商品因数据不全暂未纳入：FARM/UN YGT GRK STYL 500G: supplier unavailable, Abbott's Rustic White Bread 700g: supplier unavailable, Abbott's Farmhouse Wholemeal Bread 750g: supplier unavailable. 数据缺口：库存为负数或库存资料缺失、过期 18 项；供应商资料不完整 5 项。请更新库存记录并补齐供应商资料后重试。 另有 1 项缺少有效采购成本，请补齐成本记录。",
].join("\n");

const assistantResponse = {
  threadId: "preview-replenishment-thread",
  intent: "navigate",
  intentSummary: "补货建议",
  answer: ["补货建议", "部分可用", "", ...SUMMARY.split("\n"), "", ...ITEMS, "", "打开补货页面", "查询路由: Rule-based route"].join("\n"),
  slots: {},
  ui: { panel: "stock", view: "replenishment", route: "/stock/replenishment", action: "navigate" },
  cards: [{
    type: "replenishment",
    title: "Replenishment suggestions",
    summary: SUMMARY,
    items: ITEMS.map((label) => ({ label })),
    source: "orithos",
    generatedAt: "2026-12-24T12:42:05.859335Z",
    dataAsOf: "2026-12-24T12:42:05.859335Z",
    dataSource: "orithos_ledger",
    storeScope: "current_authenticated_store",
    reportPeriodFrom: "2026-10-30",
    reportPeriodTo: "2026-12-24",
    reportTimeZone: "Australia/Melbourne",
    reportDataStatus: "incomplete",
    status: "partial",
    ctaLabel: "打开补货页面",
    ctaRoute: "/stock/replenishment",
    cta: { label: "打开补货页面", route: "/stock/replenishment" },
    inventoryGapCount: 18,
    supplierGapCount: 5,
    actionableItemCount: 213,
  }],
  writeRequests: [],
  source: "deterministic",
  llmFallback: false,
  dataSource: "orithos_ledger",
  storeScope: "current_authenticated_store",
  reportPeriodFrom: "2026-10-30",
  reportPeriodTo: "2026-12-24",
  reportTimeZone: "Australia/Melbourne",
  reportDataStatus: "incomplete",
  dataAsOf: "2026-12-24T12:42:05.859335Z",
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
    if (url.pathname === "/api/ai/assistant" && route.request().method() === "POST") {
      await route.fulfill({ json: { code: 0, message: "ok", data: assistantResponse } });
      return;
    }
    if (url.pathname === "/api/auth/refresh") {
      await route.fulfill({ status: 401, json: { code: 40100, message: "No test session" } });
      return;
    }
    await route.abort("failed");
  });
}

async function sendQuestion(page: Page) {
  await page.goto("/assistant", { waitUntil: "domcontentloaded" });
  const input = page.getByRole("textbox", { name: /Ask Orithos AI/i });
  const send = page.getByRole("button", { name: "Send message" });
  // The composer is server-rendered. Wait for the config effect before controlled-input input,
  // otherwise a fast .fill can land on the pre-hydration DOM and React will not see the change.
  await expect(page.getByRole("button", { name: "Voice input" })).toBeEnabled({ timeout: 30_000 });
  await input.fill(QUESTION);
  await expect(send).toBeEnabled();
  await send.click();
  const brief = page.locator("[data-assistant-replenishment-brief]");
  await expect(brief).toBeVisible({ timeout: 30_000 });
  return brief;
}

async function saveEvidence(page: Page, name: string) {
  const directory = process.env.AI_UI_EVIDENCE_DIR;
  if (!directory) return;
  fs.mkdirSync(directory, { recursive: true });
  await page.screenshot({ path: path.join(directory, name), fullPage: false });
}

test.use({ viewport: { width: 1440, height: 1000 } });

function contrastRatio(foreground: string, background: string): number {
  const luminance = (color: string) => {
    const channels = (color.match(/[\d.]+/g) ?? []).slice(0, 3).map(Number).map((value) => {
      const normalized = value / 255;
      return normalized <= 0.03928 ? normalized / 12.92 : ((normalized + 0.055) / 1.055) ** 2.4;
    });
    return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2];
  };
  const first = luminance(foreground);
  const second = luminance(background);
  return (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
}

test("replenishment reply leads with decision metrics and hides routing internals", async ({ page }) => {
  await mockAssistant(page);
  const brief = await sendQuestion(page);

  await expect(brief.getByRole("heading", { name: "补货建议" })).toBeVisible();
  await expect(brief.getByText("部分可用", { exact: true })).toBeVisible();
  const metrics = brief.getByRole("group", { name: /213 个商品需要补货.*21 天/ });
  await expect(metrics).toBeVisible();
  await expect(metrics).toContainText("213");
  await expect(metrics).toContainText("21");

  await expect(brief.getByText("优先查看")).toBeVisible();
  await expect(brief).toContainText("PURA LIGHT START 1L");
  await expect(brief).toContainText("PURA FULL CREAM 2L");
  await expect(brief).toContainText("PURA FULL CREAM 1L");
  await expect(brief.getByText("建议订购").first()).toBeVisible();
  await expect(brief.locator("li").filter({ hasText: "PURA LIGHT START 1L" })).toContainText("78");
  await expect(brief.locator("li").filter({ hasText: "PURA FULL CREAM 2L" })).toContainText("72");
  await expect(brief.locator("li").filter({ hasText: "PURA FULL CREAM 1L" })).toContainText("65");
  await expect(brief.locator("li").filter({ hasText: "PURA LIGHT START 1L" })).toContainText("当前缺货");
  await expect(brief.locator("li").filter({ hasText: "PURA LIGHT START 1L" })).toContainText("交期未记录");

  const note = brief.getByRole("note");
  await expect(note).toContainText("部分商品暂未纳入建议");
  await expect(note).toContainText("24 项资料待补齐");
  await expect(note).toContainText("库存异常");
  await expect(note).toContainText("18");
  await expect(note).toContainText("供应商资料缺失");
  await expect(note).toContainText("缺少采购成本");

  await expect(brief.getByText("2026.12.24 23:42")).toBeVisible();
  await expect(brief.getByText("2026.12.24 12:19")).toBeVisible();
  await expect(brief).toContainText("墨尔本时间");
  await expect(brief).not.toContainText("2026-12-24T");
  await expect(brief).not.toContainText("Rule-based route");
  await expect(page.getByText("查询路由", { exact: false })).toHaveCount(0);
  await expect(page.getByText("Query route", { exact: false })).toHaveCount(0);
  await expect(page.getByText("Response details", { exact: true })).toHaveCount(0);
  await expect(page.getByText(/AI session ·/)).toHaveCount(0);

  await saveEvidence(page, "desktop-partial.png");
});

test("caveat details and source methodology expand on demand", async ({ page }) => {
  await mockAssistant(page);
  const brief = await sendQuestion(page);
  const excludedName = "FARM/UN YGT GRK STYL 500G";
  const exclusionButton = brief.getByRole("button", { name: "查看缺口与处理建议（3 项示例）" });
  await expect(brief.getByText(excludedName, { exact: true })).toBeHidden();
  await expect(exclusionButton).toHaveAttribute("aria-expanded", "false");
  await exclusionButton.click();
  await expect(exclusionButton).toHaveAttribute("aria-expanded", "true");
  await expect(brief.getByText(excludedName, { exact: true })).toBeVisible();
  await expect(brief.getByText("供应商资料不可用", { exact: true }).first()).toBeVisible();
  await expect(brief).toContainText("请更新库存记录并补齐供应商资料后重试。另有 1 项缺少有效采购成本，请补齐成本记录。");
  await expect(brief.getByRole("button", { name: "完善供应商资料" })).toBeVisible();
  await expect(brief.getByRole("button", { name: "查看负库存复核" })).toBeVisible();
  await saveEvidence(page, "desktop-caveat-expanded.png");

  const dataNotes = brief.getByRole("button", { name: "查看统计口径" });
  await expect(dataNotes).toHaveAttribute("aria-expanded", "false");
  await dataNotes.click();
  await expect(dataNotes).toHaveAttribute("aria-expanded", "true");
  await expect(brief.getByText("销售窗口")).toBeVisible();
  await expect(brief.getByText("2026.10.30 – 2026.12.24")).toBeVisible();
  await expect(brief).toContainText("最近 28 天与此前 28 天对比");
  await expect(brief.getByText("库存缺失、为负或超过 24 小时未更新的商品不生成订购数量；节假日和门店活动日历未纳入。")).toBeVisible();
  await saveEvidence(page, "desktop-methodology-expanded.png");
});

test("a short desktop viewport opens at the decision summary and shows the priority rows", async ({ page }) => {
  await page.setViewportSize({ width: 1546, height: 674 });
  await mockAssistant(page);
  const brief = await sendQuestion(page);
  await expect(brief.getByRole("group", { name: /213 个商品需要补货.*21 天/ })).toBeVisible();
  const measure = () => page.evaluate(() => {
    const box = (element: Element | null) => {
      const rect = element?.getBoundingClientRect();
      return rect ? { top: Math.round(rect.top), bottom: Math.round(rect.bottom) } : null;
    };
    return {
      brief: box(document.querySelector("[data-assistant-replenishment-brief]")),
      first: box(document.querySelector("[data-assistant-replenishment-brief] ol > li:first-child")),
      last: box(document.querySelector("[data-assistant-replenishment-brief] ol > li:last-child")),
      composer: box(document.querySelector("[data-assistant-composer]")),
    };
  });
  // Alignment runs in a requestAnimationFrame after the answer mounts.
  await expect.poll(async () => {
    const current = await measure();
    return Boolean(current.last && current.composer && current.last.bottom <= current.composer.top);
  }, { timeout: 5_000 }).toBe(true);
  const layout = await measure();
  await saveEvidence(page, "desktop-short-viewport.png");
  expect(layout.brief).not.toBeNull();
  expect(layout.brief!.top!).toBeGreaterThanOrEqual(72);
  expect(layout.last).not.toBeNull();
  expect(layout.composer).not.toBeNull();
  expect(layout.last!.bottom!).toBeLessThanOrEqual(layout.composer!.top!);
});

test("primary action routes to the replenishment workspace", async ({ page }) => {
  await mockAssistant(page);
  const brief = await sendQuestion(page);
  const action = brief.getByRole("button", { name: "打开补货页面" });
  await expect(action).toBeVisible();
  await action.click();
  await expect(page).toHaveURL(/\/stock\/replenishment(?:\?|$)/, { timeout: 20_000 });
});

test("the card reflows on a phone and keeps a full-width action target", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await mockAssistant(page);
  const brief = await sendQuestion(page);
  await expect(brief.getByRole("group", { name: /213 个商品需要补货/ })).toBeVisible();
  await expect(brief.getByText("PURA LIGHT START 1L", { exact: true })).toBeVisible();
  const box = await brief.boundingBox();
  expect(box).not.toBeNull();
  expect(box!.x).toBeGreaterThanOrEqual(0);
  expect(box!.x + box!.width).toBeLessThanOrEqual(391);
  const action = brief.getByRole("button", { name: "打开补货页面" });
  const actionBox = await action.boundingBox();
  expect(actionBox).not.toBeNull();
  expect(actionBox!.height).toBeGreaterThanOrEqual(44);
  expect(actionBox!.width).toBeGreaterThanOrEqual(44);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1)).toBe(true);
  expect(await brief.evaluate((element) => element.scrollWidth <= element.clientWidth + 1)).toBe(true);
  await saveEvidence(page, "mobile-partial.png");
});

test("the dark palette retains distinct surfaces and readable primary figures", async ({ page }) => {
  await mockAssistant(page, { dark: true });
  const brief = await sendQuestion(page);
  await expect(brief).toBeVisible();
  expect(await brief.evaluate((element) => element.closest("html")?.classList.contains("dark"))).toBe(true);
  const palette = await brief.evaluate((element) => {
    const style = getComputedStyle(element);
    const figure = getComputedStyle(element.querySelector("strong")!);
    const cta = getComputedStyle(element.querySelector("header button")!);
    const notes = getComputedStyle(element.querySelector("[data-replenishment-notes]")!);
    const gaps = getComputedStyle(element.querySelector("[data-replenishment-gaps]")!);
    return {
      surface: style.backgroundColor,
      text: figure.color,
      buttonBg: cta.backgroundColor,
      buttonText: cta.color,
      notesBg: notes.backgroundColor,
      gapsBg: gaps.backgroundColor,
    };
  });
  expect(palette.surface).not.toBe("rgb(255, 255, 255)");
  expect(palette.text).not.toBe("rgb(0, 0, 0)");
  expect(palette.buttonBg).not.toBe(palette.surface);
  expect(contrastRatio(palette.buttonText, palette.buttonBg)).toBeGreaterThanOrEqual(4.5);
  expect(palette.notesBg).toBe("rgba(0, 0, 0, 0)");
  expect(palette.gapsBg).toBe("rgba(0, 0, 0, 0)");
  await saveEvidence(page, "desktop-dark.png");
  await brief.getByRole("button", { name: "查看缺口与处理建议（3 项示例）" }).click();
  const secondaryBg = await brief.locator("[data-replenishment-secondary]").first().evaluate((element) => getComputedStyle(element).backgroundColor);
  expect(secondaryBg).toBe("rgba(0, 0, 0, 0)");
});
