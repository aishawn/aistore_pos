import test from "node:test";
import assert from "node:assert/strict";
import { filterOrderLines, hasOrderLineSearch, orderLineLabel } from "./order-line-search.ts";

const lines = [
  { id: "1", productId: 101, productName: "TENJAKU GIN 700ML", supplierCode: "89022" },
  { id: "2", productId: 102, productName: "MATSOS N/L G/BEER 10PK 330ML", supplierCode: "44321" },
  { id: "3", productId: 103, productName: "Crème de Cassis 500ML", supplierCode: "77881" },
  { id: "4", productId: 104, productName: null, supplierCode: null },
];

const ids = (rows: { id: string }[]) => rows.map((row) => row.id);

test("empty and whitespace-only queries keep every line in order", () => {
  assert.deepEqual(ids(filterOrderLines(lines, "")), ["1", "2", "3", "4"]);
  assert.deepEqual(ids(filterOrderLines(lines, "   ")), ["1", "2", "3", "4"]);
  assert.equal(hasOrderLineSearch("   "), false);
  assert.equal(hasOrderLineSearch("gin"), true);
});

test("matches product name, supplier code and product ID case-insensitively", () => {
  assert.deepEqual(ids(filterOrderLines(lines, "tenjaku")), ["1"]);
  assert.deepEqual(ids(filterOrderLines(lines, "GIN")), ["1"]);
  assert.deepEqual(ids(filterOrderLines(lines, "44321")), ["2"]);
  assert.deepEqual(ids(filterOrderLines(lines, "103")), ["3"]);
});

test("all words must match, across product name and supplier code", () => {
  assert.deepEqual(ids(filterOrderLines(lines, "gin 89022")), ["1"]);
  assert.deepEqual(ids(filterOrderLines(lines, "GIN tenjaku")), ["1"]);
  assert.deepEqual(ids(filterOrderLines(lines, "gin 44321")), []);
  assert.deepEqual(ids(filterOrderLines(lines, "gin beer")), []);
});

test("ignores accents in both the query and the product name", () => {
  assert.deepEqual(ids(filterOrderLines(lines, "creme")), ["3"]);
  assert.deepEqual(ids(filterOrderLines(lines, "CRÈME")), ["3"]);
  assert.deepEqual(ids(filterOrderLines(lines, "cassis")), ["3"]);
});

test("wildcard, SQL and regex characters are matched literally", () => {
  assert.deepEqual(ids(filterOrderLines(lines, "%")), []);
  assert.deepEqual(ids(filterOrderLines(lines, "_")), []);
  assert.deepEqual(ids(filterOrderLines(lines, ".*")), []);
  assert.deepEqual(ids(filterOrderLines(lines, "N/L")), ["2"]);
  assert.deepEqual(ids(filterOrderLines(lines, "(")), []);
});

test("unnamed lines fall back to the product ID label and are searchable by ID", () => {
  assert.equal(orderLineLabel(lines[3]), "Product 104");
  assert.deepEqual(ids(filterOrderLines(lines, "Product 104")), ["4"]);
  assert.deepEqual(ids(filterOrderLines(lines, "104")), ["4"]);
  assert.deepEqual(ids(filterOrderLines(lines, "product")), ["4"]);
});

test("filtering returns a new array without mutating the order lines", () => {
  const before = [...lines];
  const result = filterOrderLines(lines, "gin");
  assert.notEqual(result, lines);
  assert.deepEqual(lines, before);
});
