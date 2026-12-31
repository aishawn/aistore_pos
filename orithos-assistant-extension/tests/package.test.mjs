import { test } from "node:test";
import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import os from "node:os";
import path from "node:path";
import { createHash } from "node:crypto";
import { createZip, verifyPackage } from "../scripts/verify-package.mjs";

function makeFixture() {
  const root = mkdtempSync(path.join(os.tmpdir(), "orithos-package-"));
  const extension = path.join(root, "extension");
  mkdirSync(path.join(extension, "icons"), { recursive: true });
  writeFileSync(path.join(extension, "manifest.json"), JSON.stringify({ manifest_version: 3, version: "0.9.9", name: "test" }));
  writeFileSync(path.join(extension, "sidepanel.html"), "<html></html>");
  writeFileSync(path.join(extension, "background.js"), "// service worker");
  for (const file of ["icon16.png", "icon32.png", "icon48.png", "icon128.png"]) {
    writeFileSync(path.join(extension, "icons", file), Buffer.from([0x89, 0x50, 0x4e, 0x47]));
  }
  mkdirSync(path.join(root, "dist"), { recursive: true });
  const zipPath = path.join(root, "dist", "orithos-assistant-extension-0.9.9.zip");
  createZip(extension, zipPath);
  const digest = createHash("sha256").update(readFileSync(zipPath)).digest("hex");
  writeFileSync(path.join(root, "dist", "orithos-assistant-extension-0.9.9.sha256"), `${digest}  ${path.basename(zipPath)}\n`);
  return root;
}

test("release package keeps manifest.json at the archive root and passes verification", () => {
  const root = makeFixture();
  try {
    const result = verifyPackage(root);
    assert.deepEqual(result.failures, []);
    assert.equal(result.entryCount, 7);
    assert.ok(result.names.includes("manifest.json"));
    assert.ok(result.names.includes("icons/icon128.png"));
    assert.ok(!result.names.some((name) => name.startsWith("extension/")));
    assert.ok(result.names.every((name) => !name.includes("\\")));
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
});

test("package verification rejects a zip that wraps files in extension/", () => {
  const root = makeFixture();
  try {
    const wrapped = path.join(root, "wrapped");
    mkdirSync(path.join(wrapped, "extension"), { recursive: true });
    const zipPath = path.join(root, "dist", "orithos-assistant-extension-0.9.9.zip");
    const manifest = readFileSync(path.join(root, "extension", "manifest.json"));
    writeFileSync(path.join(wrapped, "extension", "manifest.json"), manifest);
    createZip(wrapped, zipPath);
    const digest = createHash("sha256").update(readFileSync(zipPath)).digest("hex");
    writeFileSync(path.join(root, "dist", "orithos-assistant-extension-0.9.9.sha256"), `${digest}  ${path.basename(zipPath)}\n`);
    const result = verifyPackage(root);
    assert.ok(result.failures.some((failure) => failure.includes("root must contain manifest.json")));
    assert.ok(result.failures.some((failure) => failure.includes("must not wrap")));
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
});
