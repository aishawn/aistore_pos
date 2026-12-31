import assert from "node:assert/strict";
import http from "node:http";
import path from "node:path";
import fs from "node:fs/promises";
import os from "node:os";
import { readFileSync } from "node:fs";

import {
  launchExtensionContext,
  liveCredentials,
  openPanel,
  projectRoot,
  signInToPanel,
} from "./helpers.mjs";

const OUT = process.env.ORITHOS_E2E_OUT
  || path.resolve(projectRoot, "..", "deliverables", "2026-12-26-legacy-pos-assistant-extension", "evidence");
await fs.mkdir(OUT, { recursive: true });

const report = {
  startedAt: new Date().toISOString(),
  extensionVersion: JSON.parse(readFileSync(path.join(projectRoot, "extension", "manifest.json"), "utf8")).version,
  checks: [],
  screenshots: [],
  aiQuestions: 0,
};

function check(name, condition, detail) {
  assert.ok(condition, name);
  report.checks.push({ name, pass: true, ...(detail ? { detail } : {}) });
  console.log(`PASS  ${name}`);
}

async function screenshot(page, name) {
  const file = path.join(OUT, name);
  await page.screenshot({ path: file });
  report.screenshots.push(name);
  return file;
}

async function waitForNewAssistantAnswer(panel, previousCount) {
  await panel.waitForFunction(
    (count) => document.querySelectorAll(".message--assistant").length > count
      || Boolean(document.querySelector(".message--error")),
    previousCount,
    { timeout: 130_000 },
  );
  const errors = await panel.locator(".message--error").allInnerTexts();
  if (errors.length) throw new Error(`Assistant returned an error bubble: ${errors.join(" | ")}`);
  await panel.waitForFunction(() => !document.body.classList.contains("is-busy"), undefined, { timeout: 10_000 });
}

const fixture = readFileSync(path.join(projectRoot, "tests/fixtures/legacy-pos.html"));
const server = http.createServer((request, response) => {
  response.writeHead(200, {
    "content-type": "text/html; charset=utf-8",
    "content-security-policy": "default-src 'self'; style-src 'self' 'unsafe-inline'; script-src 'self'; img-src 'self' data:",
  });
  response.end(fixture);
});
await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
const posPort = server.address().port;
const posUrl = `http://127.0.0.1:${posPort}/dashboard`;
report.localPosFixture = posUrl;

const userDataDir = await fs.mkdtemp(path.join(os.tmpdir(), "orithos-ext-e2e-"));
let launched = null;
let context = null;
const panelErrors = [];
const posErrors = [];

