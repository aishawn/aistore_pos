import assert from "node:assert/strict";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";

import { launchExtensionContext, openPanel, projectRoot } from "./helpers.mjs";

// Visual + behavioural QA for the split store-address field in sign-in.
// Run: node tests/e2e/store-address.visual.mjs
const OUT = process.env.ORITHOS_STORE_UI_OUT
  || path.resolve(projectRoot, "..", "deliverables", "2026-12-27-store-address-ui", "evidence");
await fs.mkdir(OUT, { recursive: true });

const report = { startedAt: new Date().toISOString(), screenshots: [], metrics: {}, checks: [] };
const checks = [];
function check(name, condition, detail) {
  assert.ok(condition, `${name}${detail ? ` — ${JSON.stringify(detail)}` : ""}`);
  checks.push({ name, pass: true, ...(detail === undefined ? {} : { detail }) });
  console.log(`PASS  ${name}`);
}

async function shot(page, name) {
  const file = path.join(OUT, name);
  await page.screenshot({ path: file });
  report.screenshots.push(name);
  return file;
}

// Border and focus-ring transitions run for 150ms; wait them out before
// measuring colours or taking the "settled" screenshot.
async function settle(page) {
  await page.waitForTimeout(240);
}

async function showExistingStoreForm(page) {
  if (!(await page.locator("#signin-form").isVisible())) {
    await page.locator("#existing-store-toggle").click();
    await page.waitForSelector("#signin-form:not([hidden])");
  }
  await page.locator("#signin-form").scrollIntoViewIfNeeded();
}

async function newPanel(context, extensionId, { language = "en", lastStore = "ai-test-1227", width = 377, height = 952 } = {}) {
  const page = await openPanel(context, extensionId, {
    prefs: { lastStore, language, responseLength: "standard" },
  });
  await page.setViewportSize({ width, height });
  await page.waitForFunction(() => !document.body.classList.contains("booting"), undefined, { timeout: 10_000 });
  await showExistingStoreForm(page);
  return page;
}

async function fieldMetrics(page) {
  return page.evaluate(() => {
    const rect = (element) => {
      const r = element.getBoundingClientRect();
      return {
        x: Math.round(r.x * 100) / 100,
        y: Math.round(r.y * 100) / 100,
        width: Math.round(r.width * 100) / 100,
        height: Math.round(r.height * 100) / 100,
        right: Math.round(r.right * 100) / 100,
      };
    };
    const wrapper = document.querySelector(".store-address-field");
    const input = document.querySelector("#store-input");
    const suffix = document.querySelector(".store-address-suffix");
    const wrapperStyle = getComputedStyle(wrapper);
    return {
      viewport: { width: innerWidth, height: innerHeight },
      documentScrollWidth: document.documentElement.scrollWidth,
      viewScrollWidth: document.querySelector("#signin-view").scrollWidth,
      viewClientWidth: document.querySelector("#signin-view").clientWidth,
      wrapper: rect(wrapper),
      input: rect(input),
      suffix: rect(suffix),
      suffixText: suffix.textContent,
      suffixAriaHidden: suffix.getAttribute("aria-hidden"),
      suffixTabIndex: suffix.tabIndex,
      inputValue: input.value,
      focused: document.activeElement === input,
      wrapperBorderColor: wrapperStyle.borderColor,
      wrapperBoxShadow: wrapperStyle.boxShadow,
      wrapperOverflow: wrapperStyle.overflow,
      inputFontSize: getComputedStyle(input).fontSize,
      suffixFontSize: getComputedStyle(suffix).fontSize,
      suffixOverflow: suffix.scrollWidth > suffix.clientWidth + 1,
      storeError: document.querySelector("#store-error").hidden ? "" : document.querySelector("#store-error").textContent,
      storeHint: document.querySelector("#store-hint").textContent,
      placeholder: input.getAttribute("placeholder"),
    };
  });
}

