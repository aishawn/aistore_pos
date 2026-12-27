import assert from "node:assert/strict";
import test from "node:test";
import type { AssistantAnswerPart } from "@/lib/api";
import { countRenderedCompoundParts, expandAssistantAnswerParts } from "./assistant-compound.ts";

const replenishmentCard: NonNullable<AssistantAnswerPart["cards"]>[number] = {
  type: "replenishment",
  title: "补货建议",
  status: "ready",
  items: [{ name: "Shiraz", suggestedQuantity: 6 }],
};

test("expands each compound clause into its own structured assistant message", () => {
  const parts: AssistantAnswerPart[] = [
    {
      index: 1,
      question: "昨天整体的销量如何",
      intent: "report_sales",
      answer: "昨天销量不错。",
      slots: { from: "2026-12-26", to: "2026-12-26" },
      cards: [],
      reportId: 81,
      table: { columns: ["date", "sales"], rows: [{ date: "2026-12-26", sales: 123 }] },
      source: "fast_path",
      dataAsOf: "2026-12-27T01:00:00Z",
      dataSource: "orithos_ledger",
      storeScope: "current_authenticated_store",
      reportPeriodFrom: "2026-12-26",
      reportPeriodTo: "2026-12-26",
      reportTimeZone: "Australia/Melbourne",
      reportDataStatus: "available",
      evidence: null,
    },
    {
      index: 2,
      question: "卖的最好是哪些",
      intent: "report_sales",
      answer: "销量排行已返回。",
      slots: { from: "2026-12-26", to: "2026-12-26" },
      cards: [],
      reportId: 82,
      table: { columns: ["name", "qty"], rows: [{ name: "Shiraz", qty: 5 }] },
      source: "fast_path",
      dataAsOf: "2026-12-27T01:00:00Z",
      dataSource: "orithos_ledger",
      storeScope: "current_authenticated_store",
      reportPeriodFrom: "2026-12-26",
      reportPeriodTo: "2026-12-26",
      reportTimeZone: "Australia/Melbourne",
      reportDataStatus: "available",
      evidence: null,
    },
    {
      index: 3,
      question: "明天要进货进哪些",
      intent: "replenishment",
      answer: "建议补货如下。",
      slots: {},
      cards: [replenishmentCard],
      source: "fast_path",
      dataAsOf: "2026-12-27T01:00:00Z",
      dataSource: "orithos_ledger",
      storeScope: "current_authenticated_store",
      reportTimeZone: "Australia/Melbourne",
      reportDataStatus: "available",
      evidence: null,
    },
  ];

  const views = expandAssistantAnswerParts(parts);

  assert.equal(views.length, 3);
  assert.deepEqual(views.map((view) => view.compoundPartIndex), [1, 2, 3]);
  assert.deepEqual(views.map((view) => view.question), [
    "昨天整体的销量如何",
    "卖的最好是哪些",
    "明天要进货进哪些",
  ]);
  assert.equal(views[0].intent, "report_sales");
  assert.equal(views[0].reportId, 81);
  assert.equal(views[0].table?.rows.length, 1);
  assert.equal(views[0].reportPeriodRange, "2026-12-26");
  assert.equal(views[0].reportPeriodFrom, "2026-12-26");
  assert.equal(views[0].reportPeriodTo, "2026-12-26");
  assert.equal(views[0].requestedDateRange, "2026-12-26");
  assert.equal(views[1].reportId, 82);
  assert.equal(views[2].intent, "replenishment");
  assert.deepEqual(views[2].cards, [replenishmentCard]);
  assert.equal(views[2].reportDataStatus, "available");
  assert.equal(views[2].storeScope, "current_authenticated_store");
  assert.equal(views[2].reportTimeZone, "Australia/Melbourne");
});

test("uses part index as the visible numbering and keeps failed clauses retryable", () => {
  const views = expandAssistantAnswerParts([
    {
      index: 3,
      question: "明天要进货进哪些",
      intent: "unavailable",
      answer: "这个问题暂时无法查询，请稍后单独重试。",
      failed: true,
      evidence: null,
    },
  ]);

  assert.equal(views[0].compoundPartIndex, 3);
  assert.equal(views[0].retryQuestion, "明天要进货进哪些");
  assert.deepEqual(views[0].cards, []);
  assert.equal(views[0].table, null);
  assert.equal(views[0].reportPeriodRange, null);
});

test("uses card retryability for a ready clause with an unavailable card", () => {
  const views = expandAssistantAnswerParts([
    {
      index: 1,
      question: "哪些商品库存偏低？",
      intent: "replenishment",
      answer: "补货卡片暂时不可用。",
      cards: [{ type: "replenishment", title: "补货建议", status: "unavailable" }],
      evidence: null,
    },
    {
      index: 2,
      question: "昨天销量如何",
      intent: "report_sales",
      answer: "销量已返回。",
      cards: [{ type: "replenishment", title: "非重试卡片", status: "unavailable", retryable: false }],
      evidence: null,
    },
  ]);

  assert.equal(views[0].retryQuestion, "哪些商品库存偏低？");
  assert.equal(views[1].retryQuestion, null);
  assert.deepEqual(expandAssistantAnswerParts(null), []);
  assert.deepEqual(expandAssistantAnswerParts([]), []);
});

test("counts only rendered compound clauses by their persisted assistant message id", () => {
  const counts = countRenderedCompoundParts([
    { assistantMessageId: 500, compoundPartIndex: 1 },
    { assistantMessageId: 500, compoundPartIndex: 2 },
    { assistantMessageId: 500, compoundPartIndex: 3 },
    { assistantMessageId: 500, compoundPartIndex: null },
    { assistantMessageId: null, compoundPartIndex: 1 },
    { assistantMessageId: 501, compoundPartIndex: 1 },
    { assistantMessageId: null, compoundPartIndex: null },
  ]);

  assert.deepEqual([...counts.entries()], [[500, 3], [501, 1]]);
  assert.deepEqual([...countRenderedCompoundParts([]).entries()], []);
});
