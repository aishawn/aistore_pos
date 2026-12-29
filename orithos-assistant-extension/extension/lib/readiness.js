import { authorizedGet } from "./api.js";
import { ninetyDayHistoryReady } from "./milestones.js";
import { syncStagesFromApi } from "./sync-stages.js";

function number(value) {
  const n = Number(value);
  return Number.isFinite(n) ? n : 0;
}

export function nativeReadiness() {
  return {
    state: "native",
    workspaceMode: "POS_ENABLED",
    capabilities: {
      products: true,
      sales: true,
      stock: true,
      restock: true,
      pricing: true,
      costs: true,
    },
    sourceName: null,
    dataAsOf: null,
    generatedAt: null,
    canUseAi: true,
    access: { level: "native", canUseAi: true, previewActive: false, status: "NATIVE", daysRemaining: null, trialEndsAt: null },
    sync: null,
  };
}

/**
 * The backend can grant full AI access as soon as a snapshot exists, while the
 * 90-day sales import is still running. Onboarding must describe the data that
 * is actually usable, not the billing/trial state. Once stages are present the
 * stage contract is authoritative: a snapshot opens the first report, and full
 * questions wait for the sales90d stage.
 */
export function readinessViewState(readiness, { error = false, loading = false } = {}) {
  const raw = error ? "unavailable" : readiness?.state || (loading ? "loading" : "no_source");
  const stages = Array.isArray(readiness?.sync?.stages) ? readiness.sync.stages : [];
  if (error || !stages.length || !["preview", "ready"].includes(raw)) return raw;
  const snapshot = stages.find((stage) => stage?.key === "snapshot");
  if (snapshot && snapshot.state !== "ready") return "preparing";
  if (!ninetyDayHistoryReady(readiness)) return "history";
  return "ready";
}

/**
 * Maps the existing connector-readiness payload to the small capability model
 * the side panel uses for onboarding and starter prompts. We never infer
 * "ready" from a source merely existing: the imported-facts counts must agree.
 */
function syncFromApi(payload) {
  const raw = payload?.sync;
  if (!raw || typeof raw !== "object") return null;
  return {
    stage: String(raw.stage || "starting"),
    step: Math.max(1, number(raw.step) || 1),
    totalSteps: Math.max(1, number(raw.totalSteps) || 3),
    stages: syncStagesFromApi(raw),
    capabilities: {
      basicSnapshot: Boolean(raw.capabilities?.basicSnapshot),
      sales90d: Boolean(raw.capabilities?.sales90d),
      fullHistory: Boolean(raw.capabilities?.fullHistory),
    },
    initialSnapshotDone: Boolean(raw.initialSnapshotDone),
    initialSalesDone: Boolean(raw.initialSalesDone),
    salesCoverageDays: number(raw.salesCoverageDays),
    targetCoverageDays: number(raw.targetCoverageDays) || 90,
    lastCompletedAt: raw.lastCompletedAt || null,
    nextRunAt: raw.nextRunAt || null,
    backfillStartedAt: raw.backfillStartedAt || null,
    lastErrorCode: raw.lastErrorCode ? String(raw.lastErrorCode) : null,
  };
}

