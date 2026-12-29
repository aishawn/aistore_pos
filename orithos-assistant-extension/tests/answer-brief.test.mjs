import test from "node:test";
import assert from "node:assert/strict";

import { buildAnswerBrief, formatAud } from "../extension/lib/answer-brief.js";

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

function salesResponse(overrides = {}) {
  return {
    intent: "report_sales",
    answer: "Sales for 2026-12-21 to 2026-12-27 were AUD 31579.35 after AUD 24.99 in refunds across 2 refund transactions (gross sales AUD 31604.34) and gross profit was AUD 6535.63 (ex-GST sales less cost). Source: Orithos POS report.",
    table: { columns: Object.keys(salesRow), rows: [salesRow] },
    dataAsOf: salesRow.dataAsOf,
    dataSource: "orithos_ledger",
    reportDataStatus: "available",
    reportPeriodFrom: "2026-12-21",
    reportPeriodTo: "2026-12-27",
    reportTimeZone: "Australia/Melbourne",
    ...overrides,
  };
}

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

const incompleteAnswer = "Replenishment data is incomplete, so no quantities were generated: C/DRY 330ML: negative stock; stock reconciliation needed, C/DRY CAN 375ML: negative stock; stock reconciliation needed, C/DRAUGHT CAN 375ML: negative stock; stock reconciliation needed. Source: Orithos POS sales and inventory ledger; scope: all inventory-tracked store products; sales window 2026-11-02 to 2026-12-27 (latest 28 days compared with the prior 28 days; weighted 70/30 when both have sales, store timezone Australia/Melbourne); sales data updated 2026-12-26T15:43:02.696153Z; latest inventory update 2026-12-26T12:48:32.834993Z. Items with missing, negative, or over-24-hour-old inventory are excluded from quantities; public holidays and store events are not included. Manual review is required. Data gaps: inventory is negative, stale or missing required data for 1275 items; supplier details are incomplete for 25 items. Update inventory and complete supplier records, then retry.";

test("sales brief promotes the key figures and labels unavailable profit honestly", () => {
  const brief = buildAnswerBrief(salesResponse(), "en");
  assert.equal(brief.kind, "sales");
  assert.equal(brief.title, "Sales snapshot");
  assert.deepEqual(brief.status, { tone: "ready", label: "Available" });
  assert.deepEqual(brief.metrics, [
    { label: "Sales", value: "A$31,579.35" },
    { label: "Transactions", value: "751" },
    { label: "Avg. ticket", value: "A$42.05" },
  ]);
  assert.equal(brief.profit.tone, "available");
  assert.equal(brief.profit.value, "A$6,535.63");
  assert.ok(brief.notes.includes("Includes 2 refund transactions."));
  assert.ok(brief.notes.includes("Refunds total A$24.99."));
  assert.equal(brief.meta.source, "Orithos POS report");
  assert.match(brief.meta.period, /21 Dec 2026/);
  assert.match(brief.meta.period, /27 Dec 2026/);
  assert.equal(brief.meta.timeZone, "Melbourne time");
  assert.match(brief.meta.timestamp, /27 Dec 2026/);
});

test("incomplete sales data does not invent a transaction count or gross profit", () => {
  const brief = buildAnswerBrief(salesResponse({
    answer: "Sales for 2026-12-21 to 2026-12-27 were AUD 26691.75: gross profit is unavailable because sales cost data is incomplete. Source: Orithos POS report.",
    table: {
      columns: ["reportDataStatus", "costAvailable", "grossSales", "dataAsOf"],
      rows: [{ reportDataStatus: "incomplete", costAvailable: false, grossSales: 26691.75, dataAsOf: "2026-12-27T02:43:00+11:00" }],
    },
    reportDataStatus: "incomplete",
    dataAsOf: "2026-12-27T02:43:00+11:00",
  }), "en");
  assert.equal(brief.kind, "sales");
  assert.deepEqual(brief.status, { tone: "partial", label: "Incomplete data" });
  assert.deepEqual(brief.metrics, [{ label: "Sales", value: "A$26,691.75" }]);
  assert.equal(brief.profit.tone, "unavailable");
  assert.equal(brief.profit.value, "Unavailable");
  assert.equal(brief.profit.note, "Sales cost data is incomplete");
  assert.ok(brief.notes.includes("The report marks this data as incomplete. Check it before acting on these figures."));
  assert.equal(brief.metrics.some((metric) => metric.label === "Avg. ticket"), false);
});

