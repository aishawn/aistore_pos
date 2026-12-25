import { expect, test } from "@playwright/test";
import {
  ASSISTANT_QA_UAT_CASES,
  ASSISTANT_QA_UI_CHECK_IDS,
} from "../src/lib/assistant-qa-uat-matrix.ts";

/**
 * Opt-in live-store assistant matrix. Requires credentials via env (never committed).
 *
 *   PILOT_ASSISTANT_LIVE=1
 *   PILOT_ASSISTANT_BASE_URL=https://skr.orithos.com.au
 *   PILOT_ASSISTANT_USER=...
 *   PILOT_ASSISTANT_PASS=...
 */
const live = process.env.PILOT_ASSISTANT_LIVE === "1";
const base = process.env.PILOT_ASSISTANT_BASE_URL ?? "";
const username = process.env.PILOT_ASSISTANT_USER ?? "";
const password = process.env.PILOT_ASSISTANT_PASS ?? "";

test.describe.configure({ mode: "serial" });

test.skip(!live || !base || !username || !password, "set PILOT_ASSISTANT_LIVE=1 and base/user/pass");

test.use({ baseURL: base, viewport: { width: 1440, height: 900 } });

async function login(request: import("@playwright/test").APIRequestContext) {
  const response = await request.post("/api/auth/login", {
    data: { username, password },
    headers: { Origin: base },
    timeout: 60_000,
  });
  const body = await response.json();
  expect(response.ok()).toBeTruthy();
  expect(body.code).toBe(0);
}

test.beforeEach(async ({ request, context }) => {
  await login(request);
  const access = (await context.cookies()).find((c) => c.name === "orithos_access_token");
  expect(access?.value).toBeTruthy();
});

for (const id of ASSISTANT_QA_UI_CHECK_IDS) {
  test(`ui shell — ${id}`, async ({ page }) => {
    await page.goto("/assistant");
    await expect(page.locator("[data-assistant-composer]")).toBeVisible();
    if (id === "landing_hero") {
      await expect(page.getByRole("heading", { name: /Hello, I’m Orithos AI/ })).toBeVisible();
    }
    if (id === "workflows_expanded") {
      await expect(page.getByRole("button", { name: /Suggested workflows/i })).toHaveAttribute("aria-expanded", "true");
    }
    if (id === "new_chat_resets_hero") {
      await page.getByRole("button", { name: "New chat" }).click();
      await expect(page.getByRole("heading", { name: /Hello, I’m Orithos AI/ })).toBeVisible();
    }
    if (id === "no_horizontal_overflow") {
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1)).toBeTruthy();
    }
  });
}

for (const caseDef of ASSISTANT_QA_UAT_CASES) {
  test(`assistant qa — ${caseDef.id}`, async ({ page }) => {
    test.setTimeout(caseDef.budgetMs + 30_000);
    await page.goto("/assistant");
    await page.getByRole("button", { name: "New chat" }).click().catch(() => undefined);
    const started = Date.now();
    if (caseDef.heroButton) {
      await page.getByRole("button", { name: new RegExp(caseDef.heroButton, "i") }).first().click();
    } else if (caseDef.question) {
      await page.getByRole("textbox", { name: /Ask Orithos AI/i }).fill(caseDef.question!);
      await page.getByRole("button", { name: /Send message/i }).click();
    }
    await expect.poll(async () => {
      const body = await page.evaluate(() => document.body.innerText);
      for (const forbidden of caseDef.forbidPatterns) {
        if (forbidden.test(body)) return "forbidden";
      }
      if (caseDef.resultRegion) {
        const region = page.getByRole("region", { name: caseDef.resultRegion });
        if (await region.count()) {
          const text = await region.innerText();
          if (caseDef.expectPatterns.some((re) => re.test(text))) return "ok";
        }
      }
      const marker = caseDef.question ?? "";
      if (marker && body.includes(marker)) {
        const after = body.slice(body.lastIndexOf(marker));
        if (caseDef.expectPatterns.some((re) => re.test(after))) return "ok";
      }
      if (!marker && caseDef.expectPatterns.some((re) => re.test(body))) return "ok";
      return "pending";
    }, { timeout: caseDef.budgetMs, intervals: [500, 1000, 2000] }).toBe("ok");
    expect(Date.now() - started).toBeLessThan(caseDef.budgetMs);
  });
}