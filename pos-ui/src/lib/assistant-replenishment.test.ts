import assert from "node:assert/strict";
import test from "node:test";
import {
  formatReplenishmentRange,
  formatReplenishmentTimestamp,
  parseReplenishmentBrief,
  replenishmentTimeZoneLabel,
  type ReplenishmentBriefInput,
} from "./assistant-replenishment.ts";

const zhSource = [
  "数据来源：Orithos POS 销售与库存账本；商品范围：本店全部纳入库存管理的商品；销售窗口：2026-10-30 至 2026-12-24（最近 28 天与此前 28 天对比；两段均有销量时按 70%/30% 加权，门店时区 Australia/Melbourne）；销售数据更新时间：2026-12-24T12:42:05.859335Z；库存最新更新时间：2026-12-24T01:19:49.949831Z。库存缺失、为负或超过 24 小时未更新的商品不生成订购数量；节假日和门店活动日历未纳入。",
].join("");

const zhSummary = [
  "建议补货（覆盖 21 天）：213 个商品需要补货。",
  zhSource,
  "",
  "打开补货页面审核数量并确认订单。",
  "",
  "部分商品因数据不全暂未纳入：FARM/UN YGT GRK STYL 500G: supplier unavailable, Abbott's Rustic White Bread 700g: supplier unavailable, Abbott's Farmhouse Wholemeal Bread 750g: supplier unavailable. 数据缺口：库存为负数或库存资料缺失、过期 18 项；供应商资料不完整 5 项。请更新库存记录并补齐供应商资料后重试。 另有 1 项缺少有效采购成本，请补齐成本记录。",
].join("\n");

const zhItems = [
  "PURA LIGHT START 1L — 建议订购 78（当前缺货）；供应商交期未记录，到货时间未知",
  "PURA FULL CREAM 2L — 建议订购 72（当前缺货）；供应商交期未记录，到货时间未知",
  "PURA FULL CREAM 1L — 建议订购 65（当前缺货）；供应商交期未记录，到货时间未知",
];

const zhInput: ReplenishmentBriefInput = {
  chinese: true,
  title: "补货建议",
  summary: zhSummary,
  itemLabels: zhItems,
  reportTimeZone: "Australia/Melbourne",
  reportDataStatus: "incomplete",
  cardStatus: "partial",
};

test("structures the Chinese replenishment answer into decision metrics and readable data gaps", () => {
  const view = parseReplenishmentBrief(zhInput);
  assert.ok(view);
  assert.equal(view.title, "补货建议");
  assert.equal(view.count, 213);
  assert.equal(view.coverageDays, 21);
  assert.deepEqual(view.quality?.counts, { inventory: 18, supplier: 5, cost: 1 });
  assert.equal(view.quality?.total, 24);
  assert.equal(view.quality?.title, "部分商品暂未纳入建议");
  assert.match(view.quality?.note ?? "", /24 项资料待补齐/);
  assert.equal(
    view.quality?.action,
    "请更新库存记录并补齐供应商资料后重试。另有 1 项缺少有效采购成本，请补齐成本记录。",
  );
  assert.deepEqual(view.quality?.excluded, [
    { name: "FARM/UN YGT GRK STYL 500G", reason: "供应商资料不可用" },
    { name: "Abbott's Rustic White Bread 700g", reason: "供应商资料不可用" },
    { name: "Abbott's Farmhouse Wholemeal Bread 750g", reason: "供应商资料不可用" },
  ]);
  assert.deepEqual(view.items.map((item) => [item.name, item.quantity, item.stock?.kind]), [
    ["PURA LIGHT START 1L", "78", "out"],
    ["PURA FULL CREAM 2L", "72", "out"],
    ["PURA FULL CREAM 1L", "65", "out"],
  ]);
  assert.equal(view.items[0].leadTimeLabel, "交期未记录，到货时间未知");
});

test("extracts concise store-local timestamps, sales window and methodology", () => {
  const view = parseReplenishmentBrief(zhInput);
  assert.ok(view);
  assert.equal(view.provenance.sourceLabel, "Orithos POS 销售与库存账本");
  assert.equal(view.provenance.scope, "本店全部纳入库存管理的商品");
  assert.equal(view.provenance.comparison, "最近 28 天与此前 28 天对比；两段均有销量时按 70%/30% 加权");
  assert.equal(view.provenance.timeZone, "Australia/Melbourne");
  assert.equal(view.provenance.periodFrom, "2026-10-30");
  assert.equal(view.provenance.periodTo, "2026-12-24");
  assert.equal(view.provenance.salesUpdatedAt, "2026-12-24T12:42:05.859335Z");
  assert.equal(view.provenance.inventoryUpdatedAt, "2026-12-24T01:19:49.949831Z");
  assert.equal(view.provenance.sourceParsedFully, true);
  assert.match(view.provenance.caveat ?? "", /24 小时未更新/);
  assert.equal(formatReplenishmentTimestamp(view.provenance.salesUpdatedAt!, view.provenance.timeZone, true), "2026.12.24 23:42");
  assert.equal(formatReplenishmentTimestamp(view.provenance.inventoryUpdatedAt!, view.provenance.timeZone, true), "2026.12.24 12:19");
  assert.equal(formatReplenishmentRange(view.provenance.periodFrom, view.provenance.periodTo, true), "2026.10.30 – 2026.12.24");
  assert.equal(replenishmentTimeZoneLabel(view.provenance.timeZone, true), "墨尔本时间");
  assert.equal(replenishmentTimeZoneLabel(view.provenance.timeZone, false), "Melbourne time");
});

