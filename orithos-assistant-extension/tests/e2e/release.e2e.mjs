/**
 * Release-gate E2E for Orithos Assistant.
 *
 * Phase 1 (LIVE): extract the exact Chrome Web Store zip, load it unpacked into a
 * clean Chrome profile, verify the manifest Chrome sees, sign in to the live SKR
 * store through the panel, and check real Chinese/English answer-language
 * behaviour plus the clarification → follow-up forecast path.
 *
 * Phase 2 (MOCK): language preference wiring and persistence, input guards
 * (empty / Shift+Enter / 4000-char limit), untrusted-answer rendering (XSS and
 * off-domain links), and a server 503 that recovers through the Retry action.
 *
 * Credentials come from ORITHOS_SKR_USER / ORITHOS_SKR_PASS or the repo .env via
 * liveCredentials(); values are never printed or written to the report.
 */
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { execFileSync } from "node:child_process";
import path from "node:path";
import os from "node:os";
import fs from "node:fs/promises";

import {
  extensionPath,
  launchExtensionContext,
  liveCredentials,
  openPanel,
  projectRoot,
  signInToPanel,
} from "./helpers.mjs";

const out = process.env.ORITHOS_E2E_OUT
  || path.resolve(projectRoot, "..", "deliverables", "2026-12-31-assistant-release-validation", "evidence", "release");
await fs.mkdir(out, { recursive: true });

const report = {
  startedAt: new Date().toISOString(),
  status: "RUNNING",
  checks: [],
  screenshots: [],
  live: [],
  mock: { requests: 0 },
};

let context = null;
const checks = report.checks;

function record(id, name, detail = "") {
  checks.push({ id, name, status: "PASS", detail: String(detail) });
  console.log(`PASS ${id} ${name}${detail ? ` — ${detail}` : ""}`);
}

async function runCheck(id, name, fn) {
  try {
    const detail = await fn();
    record(id, name, detail ?? "");
  } catch (error) {
    error.checkId = id;
    throw error;
  }
}

async function shot(page, name) {
  const file = path.join(out, name);
  await page.screenshot({ path: file });
  report.screenshots.push(name);
}

const cjkCount = (text) => (text.match(/[\u4e00-\u9fff]/g) || []).length;
const FALLBACK_PATTERNS = /I can compare|I can forecast|Which time period do you mean|The store outlook supports/i;

function assertChinese(label, text) {
  assert.ok(cjkCount(text) >= 8, `${label}: expected a Chinese answer, got: ${text.slice(0, 180)}`);
  assert.ok(!FALLBACK_PATTERNS.test(text), `${label}: answer fell back to English: ${text.slice(0, 180)}`);
}

function assertEnglish(label, text) {
  const letters = (text.match(/[A-Za-z]/g) || []).length;
  assert.ok(letters >= 30, `${label}: expected an English answer, got: ${text.slice(0, 180)}`);
  assert.ok(cjkCount(text) <= 2, `${label}: expected no Chinese prose, got: ${text.slice(0, 180)}`);
}

const qa = { version: null };

