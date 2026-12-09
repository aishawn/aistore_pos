import assert from "node:assert/strict";
import test from "node:test";
import {
  GROCERY_PRESETS,
  WINE_PRESETS,
  activeBudgetId,
  applyPreset,
  budgetText,
  clearFilters,
  isActionable,
  parseRecommendParams,
  recommendProfileKey,
  recommendSummary,
  toGroceryPayload,
  toRecommendHref,
  toSommelierPayload,
  widenBudget,
} from "./recommend-profile.ts";

function reader(init: string) {
  const params = new URLSearchParams(init);
  return { get: (name: string) => params.get(name) };
}

test("an empty URL is a clean wine workspace", () => {
  const state = parseRecommendParams(reader(""));
  assert.equal(state.kind, "wine");
  assert.deepEqual(state.wine, { type: null, min: null, max: null, dry: null, body: null, food: [], occ: null });
  assert.deepEqual(state.grocery, { cat: null, min: null, max: null });
  assert.equal(isActionable(state), false);
  assert.equal(recommendSummary(state), "");
});

test("kind falls back safely and only accepts the two supported values", () => {
  assert.equal(parseRecommendParams(reader("kind=grocery")).kind, "grocery");
  assert.equal(parseRecommendParams(reader("kind=bogus")).kind, "wine");
  assert.equal(parseRecommendParams(reader("kind=bogus"), "grocery").kind, "grocery");
});

test("wine filters round-trip through the URL", () => {
  const state = parseRecommendParams(reader("kind=wine&type=red&max=25&dry=dry&body=full&food=seafood,bbq&occ=party"));
  assert.deepEqual(state.wine, {
    type: "red",
    min: null,
    max: 25,
    dry: "dry",
    body: "full",
    food: ["seafood", "bbq"],
    occ: "party",
  });
  assert.equal(toRecommendHref(state), "/recommend?kind=wine&type=red&max=25&dry=dry&body=full&food=seafood,bbq&occ=party");
});

test("grocery filters round-trip and do not borrow wine keys", () => {
  const state = parseRecommendParams(reader("kind=grocery&cat=beer&max=20&type=red&occ=party"));
  assert.deepEqual(state.grocery, { cat: "beer", min: null, max: 20 });
  assert.deepEqual(state.wine, { type: null, min: null, max: null, dry: null, body: null, food: [], occ: null });
  assert.equal(toRecommendHref(state), "/recommend?kind=grocery&cat=beer&max=20");
});

test("wine ignores grocery keys and vice versa", () => {
  const state = parseRecommendParams(reader("kind=wine&cat=beer&max=20"));
  assert.equal(state.grocery.cat, null);
  assert.equal(state.grocery.max, null);
  assert.equal(state.wine.max, 20);
});

test("unknown and malformed values are dropped instead of reaching the API", () => {
  const state = parseRecommendParams(
    reader("kind=wine&type=beer&dry=maybe&body=none&food=dragon,fish&max=abc&min=-5&occ=nope"),
  );
  assert.equal(state.wine.type, null);
  assert.equal(state.wine.dry, null);
  assert.equal(state.wine.body, null);
  assert.deepEqual(state.wine.food, ["fish"]);
  assert.equal(state.wine.max, null);
  assert.equal(state.wine.min, null);
  assert.equal(state.wine.occ, null);
});

test("a contradictory range keeps only the ceiling", () => {
  const state = parseRecommendParams(reader("kind=wine&min=50&max=20"));
  assert.equal(state.wine.min, null);
  assert.equal(state.wine.max, 20);
});

test("food is de-duplicated and capped", () => {
  const state = parseRecommendParams(
    reader("kind=wine&food=fish,fish,bbq,steak,pasta,pizza,cheese,seafood"),
  );
  assert.deepEqual(state.wine.food, ["fish", "bbq", "steak", "pasta", "pizza"]);
});

test("money accepts cents but rejects non-numeric or extra precision", () => {
  assert.equal(parseRecommendParams(reader("kind=wine&max=19.99")).wine.max, 19.99);
  assert.equal(parseRecommendParams(reader("kind=wine&max=19.999")).wine.max, null);
  assert.equal(parseRecommendParams(reader("kind=wine&max=1e3")).wine.max, null);
  assert.equal(parseRecommendParams(reader("kind=wine&max=99999")).wine.max, null);
});

test("switching kind serializes only the new kind's filters", () => {
  const wine = parseRecommendParams(reader("kind=wine&type=red&max=25"));
  const grocery = { ...wine, kind: "grocery" as const };
  assert.equal(toRecommendHref(grocery), "/recommend?kind=grocery");
});

test("budget chips resolve from the current range", () => {
  assert.equal(activeBudgetId(parseRecommendParams(reader("kind=wine&min=20&max=25"))), "20-25");
  assert.equal(activeBudgetId(parseRecommendParams(reader("kind=wine"))), null);
  assert.equal(activeBudgetId(parseRecommendParams(reader("kind=grocery&min=10&max=30"))), "10-30");
});