test("ranking brief uses the table once and calls out the leader's lead", () => {
  const brief = buildAnswerBrief({
    intent: "report_top_product",
    answer: "Top 5 products by units sold for 2026-12-21 to 2026-12-27:\n1. PERONI: 108 units sold, sales AUD 323.94\n2. CORONA: 78 units sold, sales AUD 285.88\nSource: completed Orithos POS sales; ranked by units. Sales values include GST.",
    table: {
      columns: ["id", "name", "units_sold", "sales_amount", "dataAsOf"],
      rows: [
        { id: 1, name: "PERONI NASTRO AZZURRO BTL330ML", units_sold: 108, sales_amount: 323.94 },
        { id: 2, name: "CORONA MEXICAN BTL NCO 355ML", units_sold: 78, sales_amount: 285.88 },
      ],
    },
    reportDataStatus: "available",
    dataSource: "orithos_ledger",
    reportPeriodFrom: "2026-12-21",
    reportPeriodTo: "2026-12-27",
    reportTimeZone: "Australia/Melbourne",
    dataAsOf: "2026-12-26T20:48:26Z",
  }, "en");
  assert.equal(brief.kind, "ranking");
  assert.equal(brief.title, "Top products by units sold");
  assert.equal(brief.items.length, 2);
  assert.equal(brief.items[0].unitsSold, 108);
  assert.equal(brief.items[0].salesAmount, 323.94);
  assert.equal(brief.unitsLabel, "units");
  assert.equal(brief.highlight, "30 units ahead of #2.");
  assert.equal(brief.status.label, "Available");
  assert.match(brief.meta.period, /21 Dec 2026/);
});

test("successful replenishment brief separates actions, caveats and quality counts", () => {
  const brief = buildAnswerBrief({
    intent: "navigate",
    answer: restockAnswer,
    ui: { route: "/stock/replenishment", view: null },
    cards: [{
      type: "replenishment",
      title: "Replenishment suggestions",
      summary: restockSummary,
      status: "partial",
      items: [
        { label: "PURA LIGHT START 1L — order 77 (out of stock); supplier lead time not recorded, arrival timing unknown" },
        { label: "PURA FULL CREAM 2L — order 67 (out of stock); supplier lead time not recorded, arrival timing unknown" },
      ],
      cta: { label: "Open replenishment", route: "/stock/replenishment" },
    }],
  }, "en");
  assert.equal(brief.kind, "replenishment");
  assert.equal(brief.title, "Replenishment suggestions");
  assert.deepEqual(brief.status, { tone: "partial", label: "Partial data" });
  assert.deepEqual(brief.headline, { value: "199", label: "items need order", badge: "21-day cover" });
  assert.equal(brief.items.length, 2);
  assert.equal(brief.items[0].name, "PURA LIGHT START 1L");
  assert.equal(brief.items[0].qtyLabel, "Order 77");
  assert.deepEqual(brief.items[0].stock, { tone: "out", label: "Out of stock" });
  assert.equal(brief.items[0].note, "Lead time not recorded · arrival timing unknown");
  assert.deepEqual(brief.quality.items, [
    "18 inventory records need review",
    "5 supplier records are incomplete",
    "1 product needs a recorded purchase cost",
  ]);
  assert.ok(brief.details.some((line) => line.startsWith("Scope: all inventory-tracked store products")));
  assert.ok(brief.details.some((line) => line.startsWith("Demand basis: latest 28 days compared with the prior 28 days")));
  assert.ok(brief.details.some((line) => line.includes("Abbott's Rustic White Bread 700g")));
  assert.ok(brief.details.some((line) => line.startsWith("Exclusion rule: Items with missing")));
  assert.deepEqual(brief.cta, { label: "Open replenishment", route: "/stock/replenishment" });
  assert.equal(brief.meta.source, "Orithos POS sales & inventory");
  assert.match(brief.meta.period, /2 Nov 2026/);
  assert.match(brief.meta.period, /27 Dec 2026/);
  assert.equal(brief.rawAnswer, restockAnswer);
});

