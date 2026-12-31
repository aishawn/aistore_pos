import { chromium } from "playwright";
import { existsSync, mkdtempSync, readdirSync, readFileSync, statSync, writeFileSync } from "node:fs";
import path from "node:path";
import os from "node:os";
import { fileURLToPath } from "node:url";

export const projectRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
export const extensionPath = path.join(projectRoot, "extension");

function newestChromiumInPlaywrightCache() {
  const cache = path.join(os.homedir(), "AppData", "Local", "ms-playwright");
  if (!existsSync(cache)) return null;
  const dirs = readdirSync(cache)
    .filter((name) => /^chromium-\d+$/.test(name))
    .sort((a, b) => Number(b.split("-")[1]) - Number(a.split("-")[1]));
  for (const dir of dirs) {
    const executable = path.join(cache, dir, "chrome-win64", "chrome.exe");
    if (existsSync(executable)) return executable;
  }
  return null;
}

export function locateChromium() {
  const candidates = [
    process.env.CHROME_PATH,
    process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE,
    newestChromiumInPlaywrightCache(),
    "C:/Program Files/Google/Chrome/Application/chrome.exe",
    "C:/Program Files (x86)/Google/Chrome/Application/chrome.exe",
  ].filter(Boolean);
  for (const candidate of candidates) {
    if (existsSync(candidate) && statSync(candidate).isFile()) return candidate;
  }
  throw new Error("No Chrome/Chromium executable found. Set CHROME_PATH.");
}

/**
 * extraHostPermissions is for test builds only: it lets the automated harness
 * exercise the already-enabled overlay path without a native Chrome permission bubble.
 * The shipped manifest keeps every POS host optional.
 */
export async function launchExtensionContext(userDataDir, { headless = true, extraHostPermissions = [], extensionDir = extensionPath } = {}) {
  let loadedExtensionPath = extensionDir;
  let stagedRoot = null;
  if (extraHostPermissions.length) {
    stagedRoot = mkdtempSync(path.join(os.tmpdir(), "orithos-ext-staged-"));
    const stagedExtension = path.join(stagedRoot, "extension");
    const { cpSync } = await import("node:fs");
    cpSync(extensionDir, stagedExtension, { recursive: true });
    const manifestFile = path.join(stagedExtension, "manifest.json");
    const manifest = JSON.parse(readFileSync(manifestFile, "utf8"));
    manifest.host_permissions = [...new Set([...(manifest.host_permissions || []), ...extraHostPermissions])];
    writeFileSync(manifestFile, JSON.stringify(manifest, null, 2));
    loadedExtensionPath = stagedExtension;
  }
  const context = await chromium.launchPersistentContext(userDataDir, {
    executablePath: locateChromium(),
    headless,
    locale: "en-AU",
    viewport: { width: 420, height: 900 },
    args: [
      `--disable-extensions-except=${loadedExtensionPath}`,
      `--load-extension=${loadedExtensionPath}`,
      "--disable-features=Translate",
    ],
  });
  let [worker] = context.serviceWorkers();
  if (!worker) worker = await context.waitForEvent("serviceworker", { timeout: 20_000 });
  const extensionId = new URL(worker.url()).host;
  return { context, worker, extensionId, stagedRoot };
}

export async function openPanel(context, extensionId, options = {}) {
  const page = await context.newPage();
  if (options.locale) {
    await page.addInitScript((locale) => {
      Object.defineProperty(navigator, "language", { get: () => locale });
    }, options.locale);
  }
  await page.goto(`chrome-extension://${extensionId}/sidepanel.html`);
  if (options.prefs) {
    await page.evaluate(async (prefs) => {
      await chrome.storage.local.set({ "orithos.prefs.v1": prefs });
    }, options.prefs);
    await page.reload();
  }
  await page.waitForFunction(() => !document.body.classList.contains("booting"), undefined, { timeout: 10_000 });
  return page;
}

export async function signInToPanel(page, credentials) {
  if (!(await page.locator("#signin-form").isVisible())) {
    await page.locator("#existing-store-toggle").click();
  }
  await page.locator("#store-input").fill(credentials.store);
  await page.locator("#username-input").fill(credentials.username);
  await page.locator("#password-input").fill(credentials.password);
  await page.locator("#signin-submit").click();
  await page.waitForSelector("#chat-view:not([hidden])", { timeout: 30_000 });
}

function parseDotenv(text) {
  const map = {};
  for (const line of text.split(/\r?\n/)) {
    const match = line.match(/^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$/);
    if (!match) continue;
    let value = match[2];
    if (value.length >= 2 && ((value[0] === '"' && value.at(-1) === '"') || (value[0] === "'" && value.at(-1) === "'"))) {
      value = value.slice(1, -1);
    }
    map[match[1]] = value;
  }
  return map;
}

/** Test-only credential lookup. Values are never printed or written to artifacts. */
export function liveCredentials() {
  let user = process.env.ORITHOS_SKR_USER || "";
  let password = process.env.ORITHOS_SKR_PASS || "";
  const envCandidates = [
    // Extension lives inside orithopos-master in the maintained checkout.
    path.resolve(projectRoot, "..", ".env"),
    // Legacy sibling layout (extension and POS repo side by side).
    path.resolve(projectRoot, "..", "orithopos-master", ".env"),
  ];
  const envPath = envCandidates.find((candidate) => existsSync(candidate));
  if ((!user || !password) && envPath) {
    const local = parseDotenv(readFileSync(envPath, "utf8"));
    user = user || local.ORITHOS_SKR_USER || "";
    password = password || local.ORITHOS_SKR_PASS || "";
  }
  return { store: "skr", username: user, password };
}
