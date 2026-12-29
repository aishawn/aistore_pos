import assert from "node:assert/strict";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";

import {
  launchExtensionContext,
  projectRoot,
} from "./helpers.mjs";

const outDir = process.env.ORITHOS_VOICE_OUT || path.join(projectRoot, "..", "deliverables", "2026-12-29-assistant-voice-fix", "evidence");
await fs.mkdir(outDir, { recursive: true });

const report = {
  testedAt: new Date().toISOString(),
  checks: [],
  screenshots: [],
};
function check(name, condition, detail = "") {
  report.checks.push({ name, pass: Boolean(condition), detail });
  if (!condition) throw new Error(`Voice permission check failed: ${name}${detail ? ` — ${detail}` : ""}`);
  console.log(`PASS ${name}${detail ? ` — ${detail}` : ""}`);
}
async function screenshot(page, name) {
  await page.screenshot({ path: path.join(outDir, name) });
  report.screenshots.push(name);
}
async function waitUntil(fn, message, timeoutMs = 8_000) {
  const deadline = Date.now() + timeoutMs;
  for (;;) {
    if (await fn()) return;
    if (Date.now() >= deadline) throw new Error(`Timed out waiting: ${message}`);
    await new Promise((resolve) => setTimeout(resolve, 60));
  }
}

async function fulfillEnvelope(route, data) {
  await route.fulfill({
    status: 200,
    contentType: "application/json",
    body: JSON.stringify({ code: 0, message: "ok", data }),
  });
}

/**
 * Deterministic microphone stand-in for the real Chrome permission state
 * machine. It deliberately leaves navigator.permissions.query untouched so the
 * side panel sees "prompt" and opens the dedicated extension tab.
 */
function voiceHarnessScript() {
  class FakeMediaRecorder {
    static isTypeSupported() { return true; }
    constructor(_stream, options = {}) {
      this.mimeType = options.mimeType || "audio/webm";
      this.state = "inactive";
      this.ondataavailable = null;
      this.onstop = null;
      this.onerror = null;
    }
    start() {
      this.state = "recording";
      setTimeout(() => {
        try { this.ondataavailable?.({ data: new Blob(["fake-opus-audio"], { type: "audio/webm" }) }); } catch {}
      }, 10);
    }
    stop() {
      if (this.state === "inactive") return;
      this.state = "inactive";
      setTimeout(() => { try { this.onstop?.(); } catch {} }, 15);
    }
  }
  class FakeSpeechRecognition {
    constructor() {
      this.lang = "";
      this.interimResults = false;
      this.maxAlternatives = 1;
      this.onresult = null;
      this.onerror = null;
      this.onend = null;
      this.timer = null;
    }
    start() {
      const delay = Number(localStorage.getItem("orithos.voiceTestSpeechDelayMs") || 30);
      this.timer = setTimeout(() => {
        const text = localStorage.getItem("orithos.voiceTestSpeechTranscript");
        if (text === null) {
          this.onerror?.({ error: "no-speech" });
        } else {
          this.onresult?.({ results: [[{ transcript: text }]] });
        }
        this.onend?.();
      }, delay);
    }
    stop() {
      if (this.timer) clearTimeout(this.timer);
      this.timer = null;
      setTimeout(() => { try { this.onend?.(); } catch {} }, 0);
    }
    abort() { this.stop(); }
  }
  const fakeStream = { getTracks: () => [{ stop() {} }] };
  Object.defineProperty(window, "MediaRecorder", { configurable: true, writable: true, value: FakeMediaRecorder });
  Object.defineProperty(window, "SpeechRecognition", { configurable: true, writable: true, value: FakeSpeechRecognition });
  Object.defineProperty(window, "webkitSpeechRecognition", { configurable: true, writable: true, value: FakeSpeechRecognition });
  if (!navigator.mediaDevices) Object.defineProperty(navigator, "mediaDevices", { configurable: true, value: {} });
  Object.defineProperty(navigator.mediaDevices, "getUserMedia", {
    configurable: true,
    value: async () => {
      const mode = localStorage.getItem("orithos.voiceTestMode") || "grant";
      if (location.pathname.endsWith("voice-permission.html")) {
        const delay = Number(localStorage.getItem("orithos.voiceTestDelayMs") || 0);
        if (delay > 0) await new Promise((resolve) => setTimeout(resolve, delay));
      }
      if (mode === "deny") throw new DOMException("Permission dismissed by test", "NotAllowedError");
      if (mode === "no-device") throw new DOMException("No microphone by test", "NotFoundError");
      if (mode === "device-busy") throw new DOMException("Device busy by test", "NotReadableError");
      return fakeStream;
    },
  });
}

