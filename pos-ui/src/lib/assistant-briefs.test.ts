import assert from "node:assert/strict";
import test from "node:test";
import {
  buildBriefMeta,
  formatAud,
  parsePricingBrief,
  parseProductCountBrief,
  parseRankingBrief,
  parseRecommendationBrief,
  parseSalesBrief,
  parseSalesReportBrief,
} from "./assistant-briefs.ts";

const base = {
  chinese: true,
  dataSourceLabel: "Orithos 门店账本",
  storeLabel: "Demo 门店",
  timeZone: "Australia/Melbourne",
};

test("structures the weekly sales card and derives a readable display model", () => {
  const view = parseSalesBrief({
    ...base,
    title: "本周销售",
    summary: "Orithos：本周净销售额 $19,594.81，409 笔销售。包含已退销售金额，含适用 GST。\n21 Dec 2026 至 25 Dec 2026（Australia/Melbourne）。",
    periodFrom: "2026-12-21",
    periodTo: "2026-12-25",
    dataAsOf: "2026-12-24T11:40:41.472684Z",
  });
  assert.ok(view);
  assert.equal(view.kind, "sales_brief");
  assert.equal(view.revenue, 19594.81);
  assert.equal(view.transactions, 409);
  assert.equal(view.profit, null);
  assert.equal(view.note, "包含已退销售金额，含适用 GST。");
  assert.equal(formatAud(view.revenue), "A$19,594.81");
  assert.equal(view.meta.periodLabel, "2026.12.21 – 2026.12.25");
  assert.equal(view.meta.timestampLabel, "2026.12.24 22:40");
  assert.equal(view.meta.timeZoneLabel, "墨尔本时间");
});

test("supports the English weekly sales variant", () => {
  const view = parseSalesBrief({
    ...base,
    chinese: false,
    title: "This week's sales",
    summary: "Orithos: net sales $1,234.50 from 18 sales. Net sales include refunds and applicable GST.\n21 Dec 2026 – 27 Dec 2026 (Australia/Melbourne).",
  });
  assert.ok(view);
  assert.equal(view.revenue, 1234.5);
  assert.equal(view.transactions, 18);
  assert.equal(view.note, "Net sales include refunds and applicable GST.");
});

test("reads a canonical English prefetched summary for a Chinese user and still renders Chinese labels", () => {
  const view = parseSalesBrief({
    ...base,
    title: "本周销售",
    summary: "Orithos: net sales $19,594.81 from 409 sales. Net sales include refunds and applicable GST.\n21 Dec 2026 – 25 Dec 2026 (Australia/Melbourne).",
    periodFrom: "2026-12-21",
    periodTo: "2026-12-25",
  });
  assert.ok(view);
  assert.equal(view.chinese, true);
  assert.equal(view.transactions, 409);
  assert.equal(view.note, "包含已退销售金额，含适用 GST。");
});

test("turns a report_sales row into a sales snapshot with profit and transactions", () => {
  const view = parseSalesReportBrief({
    ...base,
    answer: "2026-12-24营业额 AUD 8413.62，毛利 AUD 1274.37（税前营业额减成本）。数据来源：Orithos POS 报表。",
    intent: "report_sales",
    table: {
      columns: ["reportDataStatus", "costAvailable", "grossSales", "transactions", "sales", "grossProfit"],
      rows: [{ reportDataStatus: "available", costAvailable: true, grossSales: 8413.62, transactions: 148, sales: 8413.62, grossProfit: 1274.37, refundTransactions: 0 }],
    },
    periodFrom: "2026-12-24",
    periodTo: "2026-12-24",
    dataAsOf: "2026-12-24T22:40:41.472684+11:00",
  });
  assert.ok(view);
  assert.equal(view.kind, "sales_report");
  assert.equal(view.title, "销售快报");
  assert.equal(view.revenue, 8413.62);
  assert.equal(view.transactions, 148);
  assert.deepEqual(view.profit, { amount: 1274.37, note: "税前营业额 − 成本" });
  assert.equal(view.note, null);
  assert.equal(view.meta.periodLabel, "2026.12.24");
  assert.equal(view.meta.timestampLabel, "2026.12.24 22:40");
});