test("incomplete replenishment brief surfaces what is blocked and what to fix", () => {
  const brief = buildAnswerBrief({
    intent: "navigate",
    answer: incompleteAnswer,
    ui: { route: "/stock/replenishment", view: null },
    cards: [{
      type: "replenishment",
      title: "Replenishment suggestions",
      summary: incompleteAnswer,
      status: "unavailable",
      items: [],
      cta: { label: "Open replenishment", route: "/stock/replenishment" },
    }],
  }, "en");
  assert.equal(brief.kind, "replenishment_issue");
  assert.equal(brief.title, "Replenishment data is incomplete");
  assert.equal(brief.subtitle, "No order quantities were generated.");
  assert.deepEqual(brief.flagged.map((item) => item.name), ["C/DRY 330ML", "C/DRY CAN 375ML", "C/DRAUGHT CAN 375ML"]);
  assert.equal(brief.flagged[0].reason, "Negative stock");
  assert.equal(brief.flagged[0].note, "Stock reconciliation needed");
  assert.deepEqual(brief.quality.items, [
    "1,275 inventory records need review",
    "25 supplier records are incomplete",
  ]);
  assert.deepEqual(brief.quality.notes, ["Manual review is required."]);
  assert.equal(brief.nextStepLabel, "Next step");
  assert.equal(brief.nextStep, "Update inventory and complete supplier records, then try again.");
  assert.equal(brief.meta.timeZone, "Melbourne time");
  assert.ok(brief.details.some((line) => line.includes("sales data") || line.includes("Sales updated")));
  assert.deepEqual(brief.cta, { label: "Open replenishment", route: "/stock/replenishment" });
  assert.equal(brief.rawAnswer, incompleteAnswer);
  assert.equal(brief.meta.source, "Orithos POS sales & inventory");
  assert.match(brief.meta.period, /2 Nov 2026/);
});

test("Chinese briefs keep headings, metrics and counts local", () => {
  const brief = buildAnswerBrief(salesResponse({
    answer: "2026-12-21 至 2026-12-27 的销售额为 AUD 31579.35，共 751 笔交易，毛利为 AUD 6535.63。数据来源：Orithos POS 报表。",
    reportDataStatus: "available",
  }), "zh");
  assert.equal(brief.kind, "sales");
  assert.equal(brief.title, "销售快照");
  assert.equal(brief.profit.label, "毛利");
  assert.equal(brief.metrics[0].label, "销售额");
  assert.equal(brief.metrics[1].value, "751");
  assert.equal(brief.meta.source, "Orithos POS 报表");
  assert.equal(brief.meta.timeZone, "墨尔本时间");
  const issue = buildAnswerBrief({ answer: incompleteAnswer, cards: [] }, "zh");
  assert.equal(issue.kind, "replenishment_issue");
  assert.equal(issue.title, "补货数据不完整");
  assert.equal(issue.flagged[0].reason, "负库存");
  assert.equal(issue.flagged[0].note, "需要核对库存");
});