let context = null;
let extensionId = "";
let panel = null;
const voiceCalls = [];

const SESSION_KEY = "orithos.session.v1";
const testSession = {
  store: "voicetest",
  accessToken: "voice-test-access-token",
  refreshToken: "voice-test-refresh-token",
  expiresAt: Date.now() + 60 * 60 * 1000,
  user: {
    id: 1,
    name: "Voice Tester",
    username: "voice-tester",
    roleCode: "OWNER",
    workspaceMode: "POS",
  },
};

async function installRoutes(page, { text = "voice permission works", transcriptionAvailable = true } = {}) {
  await page.route("**/api/ai/config/client", (route) => fulfillEnvelope(route, {
    enabled: true,
    assistantAvailable: true,
    transcriptionAvailable,
  }));
  await page.route("**/api/ai/transcribe", async (route) => {
    const request = route.request();
    voiceCalls.push({
      method: request.method(),
      contentType: request.headers()["content-type"] || "",
      hasMultipartBody: /name="file"/.test(request.postData() || ""),
      hasLang: /name="lang"/.test(request.postData() || ""),
    });
    await fulfillEnvelope(route, { text, lang: "en" });
  });
}

async function setMicMode(mode, delayMs = 0) {
  await panel.evaluate(async ({ mode, delayMs }) => {
    localStorage.setItem("orithos.voiceTestMode", mode);
    localStorage.setItem("orithos.voiceTestDelayMs", String(delayMs));
  }, { mode, delayMs });
}

async function openVoicePanel({ transcriptionAvailable = true } = {}) {
  const page = await context.newPage();
  page.on("pageerror", (error) => console.log("PAGEERROR", error.message));
  page.on("console", (message) => { if (message.type() === "error") console.log("CONSOLE", message.text()); });
  await page.setViewportSize({ width: 420, height: 900 });
  await installRoutes(page, { transcriptionAvailable });
  await page.goto(`chrome-extension://${extensionId}/sidepanel.html`);
  await page.waitForFunction(() => !document.body.classList.contains("booting"), undefined, { timeout: 15_000 });
  if (!(await page.locator("#chat-view").isVisible())) {
    await page.evaluate(async ({ key, session }) => {
      await chrome.storage.session.set({ [key]: session });
    }, { key: SESSION_KEY, session: testSession });
    await page.reload();
    await page.waitForFunction(() => !document.body.classList.contains("booting"), undefined, { timeout: 15_000 });
  }
  await page.waitForSelector("#chat-view:not([hidden])", { timeout: 15_000 });
  await page.waitForFunction(() => document.querySelector("#composer-voice")?.disabled === false, undefined, { timeout: 15_000 });
  return page;
}

async function clickMicAndCapturePermissionTab(page) {
  const opened = context.waitForEvent("page", { timeout: 10_000 });
  await page.locator("#composer-voice").click();
  const permissionPage = await opened;
  await permissionPage.waitForURL(/voice-permission\.html/, { timeout: 10_000 });
  return permissionPage;
}

async function tabUrls(page) {
  return page.evaluate(async () => (await chrome.tabs.query({})).map((tab) => tab.url || tab.pendingUrl || ""));
}

