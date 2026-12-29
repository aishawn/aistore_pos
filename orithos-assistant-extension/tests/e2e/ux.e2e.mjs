import assert from "node:assert/strict";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";

import {
  launchExtensionContext,
  liveCredentials,
  openPanel,
  projectRoot,
  signInToPanel,
} from "./helpers.mjs";

const outDir = process.env.ORITHOS_UX_OUT || path.join(projectRoot, "..", "deliverables", "2026-12-27-assistant-extension-ux", "evidence");
await fs.mkdir(outDir, { recursive: true });

const report = {
  testedAt: new Date().toISOString(),
  viewport: { desktop: { width: 491, height: 952 }, narrow: { width: 320, height: 740 } },
  checks: [],
  screenshots: [],
  liveQuestions: 0,
};
function check(name, condition, detail = "") {
  report.checks.push({ name, pass: Boolean(condition), detail });
  if (!condition) throw new Error(`UX check failed: ${name}${detail ? ` — ${detail}` : ""}`);
}
async function screenshot(locator, name) {
  const target = typeof locator === "string" ? page.locator(locator) : locator;
  await target.screenshot({ path: path.join(outDir, name) });
  report.screenshots.push(name);
}

const salesRow = {
  reportDataStatus: "available",
  costAvailable: true,
  grossSales: 31604.34,
  dataAsOf: "2026-12-27T02:27:34.815551+11:00",
  refundTransactions: 2,
  transactions: 751,
  dataSource: "orithos_ledger",
  sales: 31579.35,
  grossProfit: 6535.63,
  refunds: 24.99,
};
const salesEnvelope = {
  threadId: "ux-sales",
  intent: "report_sales",
  answer: "Sales for 2026-12-21 to 2026-12-27 were AUD 31579.35 after AUD 24.99 in refunds across 2 refund transactions (gross sales AUD 31604.34) and gross profit was AUD 6535.63 (ex-GST sales less cost). Source: Orithos POS report.",
  table: { columns: Object.keys(salesRow), rows: [salesRow] },
  cards: [],
  parts: [],
  dataAsOf: salesRow.dataAsOf,
  dataSource: "orithos_ledger",
  reportDataStatus: "available",
  reportPeriodFrom: "2026-12-21",
  reportPeriodTo: "2026-12-27",
  reportTimeZone: "Australia/Melbourne",
  ui: { view: null, route: null },
};
const incompleteSalesEnvelope = {
  ...salesEnvelope,
  threadId: "ux-sales-incomplete",
  answer: "Sales for 2026-12-21 to 2026-12-27 were AUD 26691.75: gross profit is unavailable because sales cost data is incomplete. Source: Orithos POS report.",
  table: {
    columns: ["reportDataStatus", "costAvailable", "grossSales", "dataAsOf"],
    rows: [{ reportDataStatus: "incomplete", costAvailable: false, grossSales: 26691.75, dataAsOf: "2026-12-27T02:43:00+11:00" }],
  },
  dataAsOf: "2026-12-27T02:43:00+11:00",
  reportDataStatus: "incomplete",
};
const rankingEnvelope = {
  threadId: "ux-ranking",
  intent: "report_top_product",
  answer: "Top 5 products by units sold for 2026-12-21 to 2026-12-27:\n1. PERONI NASTRO AZZURRO BTL330ML: 108 units sold, sales AUD 323.94\n2. CORONA MEXICAN BTL NCO   355ML: 78 units sold, sales AUD 285.88\n3. COOPERS SPK ALE CAN      375ML: 72 units sold, sales AUD 238.00\n4. SAPPORO PREM BEER BTL 355ML: 72 units sold, sales AUD 216.00\n5. CARLTON DRAUGHT CAN   375ML: 60 units sold, sales AUD 191.94\n#1 sold 30 more units than #2.\nSource: completed Orithos POS sales; ranked by units. Sales values include GST.",
  table: {
    columns: ["id", "name", "units_sold", "sales_amount", "dataAsOf"],
    rows: [
      { id: 1396, name: "PERONI NASTRO AZZURRO BTL330ML", units_sold: 108, sales_amount: 323.94, dataAsOf: "2026-12-26T17:04:29Z" },
      { id: 3585, name: "CORONA MEXICAN BTL NCO   355ML", units_sold: 78, sales_amount: 285.88, dataAsOf: "2026-12-26T14:35:17Z" },
      { id: 685, name: "COOPERS SPK ALE CAN      375ML", units_sold: 72, sales_amount: 238.0, dataAsOf: "2026-12-26T20:48:26Z" },
      { id: 2034, name: "SAPPORO PREM BEER BTL 355ML", units_sold: 72, sales_amount: 216.0, dataAsOf: "2026-12-26T20:48:26Z" },
      { id: 190, name: "CARLTON DRAUGHT CAN   375ML", units_sold: 60, sales_amount: 191.94, dataAsOf: "2026-12-26T20:48:26Z" },
    ],
  },
  cards: [],
  parts: [],
  dataAsOf: "2026-12-26T20:48:26Z",
  dataSource: "orithos_ledger",
  reportDataStatus: "available",
  reportPeriodFrom: "2026-12-21",
  reportPeriodTo: "2026-12-27",
  reportTimeZone: "Australia/Melbourne",
  ui: { view: null, route: null },
};
const restockAnswer = [
  "Top restock suggestions (21d cover): 199 items need order.",
  "Source: Orithos POS sales and inventory ledger; scope: all inventory-tracked store products; sales window 2026-11-02 to 2026-12-27 (latest 28 days compared with the prior 28 days; weighted 70/30 when both have sales, store timezone Australia/Melbourne); sales data updated 2026-12-26T15:27:34.815551Z; latest inventory update 2026-12-26T13:00:44.532966Z. Items with missing, negative, or over-24-hour-old inventory are excluded from quantities; public holidays and store events are not included.",
  "",
  "• PURA LIGHT START 1L — order 77 (out of stock); supplier lead time not recorded, arrival timing unknown",
  "• PURA FULL CREAM 2L — order 67 (out of stock); supplier lead time not recorded, arrival timing unknown",
  "• PURA FULL CREAM 1L — order 59 (out of stock); supplier lead time not recorded, arrival timing unknown",
  "",
  "Tap below to review quantities and confirm any order.",
  "",
  "Some items are excluded pending data review: Abbott's Rustic White Bread 700g: supplier unavailable, Abbott's Farmhouse Wholemeal Bread 750g: supplier unavailable. Data gaps: inventory is negative, stale or missing required data for 18 items; supplier details are incomplete for 5 items. Update inventory and complete supplier records, then retry. 1 product(s) need a positive recorded purchase cost before ordering.",
].join("\n");
const restockSummary = restockAnswer.split("\n").filter((line) => !line.startsWith("•")).join("\n");
const restockEnvelope = {
  threadId: "ux-restock",
  intent: "navigate",
  answer: restockAnswer,
  table: null,
  cards: [{
    type: "replenishment",
    title: "Replenishment suggestions",
    summary: restockSummary,
    status: "partial",
    emptyReason: null,
    items: [
      { label: "PURA LIGHT START 1L — order 77 (out of stock); supplier lead time not recorded, arrival timing unknown" },
      { label: "PURA FULL CREAM 2L — order 67 (out of stock); supplier lead time not recorded, arrival timing unknown" },
      { label: "PURA FULL CREAM 1L — order 59 (out of stock); supplier lead time not recorded, arrival timing unknown" },
    ],
    cta: { label: "Open replenishment", route: "/stock/replenishment" },
  }],
  parts: [],
  writeRequests: [],
  dataAsOf: null,
  dataSource: null,
  reportDataStatus: null,
  reportPeriodFrom: null,
  reportPeriodTo: null,
  reportTimeZone: null,
  ui: { view: "replenishment", route: "/stock/replenishment" },
};
const incompleteAnswer = "Replenishment data is incomplete, so no quantities were generated: C/DRY 330ML: negative stock; stock reconciliation needed, C/DRY CAN 375ML: negative stock; stock reconciliation needed, C/DRAUGHT CAN 375ML: negative stock; stock reconciliation needed. Source: Orithos POS sales and inventory ledger; scope: all inventory-tracked store products; sales window 2026-11-02 to 2026-12-27 (latest 28 days compared with the prior 28 days; weighted 70/30 when both have sales, store timezone Australia/Melbourne); sales data updated 2026-12-26T15:43:02.696153Z; latest inventory update 2026-12-26T12:48:32.834993Z. Items with missing, negative, or over-24-hour-old inventory are excluded from quantities; public holidays and store events are not included. Manual review is required. Data gaps: inventory is negative, stale or missing required data for 1275 items; supplier details are incomplete for 25 items. Update inventory and complete supplier records, then retry.";
const issueEnvelope = {
  threadId: "ux-restock-blocked",
  intent: "navigate",
  answer: incompleteAnswer,
  table: null,
  cards: [{
    type: "replenishment",
    title: "Replenishment suggestions",
    summary: incompleteAnswer,
    status: "unavailable",
    emptyReason: "Replenishment data is incomplete",
    items: [],
    cta: { label: "Open replenishment", route: "/stock/replenishment" },
  }],
  parts: [],
  writeRequests: [],
  dataAsOf: null,
  dataSource: null,
  reportDataStatus: "incomplete",
  reportPeriodFrom: null,
  reportPeriodTo: null,
  reportTimeZone: null,
  ui: { view: "replenishment", route: "/stock/replenishment" },
};
const chineseSourceSummary = "数据来源：Orithos POS 销售与库存账本；商品范围：本店全部纳入库存管理的商品；销售窗口：2026-11-02 至 2026-12-27（最近 28 天与此前 28 天对比；两段均有销量时按 70%/30% 加权，门店时区 Australia/Melbourne）；销售数据更新时间：2026-12-26T15:27:34.815551Z；库存最新更新时间：2026-12-26T13:00:44.532966Z。库存缺失、为负或超过 24 小时未更新的商品不生成订购数量；节假日和门店活动日历未纳入。";
const chineseExcludedSummary = "部分商品因数据不全暂未纳入：Abbott's Rustic White Bread 700g: supplier unavailable, FARM/UN YGT GRK STYL 500G: supplier unavailable. 数据缺口：库存为负数或库存资料缺失、过期 18 项；供应商资料不完整 5 项。请更新库存记录并补齐供应商资料后重试。 另有 1 项缺少有效采购成本，请补齐成本记录。";
const chineseShortageSummary = [
  "建议补货（覆盖 21 天）：199 个商品需要补货。",
  "按近期销售速度与 21 天覆盖目标估算，以下商品库存偏低或已缺货，建议优先补货；负库存属于数据异常，不按缺货处理，也不参与数量计算。",
  chineseSourceSummary,
  "",
  chineseExcludedSummary,
].join("\n");
const chineseExclusionSummary = [
  "建议补货（覆盖 21 天）：199 个商品需要补货。",
  "已按你的要求排除负库存商品；以下建议只使用库存数量可核验且未为负数的商品。",
  chineseSourceSummary,
  "",
  chineseExcludedSummary,
].join("\n");
function chineseRestockEnvelopeFor(summary, threadId) {
  return {
    threadId,
    intent: "navigate",
    answer: `${summary}\n\n• PURA LIGHT START 1L — 建议订购 77（当前缺货）；供应商交期未记录，到货时间未知\n• PURA FULL CREAM 2L — 建议订购 67（当前缺货）；供应商交期未记录，到货时间未知`,
    table: null,
    cards: [{
      type: "replenishment",
      title: "补货建议",
      summary,
      status: "partial",
      emptyReason: null,
      items: [
        { label: "PURA LIGHT START 1L — 建议订购 77（当前缺货）；供应商交期未记录，到货时间未知" },
        { label: "PURA FULL CREAM 2L — 建议订购 67（当前缺货）；供应商交期未记录，到货时间未知" },
      ],
      cta: { label: "打开补货建议", route: "/stock/replenishment" },
    }],
    parts: [],
    writeRequests: [],
    dataAsOf: null,
    dataSource: null,
    reportDataStatus: null,
    reportPeriodFrom: null,
    reportPeriodTo: null,
    reportTimeZone: null,
    ui: { view: "replenishment", route: "/stock/replenishment" },
  };
}
const chineseShortageEnvelope = chineseRestockEnvelopeFor(chineseShortageSummary, "ux-shortage-zh");
const chineseExclusionEnvelope = chineseRestockEnvelopeFor(chineseExclusionSummary, "ux-exclusion-zh");

