import assert from "node:assert/strict";
import { test } from "node:test";
import { groupManagerDailyBriefCards } from "./manager-daily-brief-groups.ts";
import type { AiManagerDailyBriefCard } from "./api.ts";

function card(id: string, type: string): AiManagerDailyBriefCard {
  return {
    id,
    type,
    priority: 1,
    titleEn: type,
    titleZh: type,
    summaryEn: "Review this record.",
    summaryZh: "Review this record.",
    productId: null,
    productName: id,
    evidence: {},
    detailsHref: "/products",
    actionEn: "Review",
    actionZh: "Review",
    requiresReview: true,
  };
}

test("groups daily brief cards by issue type and preserves their order", () => {
  const result = groupManagerDailyBriefCards([
    card("first", "NEGATIVE_STOCK"),
    card("quality", "INVENTORY_DATA_QUALITY"),
    card("second", "NEGATIVE_STOCK"),
  ]);

  assert.deepEqual(result.map((group) => [group.type, group.cards.map(({ id }) => id)]), [
    ["NEGATIVE_STOCK", ["first", "second"]],
    ["INVENTORY_DATA_QUALITY", ["quality"]],
  ]);
});