try {
  const userDataDir = await fs.mkdtemp(path.join(os.tmpdir(), "orithos-voice-permission-"));
  const launched = await launchExtensionContext(userDataDir, { headless: true });
  context = launched.context;
  extensionId = launched.extensionId;
  await context.addInitScript(voiceHarnessScript);

  // 1. Prompt -> regular extension tab -> Allow -> side-panel recording -> editable draft.
  panel = await openVoicePanel();
  await setMicMode("grant", 1_800);
  await panel.locator("#composer-input").fill("draft");
  const permissionPage = await clickMicAndCapturePermissionTab(panel);
  await panel.waitForFunction(() => {
    const status = document.querySelector("#voice-status");
    return status?.dataset.state === "requesting"
      && document.querySelector("#voice-status-text")?.textContent.includes("Chrome tab");
  }, undefined, { timeout: 5_000 });
  check("side panel asks for permission in the opened Chrome tab", true);
  check("permission opens in a regular extension tab", permissionPage.url().startsWith(`chrome-extension://${extensionId}/voice-permission.html`), permissionPage.url());
  await permissionPage.waitForSelector('#voice-permission-card[data-state="requesting"]', { timeout: 3_000 });
  await screenshot(permissionPage, "01-permission-requesting.png");
  await panel.waitForSelector('#voice-status[data-state="listening"]', { timeout: 10_000 });
  check("side panel starts recording after the tab reports Allow", await panel.locator("#composer-input").isDisabled());
  await waitUntil(
    () => permissionPage.isClosed() || !context.pages().some((p) => p.url().includes("voice-permission.html")),
    "permission tab closes after Allow",
    6_000,
  );
  check("permission tab closes itself after access is granted", true);
  await panel.locator("#composer-voice").click();
  await panel.waitForFunction(() => document.querySelector("#composer-input").value === "draft voice permission works", undefined, { timeout: 15_000 });
  await panel.waitForFunction(() => document.querySelector("#voice-status").hidden, undefined, { timeout: 10_000 });
  check("transcript is appended to the existing draft and stays editable", await panel.locator("#composer-input").isEditable());
  check("voice transcript is not auto-sent", await panel.locator(".message-list > li").count() === 0);
  check("one multipart transcription reaches the tenant endpoint", voiceCalls.length === 1 && voiceCalls[0].hasMultipartBody && voiceCalls[0].hasLang, JSON.stringify(voiceCalls));
  await screenshot(panel, "02-sidepanel-transcribed.png");

  // 2. Deny -> actionable states in both places -> settings entry -> retry reports recovery.
  await setMicMode("deny", 250);
  const deniedPanel = await openVoicePanel();
  await deniedPanel.locator("#composer-input").fill("keep this");
  const deniedTab = await clickMicAndCapturePermissionTab(deniedPanel);
  await deniedTab.waitForSelector('#voice-permission-card[data-state="denied"]', { timeout: 5_000 });
  check("permission tab explains a denied microphone block", (await deniedTab.locator("#voice-permission-title").innerText()) === "Microphone access is blocked");
  check("permission tab offers retry, settings and guidance", await deniedTab.locator("#voice-permission-retry").isVisible()
    && await deniedTab.locator("#voice-permission-settings").isVisible()
    && await deniedTab.locator("#voice-permission-steps").isVisible()
    && await deniedTab.locator("#voice-permission-close").isVisible());
  await screenshot(deniedTab, "03-permission-denied.png");
  await deniedPanel.waitForSelector('#voice-status[data-state="error"]', { timeout: 5_000 });
  const deniedText = await deniedPanel.locator("#voice-status-text").innerText();
  check("side panel turns a denial into guidance, not a dead end", deniedText.includes("Microphone access is blocked"), deniedText);
  check("denied side panel offers Microphone settings and keeps the draft editable", await deniedPanel.locator("#voice-retry").isVisible()
    && (await deniedPanel.locator("#voice-retry").innerText()) === "Microphone settings"
    && await deniedPanel.locator("#composer-input").inputValue() === "keep this"
    && await deniedPanel.locator("#composer-input").isEditable());
  check("denied microphone leaves the mic ready for another attempt", await deniedPanel.locator("#composer-voice").isDisabled() === false);
  await deniedPanel.locator("#voice-retry").click();
  await waitUntil(async () => (await tabUrls(deniedPanel)).some((url) => url.startsWith("chrome://settings/content/microphone")), "microphone settings tab opens", 6_000);
  check("Microphone settings opens Chrome's microphone permission page", true);
  await deniedPanel.evaluate(() => {
    localStorage.setItem("orithos.voiceTestMode", "grant");
    localStorage.setItem("orithos.voiceTestDelayMs", "50");
  });
  await deniedTab.locator("#voice-permission-retry").click();
  await waitUntil(() => deniedTab.isClosed(), "permission tab closes after successful retry", 6_000);
  await deniedPanel.waitForFunction(() => document.querySelector("#voice-status").hidden, undefined, { timeout: 6_000 });
  check("a successful retry clears the stale side-panel block without auto-recording", await deniedPanel.locator("#composer-input").inputValue() === "keep this"
    && await deniedPanel.locator("#composer-input").isEditable()
    && voiceCalls.length === 1);

  // 3. Closing the permission tab is recoverable, not reported as a hard block.
  await deniedPanel.close();
  await setMicMode("grant", 4_000);
  const closedPanel = await openVoicePanel();
  const abandonedTab = await clickMicAndCapturePermissionTab(closedPanel);
  await closedPanel.waitForFunction(() => document.querySelector("#voice-status-text")?.textContent.includes("Chrome tab"), undefined, { timeout: 5_000 });
  await abandonedTab.close();
  await closedPanel.waitForSelector('#voice-status[data-state="error"]', { timeout: 6_000 });
  const closedText = await closedPanel.locator("#voice-status-text").innerText();
  check("closing the permission tab gives a specific recoverable message", closedText.includes("Microphone permission wasn't granted"), closedText);
  check("closed permission tab offers Try again", await closedPanel.locator("#voice-retry").isVisible()
    && (await closedPanel.locator("#voice-retry").innerText()) === "Try again"
    && await closedPanel.locator("#composer-voice").isDisabled() === false);
  await closedPanel.locator("#voice-cancel").click();
  await closedPanel.waitForFunction(() => document.querySelector("#voice-status").hidden, undefined, { timeout: 5_000 });
  check("dismissing the recoverable error keeps the composer usable", await closedPanel.locator("#composer-input").isEditable());
  await closedPanel.close();

  // 4. The permission page honours the side-panel language.
  await setMicMode("deny", 50);
  const zhPage = await context.newPage();
  await zhPage.goto(`chrome-extension://${extensionId}/voice-permission.html?lang=zh`);
  await zhPage.waitForSelector('#voice-permission-card[data-state="denied"]', { timeout: 5_000 });
  check("permission page follows the Chinese UI language", (await zhPage.locator("#voice-permission-title").innerText()) === "麦克风权限已被阻止"
    && (await zhPage.locator("#voice-permission-retry").innerText()) === "重试"
    && (await zhPage.locator("#voice-permission-settings").innerText()) === "打开麦克风设置");
  await screenshot(zhPage, "04-permission-denied-zh.png");
  await zhPage.close();

  // 5. Browser Web Speech fallback also runs where Chrome can ask for the mic.
  await setMicMode("grant", 100);
  await panel.evaluate(async () => {
    localStorage.setItem("orithos.voiceTestSpeechTranscript", "browser speech works");
    localStorage.setItem("orithos.voiceTestSpeechDelayMs", "1200");
  });
  const browserPanel = await openVoicePanel({ transcriptionAvailable: false });
  await browserPanel.locator("#composer-input").fill("fallback");
  const browserTab = await clickMicAndCapturePermissionTab(browserPanel);
  check("Web Speech fallback opens the permission tab in browser mode", browserTab.url().includes("mode=browser"), browserTab.url());
  await browserTab.waitForSelector('#voice-permission-card[data-state="listening"]', { timeout: 5_000 });
  const browserPanelState = await browserPanel.locator("#voice-status").getAttribute("data-state");
  const browserPanelText = await browserPanel.locator("#voice-status-text").innerText();
  check("browser mode listens inside the extension tab, not the side panel",
    browserPanelState === "requesting" && browserPanelText.includes("Chrome tab"),
    `${browserPanelState} — ${browserPanelText}`);
  await browserPanel.waitForFunction(() => document.querySelector("#composer-input").value === "fallback browser speech works", undefined, { timeout: 8_000 });
  await waitUntil(() => browserTab.isClosed(), "browser speech permission tab closes after its final result", 6_000);
  check("Web Speech transcript is appended and never uploaded to cloud transcription", voiceCalls.length === 1
    && await browserPanel.locator("#composer-input").isEditable());
  await screenshot(browserPanel, "05-browser-speech-fallback.png");
  await browserPanel.close();

  report.screenshots.forEach((name) => console.log(`screenshot ${name}`));
  await fs.writeFile(path.join(outDir, "voice-permission-e2e.json"), JSON.stringify(report, null, 2));
  console.log(`Voice permission E2E passed: ${report.checks.length} checks, ${report.screenshots.length} screenshots.`);
} finally {
  if (context) await context.close().catch(() => {});
}
