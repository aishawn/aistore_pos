import test from "node:test";
import assert from "node:assert/strict";

import {
  buildAnswerBrief,
  buildAnswerBriefs,
  uncoveredAnswerCards,
} from "../extension/lib/answer-brief.js";
import { resolveStoreAction } from "../extension/lib/actions.js";
import { storageSafeResponse } from "../extension/lib/format.js";
import { MESSAGES } from "../extension/lib/i18n.js";

const multilingualResponse = {
  answer: "补货、价格复核与推荐。",
  dataSource: "orithos_ledger",
  reportPeriodFrom: "2026-12-01",
  reportPeriodTo: "2026-12-30",
  reportTimeZone: "Australia/Melbourne",
  cards: [
    {
      type: "replenishment",
      title: "补货建议",
      summary: "建议补货（覆盖 21 天）：199 个商品需要补货。",
      status: "partial",
      items: [{
        label: "PURA LIGHT START 1L — 建议订购 77（当前缺货）；供应商交期未记录，到货时间未知",
      }],
    },
    {
      type: "pricing",
      title: "价格复核建议",
      summary: "以下价格需要复核（目标净毛利约 30%）：",
      items: [{ label: "C/DRY 330ML — $4.00（库存需复核）" }],
    },
    {
      type: "sommelier",
      title: "品鉴推荐",
      summary: "推荐酒款。",
      items: [{ name: "HOUSE SHIRAZ", badge: "优选", price: 18.5, stockQuantity: 3, label: "优选 — HOUSE SHIRAZ — A$18.50" }],
    },
    {
      type: "product_count",
      title: "商品目录",
      summary: "共有 42 个可售商品。",
    },
  ],
};

test("all structured briefs are built, in the same priority order as the single-brief entry point", () => {
  const briefs = buildAnswerBriefs(multilingualResponse, "zh");
  assert.deepEqual(briefs.map((brief) => brief.kind), ["replenishment", "pricing", "wine", "product_count"]);
  assert.equal(buildAnswerBrief(multilingualResponse, "zh")?.kind, "replenishment");
  assert.deepEqual(buildAnswerBriefs(null, "zh"), []);
});

test("generic cards consumed by a brief are dropped exactly once, leftovers keep their order", () => {
  const cards = multilingualResponse.cards;
  const briefs = buildAnswerBriefs(multilingualResponse, "zh");
  const leftovers = uncoveredAnswerCards(cards, briefs);
  assert.deepEqual(leftovers, []);

  const extras = [
    ...cards,
    { type: "pricing", title: "Second pricing card", items: [] },
    { type: "orders", title: "Recent orders", items: [] },
  ];
  const kept = uncoveredAnswerCards(extras, briefs);
  assert.deepEqual(kept.map((card) => card.title), ["Second pricing card", "Recent orders"]);
  assert.deepEqual(uncoveredAnswerCards(extras, []), extras);
});

test("storageSafeResponse keeps follow-ups, report id, clarification, part metadata and card quality counts", () => {
  const compact = storageSafeResponse({
    answer: "Which store?",
    reportId: 21741,
    source: "llm",
    assistantMessageId: 88,
    storeScope: "all",
    clarificationRequired: true,
    clarifyingQuestion: " 哪个门店？ ",
    suggestedFollowUps: [" 看看库存 ", "", "看销量", "a", "b", "c"],
    cards: [{
      type: "replenishment",
      title: "Replenishment suggestions",
      summary: "partial",
      source: "orithos_replenishment",
      generatedAt: "2026-12-30T00:00:00Z",
      retryable: true,
      inventoryGapCount: 3,
      supplierGapCount: 2,
      costGapCount: 1,
      recentDemandGapCount: 4,
      actionableItemCount: 12,
      toOrderUnits: 340,
      urgentStockoutCount: 5,
      items: [],
    }],
    parts: [{
      index: 0,
      question: "最近采购单",
      answer: "最近 20 张",
      intent: "purchase_orders",
      reportId: 9,
      source: "fast_path",
      dataAsOf: "2026-12-30T00:10:00Z",
      dataSource: "orithos_ledger",
      storeScope: "store",
      reportPeriodFrom: "2026-12-01",
      reportPeriodTo: "2026-12-30",
      reportTimeZone: "Australia/Melbourne",
      reportDataStatus: "complete",
    }],
  });
  const restored = JSON.parse(JSON.stringify(compact));
  assert.equal(restored.reportId, 21741);
  assert.equal(restored.clarificationRequired, true);
  assert.equal(restored.clarifyingQuestion.trim(), "哪个门店？");
  assert.deepEqual(restored.suggestedFollowUps, ["看看库存", "看销量", "a", "b"]);
  assert.equal(restored.assistantMessageId, 88);
  assert.equal(restored.storeScope, "all");
  assert.equal(restored.source, "llm");
  const card = restored.cards[0];
  assert.equal(card.retryable, true);
  assert.equal(card.source, "orithos_replenishment");
  assert.equal(card.generatedAt, "2026-12-30T00:00:00Z");
  assert.equal(card.inventoryGapCount, 3);
  assert.equal(card.supplierGapCount, 2);
  assert.equal(card.costGapCount, 1);
  assert.equal(card.recentDemandGapCount, 4);
  assert.equal(card.actionableItemCount, 12);
  assert.equal(card.toOrderUnits, 340);
  assert.equal(card.urgentStockoutCount, 5);
  const part = restored.parts[0];
  assert.equal(part.intent, "purchase_orders");
  assert.equal(part.reportId, 9);
  assert.equal(part.dataSource, "orithos_ledger");
  assert.equal(part.dataAsOf, "2026-12-30T00:10:00Z");
  assert.equal(part.storeScope, "store");
  assert.equal(part.reportPeriodFrom, "2026-12-01");
  assert.equal(part.reportPeriodTo, "2026-12-30");
  assert.equal(part.reportTimeZone, "Australia/Melbourne");
  assert.equal(part.reportDataStatus, "complete");

  const plain = storageSafeResponse({ answer: "ok", cards: [{ title: "plain" }] });
  assert.equal(plain.cards[0].inventoryGapCount, null);
  assert.equal(plain.cards[0].retryable, false);
  assert.deepEqual(plain.suggestedFollowUps, []);
  assert.equal(plain.reportId, null);
});

test("store actions allow generated AI report links only with a numeric id", () => {
  const session = { store: "skr", accessToken: "test-token" };
  const action = resolveStoreAction(session, "/reports/ai/21741?from=assistant", "View full report");
  assert.equal(action.routeId, "/reports/ai/21741");
  assert.equal(action.url, "https://skr.orithos.com.au/reports/ai/21741?from=assistant");
  for (const route of [
    "/reports/ai/abc",
    "/reports/ai/21741/extra",
    "/reports/ai/21741/../products",
    "https://evil.example/reports/ai/21741",
  ]) {
    assert.equal(resolveStoreAction(session, route), null, route);
  }
});

test("new Web-parity labels exist in both languages", () => {
  for (const language of ["en", "zh"]) {
    assert.ok(MESSAGES[language].viewFullReport.trim().length > 0);
    assert.ok(MESSAGES[language].followUpsLabel.trim().length > 0);
  }
});
