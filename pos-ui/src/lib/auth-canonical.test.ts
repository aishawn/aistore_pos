import assert from "node:assert/strict";
import test from "node:test";
import { authCanonicalUrl } from "./auth-canonical.ts";

const BASE = "orithos.com.au";

test("uses the trusted request host for the canonical origin", () => {
  assert.equal(authCanonicalUrl("app.orithos.com.au", "/login", BASE), "https://app.orithos.com.au/login");
  assert.equal(authCanonicalUrl("SKR.orithos.com.au:443", "/login", BASE), "https://skr.orithos.com.au/login");
  assert.equal(authCanonicalUrl("docs.orithos.com.au, proxy.local", "/signup", BASE), "https://docs.orithos.com.au/signup");
  assert.equal(authCanonicalUrl("demo.orithos.com.au", "/reset-password", BASE), "https://demo.orithos.com.au/reset-password");
});

test("falls back to the control-plane host for missing or untrusted hosts", () => {
  assert.equal(authCanonicalUrl(null, "/login", BASE), "https://app.orithos.com.au/login");
  assert.equal(authCanonicalUrl("evil.example", "/forgot-password", BASE), "https://app.orithos.com.au/forgot-password");
  assert.equal(authCanonicalUrl("app.orithos.com.au.evil.example", "/login", BASE), "https://app.orithos.com.au/login");
  assert.equal(authCanonicalUrl("localhost:3000", "/auth/bootstrap", BASE), "https://app.orithos.com.au/auth/bootstrap");
});