let context;
let extensionId;
let page;
let activeFixtures = [salesEnvelope];
let voiceCalls = [];

async function fulfillEnvelope(route, data) {
  await route.fulfill({
    status: 200,
    contentType: "application/json",
    body: JSON.stringify({ code: 0, message: "ok", data }),
  });
}

async function installMockRoutes(targetPage, { transcription = true, transcribe, init } = {}) {
  if (init) await targetPage.addInitScript(init);
  await targetPage.route("**/api/ai/config/client", (route) => fulfillEnvelope(route, { enabled: true, assistantAvailable: true, transcriptionAvailable: transcription }));
  await targetPage.route("**/api/ai/assistant", async (route) => {
    const body = route.request().postDataJSON();
    report.liveQuestions += 1;
    const question = String(body?.question || "");
    let data = activeFixtures[0];
    if (/补什么货|除了.*负数/.test(question)) data = activeFixtures[6] || activeFixtures[0];
    else if (/缺什么货|缺啥货|不够卖/.test(question)) data = activeFixtures[5] || activeFixtures[0];
    else if (/reorder/i.test(question)) data = /incomplete|stock data/i.test(question)
      ? (activeFixtures[4] || activeFixtures[0])
      : (activeFixtures[3] || activeFixtures[0]);
    else if (/incomplete|cost/i.test(question)) data = activeFixtures[1] || activeFixtures[0];
    else if (/top 5|top five|best.selling/i.test(question)) data = activeFixtures[2] || activeFixtures[0];
    await fulfillEnvelope(route, data);
  });
  await targetPage.route("**/api/ai/transcribe", async (route) => {
    const request = route.request();
    const headers = request.headers();
    voiceCalls.push({
      method: request.method(),
      contentType: headers["content-type"] || "",
      authorizationBearer: /^Bearer\s+\S+/.test(headers.authorization || ""),
      hasMultipartBody: /name="file"/.test(request.postData() || ""),
      hasLang: /name="lang"/.test(request.postData() || ""),
    });
    if (transcribe) await transcribe(route);
    else await fulfillEnvelope(route, { text: "this week's sales", lang: "en" });
  });
}

