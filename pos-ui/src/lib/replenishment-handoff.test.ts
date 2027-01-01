import assert from "node:assert/strict";
import { test } from "node:test";
import {
  HANDOFF_WARNING_UNMAPPED_PRODUCTS,
  buildHandoffApprovalBody,
  handoffBlockedReason,
  handoffCanDraft,
  handoffDraftableLines,
  handoffHasMappingBlocker,
  handoffStateLabel,
  handoffSupplierGroups,
  newHandoffRequestId,
  type HandoffLine,
  type HandoffPreview,
} from "./replenishment-handoff";

function line(overrides: Partial<HandoffLine> = {}): HandoffLine {
  return {
    skuId: "SKU-1",
    name: "Product 1",
    posProductId: 101,
    supplierId: "sup-1",
    posSupplierId: 11,
    supplierName: "Supplier One",
    suggestedUnits: 6,
    unitCostExGst: "4.50",
    orderValueExGst: "27.00",
    purchaseUnit: "each",
    unitsPerPurchaseUnit: 1,
    leadTimeDays: 3,
    leadTimeSource: "MANUAL",
    leadTimeConfirmed: true,
    forecastModel: "model-v8",
    dataQuality: "OK",
    risk: "LOW",
    policyVersion: "canonical_v2",
    issues: [],
    resolved: true,
    ...overrides,
  };
}

function preview(overrides: Partial<HandoffPreview> = {}): HandoffPreview {
  return {
    enabled: true,
    state: "READY",
    message: "Ready",
    tenantId: "tenant-1",
    storeId: "main",
    recommendationId: "rec-1",
    asOf: "2026-12-31T00:00:00Z",
    readinessMode: "EXECUTABLE",
    executionOwner: "pos-api",
    requiresPosApproval: true,
    transmitted: false,
    lineCount: 2,
    lines: [line(), line({ skuId: "SKU-2", posProductId: 102, name: "Product 2", suggestedUnits: 12, unitCostExGst: "2.00", orderValueExGst: "24.00" })],
    warnings: [],
    previewSha256: "a".repeat(64),
    ...overrides,
  };
}

test("handoff states map to readable labels and blocked reasons", () => {
  assert.equal(handoffStateLabel("READY"), "Ready to review");
  assert.equal(handoffStateLabel("APPROVAL_REQUIRED"), "Needs recommendation approval");
  assert.equal(handoffStateLabel("NOT_EXECUTABLE"), "Not executable yet");
  assert.equal(handoffStateLabel("SOMETHING_ELSE"), "Unknown state");
  assert.match(handoffBlockedReason({ state: "APPROVAL_REQUIRED", message: null, readinessMode: "SHADOW" }), /only changes the recommendation status/);
  assert.match(handoffBlockedReason({ state: "NOT_EXECUTABLE", message: "Replenishment is not executable", readinessMode: "SHADOW" }), /SHADOW/);
});

test("only a complete READY handoff can be drafted", () => {
  assert.equal(handoffCanDraft(preview()), true);
  assert.equal(handoffCanDraft(preview({ state: "APPROVAL_REQUIRED", previewSha256: null })), false);
  assert.equal(handoffCanDraft(preview({ previewSha256: null })), false);
  assert.equal(handoffCanDraft(preview({ enabled: false })), false);
  assert.equal(handoffCanDraft(preview({ executionOwner: "retail-platform" })), false);
  assert.equal(handoffCanDraft(preview({ requiresPosApproval: false })), false);
  assert.equal(handoffCanDraft(preview({ transmitted: true })), false);
  assert.equal(handoffCanDraft(preview({ warnings: [HANDOFF_WARNING_UNMAPPED_PRODUCTS] })), false);
  assert.equal(handoffCanDraft(preview({ lines: [line({ suggestedUnits: 1.5 })] })), false);
  assert.equal(handoffCanDraft(preview({ lines: [line({ posProductId: null, resolved: false })] })), false);
});

test("unmapped lines are excluded from draftable counts and flagged as a mapping blocker", () => {
  const value = preview({
    lines: [
      line(),
      line({ skuId: "SKU-X", posProductId: null, resolved: false }),
      line({ skuId: "SKU-Y", posSupplierId: null, resolved: false }),
    ],
  });
  assert.equal(handoffDraftableLines(value).length, 1);
  assert.equal(handoffHasMappingBlocker(value), true);
  assert.equal(handoffHasMappingBlocker(preview()), false);
});

test("supplier groups sort by name and total units and value", () => {
  const value = preview({
    lines: [
      line({ skuId: "B1", posProductId: 201, posSupplierId: 22, supplierName: "Beta Wholesale", suggestedUnits: 10, orderValueExGst: "40.00" }),
      line({ skuId: "A1", posProductId: 101, posSupplierId: 11, supplierName: "Alpha Supply", suggestedUnits: 6, orderValueExGst: "27.00" }),
      line({ skuId: "A2", posProductId: 102, posSupplierId: 11, supplierName: "Alpha Supply", suggestedUnits: 4, orderValueExGst: "8.00" }),
      line({ skuId: "U1", posProductId: null, resolved: false }),
    ],
  });
  const groups = handoffSupplierGroups(value);
  assert.deepEqual(groups.map((group) => group.supplierId), [11, 22]);
  assert.equal(groups[0].totalUnits, 10);
  assert.equal(groups[0].totalValueExGst, 35);
  assert.equal(groups[1].totalUnits, 10);
  assert.equal(groups[1].totalValueExGst, 40);
});

test("approval body fixes quantities to suggested units and scopes lines to one supplier", () => {
  const value = preview();
  const body = buildHandoffApprovalBody(value, 11, [101, 102], "req-1");
  assert.equal(body.origin, "AI_V2");
  assert.equal(body.recommendationId, "rec-1");
  assert.equal(body.previewSha256, value.previewSha256);
  assert.equal(body.acknowledgeMissingLeadTime, false);
  assert.equal(body.lines.length, 2);
  assert.equal(body.lines[0].productId, 101);
  assert.equal(body.lines[0].quantity, 6);
  assert.equal(body.lines[0].suggestedQuantity, 6);
  assert.equal(body.lines[1].quantity, 12);
  assert.equal(body.lines[0].unitCost, 4.5);

  const partial = buildHandoffApprovalBody(value, 11, [102], "req-2");
  assert.deepEqual(partial.lines.map((item) => item.productId), [102]);
});

test("approval body validation rejects stale or cross-supplier drafts", () => {
  assert.throws(() => buildHandoffApprovalBody(preview({ previewSha256: null }), 11, [101], "req"), /Refresh the AI preview/);
  assert.throws(() => buildHandoffApprovalBody(preview({ state: "APPROVAL_REQUIRED", previewSha256: null }), 11, [101], "req"), /READY/);
  assert.throws(() => buildHandoffApprovalBody(preview(), 11, [], "req"), /Select at least one line/);
  assert.throws(() => buildHandoffApprovalBody(preview(), 11, [101, 999], "req"), /belong to the chosen supplier/);
  assert.throws(() => buildHandoffApprovalBody(preview({ warnings: [HANDOFF_WARNING_UNMAPPED_PRODUCTS] }), 11, [101], "req"), /not mapped/);
  assert.throws(() => buildHandoffApprovalBody(preview(), 11, [101], " "), /request id/);
});

test("request ids are unique and non-empty", () => {
  const first = newHandoffRequestId();
  const second = newHandoffRequestId();
  assert.ok(first.length > 0);
  assert.notEqual(first, second);
});
