import assert from "node:assert/strict";
import { test } from "node:test";
import type { AiManagerDailyBriefCard } from "./api.ts";
import {
  aiOnlyAskHref,
  aiOnlyAttentionCardIdFromSearch,
  aiOnlyCoveragePercent,
  aiOnlyDailyBriefVisible,
  aiOnlyDraftFromSearch,
  aiOnlyMoney,
  attentionAskQuestion,
  buildAiOnlyMetrics,
  changePct,
  comparisonPeriod,
} from "./ai-only-dashboard.ts";

test("comparison periods follow the latest recorded business date, not today", () => {
  assert.deepEqual(comparisonPeriod("2026-03-03", 7), {
    from: "2026-02-25",
    to: "2026-03-03",
    priorFrom: "2026-02-18",
    priorTo: "2026-02-24",
    days: 7,
  });
  assert.equal(comparisonPeriod("", 7), null);
  assert.equal(comparisonPeriod("not-a-date", 7), null);
});

test("a missing or zero prior value does not become a percentage", () => {
  assert.equal(changePct(120, 100), 20);
  assert.equal(changePct(50, 100), -50);
  assert.equal(changePct(10, 0), null);
  assert.equal(changePct(null, 100), null);
  assert.equal(changePct(100, null), null);
  assert.equal(aiOnlyMoney(null), "Not available");
  assert.equal(aiOnlyMoney(0), "$0.00");
});

test("the four AI-only metrics compare against the previous period without inventing profit", () => {
  const metrics = buildAiOnlyMetrics(
    { revenue: 1000, transactions: 10, averageSale: 100, grossProfit: null },
    { revenue: 800, transactions: 8, averageSale: 100, grossProfit: 200 },
    7,
  );
  assert.deepEqual(metrics.map((item) => item.key), ["takings", "sales", "averageSale", "grossProfit"]);
  assert.equal(metrics[0].changePct, 25);
  assert.equal(metrics[1].changePct, 25);
  assert.equal(metrics[2].changePct, 0);
  assert.equal(metrics[3].available, false);
  assert.equal(metrics[3].display, "Not available");
  assert.equal(metrics[3].changePct, null);
});

test("a KPI link prefills a question and preserves every character through URL encoding", () => {
  const question = "Why is takings up 25.0% vs last week? Include A$ & GST.";
  const href = aiOnlyAskHref(question);
  assert.ok(href.startsWith("/assistant?ask="));
  assert.equal(new URLSearchParams(href.slice(href.indexOf("?"))).get("ask"), question);
  assert.ok(!href.includes("?ask=Why "));
});

test("the assistant draft comes from ask, is trimmed, and never overrides history", () => {
  assert.equal(aiOnlyDraftFromSearch("?ask=Why%20did%20sales%20change%3F"), "Why did sales change?");
  assert.equal(aiOnlyDraftFromSearch("?ask=%20%20"), null);
  assert.equal(aiOnlyDraftFromSearch("?chat=thread-1&ask=ignored"), null);
  assert.equal(aiOnlyDraftFromSearch(`?ask=${"x".repeat(2500)}`)?.length, 2000);
});

test("AI Today links carry the review-card id without trusting or losing client context", () => {
  const href = aiOnlyAskHref("Why was this flagged?", "product-132-recent_sales_no_stock");
  const params = new URLSearchParams(href.slice(href.indexOf("?")));
  assert.equal(params.get("ask"), "Why was this flagged?");
  assert.equal(params.get("attentionCardId"), "product-132-recent_sales_no_stock");
  assert.equal(aiOnlyAttentionCardIdFromSearch(href), "product-132-recent_sales_no_stock");
  assert.equal(aiOnlyAttentionCardIdFromSearch("?attentionCardId=%20%20"), null);
  assert.equal(aiOnlyAttentionCardIdFromSearch("?attentionCardId=x&chat=12"), null);
  assert.equal(aiOnlyAttentionCardIdFromSearch(`?attentionCardId=${"a".repeat(200)}`)?.length, 160);
  assert.equal(aiOnlyAttentionCardIdFromSearch(aiOnlyAskHref("No card here")), null);
});

test("coverage is truncated and never displayed as 100% when records are missing", () => {
  assert.equal(aiOnlyCoveragePercent(0.998344979771975), "99.83%");
  assert.equal(aiOnlyCoveragePercent(0.999999), "99.99%");
  assert.equal(aiOnlyCoveragePercent(0), "0%");
  assert.equal(aiOnlyCoveragePercent(1), "100%");
  assert.equal(aiOnlyCoveragePercent(Number.NaN), "");
});

test("AI-only shows the assistant daily brief only while AI access is active", () => {
  assert.equal(aiOnlyDailyBriefVisible({ trial: { status: "TRIAL" } }), true);
  assert.equal(aiOnlyDailyBriefVisible({ trial: { status: "NOT_STARTED" } }), false);
  assert.equal(aiOnlyDailyBriefVisible({ trial: { status: "EXPIRED" } }), false);
  assert.equal(aiOnlyDailyBriefVisible({ trial: null }), false);
  assert.equal(aiOnlyDailyBriefVisible(null), false);
  assert.equal(aiOnlyDailyBriefVisible(undefined), false);
});

test("attention questions use product context instead of the POS action label", () => {
  const card: AiManagerDailyBriefCard = {
    id: "p-1",
    type: "RECENT_SALES_NO_STOCK",
    priority: 2,
    titleEn: "Recent sales, no stock",
    titleZh: "",
    summaryEn: "Recent sales exist while recorded stock is zero.",
    summaryZh: "",
    productId: 1,
    productName: "Pale Ale",
    evidence: {},
    detailsHref: "/products",
    actionEn: "Review in POS",
    actionZh: "",
    requiresReview: true,
  };
  const question = attentionAskQuestion(card);
  assert.match(question, /Pale Ale/);
  assert.match(question, /What should I do next/);
  assert.doesNotMatch(question, /Review in POS/);
});
