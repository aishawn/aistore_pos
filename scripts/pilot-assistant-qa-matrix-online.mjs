/**
 * Full /assistant Q&A matrix against live store hosts (SKR, SCA, …).
 * Credentials from repo .env: ORITHOS_SKR_* / ORITHOS_SCA_* or PILOT_* overrides.
 *
 * Usage (from repo root):
 *   node scripts/pilot-assistant-qa-matrix-online.mjs
 *   PILOT_ASSISTANT_STORES=skr,sca node scripts/pilot-assistant-qa-matrix-online.mjs
 */
import fs from "node:fs";
import path from "node:path";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { chromium } from "playwright";
import {
  ASSISTANT_QA_UI_CHECK_IDS,
  ASSISTANT_QA_UAT_CASES,
} from "../pos-ui/src/lib/assistant-qa-uat-matrix.ts";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const envPath = path.join(root, ".env");
const env = Object.fromEntries(
  fs.readFileSync(envPath, "utf8")
    .split(/\r?\n/)
    .filter((line) => line && !line.startsWith("#") && line.includes("="))
    .map((line) => {
      const index = line.indexOf("=");
      return [line.slice(0, index).trim(), line.slice(index + 1).trim()];
    }),
);

const storeSlugs = (process.env.PILOT_ASSISTANT_STORES ?? "skr,sca").split(",").map((s) => s.trim()).filter(Boolean);
const outputDir = path.resolve(root, process.env.PILOT_UAT_OUTPUT_DIR ?? ".local/assistant-qa-matrix");
const screenshotDir = path.join(outputDir, "screenshots");
fs.mkdirSync(screenshotDir, { recursive: true });

const STORE_AUTH = {
  skr: {
    base: "https://skr.orithos.com.au",
    username: process.env.PILOT_SKR_USER ?? env.ORITHOS_SKR_USER ?? "shawn",
    password: process.env.PILOT_SKR_PASS ?? env.ORITHOS_SKR_PASS,
  },
  sca: {
    base: "https://sca.orithos.com.au",
    username: process.env.PILOT_SCA_USER ?? env.ORITHOS_SCA_USER ?? "admin",
    password: process.env.PILOT_SCA_PASS ?? env.ORITHOS_SCA_PASS,
  },
};

function sourceCommit() {
  try {
    return execFileSync("git", ["rev-parse", "HEAD"], { cwd: root, encoding: "utf8" }).trim();
  } catch {
    return "unknown";
  }
}

async function login(context, base, username, password) {
  const response = await context.request.post(`${base}/api/auth/login`, {
    data: { username, password },
    headers: { Origin: base },
    timeout: 60_000,
  });
  const body = await response.json().catch(() => ({}));
  if (!response.ok() || body.code !== 0) {
    throw new Error(`LOGIN_FAILED_${base}_${response.status()}_${body.message ?? ""}`);
  }
  const accessCookie = (await context.cookies(base)).find((c) => c.name === "orithos_access_token");
  if (!accessCookie?.value || !body.data?.user) throw new Error("LOGIN_SESSION_MISSING");
  await context.addInitScript(({ token, user }) => {
    localStorage.setItem("sf_token", token);
    localStorage.setItem("sf_user", JSON.stringify(user));
  }, { token: accessCookie.value, user: body.data.user });
}

async function fetchRuntime(base) {
  const versionResponse = await fetch(`${base}/api/public/version`, { signal: AbortSignal.timeout(15_000) });
  const versionBody = await versionResponse.json().catch(() => ({}));
  return {
    frontendCommit: versionBody.frontend?.commit ?? null,
    backendCommit: versionBody.backend?.commit ?? null,
    builtAt: versionBody.frontend?.builtAt ?? null,
  };
}

function matchesAny(text, patterns) {
  return patterns.some((re) => re.test(text));
}

const THINKING_RE = /^Thinking…$|Still working on your question/i;

async function isAssistantBusy(page) {
  return page.getByText(THINKING_RE).first().isVisible().catch(() => false);
}

/** Structured cards + sales tables; excludes landing chrome copy. */
async function readAssistantResultText(page) {
  return page.evaluate(() => {
    const chunks = [];
    for (const el of document.querySelectorAll("section[aria-label], article[data-assistant-brief]")) {
      chunks.push(el.textContent ?? "");
    }
    const table = document.querySelector('table[aria-label="Assistant result table"]');
    if (table?.textContent) chunks.push(table.textContent);
    return chunks.join("\n").trim();
  });
}

async function dismissVersionRefreshBanner(page) {
  const refresh = page.getByRole("button", { name: /^Refresh$/i });
  if (await refresh.isVisible().catch(() => false)) {
    await refresh.click().catch(() => undefined);
    await page.waitForTimeout(400);
  }
}