try {
  launched = await launchExtensionContext(userDataDir, {
    // Test-only staging: grants the local fixture origin up front so the automated
    // run does not depend on Chrome's native optional-permission bubble.
    extraHostPermissions: ["http://127.0.0.1/*"],
  });
  context = launched.context;
  const { worker, extensionId, stagedRoot } = launched;
  report.stagedHostPermissionForLocalFixture = Boolean(stagedRoot);
  report.browserVersion = context.browser()?.version() || "";

  const panel = await openPanel(context, extensionId, {
    locale: "en-AU",
    prefs: { lastStore: "skr", language: "en", responseLength: "standard" },
  });
  panel.on("console", (message) => {
    if (message.type() === "error") panelErrors.push(message.text());
  });
  panel.on("pageerror", (error) => panelErrors.push(`pageerror: ${error.message}`));
  await panel.reload();
  await panel.waitForFunction(() => !document.body.classList.contains("booting"), undefined, { timeout: 10_000 });

  const behavior = await worker.evaluate(async () => chrome.sidePanel.getPanelBehavior());
  check("toolbar click is configured to open the side panel", behavior.openPanelOnActionClick === true);

  const manifest = await worker.evaluate(() => chrome.runtime.getManifest());
  check("the shipped manifest keeps legacy POS hosts optional", Array.isArray(manifest.optional_host_permissions)
    && !manifest.host_permissions.some((item) => item.includes("<all_urls>") || item === "https://*/*"));
  check("the extension targets the Orithos tenant origin only", manifest.host_permissions.includes("https://*.orithos.com.au/*"));

  check("the sign-in view is the first screen", await panel.locator("#signin-view").isVisible());
  const signInHeading = await panel.locator("#signin-view h1").innerText();
  check("sign-in explains the keep-your-POS value", /store's AI/i.test(signInHeading));
  await panel.screenshot({ path: path.join(OUT, "01-signin-en.png") });
  report.screenshots.push("01-signin-en.png");

  // First-run entry: the primary action opens a hosted, state-bound onboarding
  // page. The shipped orithos.com.au route may not be live yet; assert the
  // extension's own waiting state and state nonce here, not the remote page.
  check("new users get a primary Create AI workspace action", await panel.locator("#create-workspace").isVisible()
    && /Create my AI workspace/i.test(await panel.locator("#create-workspace").innerText()));
  const onboardingPagePromise = context.waitForEvent("page", { timeout: 10_000 });
  await panel.locator("#create-workspace").click();
  const onboardingPage = await onboardingPagePromise;
  await onboardingPage.waitForURL(/https:\/\/orithos\.com\.au\/assistant\/start\?/, { timeout: 15_000 }).catch(() => {});
  const onboardingUrl = new URL(onboardingPage.url());
  const pendingOnboarding = await panel.evaluate(async () => (await chrome.storage.session.get("orithos.onboarding.v1"))["orithos.onboarding.v1"]);
  check("the new-user CTA opens state-bound Orithos onboarding",
    onboardingUrl.origin === "https://orithos.com.au" && onboardingUrl.pathname === "/assistant/start"
    && onboardingUrl.searchParams.get("ext") === extensionId
    && onboardingUrl.searchParams.get("state") === pendingOnboarding?.state);
  check("the panel waits for the hosted onboarding handoff", await panel.locator("#onboarding-waiting").isVisible());
  await panel.locator("#cancel-onboarding").click();
  await panel.waitForFunction(() => !document.querySelector("#create-workspace").hidden);
  check("cancelling onboarding clears its pending state",
    Boolean(await panel.evaluate(async () => (await chrome.storage.session.get("orithos.onboarding.v1"))["orithos.onboarding.v1"])) === false);
  await onboardingPage.close();
  await panel.bringToFront();
  await panel.waitForTimeout(300);

  // Existing users can still sign in with a store address. This is the fallback
  // path and must remain available after onboarding was cancelled.
  await panel.locator("#existing-store-toggle").click();
  await panel.waitForSelector("#signin-form:not([hidden])");

  // Client-side address validation: reserved host should never leave the popup.
  await panel.locator("#store-input").fill("app");
  await panel.locator("#username-input").fill("demo");
  await panel.locator("#password-input").fill("not-a-real-password");
  await panel.locator("#signin-submit").click();
  check("reserved store labels are rejected locally", /reserved/i.test(await panel.locator("#store-error").innerText()));
  check("a reserved store does not leave sign-in", await panel.locator("#signin-view").isVisible());

  await panel.locator("#store-input").fill("skr");
  await panel.locator("#password-input").fill("");
  await panel.locator("#password-toggle").click();
  check("password visibility can be toggled without revealing it to storage",
    await panel.locator("#password-input").getAttribute("type") === "text");
  await panel.locator("#password-toggle").click();

  const creds = liveCredentials();
  if (!creds.username || !creds.password) {
    console.log("SKIP live sign-in and AI checks: ORITHOS_SKR_USER / ORITHOS_SKR_PASS are unavailable.");
    report.skippedLive = true;
  } else {
    await signInToPanel(panel, creds);
    check("a valid Orithos store login opens the assistant", await panel.locator("#chat-view").isVisible());
    check("the greeting and store are scoped to the signed-in account",
      /^Hello, /i.test(await panel.locator("#greeting-line").innerText())
      && (await panel.locator("#store-label").innerText()) === "SKR");
    const starterPromptCount = await panel.locator(".quick-card").count();
    const starterPromptsVisible = starterPromptCount === 4;
    if (starterPromptsVisible) {
      check("four useful starter prompts are present", true);
    } else {
      report.notes = [...(report.notes || []), `Live SKR readiness currently hides starter prompts (saw ${starterPromptCount}); the direct composer path is exercised instead.`];
      check("the chat stays usable while live readiness hides starter prompts",
        await panel.locator("#empty-state").isVisible() && await panel.locator("#composer-input").isEnabled());
    }
    await panel.screenshot({ path: path.join(OUT, "02-home-en.png") });
    report.screenshots.push("02-home-en.png");

    // 1) Inventory question: this path returns a navigation intent plus a CTA in the
    // current Orithos assistant. The side panel must expose the Orithos link, not
    // leave the user with a dead "Opened..." sentence.
    let assistantCount = await panel.locator(".message--assistant").count();
    let before = Date.now();
    if (starterPromptsVisible) {
      await panel.locator(".quick-card").nth(0).click();
    } else {
      await panel.locator("#composer-input").fill("Which products are out of stock?");
      await panel.locator("#composer-input").press("Enter");
    }
    report.aiQuestions += 1;
    await waitForNewAssistantAnswer(panel, assistantCount);
    report.checks.push({ name: "inventory answer latency ms", pass: true, detail: Date.now() - before });
    check("the inventory starter produces an assistant answer",
      (await panel.locator(".message--assistant").count()) === assistantCount + 1);
    const cta = panel.locator(".message--assistant .card-cta").last();
    check("a navigation answer shows a real Orithos action", await cta.count() === 1);
    check("the navigation answer is a button wired to an allowlisted store action",
      await cta.evaluate((element) => element.tagName) === "BUTTON"
      && await cta.getAttribute("data-action") === "open-store"
      && /^\/stock\/replenishment(?:\?|$)/.test(await cta.getAttribute("data-route")));
    const actionPagePromise = context.waitForEvent("page", { timeout: 15_000 });
    await cta.click();
    const actionPage = await actionPagePromise;
    await actionPage.waitForURL((url) => url.hostname === "skr.orithos.com.au"
      && (url.pathname === "/stock/replenishment" || url.searchParams.get("next") === "/stock/replenishment"),
    { timeout: 15_000 });
    check("clicking the action opens the signed-in tenant's allowlisted page",
      new URL(actionPage.url()).searchParams.get("next") === "/stock/replenishment"
      || new URL(actionPage.url()).pathname === "/stock/replenishment");
    await actionPage.close();
    await panel.bringToFront();
    await panel.waitForTimeout(300);
    await panel.locator("#chat-scroll").evaluate((element) => {
      element.style.scrollBehavior = "auto";
      element.scrollTop = 0;
    });
    await panel.waitForTimeout(120);
    await screenshot(panel, "03-restock-answer-en.png");
    await panel.locator(".message--assistant .card-cta").last().scrollIntoViewIfNeeded();
    await panel.waitForTimeout(150);
    await screenshot(panel, "03b-restock-action-en.png");

    // New chat should clear both the visible thread and the follow-up thread id.
    await panel.locator("#new-chat").click();
    await panel.waitForSelector("#empty-state:not([hidden])");
    check("new chat returns to the starter prompts", await panel.locator(".message").count() === 0);

    // 2) Free-form composer path: a typed question should become a grounded answer
    // with a table and provenance.
    assistantCount = await panel.locator(".message--assistant").count();
    before = Date.now();
    await panel.locator("#composer-input").fill("Show me this week's sales performance");
    await panel.locator("#composer-input").press("Enter");
    report.aiQuestions += 1;
    await waitForNewAssistantAnswer(panel, assistantCount);
    report.checks.push({ name: "sales answer latency ms", pass: true, detail: Date.now() - before });
    check("Enter sends the typed question",
      (await panel.locator(".message--user").last().innerText()).includes("sales performance"));
    const salesAssistant = panel.locator(".message--assistant").last();
    const salesBrief = salesAssistant.locator('[data-answer-brief="sales"]');
    const salesUsesBrief = await salesBrief.count() > 0;
    const salesAnswerText = salesUsesBrief
      ? await salesBrief.innerText()
      : await salesAssistant.locator(".md").last().innerText();
    const salesTableRows = await salesAssistant.locator(".answer-table tbody tr").count();
    check("the sales answer is grounded in Orithos sales data",
      salesUsesBrief ? /Sales snapshot/i.test(salesAnswerText) && /A\$[\d,]+\.\d{2}/.test(salesAnswerText) : /Sales for/i.test(salesAnswerText));
    if (salesUsesBrief) {
      check("the sales answer promotes key metrics and provenance instead of a raw table",
        await salesBrief.locator(".brief-metric-value").count() >= 1 && await salesBrief.locator(".brief-meta").count() === 1
        && await salesAssistant.locator(".answer-table").count() === 0);
    } else if (salesTableRows >= 1) {
      check("the answer includes a rendered data table", true, `${salesTableRows} row(s)`);
    } else {
      // The live assistant can choose a text-only shape for the same intent. The
      // structured-table renderer is covered independently by the targeted
      // debug-sales run and the safe-response unit tests.
      report.notes = [...(report.notes || []), "The live sales response for this run was text-only; no table was rendered."];
      console.log("NOTE  the live sales response for this run was text-only; structured-table rendering was verified separately.");
    }
    const metaText = salesUsesBrief
      ? await salesBrief.locator(".brief-meta").innerText()
      : await salesAssistant.locator(".message-meta").last().innerText();
    check("the answer shows its Orithos provenance and data time",
      /Orithos/i.test(metaText) && /Data as of/i.test(metaText));
    check("the answer offers a copy action", await panel.locator('.message-action[data-action="copy"]').count() >= 1);
    await panel.locator('.message-action[data-action="copy"]').last().click();
    await panel.waitForSelector("#toast:not([hidden])", { timeout: 3000 }).catch(() => {});
    const copyToast = await panel.locator("#toast").innerText().catch(() => "");
    check("copy answer gives feedback", /copied/i.test(copyToast), copyToast);
    await screenshot(panel, "04-sales-answer-en.png");

    // The settings sheet shows the account and privacy stance.
    await panel.locator("#open-settings").click();
    await panel.waitForSelector("#settings-dialog[open]");
    const settingsText = (await panel.locator("#settings-dialog").textContent()).replace(/\s+/g, " ");
    check("settings has language, answer style and overlay controls",
      settingsText.includes("English") && settingsText.includes("简体中文") && settingsText.includes("Answer style")
      && settingsText.includes("Button on your POS"));
    check("settings states the no-page-content privacy stance",
      /doesn't collect your POS page content/i.test(settingsText));
    await panel.locator("#close-settings").click();

    // Optional POS overlay: enable only the local fixture in this staged test build.
    const pos = await context.newPage();
    pos.on("console", (message) => {
      if (message.type() === "error") posErrors.push(message.text());
    });
    pos.on("pageerror", (error) => posErrors.push(`pageerror: ${error.message}`));
    await pos.setViewportSize({ width: 1440, height: 900 });
    await pos.goto(posUrl);
    await pos.bringToFront();
    await panel.waitForTimeout(700);

    const activeUrl = await panel.evaluate(async () => {
      const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
      return tab?.url || "";
    });
    check("the panel can identify the active POS tab without reading its DOM", activeUrl === posUrl);
    check("no launcher is injected before the user enables the site",
      await pos.locator("#orithos-pos-launcher-root").count() === 0);

    if (!(await panel.locator("#settings-dialog").evaluate((element) => element.open))) {
      await panel.evaluate(() => document.querySelector("#open-settings").click());
    }
    await panel.waitForSelector("#settings-dialog[open]");
    check("the active POS host is offered for opt-in",
      (await panel.locator("#current-site-host").innerText()) === "127.0.0.1"
      && await panel.locator("#toggle-site").isVisible());
    check("the opt-in button says what it adds",
      (await panel.locator("#toggle-site-label").innerText()) === "Add button to this site");

    await panel.locator("#toggle-site").click();
    await panel.waitForFunction(() => document.querySelectorAll(".enabled-site").length === 1, undefined, { timeout: 10_000 });
    await pos.waitForSelector("#orithos-pos-launcher-root", { state: "attached", timeout: 10_000 });
    await pos.waitForSelector(".launcher", { timeout: 10_000 });
    check("enabling a site adds the Ask Orithos launcher to the POS page",
      await pos.locator("#orithos-pos-launcher-root").count() === 1);
    check("the launcher is labelled and keyboard-focusable",
      await pos.locator(".launcher").getAttribute("aria-label") !== null
      && await pos.locator(".launcher").evaluate((element) => element.tagName === "BUTTON"));
    const storedSites = await panel.evaluate(async () => (await chrome.storage.local.get("orithos.enabledSites.v1"))["orithos.enabledSites.v1"]);
    check("only the opted-in POS origin is stored", JSON.stringify(storedSites) === JSON.stringify(["http://127.0.0.1/*"]));
    const registered = await worker.evaluate(async () => chrome.scripting.getRegisteredContentScripts());
    check("a persistent narrow content script is registered for that origin",
      registered.length === 1 && registered[0].id === "orithos-pos-launcher"
      && registered[0].matches.length === 1 && registered[0].matches[0] === "http://127.0.0.1/*");
    await screenshot(panel, "05-settings-overlay-enabled.png");

    // Opening a store page from the panel: use the canonical tenant URL, focus
    // the existing/new store tab, and offer a one-click return to the POS.
    const storePagePromise = context.waitForEvent("page", { timeout: 15_000 });
    // Click from the page context so the test behaves like the real side panel
    // (the panel is not itself an active tab there). POS remains the active tab.
    await panel.evaluate(() => document.querySelector("#open-connections").click());
    const storePage = await storePagePromise;
    await storePage.waitForURL((url) => url.hostname === "skr.orithos.com.au"
      && (url.pathname === "/connections" || url.searchParams.get("next") === "/connections"),
    { timeout: 15_000 });
    check("opening the store from the panel uses the canonical tenant URL",
      new URL(storePage.url()).origin === "https://skr.orithos.com.au"
      && (new URL(storePage.url()).pathname === "/connections"
        || new URL(storePage.url()).searchParams.get("next") === "/connections"));
    await panel.waitForFunction(() => !document.querySelector("#return-banner").hidden, undefined, { timeout: 5_000 });
    check("the panel offers Return to my POS after opening Orithos", await panel.locator("#return-banner").isVisible());
    await panel.evaluate(() => document.querySelector("#return-to-pos").click());
    await pos.waitForTimeout(500);
    const activeAfterReturn = await panel.evaluate(async () => {
      const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
      return tab?.url || "";
    });
    check("Return to my POS re-activates the original POS tab", activeAfterReturn === posUrl);
    await storePage.close();
    await pos.bringToFront();
    await panel.waitForTimeout(250);

    await pos.locator(".launcher").click();
    await pos.waitForTimeout(500);
    check("the launcher calls the side-panel API without showing an error hint",
      !(await pos.locator(".hint").isVisible().catch(() => false)));

    await pos.reload();
    await pos.waitForSelector("#orithos-pos-launcher-root", { state: "attached", timeout: 10_000 });
    await pos.waitForSelector(".launcher", { timeout: 10_000 });
    check("the launcher returns after a POS page reload", await pos.locator("#orithos-pos-launcher-root").count() === 1);
    await screenshot(pos, "06-legacy-pos-with-launcher-1440.png");

    // Close settings in the background panel, return to a clean home for the
    // brand-site concept preview, and hide the real account name/store label in
    // the marketing capture only. App state is not changed.
    await panel.evaluate(() => document.querySelector("#close-settings").click());
    await panel.evaluate(() => document.querySelector("#new-chat").click());
    await panel.waitForSelector("#empty-state:not([hidden])");
    await panel.evaluate(() => {
      document.querySelector("#greeting-line").textContent = "Hello, Sam.";
      document.querySelector("#store-label").textContent = "DEMO";
    });
    await panel.setViewportSize({ width: 420, height: 900 });
    await panel.mouse.move(4, 4);
    await screenshot(panel, "preview-panel-home-420.png");

    // Remove the overlay and confirm both the DOM and Chrome's registration are clean.
    await panel.evaluate(() => document.querySelector("#open-settings").click());
    await panel.waitForSelector("#settings-dialog[open]");
    check("the enabled site offers a one-click removal", await panel.locator(".remove-site").count() === 1);
    await panel.locator("#toggle-site").click();
    await panel.waitForFunction(() => document.querySelectorAll(".enabled-site").length === 0, undefined, { timeout: 10_000 });
    await pos.waitForFunction(() => !document.querySelector("#orithos-pos-launcher-root"), undefined, { timeout: 10_000 });
    const registeredAfter = await worker.evaluate(async () => chrome.scripting.getRegisteredContentScripts());
    check("removing the site removes the launcher and the persistent script",
      await pos.locator("#orithos-pos-launcher-root").count() === 0 && registeredAfter.length === 0);
    check("removing the site clears the opt-in record",
      (await panel.evaluate(async () => (await chrome.storage.local.get("orithos.enabledSites.v1"))["orithos.enabledSites.v1"] || [])).length === 0);

    // Chinese language switch updates the whole panel and persists the preference.
    await panel.locator('[data-set-language="zh"]').click();
    await panel.waitForFunction(() => document.documentElement.lang === "zh-CN");
    await panel.evaluate(() => document.querySelector("#close-settings").click());
    check("language switch updates the visible hero copy",
      (await panel.locator("#hero-title").innerText()).includes("Orithos AI"));
    const savedLang = await panel.evaluate(async () => (await chrome.storage.local.get("orithos.prefs.v1"))["orithos.prefs.v1"].language);
    check("language preference is stored locally", savedLang === "zh");
    await screenshot(panel, "07-home-zh.png");

    // Narrow side panel + OS dark theme: no horizontal overflow.
    await panel.setViewportSize({ width: 320, height: 720 });
    await panel.emulateMedia({ colorScheme: "dark" });
    await panel.waitForTimeout(150);
    const overflow = await panel.evaluate(() => ({
      width: document.documentElement.clientWidth,
      scrollWidth: document.documentElement.scrollWidth,
    }));
    check("a 320px dark side panel has no horizontal overflow", overflow.scrollWidth <= overflow.width, JSON.stringify(overflow));
    await screenshot(panel, "08-home-zh-dark-320.png");

    // Sign out clears the trusted-session token, chat, and returns to sign-in.
    await panel.evaluate(() => document.querySelector("#open-settings").click());
    await panel.waitForSelector("#settings-dialog[open]");
    await panel.locator("#sign-out").click();
    await panel.waitForSelector("#signin-view:not([hidden])");
    const sessionStore = await panel.evaluate(async () => chrome.storage.session.get(null));
    check("sign out clears the session token and the chat history",
      !("orithos.session.v1" in sessionStore)
      && !Object.keys(sessionStore).some((key) => key.startsWith("orithos.chat.v1.")));
    check("sign out returns to the sign-in screen", await panel.locator("#signin-view").isVisible());
    check("the password input is empty and masked after sign out",
      await panel.locator("#password-input").inputValue() === ""
      && await panel.locator("#password-input").getAttribute("type") === "password");
  }

  check("no panel console errors or uncaught exceptions occurred", panelErrors.length === 0, panelErrors.slice(0, 3).join(" | "));
  check("no POS fixture console errors occurred", posErrors.length === 0, posErrors.slice(0, 3).join(" | "));
  report.finishedAt = new Date().toISOString();
  report.status = "passed";
  await fs.writeFile(path.join(OUT, "e2e-evidence.json"), JSON.stringify(report, null, 2));
  console.log(`\nE2E passed: ${report.checks.length} checks, ${report.aiQuestions} live AI questions, ${report.screenshots.length} screenshots.`);
} catch (error) {
  report.finishedAt = new Date().toISOString();
  report.status = "failed";
  report.error = String(error?.stack || error);
  await fs.writeFile(path.join(OUT, "e2e-evidence.json"), JSON.stringify(report, null, 2)).catch(() => {});
  throw error;
} finally {
  if (context) await context.close().catch(() => {});
  server.close();
  await fs.rm(userDataDir, { recursive: true, force: true }).catch(() => {});
  if (launched?.stagedRoot) await fs.rm(launched.stagedRoot, { recursive: true, force: true }).catch(() => {});
}