async function openMockedPanel({ width = 491, height = 952, transcription = true, transcribe, init, language } = {}) {
  const panel = await context.newPage();
  await panel.setViewportSize({ width, height });
  await installMockRoutes(panel, { transcription, transcribe, init });
  await panel.goto(`chrome-extension://${extensionId}/sidepanel.html`);
  await panel.waitForFunction(() => !document.body.classList.contains("booting"), undefined, { timeout: 15_000 });
  await panel.waitForSelector("#chat-view:not([hidden])", { timeout: 15_000 });
  if (await panel.locator(".message-list > li").count() > 0) {
    await panel.locator("#new-chat").click();
    await panel.waitForFunction(() => document.querySelectorAll(".message-list > li").length === 0);
  }
  if (language) {
    await panel.evaluate(async (lang) => {
      const key = "orithos.prefs.v1";
      const current = await chrome.storage.local.get(key);
      await chrome.storage.local.set({ [key]: { ...(current[key] || {}), language: lang } });
    }, language);
    await panel.reload();
    await panel.waitForFunction(() => !document.body.classList.contains("booting"), undefined, { timeout: 15_000 });
    await panel.waitForSelector("#chat-view:not([hidden])", { timeout: 15_000 });
  }
  return panel;
}

async function ask(panel, question, selector) {
  const previousCount = await panel.locator(selector).count();
  await panel.locator("#composer-input").fill(question);
  await panel.locator("#composer-input").press("Enter");
  await panel.waitForFunction(
    ({ selector, count }) => document.querySelectorAll(selector).length > count,
    { selector, count: previousCount },
    { timeout: 15_000 },
  );
  await panel.waitForFunction(() => !document.body.classList.contains("is-busy"), undefined, { timeout: 15_000 });
  await panel.waitForTimeout(80);
}

