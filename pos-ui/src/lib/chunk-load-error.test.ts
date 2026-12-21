import assert from "node:assert/strict";
import test from "node:test";
import {
  CHUNK_RELOAD_STORAGE_KEY,
  claimChunkReloadAttempt,
  errorDigest,
  isChunkLoadError,
} from "./chunk-load-error";

test("detects renamed Next.js chunk and dynamic-import failures", () => {
  assert.equal(isChunkLoadError(new Error("Loading chunk 593 failed.")), true);
  assert.equal(isChunkLoadError(new Error("Failed to fetch dynamically imported module: https://example.test/chunk.js")), true);
  assert.equal(isChunkLoadError("Importing a module script failed."), true);
  assert.equal(isChunkLoadError({ name: "ChunkLoadError", message: "Loading CSS chunk 42 failed" }), true);
});

test("does not treat an ordinary API or validation error as a stale chunk", () => {
  assert.equal(isChunkLoadError(new Error("User is not bound to an outlet.")), false);
  assert.equal(isChunkLoadError(new Error("Failed to fetch")), false);
  assert.equal(isChunkLoadError({ message: "Request failed (502)" }), false);
});

test("preserves the server error digest as a support reference", () => {
  assert.equal(errorDigest({ digest: "abc123" }), "abc123");
  assert.equal(errorDigest(new Error("ordinary client error")), null);
});

test("allows one chunk reload attempt per cooldown window", () => {
  const values = new Map<string, string>();
  const storage = {
    getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => void values.set(key, value),
  };
  assert.equal(claimChunkReloadAttempt(storage, 1_000), true);
  assert.equal(values.get(CHUNK_RELOAD_STORAGE_KEY), "1000");
  assert.equal(claimChunkReloadAttempt(storage, 10_000), false);
  assert.equal(claimChunkReloadAttempt(storage, 31_000), true);
});

test("fails closed when session storage is unavailable", () => {
  assert.equal(claimChunkReloadAttempt(null, 1_000), false);
});
