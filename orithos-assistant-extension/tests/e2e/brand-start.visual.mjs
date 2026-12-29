import assert from "node:assert/strict";
import path from "node:path";
import fs from "node:fs/promises";
import { chromium } from "playwright";

import { locateChromium, projectRoot } from "./helpers.mjs";

const base = process.env.BRAND_START_URL || "http://127.0.0.1:3211/assistant/start";
const out = process.env.ORITHOS_E2E_OUT
  || path.resolve(projectRoot, "..", "deliverables", "2026-12-26-legacy-pos-assistant-extension", "evidence");
await fs.mkdir(out, { recursive: true });

const browser = await chromium.launch({ executablePath: locateChromium(), headless: true });
let context;

try {
  context = await browser.newContext({ viewport: { width: 1200, height: 1000 }, locale: "en-AU" });
  const page = await context.newPage();
  const errors = [];
  page.on("pageerror", (error) => errors.push(error.message));
  page.on("console", (message) => { if (message.type() === "error") errors.push(message.text()); });

  const extensionId = "nnklpbchfgcbmbglpnneandlpbdnjbfc";
  const state = "brand-start-e2e-state";
  let signupBody;
  let bootstrapVisit = null;
  const handoffs = [];
  await page.exposeFunction("__orithosRecordHandoff", (payload) => { handoffs.push(payload); });
  await page.route("**/api/subdomain-available**", async (route) => {
    const slug = new URL(route.request().url()).searchParams.get("slug") || "";
    await route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({ slug, available: true, baseDomain: "orithos.com.au", previewHost: `${slug}.orithos.com.au` }),
    });
  });
  await page.route("**/api/trial-signup", async (route) => {
    signupBody = route.request().postDataJSON();
    await route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({
        ok: true,
        redirectHost: "https://northside-wine-qa.orithos.com.au",
        subdomain: "northside-wine-qa",
        bootstrapToken: "bootstrap-test",
        accessToken: "access-test",
        refreshToken: "refresh-test",
        expiresIn: 3600,
        user: { id: 1, name: "Sam Taylor", username: "sam", workspaceMode: "AI_ONLY" },
        handoffUnavailable: false,
      }),
    });
  });
  await page.route("https://northside-wine-qa.orithos.com.au/**", async (route) => {
    const url = new URL(route.request().url());
    bootstrapVisit = {
      pathname: url.pathname,
      token: url.searchParams.get("token"),
      next: url.searchParams.get("next"),
    };
    await route.fulfill({
      status: 200,
      contentType: "text/html",
      body: "<!doctype html><title>Store connections</title><h1>Store connections</h1>",
    });
  });

  const response = await page.goto(`${base}?ext=${extensionId}&state=${state}`, { waitUntil: "networkidle" });
  assert.equal(response.status(), 200);
  await page.addStyleTag({ content: "nextjs-portal { display: none !important; }" });
  assert.match(await page.locator("h1").innerText(), /Create your\s+AI workspace\./);
  // In production this is already true after networkidle; on a cold dev server
  // it gives the client bundle time to hydrate before filling controlled inputs.
  await page.waitForFunction(() => {
    const input = document.querySelector("#assistant-store-name");
    return Boolean(input && Object.keys(input).some((key) => key.startsWith("__reactFiber")));
  }, undefined, { timeout: 30_000 });
  await page.locator("#assistant-store-name").fill("Northside Wine QA");
  await page.locator("#assistant-owner-name").fill("Sam Taylor");
  await page.locator("#assistant-email").fill("sam@example.com");
  await page.waitForFunction(() => document.querySelector("#assistant-store-slug")?.value === "northside-wine-qa");
  await page.waitForFunction(() => document.querySelector("#assistant-store-slug-help")?.textContent?.includes("available"));
  assert.equal(await page.getByRole("button", { name: /Continue/ }).isDisabled(), false);
  await page.waitForTimeout(180);
  await page.screenshot({ path: path.join(out, "brand-start-step1.png") });

  await page.getByRole("button", { name: /Continue/ }).click();
  assert.match(await page.locator("form h2").innerText(), /Your sign-in/);
  await page.locator("#assistant-username").fill("sam");
  await page.locator("#assistant-password").fill("supersecret1");
  await page.locator("#assistant-password-confirm").fill("supersecret1");
  await page.locator('input[type="checkbox"]').check();
  await page.waitForFunction(() => !document.querySelector('form button[type="submit"]')?.disabled);
  await page.waitForTimeout(180);
  await page.screenshot({ path: path.join(out, "brand-start-step2.png") });

  await page.evaluate(() => {
    window.chrome = window.chrome || {};
    window.chrome.runtime = {
      sendMessage(id, message, callback) {
        window.__orithosRecordHandoff({ id, message });
        setTimeout(() => callback({ ok: true, store: message.session.store }), 20);
      },
    };
  });
  await page.locator('form button[type="submit"]').click();
  await page.waitForURL((url) => url.hostname === "northside-wine-qa.orithos.com.au"
    && url.pathname === "/auth/bootstrap", { timeout: 15_000 });

  assert.equal(signupBody.intent, "AI");
  assert.equal(signupBody.deliver, "extension");
  assert.equal(signupBody.initialDataMode, "empty");
  assert.equal(signupBody.outlets[0].registerCount, 0);
  assert.equal(signupBody.dummyData, false);
  assert.equal(handoffs.length, 1);
  assert.equal(handoffs[0].id, extensionId);
  assert.equal(handoffs[0].message.type, "ORITHOS_ONBOARDING_READY");
  assert.equal(handoffs[0].message.state, state);
  assert.equal(handoffs[0].message.session.store, "northside-wine-qa");
  assert.equal(handoffs[0].message.session.accessToken, "access-test");
  assert.equal(JSON.stringify(handoffs[0]).includes("supersecret1"), false);
  assert.equal(bootstrapVisit.pathname, "/auth/bootstrap");
  assert.equal(bootstrapVisit.token, "bootstrap-test");
  assert.equal(bootstrapVisit.next, "/connections");
  assert.equal(errors.length, 0, errors.join(" | "));

  const evidence = {
    testedAt: "2026-12-26",
    testedUrl: base,
    signupIntent: signupBody.intent,
    signupDeliver: signupBody.deliver,
    initialDataMode: signupBody.initialDataMode,
    registerCount: signupBody.outlets[0].registerCount,
    handoffType: handoffs[0].message.type,
    handoffStateMatches: handoffs[0].message.state === state,
    handoffContainsPassword: JSON.stringify(handoffs[0]).includes("supersecret1"),
    continuation: "the same onboarding tab is bootstrapped to the tenant and lands on /connections",
    bootstrapPath: bootstrapVisit.pathname,
    bootstrapNext: bootstrapVisit.next,
    bootstrapTokenPresent: Boolean(bootstrapVisit.token),
    screenshots: ["brand-start-step1.png", "brand-start-step2.png"],
  };
  await fs.writeFile(path.join(out, "brand-start-evidence.json"), JSON.stringify(evidence, null, 2) + "\n");
  console.log("Brand onboarding start page QA passed: 2-step AI-only form, zero-register payload, extension handoff, authenticated continuation to /connections, no password in handoff, 0 console errors.");
} finally {
  if (context) await context.close().catch(() => {});
  await browser.close().catch(() => {});
}