async function layoutReport(panel, selector) {
  return panel.evaluate((scopeSelector) => {
    const scope = document.querySelector(scopeSelector);
    const rect = (el) => el ? (({ x, y, width, height }) => ({ x, y, width, height }))(el.getBoundingClientRect()) : null;
    const overflows = scope ? [...scope.querySelectorAll("*")].filter((el) => el.clientWidth > 0 && el.scrollWidth > el.clientWidth + 1 && !["svg", "use"].includes(el.tagName.toLowerCase())).map((el) => ({ tag: el.tagName, cls: String(el.className).slice(0, 80), sw: el.scrollWidth, cw: el.clientWidth })).slice(0, 10) : [];
    return {
      viewport: { width: innerWidth, height: innerHeight },
      documentWidth: document.documentElement.scrollWidth,
      scope: rect(scope),
      overflows,
      smallTextTargets: scope ? [...scope.querySelectorAll("button,summary")].map((el) => rect(el)).filter((r) => r && (r.width < 24 || r.height < 24)) : [],
    };
  }, selector);
}

function fakeMicScript() {
  class FakeMediaRecorder {
    static isTypeSupported() { return true; }
    constructor(_stream, options = {}) {
      this.mimeType = options.mimeType || "audio/webm";
      this.state = "inactive";
      this.ondataavailable = null;
      this.onstop = null;
      this.onerror = null;
    }
    start() {
      this.state = "recording";
      setTimeout(() => {
        try { this.ondataavailable?.({ data: new Blob(["fake-opus-audio"], { type: "audio/webm" }) }); } catch {}
      }, 10);
    }
    stop() {
      if (this.state === "inactive") return;
      this.state = "inactive";
      setTimeout(() => { try { this.onstop?.(); } catch {} }, 15);
    }
  }
  const fakeStream = { getTracks: () => [{ stop() {} }] };
  Object.defineProperty(window, "MediaRecorder", { configurable: true, writable: true, value: FakeMediaRecorder });
  if (!navigator.mediaDevices) Object.defineProperty(navigator, "mediaDevices", { configurable: true, value: {} });
  Object.defineProperty(navigator.mediaDevices, "getUserMedia", { configurable: true, value: async () => fakeStream });
  if (navigator.permissions?.query) {
    const originalQuery = navigator.permissions.query.bind(navigator.permissions);
    Object.defineProperty(navigator.permissions, "query", {
      configurable: true,
      value: async (descriptor) => descriptor?.name === "microphone" ? { state: "granted" } : originalQuery(descriptor),
    });
  }
}