const userDataDir = await fs.mkdtemp(path.join(os.tmpdir(), "orithos-store-ui-"));
let launched = null;
try {
  launched = await launchExtensionContext(userDataDir);
  const { context, extensionId } = launched;

  // ---------- Desktop side panel, English, light ----------
  const panel = await newPanel(context, extensionId, { width: 377, height: 952 });
  const errors = [];
  panel.on("pageerror", (error) => errors.push(error.message));
  panel.on("console", (message) => { if (message.type() === "error") errors.push(message.text()); });

  const prefilled = await fieldMetrics(panel);
  report.metrics.prefilled377 = prefilled;
  check("the saved label is prefilled on its own", prefilled.inputValue === "ai-test-1227");
  check("the fixed suffix is visible, static and outside the tab order",
    prefilled.suffixText === ".orithos.com.au" && prefilled.suffixAriaHidden === "true" && prefilled.suffixTabIndex === -1);
  check("the suffix sits inside the same field as the editable label",
    prefilled.suffix.x + prefilled.suffix.width <= prefilled.wrapper.x + prefilled.wrapper.width + 0.5
      && prefilled.suffix.x >= prefilled.input.x
      && Math.abs(prefilled.suffix.height - (prefilled.wrapper.height - 3)) <= 1.5);
  check("the split field keeps the normal 44px control height", Math.abs(prefilled.wrapper.height - 44) <= 0.75, prefilled.wrapper.height);
  check("input and suffix never overlap", prefilled.input.x + prefilled.input.width <= prefilled.suffix.x + 0.5);
  check("the full address does not overflow the panel", prefilled.viewScrollWidth <= prefilled.viewClientWidth + 1 && prefilled.documentScrollWidth <= 377);
  check("the suffix is never clipped", prefilled.suffixOverflow === false);
  check("the suffix is readable at 12px in the 377px panel", prefilled.suffixFontSize === "12px" && prefilled.suffix.width >= 90, prefilled.suffix);
  await shot(panel, "01-store-address-prefilled-en-377.png");

  // Empty state shows the short placeholder, not the full domain.
  await panel.locator("#store-input").fill("");
  await panel.locator("#store-input").focus();
  await settle(panel);
  const empty = await fieldMetrics(panel);
  report.metrics.empty377 = empty;
  check("the placeholder asks only for the label", empty.placeholder === "your-store");
  check("focus is shown on the whole control", empty.focused && empty.wrapperBoxShadow !== "none" && empty.wrapperBorderColor === "rgb(240, 90, 23)", {
    border: empty.wrapperBorderColor,
    shadow: empty.wrapperBoxShadow,
  });
  await shot(panel, "02-store-address-empty-focused-en-377.png");

  // Clicking the static suffix focuses the editable part.
  await panel.locator("#username-input").focus();
  await panel.locator(".store-address-suffix").click();
  check("clicking the suffix focuses the label input", await panel.evaluate(() => document.activeElement?.id === "store-input"));

  // Paste a full link: the field collapses to the label the user owns.
  await panel.locator("#store-input").fill("https://ai-test-1227.orithos.com.au/assistant?tab=chat#sales");
  const pasted = await fieldMetrics(panel);
  report.metrics.pasted = { inputValue: pasted.inputValue, focused: pasted.focused };
  check("pasting a full store link collapses to its label", pasted.inputValue === "ai-test-1227" && pasted.focused);
  check("collapse keeps the caret at the end of the label", await panel.evaluate(() => {
    const input = document.querySelector("#store-input");
    return input.selectionStart === input.value.length && input.selectionEnd === input.value.length;
  }));
  await settle(panel);
  await shot(panel, "03-store-address-filled-en-377.png");

  // Uppercase typing is lowercased without moving the caret.
  await panel.locator("#store-input").fill("AI-Test-1227");
  check("uppercase labels are normalized as typed", await panel.locator("#store-input").inputValue() === "ai-test-1227");
  await panel.locator("#store-input").press("Home");
  await panel.locator("#store-input").press("Shift+ArrowRight");
  await panel.locator("#store-input").press("ArrowRight");
  await panel.locator("#store-input").press("A");
  const caretState = await panel.evaluate(() => {
    const input = document.querySelector("#store-input");
    return { value: input.value, start: input.selectionStart, end: input.selectionEnd };
  });
  check("lowercasing mid-label leaves the caret exactly where the user was typing",
    caretState.value === "aai-test-1227" && caretState.start === 2 && caretState.end === 2, caretState);

  // Invalid label: error shows on the field and the whole wrapper turns invalid.
  await panel.locator("#store-input").fill("ai_test");
  await panel.locator("#signin-submit").click();
  await settle(panel);
  const invalid = await fieldMetrics(panel);
  report.metrics.invalid = invalid;
  check("an invalid label gets an inline, label-specific error",
    invalid.storeError.includes(".orithos.com.au") && invalid.storeError.includes("ai-test-1227"), invalid.storeError);
  check("the error state colours the whole split control, not just half of it",
    invalid.wrapperBorderColor === "rgb(185, 28, 28)" && invalid.wrapperBoxShadow !== "none", {
      border: invalid.wrapperBorderColor,
      shadow: invalid.wrapperBoxShadow,
    });
  check("the invalid state still shows error text below the field", await panel.locator("#store-error").isVisible());
  await shot(panel, "04-store-address-invalid-en-377.png");

  // Typing again clears the error.
  await panel.locator("#store-input").fill("ai-test-1227");
  check("editing clears the inline error", await panel.locator("#store-error").isHidden());

  // A pasted reserved address collapses to its label and is rejected as reserved.
  await panel.locator("#store-input").fill("https://app.orithos.com.au/assistant");
  check("a pasted reserved address also collapses to its label", await panel.locator("#store-input").inputValue() === "app");
  await panel.locator("#signin-submit").click();
  await settle(panel);
  const reserved = await fieldMetrics(panel);
  report.metrics.reserved = reserved;
  check("the reserved message talks about a short store name, not a full link", /reserved/i.test(reserved.storeError) && !/app\.orithos\.com\.au/.test(reserved.storeError), reserved.storeError);
  await shot(panel, "05-store-address-reserved-en-377.png");

  // Empty submission.
  await panel.locator("#store-input").fill("");
  await panel.locator("#signin-submit").click();
  await settle(panel);
  const emptyError = await fieldMetrics(panel);
  report.metrics.emptyError = emptyError;
  check("empty submission explains to enter the part before the domain",
    emptyError.storeError === "Enter the part before .orithos.com.au.", emptyError.storeError);
  await shot(panel, "06-store-address-empty-error-en-377.png");

  // Tab order: the static suffix is skipped.
  await panel.locator("#store-input").focus();
  await panel.locator("#store-input").press("Tab");
  check("Tab moves from the label straight to Username, skipping the suffix",
    await panel.evaluate(() => document.activeElement?.id === "username-input"));

  // Dark mode, same width.
  await panel.emulateMedia({ colorScheme: "dark" });
  await panel.locator("#store-input").fill("ai-test-1227");
  await panel.locator("#store-input").focus();
  await settle(panel);
  const dark = await fieldMetrics(panel);
  report.metrics.dark377 = dark;
  check("dark mode keeps the suffix readable and contained", dark.suffixOverflow === false && dark.viewScrollWidth <= dark.viewClientWidth + 1);
  await shot(panel, "07-store-address-filled-dark-en-377.png");
  await panel.emulateMedia({ colorScheme: "light" });

  // ---------- Narrowest supported panel width ----------
  for (const width of [320, 340, 360]) {
    await panel.setViewportSize({ width, height: 952 });
    await panel.locator("#store-input").fill("ai-test-1227");
    const narrow = await fieldMetrics(panel);
    report.metrics[`narrow${width}`] = narrow;
    check(`@${width}px the split field fits without horizontal scroll`, narrow.viewScrollWidth <= narrow.viewClientWidth + 1, {
      viewScrollWidth: narrow.viewScrollWidth,
      viewClientWidth: narrow.viewClientWidth,
    });
    check(`@${width}px the suffix is fully visible and not clipped`, narrow.suffixOverflow === false
      && narrow.suffix.x + narrow.suffix.width <= narrow.wrapper.x + narrow.wrapper.width + 0.5, narrow.suffix);
    check(`@${width}px the editable label still has room for a 12-character store label`,
      narrow.input.width >= 110, narrow.input.width);
    check(`@${width}px the suffix stays on the same line at the right edge`,
      narrow.suffix.x > narrow.input.x && Math.abs(narrow.suffix.height - (narrow.wrapper.height - 3)) <= 1.5);
    if (width === 320) await shot(panel, "08-store-address-filled-en-320.png");
  }
  await panel.close();

  // ---------- Chinese copy ----------
  const zh = await newPanel(context, extensionId, { language: "zh", width: 377, height: 952 });
  await zh.locator("#store-input").fill("");
  await zh.locator("#store-input").focus();
  await settle(zh);
  const zhEmpty = await fieldMetrics(zh);
  report.metrics.zhEmpty377 = zhEmpty;
  check("Chinese hint stays short and points at the fixed suffix", zhEmpty.storeHint.includes(".orithos.com.au") && zhEmpty.storeHint.includes("ai-test-1227"), zhEmpty.storeHint);
  check("Chinese placeholder is only the label", zhEmpty.placeholder === "your-store");
  await shot(zh, "09-store-address-empty-zh-377.png");
  await zh.locator("#store-input").fill("ai-test-1227");
  await zh.locator("#signin-submit").click();
  const zhUsernameError = await zh.locator("#username-error").innerText();
  check("Chinese sign-in copy is active and the label is accepted as a store", zhUsernameError.length > 0 && (await zh.locator("#store-error").isHidden()), zhUsernameError);
  await zh.locator("#store-input").fill("app");
  await zh.locator("#signin-submit").click();
  await settle(zh);
  const zhReserved = await zh.locator("#store-error").innerText();
  report.metrics.zhReserved = zhReserved;
  check("Chinese reserved message is localized, not English", /保留/.test(zhReserved), zhReserved);
  await shot(zh, "10-store-address-reserved-zh-377.png");
  await zh.locator("#store-input").fill("ai-test-1227");
  await zh.locator("#store-input").focus();
  await settle(zh);
  await shot(zh, "11-store-address-filled-zh-377.png");
  await zh.close();

  check("no uncaught panel errors were logged", errors.length === 0, errors);
  report.checks = checks;
  report.finishedAt = new Date().toISOString();
  await fs.writeFile(path.join(OUT, "store-address-qa.json"), JSON.stringify(report, null, 2));
  console.log(`Saved ${report.screenshots.length} screenshots and store-address-qa.json to ${OUT}`);
} finally {
  await launched?.context?.close().catch(() => {});
  await fs.rm(userDataDir, { recursive: true, force: true }).catch(() => {});
}