test("keeps an unavailable gross profit explicit instead of showing zero or inventing a number", () => {
  const view = parseSalesReportBrief({
    ...base,
    answer: "2026-12-24营业额 AUD 8413.62，毛利暂不可用，因为当前账号没有查看成本数据的权限。数据来源：Orithos POS 报表。",
    intent: "report_sales",
    table: { columns: ["sales", "transactions"], rows: [{ sales: 8413.62, transactions: 148 }] },
    periodFrom: "2026-12-24",
  });
  assert.ok(view);
  assert.equal(view.profit?.amount, null);
  assert.match(view.profit?.note ?? "", /当前账号没有查看成本数据的权限/);
});

test("does not treat multi-row or non-sales tables as one headline figure", () => {
  assert.equal(parseSalesReportBrief({
    ...base,
    answer: "营业额 AUD 12.00",
    intent: "report_sales",
    table: { columns: ["sales"], rows: [{ sales: 5 }, { sales: 7 }] },
  }), null);
  assert.equal(parseSalesReportBrief({
    ...base,
    answer: "库存 12 件",
    intent: "report_stock",
    table: { columns: ["stock"], rows: [{ stock: 12 }] },
  }), null);
});

test("structures price-review items with current price, suggested price and status", () => {
  const view = parsePricingBrief({
    ...base,
    dataSourceLabel: null,
    storeLabel: null,
    timeZone: null,
    title: "价格复核建议",
    summary: "以下价格需要复核（目标净毛利约 30%）：",
    itemLabels: [
      "C/DRY 330ML — $4.00（库存需复核）",
      "C/DRY CAN 375ML — $4.00 → 建议 $5.00",
      "RIESLING — 复核成本",
    ],
  });
  assert.ok(view);
  assert.equal(view.targetMarginPct, 30);
  assert.equal(view.items.length, 3);
  assert.deepEqual(view.items[0], { name: "C/DRY 330ML", currentPrice: 4, suggestedPrice: null, status: "库存需复核", deltaPct: null });
  assert.equal(view.items[1].suggestedPrice, 5);
  assert.equal(view.items[1].deltaPct, 25);
  assert.equal(view.items[2].status, "复核成本");
  assert.match(view.guardrail, /不含竞品或市场价/);
  assert.equal(formatAud(view.items[1].suggestedPrice!), "A$5.00");
});

test("supports English price review labels", () => {
  const view = parsePricingBrief({
    ...base,
    chinese: false,
    title: "Price review suggestions",
    summary: "Prices that need review (target ≈35% net margin):",
    itemLabels: ["House Red — $10.00 → suggest $12.50", "House White — $8.00 (review stock)"],
  });
  assert.ok(view);
  assert.equal(view.targetMarginPct, 35);
  assert.equal(view.items[0].suggestedPrice, 12.5);
  assert.equal(view.items[0].status, null);
  assert.equal(view.items[1].status, "review stock");
});

test("structures wine recommendations with badge, price, stock and match", () => {
  const view = parseRecommendationBrief({
    ...base,
    dataSourceLabel: null,
    storeLabel: null,
    timeZone: null,
    title: "品鉴推荐",
    summary: "本店有库存的推荐酒款。",
    cardType: "sommelier",
    items: [
      { name: "ANGOVES ORGANIC MERLOT", badge: "高性价比", price: 0, stockQuantity: 6, matchPct: 91, wineType: "red", varietal: "Merlot", label: "高性价比 — ANGOVES ORGANIC MERLOT — A$0.00" },
      { name: "FIRST DROP UNDER THE GUN BARBERA", badge: "优选", price: 24.99, stockQuantity: 6, matchPct: 94, wineType: "red", varietal: "Barbera", label: "优选 — FIRST DROP UNDER THE GUN BARBERA — A$24.99" },
    ],
  });
  assert.ok(view);
  assert.equal(view.kind, "wine");
  assert.equal(view.items.length, 2);
  assert.equal(view.items[0].price, 0);
  assert.equal(view.items[0].stock, "in");
  assert.equal(view.items[0].matchPct, 91);
  assert.deepEqual(view.items[0].tags, ["红葡萄酒", "Merlot"]);
  assert.equal(formatAud(view.items[1].price!), "A$24.99");
});

