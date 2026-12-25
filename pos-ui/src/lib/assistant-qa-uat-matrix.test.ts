import { test } from "node:test";
import assert from "node:assert/strict";
import {
  ASSISTANT_QA_UAT_CASES,
  ASSISTANT_QA_FAIL_COPY,
  assistantQaBudgetMs,
} from "./assistant-qa-uat-matrix.ts";

test("UAT matrix covers operations and model paths with explicit budgets", () => {
  assert.ok(ASSISTANT_QA_UAT_CASES.length >= 6);
  for (const item of ASSISTANT_QA_UAT_CASES) {
    assert.match(item.id, /^[a-z0-9_]+$/);
    assert.ok(item.heroButton || item.question, `${item.id} needs heroButton or question`);
    assert.ok(item.expectPatterns.length >= 1);
    assert.ok(item.budgetMs >= 10_000);
    assert.ok(item.forbidPatterns.length >= 1);
  }
  assert.ok(ASSISTANT_QA_UAT_CASES.some((c) => c.category === "operations_preview"));
  assert.ok(ASSISTANT_QA_UAT_CASES.some((c) => c.category === "model_report"));
});

test("fail copy patterns detect timeout and transient outage messages", () => {
  const samples = [
    "The assistant timed out.",
    "could not connect",
    "AI assistant is temporarily unavailable",
    "查询超时",
  ];
  for (const sample of samples) {
    assert.ok(
      ASSISTANT_QA_FAIL_COPY.some((pattern) => pattern.test(sample)),
      `expected a fail pattern to match: ${sample}`,
    );
  }
});

test("assistantQaBudgetMs aligns with operations preview intents", () => {
  assert.equal(assistantQaBudgetMs("What should I restock?"), 120_000);
  assert.equal(assistantQaBudgetMs("Show me this week's sales performance"), 60_000);
  assert.equal(assistantQaBudgetMs("Today's sales"), 90_000);
});