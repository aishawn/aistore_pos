import assert from "node:assert/strict";
import path from "node:path";
import fs from "node:fs/promises";
import os from "node:os";

import { launchExtensionContext, openPanel } from "./helpers.mjs";

const dir = await fs.mkdtemp(path.join(os.tmpdir(), "orithos-ext-handoff-"));
let context;

try {
  const launched = await launchExtensionContext(dir);
  context = launched.context;
  const { extensionId } = launched;
  const panel = await openPanel(context, extensionId, {
    locale: "en-AU",
    prefs: { lastStore: "skr", language: "en", responseLength: "standard" },
  });
  const state = "external-handoff-e2e";
  await panel.evaluate(async (nonce) => {
    await chrome.storage.session.set({
      "orithos.onboarding.v1": { state: nonce, createdAt: Date.now(), mode: "create" },
    });
  }, state);

  const site = await context.newPage();
  let response;
  try {
    response = await site.goto("https://orithos.com.au/assistant", { waitUntil: "domcontentloaded", timeout: 30_000 });
  } catch {
    console.log("SKIP external handoff E2E: orithos.com.au is unreachable from this network.");
    process.exitCode = 0;
    throw { skip: true };
  }
  assert.equal((await site.title()).includes("Page not found") || response.status() === 200, true);
  const canMessage = await site.evaluate(() => typeof window.chrome?.runtime?.sendMessage === "function");
  assert.equal(canMessage, true, "orithos.com.au page must be allowed to message the extension");

  const result = await site.evaluate(({ extId, nonce }) => new Promise((resolve) => {
    window.chrome.runtime.sendMessage(extId, {
      type: "ORITHOS_ONBOARDING_READY",
      state: nonce,
      session: {
        store: "skr",
        accessToken: "handoff-access",
        refreshToken: "handoff-refresh",
        expiresIn: 3600,
        user: { id: 1, name: "Handoff User", username: "handoff", workspaceMode: "POS_ENABLED" },
      },
    }, (response) => resolve({ response, error: window.chrome.runtime.lastError?.message || null }));
  }), { extId: extensionId, nonce: state });
  assert.equal(result.response?.ok, true);
  assert.equal(result.response?.store, "skr");

  await panel.waitForSelector("#chat-view:not([hidden])", { timeout: 10_000 });
  const stored = await panel.evaluate(async () => ({
    session: (await chrome.storage.session.get("orithos.session.v1"))["orithos.session.v1"],
    onboarding: (await chrome.storage.session.get("orithos.onboarding.v1"))["orithos.onboarding.v1"],
  }));
  assert.equal(stored.session.store, "skr");
  assert.equal(stored.session.accessToken, "handoff-access");
  assert.equal(stored.onboarding, undefined, "handoff nonce is consumed");

  // A second delivery with the same nonce must fail closed.
  const replay = await site.evaluate(({ extId, nonce }) => new Promise((resolve) => {
    window.chrome.runtime.sendMessage(extId, {
      type: "ORITHOS_ONBOARDING_READY",
      state: nonce,
      session: { store: "skr", accessToken: "replay", refreshToken: "replay", expiresIn: 3600 },
    }, (response) => resolve(response));
  }), { extId: extensionId, nonce: state });
  assert.equal(replay?.ok, false);
  assert.equal(replay?.error, "onboarding_state_invalid");
  console.log("External handoff E2E passed: orithos.com.au sender → background validation → storage.session → chat view; replay rejected.");
} catch (error) {
  if (!(error && error.skip)) throw error;
} finally {
  if (context) await context.close().catch(() => {});
  await fs.rm(dir, { recursive: true, force: true }).catch(() => {});
}
