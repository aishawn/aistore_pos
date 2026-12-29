import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import {
  normalizeReplenishmentPreviewPlan,
  readOperationsPreview,
  type Plan,
} from "./assistant-operations-preview.ts";
import {
  awaitOperationsPreviewInflight,
  clearOperationsPreviewSnapshots,
} from "./assistant-operations-snapshot-cache.ts";
import { parseReplenishmentBrief } from "./assistant-replenishment.ts";
import { deriveReplenishmentHeadline, type ReplenishmentHeadlineProduct } from "./replenishment-headline.ts";

/**
 * Cross-surface alignment contract for replenishment data.
 *
 * The JSON fixture lives with the backend test resource so the Java contract
 * test (`AssistantReplenishmentAlignmentContractTest`) and this Node test pin
 * the exact same canonical snapshot. The assistant preview, chat brief, stores
 * brief, command preview and decision preview must all read that snapshot; the
 * page must show the same headline numbers either from `data.snapshot` or, for
 * older payloads, from its local product derivation.
 */
type Fixture = {
  plan: Plan;
  preview: Plan;
  pageProducts: ReplenishmentHeadlineProduct[];
};

const fixturePath = path.resolve(
  path.dirname(fileURLToPath(import.meta.url)),
  "../../../pos-api/src/test/resources/assistant/replenishment-alignment-fixture.json",
);
const fixture = JSON.parse(readFileSync(fixturePath, "utf8")) as Fixture;

test.beforeEach(async () => {
  await awaitOperationsPreviewInflight("replenishment");
  clearOperationsPreviewSnapshots();
});

test("assistant preview parser exposes the same snapshot counters as the canonical plan", () => {
  const preview = normalizeReplenishmentPreviewPlan(fixture.preview);
  const plan = fixture.plan;

  assert.equal(preview.itemsNeedingOrder, plan.itemsNeedingOrder);
  assert.equal(preview.actionableItemCount, plan.itemsNeedingOrder);
  assert.equal(preview.coverageDays, plan.coverageDays);
  assert.equal(preview.dataGapCount, plan.dataGapCount);
  assert.equal(preview.inventoryGapCount, plan.inventoryGapCount);
  assert.equal(preview.supplierGapCount, plan.supplierGapCount);
  assert.equal(preview.costGapCount, plan.costGapCount);
  assert.equal(preview.toOrderUnits, plan.toOrderUnits);
  assert.equal(preview.urgentStockoutCount, plan.urgentStockoutCount);
  assert.equal(preview.recentDemandGapCount, plan.recentDemandGapCount);
  assert.equal(preview.inventoryStatus, plan.inventoryStatus);
  assert.deepEqual(preview.reviewIssueCounts, plan.reviewIssueCounts);
  assert.deepEqual(preview.top, plan.top);
  assert.deepEqual(preview.dataGaps, plan.dataGaps);
  assert.equal(preview.reportPeriodFrom, plan.periodFrom);
  assert.equal(preview.reportPeriodTo, plan.periodTo);
  assert.equal(preview.reportTimeZone, plan.timeZone);
});

test("page product derivation matches the canonical snapshot counters", () => {
  const headline = deriveReplenishmentHeadline(fixture.pageProducts);
  const plan = fixture.plan;

  assert.equal(headline.toOrderSkuCount, plan.itemsNeedingOrder);
  assert.equal(headline.toOrderUnits, plan.toOrderUnits);
  assert.equal(headline.urgentStockoutCount, plan.urgentStockoutCount);
  assert.equal(headline.reviewRequiredCount, plan.dataGapCount);
  assert.equal(headline.negativeStockCount, plan.inventoryGapCount);
  assert.deepEqual(headline.reviewIssueCounts, plan.reviewIssueCounts);
});

test("plugin replenishment preview card surfaces the same canonical numbers", async () => {
  const result = await readOperationsPreview("哪些商品需要补货？", null, undefined, async (url, init) => {
    assert.match(String(url), /\/api\/ai\/assistant\/replenishment-report$/);
    assert.equal(init?.method, "GET");
    return Response.json({ code: 0, data: fixture.preview });
  });
  const card = result?.cards?.[0];
  assert.ok(card, "assistant preview must return a replenishment card");
  assert.equal(card.type, "replenishment");
  assert.equal(card.actionableItemCount, fixture.plan.itemsNeedingOrder);
  assert.equal(card.inventoryGapCount, fixture.plan.inventoryGapCount);
  assert.equal(card.supplierGapCount, fixture.plan.supplierGapCount);
  assert.match(card.summary ?? "", /2 个 SKU 有建议量/);
  assert.match(card.summary ?? "", /4 个需核对资料，暂未纳入/);

  const brief = parseReplenishmentBrief({
    chinese: true,
    title: card.title,
    summary: card.summary ?? null,
    itemLabels: (card.items ?? []).flatMap((item) => {
      const label = item.label ?? item.name ?? item.title;
      return typeof label === "string" && label.trim() ? [label] : [];
    }),
    dataSourceLabel: card.dataSource ?? null,
    storeLabel: card.storeScope ?? null,
    dataAsOf: card.dataAsOf ?? null,
    reportPeriodFrom: card.reportPeriodFrom ?? null,
    reportPeriodTo: card.reportPeriodTo ?? null,
    reportTimeZone: card.reportTimeZone ?? null,
    reportDataStatus: card.reportDataStatus ?? null,
    cardStatus: card.status ?? null,
    inventoryGapCount: card.inventoryGapCount ?? null,
    supplierGapCount: card.supplierGapCount ?? null,
  });
  assert.ok(brief, "replenishment brief must be parseable from the preview card");
  assert.equal(brief.count, fixture.plan.itemsNeedingOrder);
  assert.equal(brief.coverageDays, fixture.plan.coverageDays);
});