try {
  const userDataDir = await fs.mkdtemp(path.join(os.tmpdir(), "orithos-ux-"));
  const launched = await launchExtensionContext(userDataDir, { headless: true });
  context = launched.context;
  extensionId = launched.extensionId;

  page = await context.newPage();
  await page.setViewportSize({ width: 491, height: 952 });
  await page.goto(`chrome-extension://${extensionId}/sidepanel.html`);
  await page.waitForFunction(() => !document.body.classList.contains("booting"));
  await screenshot(page, "00-signin-491.png");

  const credentials = liveCredentials();
  check("live read-only sign-in credentials are available for the UX harness", Boolean(credentials.username && credentials.password));
  await installMockRoutes(page, { transcription: true });
  await signInToPanel(page, credentials);
  await page.waitForSelector("#chat-view:not([hidden])");
  await page.waitForFunction(() => !document.body.classList.contains("is-busy") && document.querySelector("#composer-voice")?.disabled === false, undefined, { timeout: 15_000 });
  await page.waitForTimeout(250);
  await screenshot(page, "01-empty-state-491.png");
  const emptyLayout = await layoutReport(page, "#chat-view");
  check("empty chat shell has no horizontal overflow", emptyLayout.documentWidth <= emptyLayout.viewport.width, JSON.stringify(emptyLayout));
  check("header exposes account actions and a visible voice input button", await page.locator("#composer-voice").isVisible() && await page.locator("#new-chat").isVisible());
  await page.close();

  // Sales - complete data.
  activeFixtures = [salesEnvelope, incompleteSalesEnvelope, rankingEnvelope, restockEnvelope, issueEnvelope, chineseShortageEnvelope, chineseExclusionEnvelope];
  page = await openMockedPanel();
  await page.waitForFunction(() => !document.querySelector("#composer-voice")?.disabled, undefined, { timeout: 15_000 });
  check("chat header no longer repeats the extension logo/name inside the panel", await page.locator(".topbar .brand-mark, .topbar-brand, .topbar-title").count() === 0);
  check("chat header combines store context and actions in one bar", await page.locator(".topbar .store-context #store-label").isVisible() && await page.locator(".new-chat-label").isVisible());
  await ask(page, "Show me this week's sales performance", ".brief-card--sales");
  let card = page.locator(".brief-card--sales").last();
  check("sales answer is rendered as a structured brief", await card.getAttribute("data-answer-brief") === "sales");
  check("sales brief promotes net sales, transactions and average ticket", JSON.stringify(await card.locator(".brief-metric-value").allInnerTexts()) === JSON.stringify(["A$31,579.35", "751", "A$42.05"]), JSON.stringify(await card.locator(".brief-metric-value").allInnerTexts()));
  check("sales brief includes gross profit and availability", (await card.locator(".brief-profit").innerText()).includes("A$6,535.63") && (await card.locator(".brief-status").innerText()) === "Available");
  check("sales brief shows provenance without duplicating the raw table", /21 Dec 2026/.test(await card.locator(".brief-meta").innerText()) && await card.locator(".answer-table").count() === 0);
  let layout = await layoutReport(page, ".brief-card--sales");
  check("sales brief fits a 491px side panel without horizontal scroll", layout.documentWidth <= 491 && layout.overflows.length === 0, JSON.stringify(layout));
  await screenshot(card, "02-sales-brief-491.png");
  await page.locator("#chat-scroll").evaluate((el) => { el.scrollTop = el.scrollHeight; });
  await screenshot(page, "02-sales-workspace-491.png");
  await page.close();

  // Sales - incomplete picture from the user's screenshot.
  page = await openMockedPanel();
  await ask(page, "Show me this week's sales performance with incomplete costs", ".brief-card--sales");
  card = page.locator(".brief-card--sales").last();
  check("incomplete sales are labelled clearly instead of looking complete", (await card.locator(".brief-status").innerText()) === "Incomplete data");
  check("incomplete sales do not invent gross profit or average ticket", (await card.locator(".brief-profit-value").innerText()) === "Unavailable" && await card.locator(".brief-metric").count() === 1);
  check("incomplete sales explain why profit is unavailable", (await card.locator(".brief-profit-note").innerText()).toLowerCase().includes("cost data is incomplete"));
  check("incomplete sales carry a visible caution note", (await card.locator(".brief-note").last().innerText()).includes("marks this data as incomplete"));
  await screenshot(card, "03-incomplete-sales-brief-491.png");
  await page.close();

  // Ranking.
  page = await openMockedPanel();
  await ask(page, "What are my top 5 selling products this week?", ".brief-card--ranking");
  card = page.locator(".brief-card--ranking").last();
  check("ranking brief shows five distinct rows and no duplicate raw list/table", await card.locator(".brief-rank-row").count() === 5 && await card.locator(".answer-table").count() === 0);
  check("ranking brief surfaces the leader and their advantage", (await card.locator(".brief-rank-name").first().innerText()).includes("PERONI") && (await card.locator(".brief-highlight").innerText()).includes("30 units ahead of #2"));
  check("ranking rows keep units and sales value readable", (await card.locator(".brief-rank-row").first().innerText()).replace(/\s+/g, " ").includes("108") && (await card.locator(".brief-rank-row").first().innerText()).includes("A$323.94"));
  await screenshot(card, "04-ranking-brief-491.png");
  await page.close();

  // Restock suggestions.
  page = await openMockedPanel();
  await ask(page, "What should I reorder?", ".brief-card--replenishment");
  card = page.locator(".brief-card--replenishment").last();
  check("restock brief leads with the count and cover window", (await card.locator(".brief-statline").innerText()).replace(/\s+/g, " ") === "199 items need order 21-day cover");
  check("restock brief parses products into name, order quantity and stock tags", await card.locator(".brief-stock-row").count() === 3 && (await card.locator(".brief-stock-row").first().innerText()).includes("PURA LIGHT START 1L") && (await card.locator(".brief-stock-row").first().innerText()).includes("Order 77") && (await card.locator(".brief-stock-row").first().innerText()).includes("Out of stock"));
  check("restock data gaps are visible before the CTA", await card.locator(".brief-quality-list li").count() === 3 && (await card.locator(".brief-quality-list").innerText()).includes("18 inventory records need review"));
  check("scope and raw wording are collapsed under a disclosure, not a wall of text", await card.locator(".brief-details").getAttribute("open") === null && (await card.locator(".brief-details-summary").innerText()).includes("Scope & data notes"));
  await card.locator(".brief-details-summary").click();
  check("scope disclosure expands and contains the original answer", await card.locator(".brief-details").getAttribute("open") !== null && (await card.locator(".brief-details").innerText()).includes("Scope: all inventory-tracked store products") && (await card.locator(".brief-original-text").innerText()).includes("Tap below to review quantities"));
  await card.locator(".brief-details-summary").click();
  check("restock brief supplies a continue-on-Orithos CTA", (await card.locator(".brief-cta").innerText()).trim() === "Open replenishment");
  await screenshot(card, "05-restock-brief-491.png");
  await page.close();

  // Blocked replenishment matches the screenshots' incomplete-data case.
  page = await openMockedPanel();
  await ask(page, "What should I reorder when stock data is incomplete?", ".brief-card--replenishment_issue");
  card = page.locator(".brief-card--replenishment_issue").last();
  check("blocked restock leads with the cause and no-quantity warning", (await card.locator(".brief-title").innerText()) === "Replenishment data is incomplete" && (await card.locator(".brief-subtitle").innerText()) === "No order quantities were generated.");
  check("blocked restock lists the three flagged products without the wall of prose", await card.locator(".brief-issue-row").count() === 3 && (await card.locator(".brief-issue-row").first().innerText()).replace(/\s+/g, " ").includes("C/DRY 330ML Negative stock"));
  check("data gaps are summarised as readable counts", JSON.stringify(await card.locator(".brief-quality-list li").allInnerTexts()) === JSON.stringify(["1,275 inventory records need review", "25 supplier records are incomplete"]));
  check("next step and manual review are separated from source details", (await card.locator(".brief-next-step").innerText()).includes("Update inventory and complete supplier records") && (await card.locator(".brief-quality-note").innerText()) === "Manual review is required.");
  check("blocked restock keeps provenance and original wording available on demand", await card.locator(".brief-details").getAttribute("open") === null && await card.locator(".brief-meta").innerText().then((text) => text.includes("Orithos POS sales & inventory") && text.includes("2 Nov 2026")));
  await card.locator(".brief-details-summary").click();
  check("blocked restock disclosure includes update timestamps, scope and original answer", /Sales updated/.test(await card.locator(".brief-details").innerText()) && /Inventory updated/.test(await card.locator(".brief-details").innerText()) && (await card.locator(".brief-original-text").innerText()).includes("1275 items"));
  await card.locator(".brief-details-summary").click();
  layout = await layoutReport(page, ".brief-card--replenishment_issue");
  check("blocked restock brief fits a 491px panel without horizontal scroll", layout.documentWidth <= 491 && layout.overflows.length === 0, JSON.stringify(layout));
  await screenshot(card, "06-blocked-restock-491.png");
  await page.locator("#chat-scroll").evaluate((el) => { el.scrollTop = el.scrollHeight; });
  await screenshot(page, "06-blocked-restock-workspace-491.png");
  await page.close();

  // Chinese shortage + explicit exclusion follow-up (the exact conversation from the bug report).
  page = await openMockedPanel({ language: "zh" });
  await page.waitForFunction(() => !document.querySelector("#composer-voice")?.disabled, undefined, { timeout: 15_000 });
  await ask(page, "最近缺什么货？", ".brief-card--replenishment");
  card = page.locator(".brief-card--replenishment").last();
  check("Chinese shortage question renders the shared replenishment brief, not an unsupported-query reply", await card.locator(".brief-title").innerText() === "补货建议" && await page.locator(".message--error").count() === 0);
  check("Chinese shortage brief shows the count, cover window and shortage scope notice", (await card.locator(".brief-statline").innerText()).replace(/\s+/g, " ") === "199 个商品需要补货 覆盖 21 天" && await card.locator(".brief-guidance").count() === 1 && (await card.locator(".brief-guidance").innerText()).includes("负库存属于数据异常") && !(await card.locator(".brief-guidance").innerText()).includes("已按你的要求排除"));
  check("Chinese brief keeps local data-gap counts, source and period readable", JSON.stringify(await card.locator(".brief-quality-list li").allInnerTexts()) === JSON.stringify(["18 个库存记录需要复核", "5 个供应商资料不完整", "1 个商品需要补充采购成本"]) && (await card.locator(".brief-meta").innerText()).includes("Orithos POS 销售与库存账本") && (await card.locator(".brief-meta").innerText()).includes("2026年11月2日"));
  check("Chinese shortage brief labels its suggested order and stockout tag in Chinese", (await card.locator(".brief-stock-row").first().innerText()).includes("建议订 77") && (await card.locator(".brief-stock-row").first().innerText()).includes("当前缺货"));
  layout = await layoutReport(page, ".brief-card--replenishment");
  check("Chinese replenishment brief fits the 491px side panel without horizontal scroll", layout.documentWidth <= 491 && layout.overflows.length === 0, JSON.stringify(layout));
  await screenshot(card, "10-chinese-shortage-brief-491.png");

  await ask(page, "你建议补什么货物？除了那些负数的", ".brief-card--replenishment");
  const followUpCard = page.locator(".brief-card--replenishment").last();
  check("Chinese exclusion follow-up gets a grounded restock answer with an explicit exclusion acknowledgement", await followUpCard.locator(".brief-guidance").count() === 1 && (await followUpCard.locator(".brief-guidance").innerText()).includes("已按你的要求排除负库存商品") && (await followUpCard.innerText()).includes("PURA LIGHT START 1L") && (await followUpCard.innerText()).includes("建议订 77") && await page.locator(".message--error").count() === 0);
  check("Chinese follow-up does not show the legacy unsupported-custom-query refusal", !(await page.locator("#message-list").innerText()).includes("暂不支持这种自定义查询"));
  await screenshot(followUpCard, "11-chinese-exclusion-followup-491.png");
  await page.evaluate(async () => {
    const key = "orithos.prefs.v1";
    const current = await chrome.storage.local.get(key);
    await chrome.storage.local.set({ [key]: { ...(current[key] || {}), language: "en" } });
  });
  await page.close();

  // Narrow side-panel layout.
  page = await openMockedPanel({ width: 320, height: 740 });
  await ask(page, "Show me this week's sales performance", ".brief-card--sales");
  card = page.locator(".brief-card--sales").last();
  layout = await layoutReport(page, ".brief-card--sales");
  check("sales brief fits a 320px side panel without horizontal scroll", layout.documentWidth <= 320 && layout.overflows.length === 0, JSON.stringify(layout));
  await screenshot(card, "07-sales-brief-320.png");
  await screenshot(page, "07-sales-workspace-320.png");
  await page.close();

  page = await openMockedPanel({ width: 320, height: 740 });
  await ask(page, "What should I reorder when stock data is incomplete?", ".brief-card--replenishment_issue");
  await page.waitForTimeout(450);
  const answerAnchor = await page.evaluate(() => {
    const scroller = document.querySelector("#chat-scroll").getBoundingClientRect();
    const card = document.querySelector(".brief-card--replenishment_issue").getBoundingClientRect();
    return { scrollerTop: scroller.top, cardTop: card.top, cardHeight: card.height, scrollerHeight: scroller.height };
  });
  check("on a narrow panel a tall answer opens at its title, not the bottom of the card", answerAnchor.cardHeight > answerAnchor.scrollerHeight && answerAnchor.cardTop >= answerAnchor.scrollerTop && answerAnchor.cardTop <= answerAnchor.scrollerTop + 24, JSON.stringify(answerAnchor));
  layout = await layoutReport(page, ".brief-card--replenishment_issue");
  check("blocked restock fits a 320px side panel without horizontal scroll", layout.documentWidth <= 320 && layout.overflows.length === 0, JSON.stringify(layout));
  await screenshot(page.locator(".brief-card--replenishment_issue").last(), "08-blocked-restock-320.png");
  const chatHeader = await page.evaluate(() => {
    const newChat = document.querySelector("#new-chat").getBoundingClientRect();
    const label = document.querySelector(".new-chat-label");
    return { newChatWidth: newChat.width, labelDisplay: getComputedStyle(label).display, storeLabel: document.querySelector("#store-label").innerText };
  });
  check("compact header hides the New chat text at 320px without hiding its accessible name", chatHeader.labelDisplay === "none" && chatHeader.newChatWidth === 36 && (await page.locator("#new-chat").getAttribute("aria-label")) === "New chat");
  await page.close();

  // Voice input against a fake microphone; the screenshot state remains real DOM/CSS.
  voiceCalls = [];
  let transcribeStatus = "ok";
  page = await openMockedPanel({
    init: fakeMicScript,
    transcription: true,
    transcribe: async (route) => {
      if (transcribeStatus === "disabled") {
        await route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ code: 50301, message: "AI transcription is disabled", data: null }) });
        return;
      }
      await fulfillEnvelope(route, { text: "this week's sales", lang: "en" });
    },
  });
  await page.waitForFunction(() => !document.querySelector("#composer-voice")?.disabled, undefined, { timeout: 15_000 });
  if (await page.locator(".message-list > li").count() > 0) {
    await page.locator("#new-chat").click();
    await page.waitForFunction(() => document.querySelectorAll(".message-list > li").length === 0);
  }
  check("microphone control sits beside the composer at the bottom", await page.locator("#composer-voice").isVisible() && await page.locator("#composer-form #composer-voice").count() === 1);
  await page.locator("#composer-input").fill("Show ");
  await page.locator("#composer-voice").click();
  await page.waitForSelector('#voice-status[data-state="listening"]', { timeout: 10_000 });
  check("listening shows cancel, stop affordance, pressed state and locks the draft", await page.locator("#composer-voice").getAttribute("aria-pressed") === "true" && await page.locator("#composer-voice").getAttribute("aria-label") === "Stop and transcribe" && await page.locator("#composer-input").isDisabled() && await page.locator("#voice-cancel").isVisible());
  await screenshot(page, "09-voice-listening-491.png");
  await page.locator("#composer-voice").click();
  await page.waitForFunction(() => document.querySelector("#composer-input").value === "Show this week's sales", undefined, { timeout: 15_000 });
  await page.waitForFunction(() => document.querySelector("#voice-status").hidden, undefined, { timeout: 10_000 });
  check("voice transcript is appended to the existing draft, editable and not auto-sent", await page.locator(".message--user").count() === 0 && await page.locator("#composer-input").isEditable() && await page.locator("#composer-send").isEnabled());
  check("after voice input focus returns to the editable composer", await page.evaluate(() => document.activeElement?.id === "composer-input"));
  check("cloud voice posts one multipart recording to the Bearer-scoped tenant endpoint", voiceCalls.length === 1 && voiceCalls[0].method === "POST" && voiceCalls[0].contentType.startsWith("multipart/form-data; boundary=") && voiceCalls[0].authorizationBearer && voiceCalls[0].hasMultipartBody && voiceCalls[0].hasLang, JSON.stringify(voiceCalls));
  await page.waitForTimeout(220);
  await screenshot(page, "09-voice-ready-491.png");

  // Cancel must not transcribe or modify the draft.
  await page.locator("#composer-input").fill("");
  await page.locator("#composer-voice").click();
  await page.waitForSelector('#voice-status[data-state="listening"]', { timeout: 10_000 });
  await page.locator("#voice-cancel").click();
  await page.waitForFunction(() => document.querySelector("#voice-status").hidden && !document.querySelector("#composer-input").disabled, undefined, { timeout: 10_000 });
  await page.waitForTimeout(200);
  check("Cancel ends voice input without calling transcription or changing the draft", voiceCalls.length === 1 && await page.locator("#composer-input").inputValue() === "");

  // A disabled transcription configuration must be recoverable and never swallow the draft.
  transcribeStatus = "disabled";
  await page.locator("#composer-input").fill("Keep this draft");
  await page.locator("#composer-voice").click();
  await page.waitForSelector('#voice-status[data-state="listening"]', { timeout: 10_000 });
  await page.locator("#composer-voice").click();
  await page.waitForSelector('#voice-status[data-state="error"]', { timeout: 15_000 });
  check("a transcription-disabled response turns into a clear composer error and keeps the draft", (await page.locator("#voice-status-text").innerText()).includes("isn't enabled for this store") && await page.locator("#composer-input").inputValue() === "Keep this draft" && await page.locator("#composer-input").isEditable());
  check("voice failure leaves the mic ready to try again or dismiss", await page.locator("#composer-voice").isDisabled() === false && await page.locator("#voice-cancel").innerText() === "Close");
  await screenshot(page, "09-voice-error-491.png");
  await page.locator("#voice-cancel").click();
  await page.waitForFunction(() => document.querySelector("#voice-status").hidden);
  await page.close();

  await fs.writeFile(path.join(outDir, "ux-report.json"), JSON.stringify(report, null, 2) + "\n");
  console.log(`UX E2E passed: ${report.checks.length} checks, ${report.screenshots.length} screenshots, ${report.liveQuestions} assistant responses rendered.`);
  for (const entry of report.checks) console.log(`PASS ${entry.name}${entry.detail ? ` — ${entry.detail.slice(0, 180)}` : ""}`);
} finally {
  if (context) await context.close().catch(() => {});
}
