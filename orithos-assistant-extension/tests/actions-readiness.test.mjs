import test from "node:test";
import assert from "node:assert/strict";

import { resolveStoreAction } from "../extension/lib/actions.js";
import { fetchStoreReadiness, nativeReadiness, readinessFromApi, readinessViewState } from "../extension/lib/readiness.js";
import { OrithosApiError, sessionFromHandoff } from "../extension/lib/api.js";

const session = {
  store: "skr",
  accessToken: "access-1",
  refreshToken: "refresh-1",
  expiresAt: Date.now() + 60_000,
  user: { name: "Sam", username: "sam", workspaceMode: "AI_ONLY" },
};

const noAccess = { trial: { status: "NOT_STARTED", canUseAi: false, previewActive: false } };
const previewAccess = {
  trial: { status: "NOT_STARTED", canUseAi: true, previewActive: true, accessLevel: "PREVIEW" },
};
const fullAccess = {
  trial: { status: "TRIAL", canUseAi: true, previewActive: false, accessLevel: "FULL", daysRemaining: 14, trialEndsAt: "2027-01-09T00:00:00Z" },
};

test("store actions are built only from the signed-in store and allowlisted paths", () => {
  const action = resolveStoreAction(
    session,
    "/stock/replenishment?highlight=101&token=secret&from=2026-12-01#review",
    "  Review replenishment  ",
  );
  assert.equal(action.routeId, "/stock/replenishment");
  assert.equal(action.url, "https://skr.orithos.com.au/stock/replenishment?highlight=101&from=2026-12-01#review");
  assert.equal(action.label, "Review replenishment");
  assert.equal("token" in action, false);
  assert.equal(resolveStoreAction(session, "/assistant")?.url, "https://skr.orithos.com.au/assistant");
  assert.equal(resolveStoreAction(session, "/connections")?.routeId, "/connections");
});

test("store actions reject external, write-destructive and unknown routes", () => {
  for (const route of [
    "https://evil.example/stock",
    "//evil.example/stock",
    "javascript:alert(1)",
    "/close",
    "/stock/../close",
    "/not-a-real-orithos-page",
    "/products/../../etc/passwd",
    "",
  ]) {
    assert.equal(resolveStoreAction(session, route), null, `${route} must not become a CTA`);
  }
  assert.equal(resolveStoreAction({ ...session, store: "" }, "/assistant"), null);
});

test("readiness is based on imported facts, not on a source existing", () => {
  const source = { id: 7, name: "Shopfront", adapterKey: "shopfront", status: "ACTIVE", lastSuccessAt: "2026-12-26T00:00:00Z" };
  const blank = readinessFromApi(source, {
    products: { mapped: 0, staged: 0, costed: 0 },
    inventory: { imported: false, stockRows: 0 },
    sales: { importedSales: 0, coverageDays: 0 },
    inventoryAdvice: { ready: false, level: "BLOCKED", reasons: ["No inventory"] },
    pricingAdvice: { ready: false, level: "BLOCKED", reasons: [] },
  }, noAccess);
  assert.equal(blank.state, "syncing");
  assert.equal(blank.capabilities.sales, false);
  assert.equal(blank.sourceName, "Shopfront");

  const partial = readinessFromApi(source, {
    products: { mapped: 45, staged: 50, costed: 0 },
    inventory: { imported: true, stockRows: 45 },
    sales: { importedSales: 0, coverageDays: 0 },
    inventoryAdvice: { ready: false, level: "PARTIAL", reasons: ["Need 56 days of sales"] },
    pricingAdvice: { ready: false, level: "BLOCKED", reasons: [] },
  }, noAccess);
  assert.equal(partial.state, "partial");
  assert.deepEqual(
    [partial.capabilities.products, partial.capabilities.stock, partial.capabilities.sales, partial.capabilities.restock],
    [true, true, false, false],
  );

  const ready = readinessFromApi(source, {
    products: { mapped: 100, staged: 100, costed: 98 },
    inventory: { imported: true, stockRows: 100 },
    sales: { importedSales: 1000, coverageDays: 70, lastImportAt: "2026-12-26T01:00:00Z" },
    inventoryAdvice: { ready: true, level: "READY", reasons: [] },
    pricingAdvice: { ready: true, level: "READY", reasons: [] },
  }, fullAccess);
  assert.equal(ready.state, "ready");
  assert.equal(ready.access.level, "full");
  assert.equal(ready.canUseAi, true);
  assert.deepEqual(
    [ready.capabilities.sales, ready.capabilities.stock, ready.capabilities.restock, ready.capabilities.pricing, ready.capabilities.costs],
    [true, true, true, true, true],
  );
  assert.equal(ready.dataAsOf, "2026-12-26T01:00:00Z");
});

