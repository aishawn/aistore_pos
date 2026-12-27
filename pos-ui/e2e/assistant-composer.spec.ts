import { expect, test, type Locator, type Page } from "@playwright/test";
import { useLocalPreviewSession as seedLocalPreviewSession } from "./fixtures/local-preview";

async function openAssistant(page: Page) {
  await seedLocalPreviewSession(page);
  await page.addInitScript(() => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "composer-e2e-user",
      name: "Composer E2E User",
      username: "composer-e2e",
      isAdmin: true,
      roleCode: "ADMIN",
      permissions: ["ai.assistant", "ai.manager.brief.read"],
    }));
  });

  await page.route("**/api/ai/config/client", (route) => route.fulfill({
    status: 200,
    contentType: "application/json",
    body: JSON.stringify({ code: 0, message: "ok", data: {
      enabled: true,
      assistantAvailable: true,
      transcriptionAvailable: true,
      aiTriggerKeywords: [],
    } }),
  }));
  await page.route("**/api/ai/manager/daily-brief", (route) => route.fulfill({
    status: 200,
    json: { code: 0, message: "ok", data: {
      id: 1, businessDate: "2026-12-27", timezone: "Australia/Melbourne", dataAsOf: null,
      dataQuality: { status: "FRESH", expectedProducts: 1, capturedProducts: 1, productCoverage: 1, observedDays: 21, gapDays: 0, invalidSnapshots: 0 },
      revision: 1, modelStatus: "TEMPLATE", summaryEn: "No exceptions.", summaryZh: "没有异常。", cards: [], createdAt: null,
    } },
  }));

  const assistantRequests: Record<string, unknown>[] = [];
  await page.route("**/api/ai/assistant", async (route) => {
    assistantRequests.push(route.request().postDataJSON() as Record<string, unknown>);
    await route.fulfill({ status: 200, json: { code: 0, message: "ok", data: { answer: "Ready", intent: "qa" } } });
  });

  await page.goto("/assistant");
  const composer = page.locator("[data-assistant-composer]").last();
  const field = composer.getByLabel("Ask Orithos AI");
  await expect(field).toBeVisible();
  await expect(composer).toHaveAttribute("data-variant", "workspace");
  return { composer, field, assistantRequests };
}

async function measure(composer: Locator) {
  return composer.evaluate((root) => {
    const form = root.querySelector("form") as HTMLFormElement;
    const field = form.querySelector("textarea") as HTMLTextAreaElement;
    return {
      formHeight: form.getBoundingClientRect().height,
      fieldHeight: field.getBoundingClientRect().height,
      clientHeight: field.clientHeight,
      scrollHeight: field.scrollHeight,
      scrollTop: field.scrollTop,
      rows: field.rows,
      overflow: field.dataset.overflow,
    };
  });
}

const lines = (count: number) => Array.from({ length: count }, (_, index) => `Line ${index + 1}`).join("\n");

test("workspace composer grows to four lines, scrolls inside, and shrinks again", async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 960 });
  const { composer, field } = await openAssistant(page);

  expect(await field.evaluate((node) => node.tagName)).toBe("TEXTAREA");
  const empty = await measure(composer);
  expect(empty.rows).toBe(1);
  expect(empty.overflow).toBe("false");

  await field.fill(lines(2));
  const two = await measure(composer);
  expect(two.formHeight).toBeGreaterThan(empty.formHeight);
  expect(two.scrollHeight).toBeLessThanOrEqual(two.clientHeight + 1);

  await field.fill(lines(3));
  const three = await measure(composer);
  expect(three.formHeight).toBeGreaterThan(two.formHeight);
  expect(three.scrollHeight).toBeLessThanOrEqual(three.clientHeight + 1);

  await field.fill(lines(4));
  const four = await measure(composer);
  expect(four.formHeight).toBeGreaterThan(three.formHeight);
  expect(four.scrollHeight).toBeLessThanOrEqual(four.clientHeight + 1);
  expect(four.overflow).toBe("false");

  await field.fill(lines(5));
  const capped = await measure(composer);
  expect(capped.formHeight).toBeCloseTo(four.formHeight, 1);
  expect(capped.scrollHeight).toBeGreaterThan(capped.clientHeight + 1);
  expect(capped.overflow).toBe("true");

  const scrollbar = await field.evaluate((node) => ({
    width: getComputedStyle(node, "::-webkit-scrollbar").width,
    thumb: getComputedStyle(node, "::-webkit-scrollbar-thumb").backgroundColor,
    nativeColor: getComputedStyle(node).scrollbarColor,
    nativeWidth: getComputedStyle(node).scrollbarWidth,
  }));
  expect(scrollbar.width).toBe("6px");
  expect(scrollbar.thumb).not.toBe("rgba(0, 0, 0, 0)");
  expect(scrollbar.nativeColor).toBe("auto");
  expect(scrollbar.nativeWidth).toBe("auto");

  await field.evaluate((node) => { node.scrollTop = node.scrollHeight; });
  expect((await measure(composer)).scrollTop).toBeGreaterThan(0);

  await field.fill("One line again");
  const shrunk = await measure(composer);
  expect(shrunk.formHeight).toBeCloseTo(empty.formHeight, 1);
  expect(shrunk.scrollTop).toBe(0);
  expect(shrunk.overflow).toBe("false");

  await field.fill("");
  const cleared = await measure(composer);
  expect(cleared.formHeight).toBeCloseTo(empty.formHeight, 1);
  expect(cleared.rows).toBe(1);
});

