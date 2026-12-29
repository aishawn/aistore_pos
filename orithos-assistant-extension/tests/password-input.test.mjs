import test from "node:test";
import assert from "node:assert/strict";

import {
  isPasswordSpaceKey,
  stripPasswordWhitespace,
} from "../extension/lib/password-input.js";

test("stripPasswordWhitespace removes typed, pasted and full-width spaces", () => {
  assert.equal(stripPasswordWhitespace("au12345678"), "au12345678");
  assert.equal(stripPasswordWhitespace(" au12345678"), "au12345678");
  assert.equal(stripPasswordWhitespace("au 123 45678 "), "au12345678");
  assert.equal(stripPasswordWhitespace("au\u300012345678"), "au12345678");
  assert.equal(stripPasswordWhitespace("\tau12345678\n"), "au12345678");
  assert.equal(stripPasswordWhitespace("   "), "");
});

test("isPasswordSpaceKey recognizes space-like keys", () => {
  assert.equal(isPasswordSpaceKey(" "), true);
  assert.equal(isPasswordSpaceKey("Spacebar"), true);
  assert.equal(isPasswordSpaceKey("\u3000"), true);
  assert.equal(isPasswordSpaceKey("a"), false);
  assert.equal(isPasswordSpaceKey("Enter"), false);
});