async function assistantResultLocator(page, label) {
  return page.locator(`[aria-label="${label}"]`).first();
}

async function runUiChecks(page, record) {
  for (const id of ASSISTANT_QA_UI_CHECK_IDS) {
    const started = Date.now();
    let pass = false;
    let detail = null;
    try {
      if (id === "landing_hero") {
        pass = await page.getByRole("heading", { name: /Hello.*Orithos AI/i }).isVisible();
      } else if (id === "workflows_expanded") {
        pass = (await page.getByRole("button", { name: /Suggested workflows/i }).getAttribute("aria-expanded")) === "true";
      } else if (id === "composer_visible") {
        pass = await page.locator("[data-assistant-composer]").isVisible();
      } else if (id === "no_horizontal_overflow") {
        pass = await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1);
      } else if (id === "new_chat_resets_hero") {
        await page.getByRole("button", { name: "New chat" }).click();
        pass = await page.getByRole("heading", { name: /Hello.*Orithos AI/i }).isVisible();
      }
    } catch (error) {
      detail = error instanceof Error ? error.message : String(error);
    }
    record({
      kind: "ui",
      id,
      status: pass ? "PASS" : "FAIL",
      ms: Date.now() - started,
      detail,
    });
  }
}

async function waitForTurn(page, caseDef, started) {
  const deadline = started + caseDef.budgetMs;
  let lastSnippet = "";
  while (Date.now() < deadline) {
    if (await isAssistantBusy(page)) {
      await page.waitForTimeout(400);
      continue;
    }
    const body = await page.evaluate(() => document.body.innerText);
    lastSnippet = body.slice(-1600);
    if (matchesAny(body, caseDef.forbidPatterns)) {
      return { status: "FAIL", reason: "forbidden_copy", ms: Date.now() - started, snippet: lastSnippet };
    }
    if (caseDef.resultRegion) {
      const region = await assistantResultLocator(page, caseDef.resultRegion);
      if (await region.count()) {
        const text = await region.innerText().catch(() => "");
        if (text.length > 40 && matchesAny(text, caseDef.expectPatterns)) {
          return { status: "PASS", ms: Date.now() - started, snippet: text.slice(0, 500) };
        }
      }
    } else {
      const structured = await readAssistantResultText(page);
      if (structured.length > 30 && matchesAny(structured, caseDef.expectPatterns)) {
        return { status: "PASS", ms: Date.now() - started, snippet: structured.slice(0, 500) };
      }
      const salesLine = page.getByText(/Sales for \d{4}-\d{2}-\d{2}/);
      if (await salesLine.count()) {
        const text = await salesLine.evaluate((el) => el.closest("div")?.innerText ?? el.textContent ?? "");
        if (matchesAny(text, caseDef.expectPatterns)) {
          return { status: "PASS", ms: Date.now() - started, snippet: text.slice(0, 500) };
        }
      }
      if (caseDef.question) {
        const tail = await page.evaluate((q) => {
          const text = document.body.innerText;
          const i = text.lastIndexOf(q);
          return i < 0 ? "" : text.slice(i + q.length).trim();
        }, caseDef.question);
        if (tail.length > 15 && !/Thinking/i.test(tail) && matchesAny(tail, caseDef.expectPatterns)) {
          return { status: "PASS", ms: Date.now() - started, snippet: tail.slice(0, 500) };
        }
      }
    }
    await page.waitForTimeout(500);
  }
  return { status: "FAIL", reason: "timeout_budget", ms: Date.now() - started, snippet: lastSnippet };
}