test("formats store-time timestamps across daylight saving without changing the instant", () => {
  assert.equal(formatReplenishmentTimestamp("2026-11-23T15:00:00Z", "Australia/Melbourne", true), "2026.11.24 02:00");
  assert.equal(formatReplenishmentTimestamp("2026-07-23T15:00:00Z", "Australia/Melbourne", true), "2026.07.24 01:00");
  assert.equal(formatReplenishmentTimestamp("2026-07-23T15:00:00Z", "Australia/Melbourne", false), "24 Jul 2026, 01:00");
  assert.equal(formatReplenishmentTimestamp("invalid", "Australia/Melbourne", true), "invalid");
  assert.equal(formatReplenishmentTimestamp("2026-12-24T12:42:05Z", "Invalid/Timezone", true), "2026-12-24T12:42:05Z");
});

test("parses case packs, stock cover, supplier lead time and estimated arrival", () => {
  const view = parseReplenishmentBrief({
    chinese: true,
    title: "补货建议",
    summary: "全店扫描（销售期间 2026-10-01 to 2026-11-13 (Australia/Melbourne)）：4 个 SKU 有建议量（覆盖 21 天）；1 个需核对资料，暂未纳入。",
    itemLabels: [
      "Beer — 建议 24 件 · 1 箱 × 每箱 24 件 · 当前缺货 · 供应商记录交期约 3 天（不是确认到货日期） · 预计到货日期 2026-11-16",
      "Cider — 建议订购 12（2 箱，每箱 6 件）（约剩 5.2 天）；供应商记录交期约 7 天（不是确认到货日期）",
    ],
    reportTimeZone: "Australia/Melbourne",
    reportPeriodFrom: "2026-10-01",
    reportPeriodTo: "2026-11-13",
    reportDataStatus: "available",
    dataAsOf: "2026-11-13T01:00:00Z",
  });
  assert.ok(view);
  assert.equal(view.count, 4);
  assert.equal(view.coverageDays, 21);
  assert.equal(view.items[0].pack, "1 箱 × 每箱 24 件");
  assert.equal(view.items[0].leadTimeLabel, "交期约 3 天");
  assert.equal(view.items[0].leadTimeDetail, "非确认到货日期");
  assert.equal(view.items[0].arrivalDate, "2026-11-16");
  assert.equal(view.items[1].pack, "2 箱，每箱 6 件");
  assert.deepEqual(view.items[1].stock, { kind: "low", label: "约可售 5.2 天" });
  assert.equal(view.items[1].leadTimeLabel, "交期约 7 天");
  assert.equal(view.items[1].arrivalDate, null);
  assert.equal(view.provenance.sourceParsedFully, false);
});

test("reads the frontend operations-preview card variant and its gap counts", () => {
  const summary = [
    "优先补货：",
    "• Beer — 建议 24 件 · 1 箱 × 每箱 24 件 · 当前缺货",
    "",
    "全店扫描（销售期间 2026-10-01 to 2026-11-13 (Australia/Melbourne)）：4 个 SKU 有建议量（覆盖 21 天）；3 个需核对资料，暂未纳入。",
    "2 个商品的库存需核对，0 个商品缺少供应商资料。另有 1 个商品缺少有效采购成本。",
    "报表数据不完整，请人工复核。",
    "负库存优先复核：Milk 1L、Bread 700g",
  ].join("\n");
  const view = parseReplenishmentBrief({
    chinese: true,
    title: "补货建议",
    summary,
    itemLabels: ["Beer — 建议 24 件 · 1 箱 × 每箱 24 件 · 当前缺货"],
    dataSourceLabel: "Orithos 门店账本",
    storeLabel: "SKR 门店",
    dataAsOf: "2026-11-13T01:00:00Z",
    reportPeriodFrom: "2026-10-01",
    reportPeriodTo: "2026-11-13",
    reportTimeZone: "Australia/Melbourne",
    reportDataStatus: "incomplete",
    cardStatus: "partial",
    inventoryGapCount: 2,
    supplierGapCount: 0,
  });
  assert.ok(view);
  assert.equal(view.count, 4);
  assert.equal(view.coverageDays, 21);
  assert.equal(view.items.length, 1);
  assert.equal(view.items[0].name, "Beer");
  assert.equal(view.items[0].quantity, "24");
  assert.equal(view.items[0].pack, "1 箱 × 每箱 24 件");
  assert.deepEqual(view.quality?.counts, { inventory: 2, supplier: 0, cost: 1 });
  assert.equal(view.quality?.total, 3);
  assert.match(view.quality?.action ?? "", /^请更新库存记录后重试。另有 1 项缺少有效采购成本/);
  assert.deepEqual(view.quality?.excluded.map((item) => item.name), ["Milk 1L", "Bread 700g"]);
  assert.equal(view.provenance.sourceLabel, "Orithos 门店账本");
  assert.equal(view.provenance.storeLabel, "SKR 门店");
  assert.deepEqual(view.provenance.timestamps, [{ kind: "data", value: "2026-11-13T01:00:00Z" }]);
  assert.equal(formatReplenishmentRange(view.provenance.periodFrom, view.provenance.periodTo, true), "2026.10.01 – 2026.11.13");
});