export function readinessFromApi(source, payload, workspaceState) {
  const products = payload?.products || {};
  const inventory = payload?.inventory || {};
  const sales = payload?.sales || {};
  const capabilities = {
    products: number(products.mapped) > 0,
    sales: number(sales.importedSales) > 0 && number(sales.coverageDays) > 0,
    stock: Boolean(inventory.imported) && number(inventory.stockRows) > 0,
    restock: Boolean(payload?.inventoryAdvice?.ready),
    pricing: Boolean(payload?.pricingAdvice?.ready),
    costs: number(products.costed) > 0,
  };
  const anyData = capabilities.products || capabilities.sales || capabilities.stock;
  const basic = capabilities.products && capabilities.stock && capabilities.sales;
  const trial = workspaceState?.trial && typeof workspaceState.trial === "object" ? workspaceState.trial : null;
  const trialStatus = String(trial?.status || "");
  // Fail closed: without the workspace entitlement payload, having some facts
  // is not proof that the assistant can answer yet.
  const canUseAi = Boolean(trial?.canUseAi);
  let accessLevel = "none";
  let state;
  if (trialStatus === "EXPIRED") {
    accessLevel = "expired";
    state = "expired";
  } else if (trialStatus === "TRIAL" && canUseAi) {
    accessLevel = "full";
    state = "ready";
  } else if (trialStatus === "NOT_STARTED" && canUseAi) {
    accessLevel = "preview";
    state = "preview";
  } else if (basic) state = "preparing";
  else if (anyData) state = "partial";
  else state = "syncing";

  return {
    state,
    workspaceMode: "AI_ONLY",
    capabilities,
    canUseAi,
    access: {
      level: accessLevel,
      canUseAi,
      previewActive: trialStatus === "NOT_STARTED" && canUseAi,
      status: trialStatus || "UNKNOWN",
      daysRemaining: trial?.daysRemaining ?? null,
      trialEndsAt: trial?.trialEndsAt || null,
    },
    trial: trial ? {
      status: trialStatus,
      canUseAi,
      previewActive: trialStatus === "NOT_STARTED" && canUseAi,
      accessLevel: trial?.accessLevel || (accessLevel === "full" ? "FULL" : accessLevel === "preview" ? "PREVIEW" : "NONE"),
      daysRemaining: trial.daysRemaining ?? null,
      trialEndsAt: trial.trialEndsAt || null,
    } : null,
    sync: syncFromApi(payload),
    sourceId: source?.id ?? null,
    sourceName: source?.name || null,
    adapterKey: source?.adapterKey || null,
    sourceStatus: source?.status || null,
    lastSuccessAt: source?.lastSuccessAt || null,
    dataAsOf: sales.lastImportAt || payload?.generatedAt || source?.lastSuccessAt || null,
    generatedAt: payload?.generatedAt || null,
    firstLook: null,
    counts: {
      productsMapped: number(products.mapped),
      productsStaged: number(products.staged),
      stockRows: number(inventory.stockRows),
      importedSales: number(sales.importedSales),
      coverageDays: number(sales.coverageDays),
      costed: number(products.costed),
    },
    advice: {
      inventory: {
        level: String(payload?.inventoryAdvice?.level || "UNKNOWN"),
        ready: Boolean(payload?.inventoryAdvice?.ready),
        reasons: Array.isArray(payload?.inventoryAdvice?.reasons) ? payload.inventoryAdvice.reasons.slice(0, 4).map(String) : [],
      },
      pricing: {
        level: String(payload?.pricingAdvice?.level || "UNKNOWN"),
        ready: Boolean(payload?.pricingAdvice?.ready),
        reasons: Array.isArray(payload?.pricingAdvice?.reasons) ? payload.pricingAdvice.reasons.slice(0, 4).map(String) : [],
      },
    },
  };
}

export async function fetchStoreReadiness(session, { fetchImpl = fetch, signal } = {}) {
  if (!session) return null;
  if (session.user?.workspaceMode !== "AI_ONLY") return nativeReadiness();

  const sources = await authorizedGet(session, "/api/integrations/connectors/sources", {
    fetchImpl,
    signal,
  });
  if (!Array.isArray(sources) || sources.length === 0) {
    return {
      state: "no_source",
      workspaceMode: "AI_ONLY",
      capabilities: { products: false, sales: false, stock: false, restock: false, pricing: false, costs: false },
      sourceName: null,
      dataAsOf: null,
      generatedAt: null,
      canUseAi: false,
      access: { level: "none", canUseAi: false, previewActive: false, status: "NOT_STARTED", daysRemaining: null, trialEndsAt: null },
      sync: null,
    };
  }
  const source = sources[0];
  const [payload, workspaceState] = await Promise.all([
    authorizedGet(
      session,
      `/api/integrations/connectors/sources/${encodeURIComponent(String(source.id))}/readiness`,
      { fetchImpl, signal }
    ),
    authorizedGet(session, "/api/workspace/state", { fetchImpl, signal }),
  ]);
  const result = readinessFromApi(source, payload, workspaceState);
  const awaitingHistory = Array.isArray(result.sync?.stages)
    && result.sync.stages.some((stage) => stage?.key === "sales90d" && stage.state !== "ready");
  if (result.state === "preview" || (result.state === "ready" && awaitingHistory)) {
    // The preview state is report-first now. This small aggregate is the
    // initial value; it is optional so a transient report failure never
    // hides the factual sync progress or the remaining wait.
    try {
      result.firstLook = await authorizedGet(session, "/api/ai/first-look", { fetchImpl, signal });
    } catch (error) {
      if (signal?.aborted || error?.name === "AbortError") throw error;
      result.firstLook = null;
    }
  }
  return result;
}