test("supports grocery recommendations and a label-only fallback shape", () => {
  const grocery = parseRecommendationBrief({
    ...base,
    title: "商品推荐",
    summary: "本店有库存的推荐商品。",
    cardType: "recommend",
    items: [
      { name: "Sea Salt Chips", badge: "超值", price: 5, stockQuantity: 0, saleQuantity: 2, promotionName: "周末特价", promotionEndsAt: "2026-12-28", label: "超值 — Sea Salt Chips — A$5.00 (AUD, GST included)（2 件此价）（缺货）" },
    ],
  });
  assert.ok(grocery);
  assert.equal(grocery.kind, "grocery");
  assert.equal(grocery.items[0].stock, "out");
  assert.equal(grocery.items[0].saleQuantity, 2);
  assert.match(grocery.items[0].note ?? "", /周末特价/);

  const labelOnly = parseRecommendationBrief({
    ...base,
    title: "品鉴推荐",
    summary: "本店有库存的推荐酒款。",
    cardType: "sommelier",
    items: [{ label: "优选 — HOUSE SHIRAZ — A$18.50" }],
  });
  assert.ok(labelOnly);
  assert.equal(labelOnly.items[0].name, "HOUSE SHIRAZ");
  assert.equal(labelOnly.items[0].price, 18.5);
  assert.equal(labelOnly.items[0].badge, "优选");
});

test("structures product-count answers and falls back when no count is parseable", () => {
  const zh = parseProductCountBrief({ ...base, title: "商品目录", summary: "本店商品目录共有 5073 个可售商品。" });
  assert.ok(zh);
  assert.equal(zh.count, 5073);
  assert.equal(zh.title, "商品目录");
  const en = parseProductCountBrief({ ...base, chinese: false, title: "Product catalogue", summary: "There are 5,073 sellable products in this catalogue." });
  assert.equal(en?.count, 5073);
  assert.equal(parseProductCountBrief({ ...base, title: "商品目录", summary: "暂时无法获取商品总数。" }), null);
});

test("turns a ranked-product report table into one display model", () => {
  const view = parseRankingBrief({
    ...base,
    intent: "report_top_product",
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
    periodFrom: "2026-12-01",
    periodTo: "2026-12-25",
    dataAsOf: "2026-12-24T18:55:17Z",
  });
  assert.ok(view);
  assert.equal(view.kind, "product_units");
  assert.equal(view.title, "单品销量排行");
  assert.equal(view.subtitle, "按售出件数排序，销售额含 GST。");
  assert.deepEqual(view.items, [{ name: "CARLTON DRAUGHT CAN 375ML", unitsSold: 407, salesAmount: 1215.68 }]);
  assert.equal(view.meta.periodLabel, "2026.12.01 – 2026.12.25");
  assert.equal(view.meta.timestampLabel, "2026.12.25 05:55");
  assert.equal(view.meta.sourceLabel, "Orithos 门店账本");
});

test("structures revenue and category rankings and ignores other report shapes", () => {
  const revenue = parseRankingBrief({
    ...base,
    chinese: false,
    intent: "report_top_product_revenue",
    table: { columns: ["name", "units_sold", "sales_amount"], rows: [{ name: "A", units_sold: "2", sales_amount: "50.5" }] },
  });
  assert.equal(revenue?.kind, "product_revenue");
  assert.equal(revenue?.title, "Top products by sales");
  assert.equal(revenue?.items[0].salesAmount, 50.5);

  const categories = parseRankingBrief({
    ...base,
    intent: "report_top_category",
    table: { columns: ["category", "units_sold", "sales_amount"], rows: [{ category: "Wine", units_sold: 180, sales_amount: 3600 }] },
  });
  assert.equal(categories?.kind, "category_units");
  assert.equal(categories?.items[0].name, "Wine");

  assert.equal(parseRankingBrief({ ...base, intent: "report_sales", table: { columns: ["name"], rows: [{ name: "A" }] } }), null);
  assert.equal(parseRankingBrief({ ...base, intent: "report_top_product", table: { columns: ["name"], rows: [] } }), null);
  assert.equal(parseRankingBrief({ ...base, intent: "report_top_product", table: { columns: ["units_sold"], rows: [{ units_sold: 2 }] } }), null);
});

test("brief provenance normalizes ranges and store-local timestamps once", () => {
  const meta = buildBriefMeta({
    ...base,
    periodFrom: "2026-12-21T00:00:00+11:00",
    periodTo: "2026-12-25",
    dataAsOf: "2026-12-23T15:00:00Z",
  });
  assert.equal(meta.periodLabel, "2026.12.21 – 2026.12.25");
  assert.equal(meta.timestampLabel, "2026.12.24 02:00");
  assert.equal(meta.timeZoneLabel, "墨尔本时间");
  assert.equal(meta.sourceLabel, "Orithos 门店账本");
  assert.equal(meta.storeLabel, "Demo 门店");
});
