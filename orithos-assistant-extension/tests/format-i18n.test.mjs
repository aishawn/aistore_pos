import test from "node:test";
import assert from "node:assert/strict";

import {
  cardItemLines,
  columnLabel,
  formatAsOf,
  formatCell,
  greetingName,
  initialFor,
  sanitizeOrithosRoute,
  storageSafeResponse,
} from "../extension/lib/format.js";
import { MESSAGES, QUICK_PROMPTS, resolveLanguage, translate } from "../extension/lib/i18n.js";
import { normalizeAssistantAnswerText } from "../extension/lib/answer-display.js";

test("greeting helpers handle empty, long and multi-word names", () => {
  assert.equal(greetingName("Mary Jane Watson"), "Mary");
  assert.equal(greetingName("  "), "");
  assert.equal(greetingName("A".repeat(30)).length, 24);
  assert.equal(initialFor("shawn"), "S");
  assert.equal(initialFor("", "O"), "O");
});

test("column labels humanize API field names", () => {
  assert.equal(columnLabel("report_period_from"), "Report period from");
  assert.equal(columnLabel("unitsSold"), "Units Sold");
  assert.equal(columnLabel("  "), "—");
});

test("formatCell is defensive about API values", () => {
  assert.equal(formatCell(null), "—");
  assert.equal(formatCell(""), "—");
  assert.equal(formatCell(1234.5, "en"), "1,234.5");
  assert.equal(formatCell(true), "Yes");
  assert.equal(formatCell([1, 2]), "1, 2");
  assert.equal(formatCell({ name: "Coffee", price: 4.5, nested: { a: 1 } }), "Name: Coffee · Price: 4.5");
  assert.ok(formatCell("x".repeat(300)).endsWith("…"));
  assert.equal(formatCell("x".repeat(300)).length, 180);
});

test("formatAsOf keeps business dates and formats real timestamps in the store zone", () => {
  assert.equal(formatAsOf("2026-12-26", "Australia/Melbourne", "en"), "2026-12-26");
  const rendered = formatAsOf("2026-12-26T01:42:00Z", "Australia/Melbourne", "en");
  assert.match(rendered, /26 Dec 2026/);
  assert.match(rendered, /12:42/);
  assert.equal(formatAsOf("not-a-date", null, "en"), "not-a-date");
});

test("card items pick a human title and skip nested noise", () => {
  assert.deepEqual(cardItemLines({ name: "Coffee", stock: 3, supplier: "Acme", nested: { a: 1 } }), {
    title: "Coffee",
    details: ["Stock: 3", "Supplier: Acme"],
  });
  assert.deepEqual(cardItemLines("Plain label"), { title: "Plain label", details: [] });
});

test("only safe same-site Orithos routes survive normalization", () => {
  assert.equal(sanitizeOrithosRoute("/stock/replenishment"), "/stock/replenishment");
  assert.equal(sanitizeOrithosRoute("  /reports?range=7d#sales  "), "/reports?range=7d#sales");
  for (const bad of [
    null,
    "",
    "stock/replenishment",
    "//evil.example/stock",
    "https://evil.example/stock",
    "/\\evil.example",
    "javascript:alert(1)",
    "/reports\nLocation: https://evil.example",
    `/${"x".repeat(600)}`,
  ]) {
    assert.equal(sanitizeOrithosRoute(bad), null, `expected ${JSON.stringify(bad)} to be rejected`);
  }
});

test("storage-safe responses are bounded before entering session storage", () => {
  const manyRows = Array.from({ length: 120 }, (_, i) => ({ id: i, name: `Item ${i}` }));
  const manyColumns = Array.from({ length: 30 }, (_, i) => `column_${i}`);
  const raw = {
    answer: "Hi",
    threadId: "t1",
    table: { columns: manyColumns, rows: manyRows },
    cards: Array.from({ length: 10 }, (_, i) => ({
      type: "stock",
      title: `Card ${i}`,
      items: Array.from({ length: 20 }, (_, j) => ({ name: `I${j}` })),
      cta: { label: "Open replenishment", route: "/stock/replenishment" },
    })),
    ui: { view: "replenishment", route: "/stock/replenishment", action: "ignored" },
    writeRequests: ["update stock"],
    parts: [],
    unexpected: "must not pass",
  };
  const compact = storageSafeResponse(raw);
  assert.equal(compact.answer, "Hi");
  assert.equal(compact.table.rows.length, 100);
  assert.equal(compact.table.columns.length, 24);
  assert.equal(compact.table.totalRows, 120);
  assert.equal(compact.cards.length, 8);
  assert.equal(compact.cards[0].items.length, 8);
  assert.deepEqual(compact.cards[0].cta, { label: "Open replenishment", route: "/stock/replenishment" });
  assert.deepEqual(compact.ui, { view: "replenishment", route: "/stock/replenishment" });
  assert.deepEqual(compact.writeRequests, ["update stock"]);
  assert.equal("unexpected" in compact, false);
  const unsafe = storageSafeResponse({
    answer: "x",
    ui: { view: "x", route: "https://evil.example/steal" },
    cards: [{ title: "x", cta: { label: "Bad", route: "//evil.example" } }],
  });
  assert.equal(unsafe.ui.view, "x");
  assert.equal(unsafe.ui.route, null);
  assert.equal(unsafe.cards[0].cta, null);
  assert.equal(storageSafeResponse(null), null);
});

test("English and Chinese dictionaries stay in key parity", () => {
  const en = Object.keys(MESSAGES.en).sort();
  const zh = Object.keys(MESSAGES.zh).sort();
  assert.deepEqual(zh, en);
  for (const [language, dictionary] of Object.entries(MESSAGES)) {
    for (const prompt of QUICK_PROMPTS) {
      const prefix = `quick${prompt.id.charAt(0).toUpperCase()}${prompt.id.slice(1)}`;
      for (const suffix of ["Eyebrow", "Title", "Desc", "Question"]) {
        assert.ok(dictionary[`${prefix}${suffix}`], `${language} is missing ${prefix}${suffix}`);
      }
    }
  }
  for (const value of Object.values(MESSAGES.en)) assert.ok(value.trim().length > 0);
  for (const value of Object.values(MESSAGES.zh)) assert.ok(value.trim().length > 0);
});

test("language resolution and interpolation behave predictably", () => {
  assert.equal(resolveLanguage("zh", "en-US"), "zh");
  assert.equal(resolveLanguage("", "zh-CN"), "en");
  assert.equal(resolveLanguage("", "en-AU"), "en");
  assert.equal(resolveLanguage("fr", "en-AU"), "en");
  assert.equal(translate("en", "dataAsOf", { when: "today" }), "Data as of today");
  assert.equal(translate("zh", "dataAsOf", { when: "今天" }), "数据截至 今天");
  assert.equal(translate("zh", "missing_key"), "missing_key");
});

test("placeholder API answers are replaced when a navigation CTA exists", () => {
  const response = { answer: "Entity lookup", ui: { route: "/orders" } };
  const zh = normalizeAssistantAnswerText(response, response.answer, "zh");
  assert.ok(zh.includes("简要结果"));
  assert.notEqual(zh, "Entity lookup");
  assert.equal(normalizeAssistantAnswerText({ answer: "42 orders" }, "42 orders", "en"), "42 orders");
});
