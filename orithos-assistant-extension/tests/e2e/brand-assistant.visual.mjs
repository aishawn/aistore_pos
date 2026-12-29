import assert from "node:assert/strict";
import path from "node:path";
import fs from "node:fs/promises";
import { chromium } from "playwright";

import { locateChromium, projectRoot } from "./helpers.mjs";

const base = process.env.BRAND_ASSISTANT_URL || "http://127.0.0.1:3211/assistant";
const out = process.env.ORITHOS_E2E_OUT
  || path.resolve(projectRoot, "..", "deliverables", "2026-12-26-legacy-pos-assistant-extension", "evidence");
await fs.mkdir(out, { recursive: true });

const browser = await chromium.launch({ executablePath: locateChromium(), headless: true });
const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, locale: "en-AU" });
const page = await context.newPage();
const errors = [];
page.on("pageerror", (error) => errors.push(error.message));
page.on("console", (message) => { if (message.type() === "error") errors.push(message.text()); });

const response = await page.goto(base, { waitUntil: "networkidle" });
assert.equal(response.status(), 200);
assert.match(await page.locator("h1").innerText(), /Ask your store/);
const imageLoaded = await page.locator("figure img").evaluate((img) => img.complete && img.naturalWidth > 0);
assert.equal(imageLoaded, true, "assistant concept image should load");
  assert.equal(await page.locator('a[href="/downloads/orithos-assistant-extension-0.4.0.zip"]').count() >= 1, true);
await page.screenshot({ path: path.join(out, "brand-assistant-desktop.png") });
await page.screenshot({ path: path.join(out, "brand-assistant-desktop-full.png"), fullPage: true });

// This form is a normal GET to the same page; the server redirects to the tenant.
const redirect = await context.request.get(`${base}?store=skr`, { maxRedirects: 0 });
assert.equal(redirect.status(), 307);
assert.equal(redirect.headers().location, "https://skr.orithos.com.au/assistant");

// Reserved labels render an inline error and never redirect.
await page.goto(`${base}?store=app`, { waitUntil: "networkidle" });
assert.match(await page.locator("#assistant-store-error").innerText(), /belongs to Orithos/i);

await page.setViewportSize({ width: 390, height: 844 });
await page.goto(base, { waitUntil: "networkidle" });
assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth), true,
  "mobile brand page should not overflow horizontally");
await page.screenshot({ path: path.join(out, "brand-assistant-mobile.png") });
await page.screenshot({ path: path.join(out, "brand-assistant-mobile-full.png"), fullPage: true });

assert.equal(errors.length, 0, errors.join(" | "));
console.log("Brand assistant page visual QA passed: 200, redirect, alert, image, download, no overflow, 0 console errors.");
await browser.close();