try {
  // ---------------------------------------------------------------- packaging
  const manifest = JSON.parse(await fs.readFile(path.join(extensionPath, "manifest.json"), "utf8"));
  const version = manifest.version;
  qa.version = version;
  report.extensionVersion = version;
  const zipName = `orithos-assistant-extension-${version}.zip`;
  const zipPath = path.join(projectRoot, "dist", zipName);
  const zipBytes = await fs.readFile(zipPath);
  const zipSha = createHash("sha256").update(zipBytes).digest("hex");
  const shaOnDisk = (await fs.readFile(path.join(projectRoot, "dist", `${zipName.replace(/\.zip$/, "")}.sha256`), "utf8")).trim().split(/\s+/)[0];
  report.package = { file: zipName, bytes: zipBytes.length, sha256: zipSha, version };
  await runCheck("PKG-01", "release zip matches its published .sha256", async () => {
    assert.equal(shaOnDisk, zipSha);
    return zipSha;
  });

  const extractDir = await fs.mkdtemp(path.join(os.tmpdir(), "orithos-release-pkg-"));
  // Windows' in-box bsdtar extracts our zip without PowerShell module overhead.
  execFileSync("tar", ["-xf", zipPath, "-C", extractDir], { stdio: "pipe" });
  await runCheck("PKG-02", "release zip extracts with manifest.json at the archive root", async () => {
    const entries = await fs.readdir(extractDir);
    assert.ok(entries.includes("manifest.json"), `manifest.json missing at root: ${entries.join(", ")}`);
    assert.ok(!entries.includes("extension"), "zip still wraps files in an extension/ folder");
    assert.ok(entries.includes("sidepanel.html") && entries.includes("background.js") && entries.includes("icons"));
    const extracted = JSON.parse(await fs.readFile(path.join(extractDir, "manifest.json"), "utf8"));
    assert.equal(extracted.version, version);
    assert.equal(extracted.manifest_version, 3);
    return `version ${version}, root entries: ${entries.sort().join(", ")}`;
  });

  // -------------------------------------------------------------------- LIVE
  const liveDir = await fs.mkdtemp(path.join(os.tmpdir(), "orithos-release-live-"));
  let launched = await launchExtensionContext(liveDir, { extensionDir: extractDir });
  context = launched.context;
  const panel = await openPanel(context, launched.extensionId);

  await runCheck("LIVE-01", "Chrome loads the packaged extension with the expected version", async () => {
    const loaded = await panel.evaluate(() => {
      const m = chrome.runtime.getManifest();
      return { version: m.version, name: m.name, mv: m.manifest_version, side_panel: m.side_panel?.default_path };
    });
    assert.equal(loaded.version, version);
    assert.equal(loaded.mv, 3);
    assert.equal(loaded.side_panel, "sidepanel.html");
    return `${loaded.name} ${loaded.version}`;
  });

  const creds = liveCredentials();
  assert.ok(creds.username && creds.password, "live SKR credentials are not available (ORITHOS_SKR_USER / ORITHOS_SKR_PASS)");
  await runCheck("LIVE-02", "live SKR sign-in succeeds in the packaged extension", async () => {
    await signInToPanel(panel, creds);
    await panel.waitForFunction(() => {
      const input = document.querySelector("#composer-input");
      return Boolean(input) && !document.body.classList.contains("is-busy")
        && !document.body.classList.contains("booting");
    }, undefined, { timeout: 60_000 });
    await panel.waitForTimeout(1500);
    assert.equal(await panel.locator("main.view:not([hidden])").getAttribute("id"), "chat-view");
    return `signed in as ${creds.store}`;
  });

  const liveRequests = [];
  panel.on("request", (request) => {
    try {
      if (request.method() === "POST" && request.url().endsWith("/api/ai/assistant")) {
        liveRequests.push({ url: request.url(), body: request.postDataJSON() });
      }
    } catch { /* ignore non-JSON */ }
  });
  const panelErrors = [];
  panel.on("pageerror", (error) => panelErrors.push(error.message));

  async function askLive(question, runId, timeoutMs = 180_000) {
    const before = await panel.locator(".message--assistant").count();
    const requestBefore = liveRequests.length;
    await panel.locator("#composer-input").fill(question);
    await panel.locator("#composer-input").press("Enter");
    await panel.waitForFunction(({ expected }) => document.querySelectorAll(".message--assistant").length > expected
      && !document.body.classList.contains("is-busy"), { expected: before }, { timeout: timeoutMs });
    await panel.waitForTimeout(200);
    const requests = liveRequests.slice(requestBefore);
    const text = await panel.locator(".message--assistant").last().innerText();
    const entry = { id: runId, question, answer: text, responseLanguage: requests.at(-1)?.body?.responseLanguage, requestCount: requests.length };
    report.live.push(entry);
    console.log(`  [${runId}] ${text.replace(/\s+/g, " ").slice(0, 140)}`);
    return { text, entry, requests };
  }

  await runCheck("LIVE-03", "Chinese question → Chinese answer with Follow question (auto) preference", async () => {
    const { text, entry, requests } = await askLive("昨天卖得最好的商品是哪个？", "LIVE-03");
    assertChinese("LIVE-03", text);
    assert.equal(requests.length, 1, "expected one assistant request");
    assert.equal(entry.responseLanguage, "auto", "default preference must send responseLanguage=auto");
    assert.equal(requests[0].body.surface, "browser_extension", "request must carry the browser extension surface hint");
    await shot(panel, "12-release-live-zh-best-seller.png");
    return text.replace(/\s+/g, " ").slice(0, 120);
  });

  await runCheck("LIVE-04", "out-of-range Chinese forecast stays Chinese and states the 1–28 day horizon", async () => {
    const { text, entry } = await askLive("明年销量预测", "LIVE-04");
    assertChinese("LIVE-04", text);
    assert.match(text, /1\s*[–—\-~至到]\s*28/);
    assert.match(text, /天|日|days?/i);
    assert.equal(entry.responseLanguage, "auto");
    await shot(panel, "13-release-live-zh-forecast-guard.png");
    return text.replace(/\s+/g, " ").slice(0, 140);
  });

  await runCheck("LIVE-05", "dead-stock question without a time period answers in Chinese", async () => {
    const { text, entry } = await askLive("哪些产品滞销了？", "LIVE-05");
    assertChinese("LIVE-05", text);
    assert.equal(entry.responseLanguage, "auto");
    return text.replace(/\s+/g, " ").slice(0, 120);
  });

  await runCheck("LIVE-06", "Chinese forecast clarification is followed by a horizon follow-up", async () => {
    const first = await askLive("销量预测？", "LIVE-06a");
    assertChinese("LIVE-06a", first.text);
    assert.match(first.text, /时间范围|时间周期|时间区间| horizon/i);
    const second = await askLive("那未来7天呢？", "LIVE-06b");
    assertChinese("LIVE-06b", second.text);
    assert.ok(!/请说明时间范围|Tell me the horizon|for example/i.test(second.text), `follow-up did not resolve the horizon: ${second.text.slice(0, 160)}`);
    await shot(panel, "14-release-live-zh-forecast-followup.png");
    return `clarify → "${second.text.replace(/\s+/g, " ").slice(0, 110)}"`;
  });

  await runCheck("LIVE-07", "English question → English answer with Follow question (auto) preference", async () => {
    const { text, entry } = await askLive("Which products are out of stock?", "LIVE-07");
    assertEnglish("LIVE-07", text);
    assert.equal(entry.responseLanguage, "auto");
    await shot(panel, "15-release-live-en-out-of-stock.png");
    return text.replace(/\s+/g, " ").slice(0, 120);
  });

  await runCheck("LIVE-08", "no uncaught page errors during the live chat session", async () => {
    assert.deepEqual(panelErrors, []);
    return "0 page errors";
  });

  await context.close();
  context = null;

  // -------------------------------------------------------------------- MOCK
  const mockDir = await fs.mkdtemp(path.join(os.tmpdir(), "orithos-release-mock-"));
  launched = await launchExtensionContext(mockDir, { extensionDir: extractDir });
  context = launched.context;
  const mock = await openPanel(context, launched.extensionId, {
    locale: "en-AU",
    prefs: { lastStore: "demo-ai", language: "en", responseLength: "standard", answerLanguage: "auto" },
  });

  let failWith503 = false;
  const mockRequests = [];
  const readyReadiness = {
    products: { mapped: 100, staged: 100, costed: 95 },
    inventory: { imported: true, stockRows: 100 },
    sales: { importedSales: 500, coverageDays: 90, lastImportAt: "2026-12-26T05:00:00Z" },
    inventoryAdvice: { ready: true, level: "READY", reasons: [] },
    pricingAdvice: { ready: true, level: "READY", reasons: [] },
    generatedAt: "2026-12-26T05:00:00Z",
    sync: {
      stage: "ready", step: 2, totalSteps: 2, initialSnapshotDone: true, initialSalesDone: true,
      salesCoverageDays: 90, targetCoverageDays: 90,
      stages: [
        { key: "snapshot", state: "ready", completedAt: "2026-12-26T05:00:00Z" },
        { key: "sales90d", state: "ready", completedAt: "2026-12-26T05:00:00Z" },
        { key: "fullHistory", state: "waiting" },
      ],
    },
  };
  const json = (route, data, status = 200) => route.fulfill({
    status,
    contentType: "application/json",
    body: JSON.stringify({ code: status === 200 ? 0 : 50300, data, ...(status === 200 ? {} : { message: "Service unavailable" }) }),
  });

  await mock.route("https://demo-ai.orithos.com.au/**", async (route) => {
    const request = route.request();
    const url = request.url();
    if (url.endsWith("/api/integrations/connectors/sources")) {
      return json(route, [{ id: 9, name: "Shopfront", adapterKey: "shopfront", status: "ACTIVE", lastSuccessAt: "2026-12-26T04:00:00Z" }]);
    }
    if (url.endsWith("/api/ai/config/client")) {
      return json(route, { enabled: true, assistantAvailable: true, transcriptionAvailable: false });
    }
    if (url.includes("/readiness")) return json(route, readyReadiness);
    if (url.endsWith("/api/workspace/state")) {
      return json(route, {
        mode: "AI_ONLY", defaultPath: "/ai", capabilities: {},
        trial: { status: "TRIAL", canUseAi: true, previewActive: false, accessLevel: "FULL", daysRemaining: 14, trialEndsAt: "2027-01-09T05:00:00Z" },
      });
    }
    if (url.endsWith("/api/ai/assistant")) {
      let payload = {};
      try { payload = request.postDataJSON() || {}; } catch { /* ignore */ }
      mockRequests.push(payload);
      report.mock.requests = mockRequests.length;
      if (failWith503) return json(route, null, 503);
      const question = String(payload.question || "");
      let answer = "This is a mocked Orithos answer for release validation.";
      if (question.includes("XSS-RELEASE-TEST")) {
        answer = "Markup check: <img data-xss=\"1\" src=x onerror=\"window.__releaseXss=1\"> **bold text** "
          + "[blocked](javascript:window.__releaseXss=2) [external](https://evil.example/x) "
          + "[safe](https://skr.orithos.com.au/stock).";
      }
      if (question.includes("RECOVERY-RELEASE-TEST")) answer = "Recovered after retry: here is the mocked sales summary.";
      return json(route, {
        threadId: null, intent: "general_answer", intentSummary: "Mocked release-check answer", answer,
        slots: {}, cards: [], writeRequests: [], parts: [], source: "mock", fastPathId: "mock",
        llmFallback: false, dataSource: "mock",
      });
    }
    return route.continue();
  });

  await mock.evaluate(async () => {
    const session = {
      store: "demo-ai", accessToken: "test-access", refreshToken: "test-refresh",
      expiresAt: Date.now() + 3_600_000,
      user: { id: 9, name: "Sam", username: "sam", workspaceMode: "AI_ONLY" },
    };
    await chrome.storage.session.set({ "orithos.session.v1": session });
  });
  await mock.reload();
  await mock.waitForFunction(() => !document.body.classList.contains("booting"));
  await mock.waitForFunction(() => {
    const input = document.querySelector("#composer-input");
    const chat = document.querySelector("#chat-view");
    return Boolean(input) && chat && !chat.hidden && !input.disabled
      && !document.body.classList.contains("is-busy");
  }, undefined, { timeout: 20_000 });
  await mock.waitForTimeout(600);

  const readPrefs = () => mock.evaluate(async () => (await chrome.storage.local.get("orithos.prefs.v1"))["orithos.prefs.v1"] || {});
  async function askMock(question, runId, { expectError = false } = {}) {
    const before = await mock.locator(".message--assistant").count();
    const requestBefore = mockRequests.length;
    await mock.locator("#composer-input").fill(question);
    await mock.locator("#composer-input").press("Enter");
    if (expectError) {
      await mock.waitForSelector(".message--error[role=\"alert\"]", { timeout: 20_000 });
      await mock.waitForFunction(() => !document.body.classList.contains("is-busy"), undefined, { timeout: 10_000 });
    } else {
      await mock.waitForFunction(({ expected }) => document.querySelectorAll(".message--assistant").length > expected
        && !document.body.classList.contains("is-busy"), { expected: before }, { timeout: 20_000 });
    }
    await mock.waitForTimeout(150);
    return {
      requests: mockRequests.slice(requestBefore),
      text: expectError ? "" : await mock.locator(".message--assistant").last().innerText(),
      runId,
    };
  }

  await runCheck("MOCK-01", "answer-language setting persists and is sent as responseLanguage=zh", async () => {
    await mock.locator("#open-settings").click();
    await mock.locator("#settings-dialog").waitFor({ state: "visible" });
    await mock.locator('[data-set-answer-language="zh"]').click();
    await mock.waitForFunction(async () => {
      const prefs = (await chrome.storage.local.get("orithos.prefs.v1"))["orithos.prefs.v1"] || {};
      return prefs.answerLanguage === "zh";
    }, undefined, { timeout: 5000 });
    await mock.locator("#close-settings").click();
    await mock.locator("#settings-dialog").waitFor({ state: "hidden" });
    const result = await askMock("How were sales today?", "MOCK-01");
    assert.equal(result.requests.length, 1);
    assert.equal(result.requests[0].responseLanguage, "zh");
    assert.equal((await readPrefs()).answerLanguage, "zh");
    await shot(mock, "16-release-mock-language-pref-zh.png");
    return "preference stored as zh, request sent responseLanguage=zh";
  });

  await runCheck("MOCK-02", "answer-language preference survives a panel reload and stays zh", async () => {
    await mock.reload();
    await mock.waitForFunction(() => !document.body.classList.contains("booting"));
    await mock.waitForFunction(() => {
      const input = document.querySelector("#composer-input");
      return Boolean(input) && !input.disabled && !document.body.classList.contains("is-busy");
    }, undefined, { timeout: 20_000 });
    await mock.waitForTimeout(600);
    assert.equal((await readPrefs()).answerLanguage, "zh");
    const result = await askMock("Please share the store picture.", "MOCK-02");
    assert.equal(result.requests.length, 1);
    assert.equal(result.requests[0].responseLanguage, "zh");
    return "zh preference loaded from storage after reload";
  });

  await runCheck("MOCK-03", "composer guards: 4000-char limit, empty Enter, Shift+Enter newline, no accidental send", async () => {
    const input = mock.locator("#composer-input");
    assert.equal(await input.getAttribute("maxlength"), "4000");
    const before = mockRequests.length;
    await input.fill("");
    await input.press("Enter");
    await mock.waitForTimeout(250);
    assert.equal(mockRequests.length, before, "empty question must not send a request");
    await input.fill("Line one");
    await input.press("Shift+Enter");
    await input.type("Line two");
    assert.match(await input.inputValue(), /Line one\nLine two/);
    assert.equal(mockRequests.length, before, "Shift+Enter must insert a newline, not send");
    await input.fill("");
    await input.evaluate((element) => {
      element.value = "x".repeat(4001);
      element.dispatchEvent(new Event("input", { bubbles: true }));
    });
    await input.press("Enter");
    await mock.waitForTimeout(300);
    assert.equal(mockRequests.length, before, "oversized question must not send a request");
    assert.equal(await mock.locator("#toast").isVisible(), true, "oversized question should show a toast");
    assert.match(await mock.locator("#toast").innerText(), /4,?000/);
    await input.fill("");
    return "4,000 maxlength, empty blocked, Shift+Enter newline kept, 4,001-char send blocked with toast";
  });

  await runCheck("MOCK-04", "untrusted answer markup and links cannot execute or leave Orithos domains", async () => {
    const { text } = await askMock("XSS-RELEASE-TEST", "MOCK-04");
    const state = await mock.evaluate(() => {
      const root = document.querySelector(".message--assistant:last-of-type .md") || document.querySelector(".message--assistant .md");
      const links = [...document.querySelectorAll(".message--assistant .md a")].map((a) => a.href);
      return {
        flag: window.__releaseXss,
        dangerous: root ? root.querySelectorAll("img,script,iframe,object,embed,[data-xss],[onerror],[onclick]").length : -1,
        links,
      };
    });
    assert.equal(state.flag, undefined, "onerror/javascript URL executed");
    assert.equal(state.dangerous, 0, "answer markup created active DOM elements");
    for (const href of state.links) {
      const host = new URL(href).hostname;
      assert.ok(host === "orithos.com.au" || host.endsWith(".orithos.com.au"), `link escaped Orithos domain: ${href}`);
    }
    assert.ok(state.links.length >= 1, "safe Orithos link should still render as a link");
    assert.match(text, /bold text/);
    await shot(mock, "17-release-mock-markup-safe.png");
    return `dangerous elements ${state.dangerous}, rendered links: ${state.links.join(", ")}`;
  });

  await runCheck("MOCK-05", "HTTP 503 is retried once, shows an alert + Retry, then recovers", async () => {
    failWith503 = true;
    const beforeAssistants = await mock.locator(".message--assistant").count();
    const requestBefore = mockRequests.length;
    await mock.locator("#composer-input").fill("RECOVERY-RELEASE-TEST");
    await mock.locator("#composer-input").press("Enter");
    await mock.waitForSelector(".message--error[role=\"alert\"]", { timeout: 20_000 });
    await mock.waitForFunction(() => !document.body.classList.contains("is-busy"), undefined, { timeout: 10_000 });
    assert.equal(mockRequests.length, requestBefore + 2, "503 should be attempted twice (one retry) before failing");
    const errorText = await mock.locator(".message--error[role=\"alert\"]").innerText();
    assert.ok(errorText.length > 0, "error alert should explain the failure");
    const retry = mock.locator(".message--error .retry-button[data-action=\"retry\"]");
    assert.equal(await retry.isVisible(), true, "Retry action should be offered");
    assert.match(await retry.innerText(), /Retry|Try again|重试/i);
    await shot(mock, "18-release-mock-server-error-retry.png");
    assert.equal(await mock.locator("#composer-input").isDisabled(), false, "composer input should be usable after a failure");
    await mock.locator("#composer-input").fill("ready?");
    assert.equal(await mock.locator("#composer-send").isEnabled(), true, "typing should re-enable Send after a failure");
    await mock.locator("#composer-input").fill("");
    failWith503 = false;
    await retry.click();
    await mock.waitForFunction(({ expected }) => document.querySelectorAll(".message--assistant").length > expected
      && !document.body.classList.contains("is-busy"), { expected: beforeAssistants }, { timeout: 20_000 });
    const lastText = await mock.locator(".message--assistant").last().innerText();
    assert.match(lastText, /Recovered after retry/);
    const lastRequest = mockRequests.at(-1);
    assert.equal(lastRequest.question, "RECOVERY-RELEASE-TEST");
    assert.equal(lastRequest.responseLanguage, "zh");
    assert.equal(lastRequest.clientTurnId, mockRequests[requestBefore].clientTurnId, "retry should keep the same client turn id");
    await shot(mock, "19-release-mock-recovered.png");
    return `alert shown, 2 attempts, Retry recovered with responseLanguage=zh and same clientTurnId`;
  });

  await context.close();
  context = null;

  report.status = "PASS";
  report.finishedAt = new Date().toISOString();
  await fs.writeFile(path.join(out, "release-e2e.json"), JSON.stringify(report, null, 2));
  console.log(`\nRelease E2E passed: ${checks.length} checks (live SKR + packaged build + mocked edge cases).`);
  console.log(`Evidence: ${path.join(out, "release-e2e.json")}`);
} catch (error) {
  report.status = "FAIL";
  report.finishedAt = new Date().toISOString();
  report.failed = { checkId: error.checkId || null, message: error.message, stack: error.stack };
  console.error(`\nFAIL ${error.checkId || ""} ${error.message}`);
  try {
    await fs.writeFile(path.join(out, "release-e2e.json"), JSON.stringify(report, null, 2));
  } catch { /* ignore report write failure */ }
  process.exitCode = 1;
} finally {
  if (context) await context.close().catch(() => {});
}
