import { cpSync, existsSync, mkdirSync, readFileSync, readdirSync, rmSync, statSync, writeFileSync } from "node:fs";
import { createHash } from "node:crypto";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { createZip, verifyPackage } from "./verify-package.mjs";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const manifestFile = path.join(root, "extension", "manifest.json");
const manifest = JSON.parse(readFileSync(manifestFile, "utf8"));
const dist = path.join(root, "dist");
const stage = path.join(dist, "stage");
const payload = path.join(stage, "package");
const destination = path.join(dist, `orithos-assistant-extension-${manifest.version}.zip`);

if (!/^\d+\.\d+\.\d+$/.test(manifest.version)) throw new Error("Manifest version must be x.y.z");
rmSync(stage, { recursive: true, force: true });
mkdirSync(payload, { recursive: true });
// The Chrome Web Store expects manifest.json at the archive root: copy extension/ *contents* into the payload root.
cpSync(path.join(root, "extension"), payload, { recursive: true });

// Never ship source maps, test files or local secrets even if a stray file appears.
const forbidden = /\.(map|pem|key|log)$|(^|\/)(tests?|node_modules|dist|\.env)(\/|$)/i;
function walk(dir) {
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (forbidden.test(full.slice(payload.length + 1).replaceAll("\\", "/"))) {
      rmSync(full, { recursive: true, force: true });
    } else if (entry.isDirectory()) {
      walk(full);
    }
  }
}
walk(payload);

if (existsSync(destination)) rmSync(destination);
const checksumPath = path.join(dist, `orithos-assistant-extension-${manifest.version}.sha256`);
if (existsSync(checksumPath)) rmSync(checksumPath);
createZip(payload, destination);
const digest = createHash("sha256").update(readFileSync(destination)).digest("hex");
writeFileSync(checksumPath, `${digest}  ${path.basename(destination)}\n`);
const result = verifyPackage(root);
if (result.failures.length) {
  console.error(result.failures.map((failure) => `FAIL ${failure}`).join("\n"));
  process.exit(1);
}
console.log(`Packaged ${path.relative(root, destination)} (${statSync(destination).size} bytes, manifest ${manifest.version}, ${result.entryCount} entries)`);
console.log(`orithos-assistant-extension-${manifest.version}.sha256: ${digest}`);