test("Chinese shortage and exclusion answers keep the live wording, counts and scope", () => {
  const chineseSummary = [
    "建议补货（覆盖 21 天）：199 个商品需要补货。",
    "已按你的要求排除负库存商品；以下建议只使用库存数量可核验且未为负数的商品。",
    "按近期销售速度与 21 天覆盖目标估算，以下商品库存偏低或已缺货，建议优先补货；负库存属于数据异常，不按缺货处理，也不参与数量计算。",
    "数据来源：Orithos POS 销售与库存账本；商品范围：本店全部纳入库存管理的商品；销售窗口：2026-11-02 至 2026-12-27（最近 28 天与此前 28 天对比；两段均有销量时按 70%/30% 加权，门店时区 Australia/Melbourne）；销售数据更新时间：2026-12-26T15:27:34.815551Z；库存最新更新时间：2026-12-26T13:00:44.532966Z。库存缺失、为负或超过 24 小时未更新的商品不生成订购数量；节假日和门店活动日历未纳入。",
    "",
    "部分商品因数据不全暂未纳入：Abbott's Rustic White Bread 700g: supplier unavailable, FARM/UN YGT GRK STYL 500G: supplier unavailable. 数据缺口：库存为负数或库存资料缺失、过期 18 项；供应商资料不完整 5 项。请更新库存记录并补齐供应商资料后重试。 另有 1 项缺少有效采购成本，请补齐成本记录。",
  ].join("\n");
  const brief = buildAnswerBrief({
    intent: "navigate",
    answer: `${chineseSummary}\n\n• PURA LIGHT START 1L — 建议订购 77（当前缺货）；供应商交期未记录，到货时间未知`,
    ui: { route: "/stock/replenishment", view: "replenishment" },
    cards: [{
      type: "replenishment",
      title: "补货建议",
      summary: chineseSummary,
      status: "partial",
      items: [{ label: "PURA LIGHT START 1L — 建议订购 77（当前缺货）；供应商交期未记录，到货时间未知" }],
      cta: { label: "打开补货建议", route: "/stock/replenishment" },
    }],
  }, "zh");

  assert.equal(brief.kind, "replenishment");
  assert.equal(brief.title, "补货建议");
  assert.deepEqual(brief.headline, { value: "199", label: "个商品需要补货", badge: "覆盖 21 天" });
  assert.equal(brief.items[0].name, "PURA LIGHT START 1L");
  assert.equal(brief.items[0].qtyLabel, "建议订 77");
  assert.deepEqual(brief.items[0].stock, { tone: "out", label: "当前缺货" });
  assert.equal(brief.items[0].note, "未记录交货周期 · 到货时间未知");
  assert.equal(brief.notices.length, 2);
  assert.match(brief.notices[0], /排除负库存商品/);
  assert.match(brief.notices[1], /负库存属于数据异常/);
  assert.deepEqual(brief.quality.items, [
    "18 个库存记录需要复核",
    "5 个供应商资料不完整",
    "1 个商品需要补充采购成本",
  ]);
  assert.ok(brief.details.some((line) => line === "范围：本店全部纳入库存管理的商品"));
  assert.ok(brief.details.some((line) => line.startsWith("需求依据：最近 28 天与此前 28 天对比")));
  assert.ok(brief.details.some((line) => line.startsWith("销售数据更新于")));
  assert.ok(brief.details.some((line) => line.startsWith("库存更新于")));
  assert.ok(brief.details.some((line) => line.includes("Abbott's Rustic White Bread 700g")));
  assert.equal(brief.meta.source, "Orithos POS 销售与库存账本");
  assert.match(brief.meta.period, /2026年11月2日/);
  assert.match(brief.meta.period, /2026年12月27日/);
  assert.equal(brief.meta.timeZone, "墨尔本时间");
  assert.match(brief.rawAnswer, /PURA LIGHT START 1L/);
  assert.match(brief.rawAnswer, /• PURA LIGHT START 1L/);
});

test("unknown or unstructured responses fall back to the generic renderer", () => {
  assert.equal(buildAnswerBrief(null), null);
  assert.equal(buildAnswerBrief({ answer: "Hello, how can I help?" }), null);
  assert.equal(buildAnswerBrief({ answer: "Sales were good", table: { columns: ["foo"], rows: [{ foo: 1 }] } }), null);
});

test("a sales table is still recognised inside a multi-part follow-up", () => {
  const single = salesResponse();
  const brief = buildAnswerBrief({
    intent: "multi_question",
    parts: [{ index: 0, question: "Sales?", answer: single.answer, cards: [], table: single.table }],
    answer: single.answer,
    table: single.table,
    cards: [],
    dataAsOf: single.dataAsOf,
    dataSource: single.dataSource,
    reportPeriodFrom: single.reportPeriodFrom,
    reportPeriodTo: single.reportPeriodTo,
    reportTimeZone: single.reportTimeZone,
    reportDataStatus: single.reportDataStatus,
  }, "en");
  assert.equal(brief.kind, "sales");
  assert.equal(brief.metrics[0].value, "A$31,579.35");
});

test("currency formatting uses the selected locale and never turns missing data into zero", () => {
  assert.equal(formatAud(31579.35, "en"), "A$31,579.35");
  assert.equal(formatAud("26691.75", "zh"), "A$26,691.75");
  assert.equal(formatAud(null), "—");
});
