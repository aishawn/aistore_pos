import test from "node:test";
import assert from "node:assert/strict";

import {
  StoreAddressError,
  normalizeStoreAddress,
  storeAssistantUrl,
  storeLabelFromInput,
  storeOrigin,
} from "../extension/lib/store.js";
import {
  canOfferOverlayOnUrl,
  cleanEnabledSites,
  hostFromPattern,
  isOrithosOwnedHost,
  permissionPatternForUrl,
} from "../extension/lib/sites.js";

test("normalizes store labels and pasted tenant links", () => {
  assert.equal(normalizeStoreAddress("skr"), "skr");
  assert.equal(normalizeStoreAddress("  SKR  "), "skr");
  assert.equal(normalizeStoreAddress("skr.orithos.com.au"), "skr");
  assert.equal(normalizeStoreAddress("https://skr.orithos.com.au/assistant?tab=chat"), "skr");
  assert.equal(normalizeStoreAddress("http://demo.orithos.com.au/"), "demo");
  assert.equal(normalizeStoreAddress("shop-2.orithos.com.au/assistant"), "shop-2");
});

test("rejects empty, reserved and non-Orithos store addresses", () => {
  for (const [value, reason] of [
    ["", "empty"],
    ["   ", "empty"],
    ["www", "reserved"],
    ["app.orithos.com.au", "reserved"],
    ["orithos.com.au", "invalid"],
    ["https://orithos.com.au/assistant", "invalid"],
    ["evil.example.com", "invalid"],
    ["skr.evil.example", "invalid"],
    ["a.b.orithos.com.au", "invalid"],
    ["skr_evil", "invalid"],
    ["-skr", "invalid"],
    ["skr-", "invalid"],
    ["javascript:alert(1)", "invalid"],
  ]) {
    assert.throws(
      () => normalizeStoreAddress(value),
      (error) => error instanceof StoreAddressError && error.reason === reason,
      `expected ${JSON.stringify(value)} to fail with ${reason}`,
    );
  }
});

test("builds only fixed HTTPS tenant URLs", () => {
  assert.equal(storeOrigin("skr"), "https://skr.orithos.com.au");
  assert.equal(storeAssistantUrl("demo"), "https://demo.orithos.com.au/assistant");
  assert.equal(storeAssistantUrl("skr", "//evil.example"), "https://skr.orithos.com.au/assistant");
  assert.equal(storeAssistantUrl("skr", "/reports"), "https://skr.orithos.com.au/reports");
  assert.throws(() => storeOrigin("app"), StoreAddressError);
});

test("collapses a pasted Orithos link to the label the store field shows", () => {
  // What the user types: a label, trimmed and lowercased in place.
  assert.equal(storeLabelFromInput("  AI-Test-1227 "), "ai-test-1227");
  assert.equal(storeLabelFromInput("ai-test-1227"), "ai-test-1227");
  assert.equal(storeLabelFromInput(""), "");
  assert.equal(storeLabelFromInput(undefined), "");

  // What the user pastes: a full link, a bare host, or a host with a path.
  assert.equal(storeLabelFromInput("https://ai-test-1227.orithos.com.au/assistant?tab=chat#sales"), "ai-test-1227");
  assert.equal(storeLabelFromInput("http://ai-test-1227.orithos.com.au/"), "ai-test-1227");
  assert.equal(storeLabelFromInput("ai-test-1227.orithos.com.au"), "ai-test-1227");
  assert.equal(storeLabelFromInput("ai-test-1227.orithos.com.au/assistant"), "ai-test-1227");

  // Reserved labels are still surfaced so validation can say "reserved".
  assert.equal(storeLabelFromInput("app.orithos.com.au"), "app");
  assert.equal(storeLabelFromInput("https://www.orithos.com.au/"), "www");

  // Unknown input is never silently rewritten into something that could sign
  // the user in to another store; it stays visible for validation to reject.
  assert.equal(storeLabelFromInput("www.example.com"), "www.example.com");
  assert.equal(storeLabelFromInput("https://example.com/store"), "https://example.com/store");
  assert.equal(storeLabelFromInput("ai-test-1227.orithos.com.au.evil.com/assistant"), "ai-test-1227.orithos.com.au.evil.com/assistant");
  assert.equal(storeLabelFromInput("ai test"), "ai test");
  assert.equal(storeLabelFromInput("SKR/evil"), "skr/evil");
});

test("turns a tab URL into a portless Chrome host pattern", () => {
  assert.equal(permissionPatternForUrl("http://localhost:3100/pos"), "http://localhost/*");
  assert.equal(permissionPatternForUrl("https://pos.example.com/reports?day=1#sales"), "https://pos.example.com/*");
  assert.equal(permissionPatternForUrl("https://*.example.com/"), null);
  assert.equal(permissionPatternForUrl("chrome://extensions"), null);
  assert.equal(permissionPatternForUrl("file:///C:/pos.html"), null);
  assert.equal(permissionPatternForUrl("not a url"), null);
});

test("labels and cleans enabled sites", () => {
  assert.equal(hostFromPattern("https://pos.example.com/*"), "pos.example.com");
  assert.equal(hostFromPattern("http://localhost/*"), "localhost");
  assert.deepEqual(
    cleanEnabledSites([
      "https://pos.example.com/*",
      "https://pos.example.com/*",
      "http://localhost/*",
      "chrome://extensions",
      "https://bad.example.com/path",
      null,
      42,
    ]),
    ["https://pos.example.com/*", "http://localhost/*"],
  );
  assert.deepEqual(cleanEnabledSites("nope"), []);
});

test("never offers the POS launcher on Orithos or browser-owned pages", () => {
  assert.equal(canOfferOverlayOnUrl("https://pos.example.com/dashboard"), true);
  assert.equal(canOfferOverlayOnUrl("http://localhost:3000/dashboard"), true);
  assert.equal(canOfferOverlayOnUrl("https://orithos.com.au/assistant"), false);
  assert.equal(canOfferOverlayOnUrl("https://skr.orithos.com.au/assistant"), false);
  assert.equal(canOfferOverlayOnUrl("https://chromewebstore.google.com/detail/x"), false);
  assert.equal(canOfferOverlayOnUrl("chrome://extensions"), false);
  assert.equal(canOfferOverlayOnUrl(""), false);
  assert.equal(isOrithosOwnedHost("orithos.com.au"), true);
  assert.equal(isOrithosOwnedHost("skr.orithos.com.au"), true);
  assert.equal(isOrithosOwnedHost("notorithos.com.au"), false);
});
