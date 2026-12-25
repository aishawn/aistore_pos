import { test } from "node:test";
import assert from "node:assert/strict";
import { isVerifiedCustomerLookup } from "./assistant-lookup-routing.ts";

test("a deterministic customer-name lookup may open the customer search panel", () => {
  assert.equal(isVerifiedCustomerLookup({
    intent: "search_customer",
    fastPathId: "search_customer",
    source: "deterministic",
  }), true);
});

test("a model-selected customer lookup cannot turn the sentence into a search query", () => {
  for (const result of [
    { intent: "search_customer", fastPathId: "fast_intent_router", source: "llm" },
    { intent: "search_customer", fastPathId: "llm_classifier", source: "llm" },
    { intent: "search_customer", fastPathId: "search_customer", source: "llm" },
    { intent: "search_customer", fastPathId: null, source: null },
    { intent: "customer_insight_unavailable", fastPathId: "customer_analytics_unavailable", source: "deterministic" },
    { intent: "report_top_product", fastPathId: "report_top_product", source: "deterministic" },
  ]) {
    assert.equal(isVerifiedCustomerLookup(result), false, JSON.stringify(result));
  }
});
