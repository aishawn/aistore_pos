import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { test } from "node:test";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const source = fs.readFileSync(path.join(root, "scripts", "pilot-ai-workflow-utterances-online-uat.mjs"), "utf8");
const exactStockCases = source.split(/\r?\n/).flatMap((line) => {
  if (!line.includes('{ id: "stock-lookup-') || !line.includes('intent: "report_stock"')) return [];
  const id = line.match(/\bid: "([^"]+)"/)?.[1];
  const query = line.match(/\bquery: "([^"]+)"/)?.[1];
  const question = line.match(/\bquestion: "([^"]+)"/)?.[1];
  return line.includes("stockOracle: true") ? [{ id, query, question }] : [];
});

test("at least 20 bilingual stock lookup utterances assert the exact native quantity", () => {
  assert.ok(exactStockCases.length >= 20, `expected at least 20 stock oracle cases, got ${exactStockCases.length}`);
  assert.equal(new Set(exactStockCases.map(({ id }) => id)).size, exactStockCases.length, "stock oracle case IDs must be unique");
  for (const testCase of exactStockCases) {
    assert.equal(testCase.query, "VB CAN 10PK 375ML", `${testCase.id} must query the exact oracle product`);
    assert.ok(testCase.question.includes(testCase.query), `${testCase.id} must name the oracle product in its utterance`);
  }
  assert.ok(exactStockCases.some(({ question }) => /[\u3400-\u9fff]/.test(question)), "stock oracle cases must include Chinese utterances");
  assert.ok(exactStockCases.some(({ question }) => /\b(?:how|is|do|what|have)\b/i.test(question)), "stock oracle cases must include English utterances");
});