async function runCase(page, caseDef, record, slug) {
  await dismissVersionRefreshBanner(page);
  await page.getByRole("button", { name: "New chat" }).click({ timeout: 15_000 }).catch(() => undefined);
  await dismissVersionRefreshBanner(page);
  await page.getByRole("heading", { name: /Hello.*Orithos AI/i }).waitFor({ timeout: 20_000 }).catch(() => undefined);
  const started = Date.now();
  if (caseDef.heroButton) {
    const hero = page.getByRole("button", { name: new RegExp(caseDef.heroButton, "i") });
    await hero.first().waitFor({ state: "visible", timeout: 15_000 });
    await hero.first().scrollIntoViewIfNeeded();
    await hero.first().click();
  } else if (caseDef.question) {
    const input = page.getByRole("textbox", { name: /Ask Orithos AI/i });
    await input.fill(caseDef.question);
    await page.getByRole("button", { name: /Send message/i }).click();
  }
  let outcome = await waitForTurn(page, caseDef, started);
  if (outcome.status === "FAIL" && caseDef.allowRetry) {
    const retry = page.getByRole("button", { name: /^Retry$/i }).last();
    if (await retry.count()) {
      await retry.click();
      outcome = await waitForTurn(page, caseDef, Date.now());
      outcome.retried = true;
    } else if (caseDef.heroButton
      && await page.getByRole("heading", { name: /Hello.*Orithos AI/i }).isVisible().catch(() => false)) {
      await dismissVersionRefreshBanner(page);
      const hero = page.getByRole("button", { name: new RegExp(caseDef.heroButton, "i") }).first();
      await hero.scrollIntoViewIfNeeded();
      await hero.click();
      outcome = await waitForTurn(page, caseDef, Date.now());
      outcome.retried = true;
    }
  }
  record({
    kind: "case",
    id: caseDef.id,
    category: caseDef.category,
    label: caseDef.label,
    status: outcome.status,
    ms: outcome.ms,
    reason: outcome.reason ?? null,
    retried: outcome.retried ?? false,
    snippet: outcome.snippet ?? null,
  });
  await page.screenshot({
    path: path.join(screenshotDir, `${slug}-${caseDef.id}.png`),
    fullPage: true,
  }).catch(() => undefined);
}

const chromePath = process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH
  ?? process.env.PLAYWRIGHT_CHROME_EXECUTABLE_PATH;
let browser;
try {
  browser = await chromium.launch({
    headless: true,
    ...(chromePath ? { executablePath: chromePath } : { channel: "chrome" }),
  });
} catch (launchError) {
  console.warn("Chrome channel launch failed, trying bundled Chromium:", launchError?.message ?? launchError);
  browser = await chromium.launch({ headless: true });
}
const report = {
  sourceCommit: sourceCommit(),
  matrixCaseCount: ASSISTANT_QA_UAT_CASES.length,
  stores: [],
  startedAt: new Date().toISOString(),
};

try {
  for (const slug of storeSlugs) {
    const auth = STORE_AUTH[slug];
    if (!auth?.password) {
      report.stores.push({ slug, status: "SKIP", reason: "missing_password_env" });
      continue;
    }
    const storeRecord = { slug, base: auth.base, runtime: null, results: [] };
    const record = (row) => storeRecord.results.push({ ...row, at: new Date().toISOString() });
    let context;
    const pageErrors = [];
    try {
      context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
      storeRecord.runtime = await fetchRuntime(auth.base);
      await login(context, auth.base, auth.username, auth.password);
      const page = await context.newPage();
      page.on("pageerror", (error) => pageErrors.push(error.message));
      await page.goto(`${auth.base}/assistant`, { waitUntil: "domcontentloaded", timeout: 90_000 });
      await dismissVersionRefreshBanner(page);
      await page.locator("[data-assistant-composer]").waitFor({ timeout: 45_000 });
      await runUiChecks(page, record);
      for (const caseDef of ASSISTANT_QA_UAT_CASES) {
        await runCase(page, caseDef, record, slug);
      }
      const mobile = await context.newPage();
      await mobile.setViewportSize({ width: 390, height: 844 });
      await mobile.goto(`${auth.base}/assistant`, { waitUntil: "domcontentloaded", timeout: 90_000 });
      const overflowOk = await mobile.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1);
      record({
        kind: "ui",
        id: "mobile_no_overflow",
        status: overflowOk ? "PASS" : "FAIL",
        ms: 0,
      });
      if (pageErrors.length) {
        record({ kind: "meta", id: "page_errors", status: "FAIL", detail: pageErrors });
      }
    } catch (storeError) {
      record({
        kind: "meta",
        id: "store_run_error",
        status: "FAIL",
        detail: storeError instanceof Error ? storeError.message : String(storeError),
      });
    } finally {
      await context?.close().catch(() => undefined);
    }
    const fails = storeRecord.results.filter((r) => r.status === "FAIL");
    storeRecord.status = fails.length ? "FAIL" : "PASS";
    storeRecord.failCount = fails.length;
    report.stores.push(storeRecord);
  }
} finally {
  await browser.close();
}

report.finishedAt = new Date().toISOString();
const outFile = path.join(outputDir, `report-${Date.now()}.json`);
fs.writeFileSync(outFile, JSON.stringify(report, null, 2));
console.log(outFile);
console.log(JSON.stringify(report.stores.map((s) => ({
  slug: s.slug,
  status: s.status,
  failCount: s.failCount,
  runtime: s.runtime,
})), null, 2));
const anyFail = report.stores.some((s) => s.status === "FAIL");
process.exitCode = anyFail ? 1 : 0;