test("a quick snapshot unlocks preview before the deep history, and only when the backend allows it", () => {
  const source = { id: 7, name: "Shopfront", adapterKey: "shopfront-sca", status: "ACTIVE" };
  const quickPayload = {
    products: { mapped: 5000, staged: 5030, costed: 0 },
    inventory: { imported: true, stockRows: 5037 },
    sales: { importedSales: 600, coverageDays: 7, lastImportAt: "2026-12-26T01:00:00Z" },
    inventoryAdvice: { ready: false, level: "PARTIAL", reasons: ["Sales history covers 7 days"] },
    pricingAdvice: { ready: false, level: "PARTIAL", reasons: ["0 cost"] },
    sync: { stage: "backfilling", step: 2, totalSteps: 2, initialSnapshotDone: true, initialSalesDone: false, salesCoverageDays: 7, targetCoverageDays: 90 },
  };
  const preview = readinessFromApi(source, quickPayload, previewAccess);
  assert.equal(preview.state, "preview");
  assert.equal(preview.canUseAi, true);
  assert.equal(preview.access.level, "preview");
  assert.equal(preview.capabilities.restock, false);
  assert.equal(preview.sync.stage, "backfilling");
  assert.equal(preview.sync.salesCoverageDays, 7);
  assert.equal(preview.sync.targetCoverageDays, 90);

  const waiting = readinessFromApi(source, quickPayload, noAccess);
  assert.equal(waiting.state, "preparing");
  assert.equal(waiting.canUseAi, false);
});

test("an expired trial does not leave starter prompts available", () => {
  const source = { id: 7, name: "Shopfront", adapterKey: "shopfront-sca", status: "ACTIVE" };
  const expired = readinessFromApi(source, {
    products: { mapped: 12, staged: 12 },
    inventory: { imported: true, stockRows: 12 },
    sales: { importedSales: 30, coverageDays: 30 },
    inventoryAdvice: { ready: true, level: "READY", reasons: [] },
    pricingAdvice: { ready: true, level: "READY", reasons: [] },
  }, { trial: { status: "EXPIRED", canUseAi: false, previewActive: false } });
  assert.equal(expired.state, "expired");
  assert.equal(expired.canUseAi, false);
});

test("native POS workspaces skip AI-only onboarding", async () => {
  assert.equal(nativeReadiness().state, "native");
  let calls = 0;
  const result = await fetchStoreReadiness(
    { ...session, user: { ...session.user, workspaceMode: "POS_ENABLED" } },
    { fetchImpl: async () => { calls += 1; throw new Error("should not fetch"); } },
  );
  assert.equal(result.state, "native");
  assert.equal(calls, 0);
});

test("AI-only onboarding queries sources then readiness with the bearer token", async () => {
  const calls = [];
  const fetchImpl = async (url, init) => {
    calls.push({ url, auth: init.headers.Authorization });
    if (url.endsWith("/api/integrations/connectors/sources")) {
      return new Response(JSON.stringify({ code: 0, data: [{ id: 9, name: "Shopfront", adapterKey: "shopfront", status: "ACTIVE" }] }));
    }
    if (url.endsWith("/api/integrations/connectors/sources/9/readiness")) {
      return new Response(JSON.stringify({
        code: 0,
        data: {
          products: { mapped: 12, staged: 12, costed: 12 },
          inventory: { imported: true, stockRows: 12 },
          sales: { importedSales: 30, coverageDays: 30, lastImportAt: "2026-12-26T00:00:00Z" },
          inventoryAdvice: { ready: true, level: "READY", reasons: [] },
          pricingAdvice: { ready: true, level: "READY", reasons: [] },
        },
      }));
    }
    if (url.endsWith("/api/workspace/state")) {
      return new Response(JSON.stringify({ code: 0, data: fullAccess }));
    }
    throw new Error("unexpected URL " + url);
  };
  const result = await fetchStoreReadiness(session, { fetchImpl });
  assert.equal(result.state, "ready");
  assert.equal(calls.length, 3);
  assert.equal(calls[0].url, "https://skr.orithos.com.au/api/integrations/connectors/sources");
  assert.equal(calls[0].auth, "Bearer access-1");
  assert.ok(calls.some((call) => call.url.endsWith("/api/workspace/state")));
});