test("Enter sends on desktop while Shift+Enter keeps editing", async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 960 });
  const { composer, field, assistantRequests } = await openAssistant(page);
  const empty = await measure(composer);

  await field.focus();
  await page.keyboard.type("Compare sales");
  await page.keyboard.press("Shift+Enter");
  await page.keyboard.type("and stock cover");
  await expect(field).toHaveValue("Compare sales\nand stock cover");
  expect(assistantRequests).toHaveLength(0);
  expect((await measure(composer)).formHeight).toBeGreaterThan(empty.formHeight);

  await page.keyboard.press("Enter");
  await expect.poll(() => assistantRequests.length).toBe(1);
  await expect(field).toHaveValue("");
  await expect.poll(async () => (await measure(composer)).formHeight).toBeCloseTo(empty.formHeight, 1);
});

test.describe("phone viewport", () => {
  test.use({ viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true });

  test("composer caps at three lines and Return inserts a newline", async ({ page }) => {
    const { composer, field, assistantRequests } = await openAssistant(page);
    const empty = await measure(composer);
    expect(empty.clientHeight).toBe(40);

    await field.fill(lines(2));
    const two = await measure(composer);
    expect(two.formHeight).toBeGreaterThan(empty.formHeight);
    expect(two.scrollHeight).toBeLessThanOrEqual(two.clientHeight + 1);

    await field.fill(lines(3));
    const three = await measure(composer);
    expect(three.formHeight).toBeGreaterThan(two.formHeight);
    expect(three.scrollHeight).toBeLessThanOrEqual(three.clientHeight + 1);

    await field.fill(lines(5));
    const capped = await measure(composer);
    expect(capped.formHeight).toBeLessThanOrEqual(three.formHeight + 1);
    expect(capped.scrollHeight).toBeGreaterThan(capped.clientHeight + 1);
    expect(capped.overflow).toBe("true");

    await field.fill("Mobile question");
    await field.focus();
    await page.keyboard.press("Enter");
    await page.keyboard.type("next line");
    await expect(field).toHaveValue("Mobile question\nnext line");
    expect(assistantRequests).toHaveLength(0);
    expect((await measure(composer)).formHeight).toBeGreaterThan(empty.formHeight);

    await composer.getByRole("button", { name: "Send message" }).click();
    await expect.poll(() => assistantRequests.length).toBe(1);
    await expect(field).toBeEnabled();

    await field.fill(lines(5));
    await field.fill("");
    await expect.poll(async () => (await measure(composer)).formHeight).toBeLessThan(empty.formHeight + 1);
    expect((await measure(composer)).scrollTop).toBe(0);
  });
});

test("overview composer rests at one row after a long draft is cleared", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await seedLocalPreviewSession(page);
  await page.addInitScript(() => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "overview-composer-user",
      name: "Overview Composer User",
      username: "overview-composer",
      isAdmin: true,
      roleCode: "ADMIN",
      permissions: ["ai.assistant"],
    }));
  });
  await page.route("**/api/ai/config/client", (route) => route.fulfill({
    status: 200,
    json: { code: 0, message: "ok", data: { enabled: true, assistantAvailable: true, transcriptionAvailable: true, aiTriggerKeywords: [] } },
  }));
  await page.route("**/api/ai/manager/daily-brief", (route) => route.fulfill({
    status: 200,
    json: { code: 0, message: "ok", data: {
      id: 1, businessDate: "2026-12-27", timezone: "Australia/Melbourne", dataAsOf: null,
      dataQuality: { status: "FRESH", expectedProducts: 1, capturedProducts: 1, productCoverage: 1, observedDays: 21, gapDays: 0, invalidSnapshots: 0 },
      revision: 1, modelStatus: "TEMPLATE", summaryEn: "No exceptions.", summaryZh: "没有异常。", cards: [], createdAt: null,
    } },
  }));

  await page.goto("/overview");
  const composer = page.locator("[data-assistant-composer]").last();
  const field = composer.getByRole("textbox", { name: "Ask Orithos AI" });
  await expect(field).toBeVisible();
  await composer.scrollIntoViewIfNeeded();
  const empty = await measure(composer);

  await field.fill(lines(9));
  const grown = await measure(composer);
  expect(grown.formHeight).toBeGreaterThan(empty.formHeight);
  expect(grown.overflow).toBe("true");

  await field.fill("");
  await expect.poll(async () => (await measure(composer)).formHeight).toBeCloseTo(empty.formHeight, 1);
  const cleared = await measure(composer);
  expect(cleared.overflow).toBe("false");
  expect(cleared.scrollTop).toBe(0);
});
