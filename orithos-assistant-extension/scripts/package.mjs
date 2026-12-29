import { cpSync, existsSync, mkdirSync, readFileSync, rmSync, statSync, writeFileSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const manifestFile = path.join(root, "extension", "manifest.json");
const manifest = JSON.parse(readFileSync(manifestFile, "utf8"));
const dist = path.join(root, "dist");
const stage = path.join(dist, "stage");
const destination = path.join(dist, `orithos-assistant-extension-${manifest.version}.zip`);

if (!/^\d+\.\d+\.\d+$/.test(manifest.version)) throw new Error("Manifest version must be x.y.z");
rmSync(stage, { recursive: true, force: true });
mkdirSync(stage, { recursive: true });
cpSync(path.join(root, "extension"), path.join(stage, "extension"), { recursive: true });

// Never ship source maps, test files or local secrets even if a stray file appears.
const forbidden = /\.(map|pem|key|log)$|(^|\/)(tests?|node_modules|dist|\.env)/i;
function walk(dir) {
  for (const entry of readdirSyncSafe(dir)) {
    const full = path.join(dir, entry.name);
    if (forbidden.test(full.slice(stage.length + 1).replaceAll("\\", "/"))) {
      rmSync(full, { recursive: true, force: true });
    } else if (entry.isDirectory()) {
      walk(full);
    }
  }
}
import { readdirSync } from "node:fs";
function readdirSyncSafe(dir) {
  return readdirSync(dir, { withFileTypes: true });
}
walk(stage);

if (existsSync(destination)) rmSync(destination);
const archive = path.join(dist, "orithos-assistant-extension.zip");
if (existsSync(archive)) rmSync(archive);
const script = `Compress-Archive -Path '${path.join(stage, "extension").replaceAll("'", "''")}' -DestinationPath '${archive.replaceAll("'", "''")}' -CompressionLevel Optimal -Force`;
execFileSync("powershell", ["-NoProfile", "-Command", script], { stdio: "inherit" });
cpSync(archive, destination);
rmSync(archive, { force: true });
const digest = createHash("sha256").update(readFileSync(destination)).digest("hex");
const checksumName = `orithos-assistant-extension-${manifest.version}.sha256`;
writeFileSync(path.join(dist, checksumName), `${digest}  ${path.basename(destination)}\n`);
console.log(`Packaged ${path.relative(root, destination)} (${statSync(destination).size} bytes, manifest ${manifest.version})`);
console.log(`${checksumName}: ${digest}`);