test("preview is report-first: it loads the first-look report and its wait, not answerable prompts", async () => {
  const calls = [];
  const fetchImpl = async (url) => {
    calls.push(url);
    if (url.endsWith("/api/integrations/connectors/sources")) {
      return new Response(JSON.stringify({ code: 0, data: [{ id: 9, name: "Shopfront", adapterKey: "shopfront", status: "ACTIVE" }] }));
    }
    if (url.endsWith("/api/integrations/connectors/sources/9/readiness")) {
      return new Response(JSON.stringify({ code: 0, data: {
        products: { mapped: 12, staged: 12, costed: 0 },
        inventory: { imported: true, stockRows: 12 },
        sales: { importedSales: 30, coverageDays: 1, lastImportAt: "2026-12-26T04:00:00Z" },
        inventoryAdvice: { ready: false, level: "PARTIAL", reasons: [] },
        pricingAdvice: { ready: false, level: "PARTIAL", reasons: [] },
        sync: { stage: "backfilling", initialSnapshotDone: true, initialSalesDone: false, salesCoverageDays: 1, targetCoverageDays: 90 },
      } }));
    }
    if (url.endsWith("/api/workspace/state")) {
      return new Response(JSON.stringify({ code: 0, data: previewAccess }));
    }
    if (url.endsWith("/api/ai/first-look")) {
      return new Response(JSON.stringify({ code: 0, data: {
        available: true, accessLevel: "PREVIEW",
        report: { businessDate: "2026-12-26", revenue: 100, transactions: 2, averageSale: 50 },
        wait: { active: true, minutesMin: 5, minutesMax: 8 },
      } }));
    }
    throw new Error("unexpected URL " + url);
  };
  const result = await fetchStoreReadiness(session, { fetchImpl });
  assert.equal(result.state, "preview");
  assert.equal(result.firstLook.available, true);
  assert.equal(result.firstLook.wait.minutesMax, 8);
  assert.equal(calls.length, 4);
  assert.equal(calls.at(-1), "https://skr.orithos.com.au/api/ai/first-look");

  const brokenReport = await fetchStoreReadiness(session, {
    fetchImpl: async (url, init) => url.endsWith("/api/ai/first-look")
      ? new Response(JSON.stringify({ code: 50200, message: "unavailable", data: null }), { status: 502 })
      : fetchImpl(url, init),
  });
  assert.equal(brokenReport.state, "preview");
  assert.equal(brokenReport.firstLook, null);
  assert.equal(brokenReport.sync.stage, "backfilling");
});

test("AI-only onboarding reports no source separately from an empty source", async () => {
  const fetchImpl = async () => new Response(JSON.stringify({ code: 0, data: [] }));
  const result = await fetchStoreReadiness(session, { fetchImpl });
  assert.equal(result.state, "no_source");
  assert.equal(result.capabilities.sales, false);
});

test("a 403 from readiness never turns into an onboarding-ready claim", async () => {
  const fetchImpl = async () => new Response(JSON.stringify({ code: 40300, message: "Permission required", data: null }), { status: 403 });
  await assert.rejects(
    () => fetchStoreReadiness(session, { fetchImpl }),
    (error) => error instanceof OrithosApiError && error.kind === "forbidden",
  );
});

test("onboarding follows the stage that is actually usable, not trial entitlement", () => {
  const base = { state: "ready", canUseAi: true, access: { level: "full" } };
  const running = { key: "sales90d", state: "running" };
  const snapshot = { key: "snapshot", state: "ready" };
  assert.equal(readinessViewState({ ...base, sync: { stages: [{ key: "snapshot", state: "running" }, running] } }), "preparing");
  assert.equal(readinessViewState({ ...base, sync: { stages: [snapshot, running] } }), "history");
  assert.equal(readinessViewState({ ...base, sync: { stages: [snapshot, { key: "sales90d", state: "ready" }] } }), "ready");
  assert.equal(readinessViewState({ state: "preview", canUseAi: true, sync: { stages: [{ key: "snapshot", state: "ready" }] } }), "history");
  assert.equal(readinessViewState({ state: "preview", canUseAi: true }), "preview");
  assert.equal(readinessViewState({ ...base, sync: { stages: [snapshot, running] } }, { error: true }), "unavailable");
});

test("handoff builds a store-scoped session only from a validated slug", () => {
  const built = sessionFromHandoff({
    store: "Northside-Wine",
    accessToken: "a",
    refreshToken: "r",
    expiresIn: 3600,
    user: { id: 3, name: "Sam", username: "sam", workspaceMode: "AI_ONLY" },
  });
  assert.equal(built.store, "northside-wine");
  assert.equal(built.user.workspaceMode, "AI_ONLY");
  assert.ok(built.expiresAt > Date.now());
  assert.throws(() => sessionFromHandoff({ store: "app", accessToken: "a", refreshToken: "r" }));
  assert.throws(() => sessionFromHandoff({ store: "skr", accessToken: "a" }));
});