test("supports English answers without leaking internal wording into the visible summary", () => {
  const summary = [
    "Top restock suggestions (21d cover): 1 item need order.",
    "Source: Orithos POS sales and inventory ledger; scope: all inventory-tracked store products; sales window 2026-10-30 to 2026-12-24 (latest 28 days compared with the prior 28 days; weighted 70/30 when both have sales, store timezone Australia/Melbourne); sales data updated 2026-12-24T12:42:05.859335Z; latest inventory update 2026-12-24T01:19:49.949831Z. Items with missing, negative, or over-24-hour-old inventory are excluded from quantities; public holidays and store events are not included.",
    "",
    "Tap below to review quantities and confirm any order.",
    "",
    "Some items are excluded pending data review: Beer: inventory data stale, Bread: supplier unavailable. Data gaps: inventory is negative, stale or missing required data for 1 item; supplier details are incomplete for 1 item. Update inventory and complete supplier records, then retry. 1 product(s) need a positive recorded purchase cost before ordering.",
  ].join("\n");
  const view = parseReplenishmentBrief({
    chinese: false,
    title: "Replenishment suggestions",
    summary,
    itemLabels: ["Beer — order 24 (2 cases of 12 units) (out of stock); supplier lead time not recorded, arrival timing unknown"],
    reportTimeZone: "Australia/Melbourne",
    reportDataStatus: "incomplete",
    cardStatus: "partial",
  });
  assert.ok(view);
  assert.equal(view.count, 1);
  assert.equal(view.coverageDays, 21);
  assert.equal(view.items[0].name, "Beer");
  assert.equal(view.items[0].unit, "units");
  assert.equal(view.items[0].pack, "2 cases of 12 units");
  assert.deepEqual(view.items[0].stock, { kind: "out", label: "Out of stock" });
  assert.equal(view.items[0].leadTimeLabel, "Lead time not recorded; arrival unknown");
  assert.deepEqual(view.quality?.counts, { inventory: 1, supplier: 1, cost: 1 });
  assert.equal(view.quality?.excluded.length, 2);
  assert.equal(view.quality?.excluded[0].reason, "Inventory data stale");
  assert.match(view.quality?.action ?? "", /^Update inventory records and complete supplier details, then retry\. Also add a recorded purchase cost for 1 item\.$/);
  assert.equal(view.provenance.sourceLabel, "Orithos POS sales and inventory ledger");
  assert.equal(view.provenance.scope, "all inventory-tracked store products");
  assert.equal(view.provenance.sourceParsedFully, true);
  assert.equal(formatReplenishmentTimestamp(view.provenance.salesUpdatedAt!, view.provenance.timeZone, false), "24 Dec 2026, 23:42");
  assert.equal(formatReplenishmentRange("2026-10-30", "2026-12-24", false), "30 Oct 2026 – 24 Dec 2026");
});

test("falls back to the generic card for unknown, empty or non-quantified answers", () => {
  assert.equal(parseReplenishmentBrief({ chinese: true, title: "补货建议", summary: "补货建议暂不可用，请稍后重试。" }), null);
  assert.equal(parseReplenishmentBrief({ chinese: true, title: "补货建议", summary: "建议补货（覆盖 21 天）：0 个商品需要补货。" }), null);
  assert.equal(parseReplenishmentBrief({ chinese: false, title: "Replenishment suggestions", summary: "No restock quantities are suggested right now." }), null);
});

test("keeps a partial report without gap counts as a quality notice rather than inventing categories", () => {
  const view = parseReplenishmentBrief({
    chinese: true,
    title: "补货建议",
    summary: "建议补货（覆盖 21 天）：8 个商品需要补货。报表数据不完整，请人工复核。",
    reportDataStatus: "incomplete",
  });
  assert.ok(view);
  assert.deepEqual(view.quality?.counts, { inventory: 0, supplier: 0, cost: 0 });
  assert.equal(view.quality?.total, 0);
  assert.equal(view.quality?.note, "报表数据不完整，请人工复核。");
  assert.equal(view.quality?.action, null);
});
