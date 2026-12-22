import assert from "node:assert/strict";
import test from "node:test";
import { legacyReplenishmentDestination, PURCHASING_VIEWS } from "./purchasing-workspace.ts";

test("Purchasing no longer contains a second replenishment page", () => {
  assert.deepEqual(PURCHASING_VIEWS.map((view) => view.key), ["orders", "expiry-review", "invoices", "suppliers"]);
  assert.equal(PURCHASING_VIEWS.some((view) => view.key === "replenishment"), false);
});

test("legacy Purchasing replenishment links move to the single workspace without losing review filters", () => {
  assert.equal(
    legacyReplenishmentDestination(new URLSearchParams("tab=replenishment&review=negative-stock&product=153")),
    "/stock/replenishment?review=negative-stock&product=153",
  );
  assert.equal(
    legacyReplenishmentDestination(new URLSearchParams("tab=replenishment&view=rules")),
    "/stock/replenishment",
  );
  assert.equal(legacyReplenishmentDestination(new URLSearchParams("tab=replenishment")), "/stock/replenishment");
  assert.equal(legacyReplenishmentDestination(new URLSearchParams("tab=orders")), null);
  assert.equal(legacyReplenishmentDestination(new URLSearchParams("")), null);
});