test("actionable means at least one filter the engine can use", () => {
  assert.equal(isActionable(parseRecommendParams(reader("kind=wine&type=red"))), true);
  assert.equal(isActionable(parseRecommendParams(reader("kind=wine&food=fish"))), true);
  assert.equal(isActionable(parseRecommendParams(reader("kind=grocery&cat=not_sure"))), true);
  assert.equal(isActionable(parseRecommendParams(reader("kind=grocery"))), false);
});

test("wine payload maps ids to matcher values and leaves unselected taste empty", () => {
  const payload = toSommelierPayload(
    parseRecommendParams(reader("kind=wine&type=red&max=25&dry=dry&body=full&food=seafood&occ=dinner")),
  );
  assert.deepEqual(payload, {
    wineType: "red",
    budgetMin: null,
    budgetMax: 25,
    dryness: 0.78,
    body: 0.82,
    food: ["seafood"],
    occasion: "dinner",
  });
  const empty = toSommelierPayload(parseRecommendParams(reader("kind=wine")));
  assert.equal(empty.wineType, "not_sure");
  assert.equal(empty.dryness, null);
  assert.equal(empty.body, null);
  assert.equal(empty.occasion, null);
});

test("grocery payload always names a category and never sends an occasion", () => {
  const payload = toGroceryPayload(parseRecommendParams(reader("kind=grocery&max=20")));
  assert.deepEqual(payload, { category: "not_sure", budgetMin: null, budgetMax: 20 });
  assert.equal("occasion" in payload, false);
});

test("summary reads like the cashier's own words and omits unset filters", () => {
  assert.equal(recommendSummary(parseRecommendParams(reader("kind=wine&type=red&max=25"))), "Red · under A$25");
  assert.equal(
    recommendSummary(parseRecommendParams(reader("kind=wine&type=white&food=seafood&dry=crisp"))),
    "White · Fresh / Crisp · Seafood",
  );
  assert.equal(recommendSummary(parseRecommendParams(reader("kind=grocery&cat=beer&max=20"))), "Beer · under A$20");
  assert.equal(recommendSummary(parseRecommendParams(reader("kind=grocery&cat=not_sure"))), "Any category");
});

test("budget copy is honest about open-ended ranges", () => {
  assert.equal(budgetText(null, null), null);
  assert.equal(budgetText(0, 15), "A$0–15");
  assert.equal(budgetText(null, 20), "under A$20");
  assert.equal(budgetText(30, null), "from A$30");
});

test("presets replace filters instead of mixing with the previous search", () => {
  const wine = applyPreset(WINE_PRESETS[1]);
  assert.equal(wine.kind, "wine");
  assert.deepEqual(wine.wine, {
    type: "white",
    min: null,
    max: null,
    dry: null,
    body: null,
    food: ["seafood"],
    occ: null,
  });
  assert.equal(isActionable(wine), true);

  const grocery = applyPreset(GROCERY_PRESETS[0]);
  assert.equal(grocery.kind, "grocery");
  assert.deepEqual(grocery.grocery, { cat: "beer", min: null, max: 20 });
  assert.deepEqual(grocery.wine.food, []);
});

test("widening a budget keeps the kind and never invents a filter", () => {
  const wide = widenBudget(parseRecommendParams(reader("kind=wine&max=25")));
  assert.deepEqual(wide?.wine.max, 35);
  assert.equal(wide?.wine.min, null);

  const lower = widenBudget(parseRecommendParams(reader("kind=wine&min=30")));
  assert.equal(lower?.wine.min, 20);
  assert.equal(lower?.wine.max, null);

  assert.equal(widenBudget(parseRecommendParams(reader("kind=wine&type=red"))), null);

  const grocery = widenBudget(parseRecommendParams(reader("kind=grocery&cat=beer&max=10")));
  assert.equal(grocery?.grocery.max, 20);
  assert.equal(grocery?.grocery.cat, "beer");
});

test("clearing keeps the tab and drops every filter", () => {
  const cleared = clearFilters(parseRecommendParams(reader("kind=grocery&cat=beer&max=20")));
  assert.equal(cleared.kind, "grocery");
  assert.deepEqual(cleared.grocery, { cat: null, min: null, max: null });
  assert.equal(isActionable(cleared), false);
});

test("the request key is stable for equivalent states", () => {
  const a = parseRecommendParams(reader("kind=wine&type=red&max=25"));
  const b = parseRecommendParams(reader("max=25&type=red&kind=wine"));
  assert.equal(recommendProfileKey(a), recommendProfileKey(b));
  assert.notEqual(recommendProfileKey(a), recommendProfileKey({ ...a, kind: "grocery" }));
});
