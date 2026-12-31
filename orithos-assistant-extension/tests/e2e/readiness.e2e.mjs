import assert from "node:assert/strict";
import path from "node:path";
import fs from "node:fs/promises";
import os from "node:os";

import { launchExtensionContext, openPanel, projectRoot } from "./helpers.mjs";

const out = process.env.ORITHOS_E2E_OUT
  || path.resolve(projectRoot, "..", "deliverables", "2026-12-26-legacy-pos-assistant-extension", "evidence");
await fs.mkdir(out, { recursive: true });
const dir = await fs.mkdtemp(path.join(os.tmpdir(), "orithos-ext-readiness-"));
let context;

try {
  const launched = await launchExtensionContext(dir);
  context = launched.context;
  const { extensionId } = launched;
  const panel = await openPanel(context, extensionId, {
    locale: "en-AU",
    prefs: { lastStore: "demo-ai", language: "en", responseLength: "standard" },
  });
  const errors = [];
  panel.on("pageerror", (error) => errors.push(error.message));
  panel.on("console", (message) => {
    if (message.type() !== "error") return;
    const location = message.location();
    errors.push(`${message.text()} [${location.url || "unknown"}:${location.lineNumber ?? ""}]`);
  });

  let mode = "none";
  let intercepted = 0;
  const waitingRequests = [];
  const workspaceState = () => {
    const trial = mode === "ready"
      ? { status: "TRIAL", canUseAi: true, previewActive: false, accessLevel: "FULL", daysRemaining: 14, trialEndsAt: "2027-01-09T05:00:00Z" }
      : mode === "preview"
        ? { status: "NOT_STARTED", canUseAi: true, previewActive: true, accessLevel: "PREVIEW" }
        : { status: "NOT_STARTED", canUseAi: false, previewActive: false, accessLevel: "NONE" };
    return { mode: "AI_ONLY", defaultPath: "/ai", capabilities: {}, trial };
  };
  await panel.route("https://demo-ai.orithos.com.au/**", async (route) => {
    intercepted += 1;
    const url = route.request().url();
    if (url.endsWith("/api/integrations/connectors/sources")) {
      const data = mode === "none"
        ? []
        : [{ id: 9, name: "Shopfront", adapterKey: "shopfront", status: "ACTIVE", lastSuccessAt: "2026-12-26T04:00:00Z" }];
      return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ code: 0, data }) });
    }
    if (url.includes("/readiness")) {
      const partial = {
        products: { mapped: 12, staged: 12, costed: 0 },
        inventory: { imported: true, stockRows: 12 },
        sales: { importedSales: 0, coverageDays: 0 },
        inventoryAdvice: { ready: false, level: "PARTIAL", reasons: ["Need sales"] },
        pricingAdvice: { ready: false, level: "BLOCKED", reasons: [] },
        generatedAt: "2026-12-26T05:00:00Z",
        sync: {
          stage: "snapshot",
          step: 1,
          totalSteps: 3,
          initialSnapshotDone: false,
          initialSalesDone: false,
          salesCoverageDays: 0,
          targetCoverageDays: 90,
          stages: [
            { key: "snapshot", state: "running", startedAt: "2026-12-26T05:00:00Z", eta: { minutesMin: 2, minutesMax: 4 } },
            { key: "sales90d", state: "waiting" },
            { key: "fullHistory", state: "waiting" },
          ],
        },
      };
      const ready = {
        products: { mapped: 100, staged: 100, costed: 95 },
        inventory: { imported: true, stockRows: 100 },
        sales: { importedSales: 500, coverageDays: 60, lastImportAt: "2026-12-26T05:00:00Z" },
        inventoryAdvice: { ready: true, level: "READY", reasons: [] },
        pricingAdvice: { ready: true, level: "READY", reasons: [] },
        generatedAt: "2026-12-26T05:00:00Z",
        sync: {
          stage: "ready",
          step: 2,
          totalSteps: 2,
          initialSnapshotDone: true,
          initialSalesDone: true,
          salesCoverageDays: 90,
          targetCoverageDays: 90,
          stages: [
            { key: "snapshot", state: "ready", completedAt: "2026-12-26T05:00:00Z" },
            { key: "sales90d", state: "ready", completedAt: "2026-12-26T05:00:00Z" },
            { key: "fullHistory", state: "waiting" },
          ],
        },
      };
      const preview = {
        products: { mapped: 100, staged: 100, costed: 0 },
        inventory: { imported: true, stockRows: 100 },
        sales: { importedSales: 420, coverageDays: 7, lastImportAt: "2026-12-26T05:00:00Z" },
        inventoryAdvice: { ready: false, level: "PARTIAL", reasons: ["Sales history covers 7 days; inventory advice needs at least 56 days."] },
        pricingAdvice: { ready: false, level: "PARTIAL", reasons: ["100 mapped product(s) have no cost yet."] },
        sync: {
          stage: "backfilling",
          step: 2,
          totalSteps: 2,
          initialSnapshotDone: true,
          initialSalesDone: false,
          salesCoverageDays: 7,
          targetCoverageDays: 90,
          stages: [
            { key: "snapshot", state: "ready", completedAt: "2026-12-26T05:00:00Z" },
            { key: "sales90d", state: "running", eta: { minutesMin: 5, minutesMax: 8 } },
            { key: "fullHistory", state: "waiting" },
          ],
        },
        generatedAt: "2026-12-26T05:00:00Z",
      };
      const data = mode === "partial" ? partial : mode === "preview" ? preview : ready;
      return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ code: 0, data }) });
    }
    if (url.endsWith("/api/ai/config/client")) {
      return route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({ code: 0, data: { enabled: true, assistantAvailable: true, transcriptionAvailable: false } }),
      });
    }
    if (url.endsWith("/api/ai/first-look")) {
      const data = {
        available: true,
        accessLevel: "PREVIEW",
        generatedAt: "2026-12-26T05:00:00Z",
        report: {
          businessDate: "2026-12-26",
          timeZone: "Australia/Melbourne",
          currency: "AUD",
          revenue: 3201.71,
          transactions: 62,
          averageSale: 51.64,
          topProducts: [{ name: "C/DRY 330ML", revenue: 1000, quantity: 120 }],
          inventory: { unitsOnHand: 30611, activeSkus: 100, inStockSkus: 81, negativeStockSkus: 4, zeroStockSkus: 15 },
          costCoverage: { mappedSkus: 100, costedSkus: 0 },
        },
        wait: {
          active: mode === "preview",
          stage: "backfilling", minutesMin: 5, minutesMax: 8,
          coverageDays: 7, targetCoverageDays: 90,
        },
      };
      return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ code: 0, data }) });
    }
    if (url.endsWith("/api/ai/assistant")) {
      waitingRequests.push(route.request().postDataJSON());
      const data = {
        threadId: null,
        intent: "first_look_wait",
        intentSummary: "Your first snapshot is ready. Full answers and the detailed report are still syncing.",
        answer: "Your first snapshot report is ready to read now. To answer this question accurately and produce your detailed report, I need about 5-8 more minutes to finish importing your sales history. I will not guess from a single day.",
        slots: { waitMinutesMin: "5", waitMinutesMax: "8" },
        cards: [], writeRequests: [], parts: [],
        source: "first_look_wait", fastPathId: "first_look_wait", llmFallback: false,
        dataSource: "orithos_store_sync",
      };
      return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ code: 0, data }) });
    }
    if (url.endsWith("/api/workspace/state")) {
      return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ code: 0, data: workspaceState() }) });
    }
    return route.continue();
  });

  await panel.evaluate(async () => {
    const session = {
      store: "demo-ai",
      accessToken: "test-access",
      refreshToken: "test-refresh",
      expiresAt: Date.now() + 3_600_000,
      user: { id: 9, name: "Sam", username: "sam", workspaceMode: "AI_ONLY" },
    };
    await chrome.storage.session.set({ "orithos.session.v1": session });
  });
  await panel.reload();
  await panel.waitForFunction(() => !document.body.classList.contains("booting"));
  await panel.waitForTimeout(800);

  assert.equal(await panel.locator("main.view:not([hidden])").getAttribute("id"), "chat-view");
  assert.equal(await panel.locator(".readiness-title").innerText(), "Connect your POS to unlock answers.");
  assert.equal(await panel.locator(".quick-card").count(), 0);
  assert.equal(await panel.locator(".readiness-actions .primary-button").innerText(), "Connect my POS");
  await panel.screenshot({ path: path.join(out, "09-readiness-no-source.png") });

  mode = "partial";
  await panel.locator(".readiness-actions button").filter({ hasText: "Check again" }).click();
  await panel.waitForFunction(() => document.querySelector(".readiness-title")?.textContent === "Preparing your store snapshot");
  assert.equal(await panel.locator(".readiness-check").count(), 0, "the legacy checklist UI is gone; one quiet sync card remains");
  assert.equal(await panel.locator(".readiness-timing").isVisible(), true, "the running snapshot stage shows a measured ETA");
  assert.equal(await panel.locator(".quick-card").count(), 0, "no starter prompt is clickable until AI access is allowed");
  assert.equal(await panel.locator(".readiness-partial-ask").count(), 0, "no question is advertised before the snapshot is ready");
  await panel.screenshot({ path: path.join(out, "10-readiness-partial.png") });

  // Partial state has no manual refresh button; polling and a panel reload both re-read readiness.
  mode = "preview";
  await panel.reload();
  await panel.waitForFunction(() => !document.body.classList.contains("booting"));
  await panel.waitForFunction(() => document.querySelector(".readiness-title")?.textContent === "Finishing your 90-day sales history…");
  assert.equal(await panel.locator(".quick-card").count(), 0, "preview offers a report, not answerable starters");
  assert.match(await panel.locator(".readiness-snapshot").innerText(), /\$3,201\.71/);
  assert.match(await panel.locator(".readiness-snapshot").innerText(), /62/);
  assert.match(await panel.locator(".readiness-snapshot").innerText(), /C\/DRY 330ML/);
  assert.match(await panel.locator(".readiness-wait").innerText(), /90-day sales history: about 5-8 minutes remaining/);
  assert.equal(await panel.locator(".readiness-actions .primary-button").innerText(), "Read my snapshot");
  await panel.screenshot({ path: path.join(out, "11-readiness-preview.png") });

  // The key new behavior: a boss can still ask, but gets the honest wait (not
  // a model answer from one day), and the report-first card is not counted as
  // a real assistant answer.
  await panel.locator("#composer-input").fill("What should I reorder?");
  await panel.locator("#composer-input").press("Enter");
  await panel.waitForSelector(".message--waiting");
  const waitCard = await panel.locator(".message--waiting .capability-wait-card").innerText();
  assert.match(waitCard, /This analysis needs 90 days of sales history/);
  assert.match(waitCard, /90-day sales history: about 5-8 minutes remaining/);
  assert.match(waitCard, /Your question stays in the message box/);
  assert.equal(await panel.locator('.first-look-wait-action[data-action="open-first-snapshot"]').innerText(), "Read my snapshot");
  assert.equal(await panel.locator('.first-look-wait-action[data-action="remind-first-look"]').isVisible(), true);
  assert.equal(waitingRequests.length, 1);
  assert.equal(waitingRequests[0].question, "What should I reorder?");
  await panel.screenshot({ path: path.join(out, "11b-readiness-wait-reply.png") });

  mode = "ready";
  await panel.evaluate(() => chrome.storage.session.remove("orithos.chat.v1.demo-ai"));
  await panel.reload();
  await panel.waitForFunction(() => !document.body.classList.contains("booting"));
  await panel.waitForFunction(() => document.querySelector(".readiness-title")?.textContent === "Your 90-day answers are ready.");
  assert.equal(await panel.locator("#readiness-card").isVisible(), true);
  assert.equal(await panel.locator("#hero-title").isVisible(), true);
  assert.equal(await panel.locator(".quick-card").count(), 4);
  assert.equal(await panel.locator(".readiness-actions .primary-button").innerText(), "Open your detailed report");
  assert.equal(errors.length, 0, errors.join(" | "));
  assert.equal(intercepted >= 8, true);
  console.log("Readiness E2E passed: no-source → partial sync → first snapshot + honest Q&A wait → deep ready, 0 console errors.");
} finally {
  if (context) await context.close().catch(() => {});
  await fs.rm(dir, { recursive: true, force: true }).catch(() => {});
}
