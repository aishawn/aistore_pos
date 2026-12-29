import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const extension = path.join(root, "extension");
const manifest = JSON.parse(readFileSync(path.join(extension, "manifest.json"), "utf8"));
const failures = [];

function requireFile(relative) {
  if (!existsSync(path.join(root, relative))) failures.push(`missing ${relative}`);
}

function assert(condition, message) {
  if (!condition) failures.push(message);
}

requireFile("extension/sidepanel.html");
requireFile("extension/sidepanel.css");
requireFile("extension/sidepanel.js");
requireFile("extension/background.js");
requireFile("extension/content/content.js");
requireFile("extension/voice-permission.html");
requireFile("extension/voice-permission.js");
requireFile("extension/voice-permission.css");
for (const file of ["icon16.png", "icon32.png", "icon48.png", "icon128.png"]) {
  requireFile(`extension/icons/${file}`);
}

assert(manifest.manifest_version === 3, "manifest_version must be 3");
assert(manifest.side_panel?.default_path === "sidepanel.html", "side panel default path");
assert(manifest.background?.service_worker === "background.js", "background service worker");
assert(manifest.permissions?.includes("sidePanel"), "sidePanel permission");
assert(manifest.permissions?.includes("scripting"), "scripting permission for optional launcher");
assert(manifest.permissions?.includes("tabs"), "tabs permission for active POS host lookup");
assert(manifest.permissions?.includes("storage"), "storage permission");
assert(manifest.permissions?.includes("clipboardWrite"), "clipboardWrite permission");
assert(manifest.permissions?.includes("cookies"), "cookies permission for web sign-in adoption");
assert(manifest.host_permissions?.length === 1 && manifest.host_permissions[0] === "https://*.orithos.com.au/*",
  "only Orithos tenant hosts may be required host permissions");
assert(!manifest.host_permissions.some((item) => item === "<all_urls>" || item === "https://*/*" || item === "http://*/*"),
  "legacy POS hosts must stay optional");
assert(manifest.optional_host_permissions?.includes("https://*/*") && manifest.optional_host_permissions?.includes("http://*/*"),
  "optional host permissions for POS sites");
assert(manifest.content_security_policy?.extension_pages?.includes("script-src 'self'"), "extension CSP restricts scripts");
assert(!JSON.stringify(manifest).includes("http://*.orithos.com.au"), "tenant API must use HTTPS");

const backgroundJs = readFileSync(path.join(extension, "background.js"), "utf8");
const sidepanelJs = readFileSync(path.join(extension, "sidepanel.js"), "utf8");
assert(backgroundJs.includes("ORITHOS_OPEN_STORE"), "background handles ORITHOS_OPEN_STORE");
assert(sidepanelJs.includes("ORITHOS_OPEN_STORE"), "side panel delegates store navigation to background");
assert(sidepanelJs.includes("openStoreInvalidRoute"), "side panel surfaces invalid store routes");

function walk(dir) {
  for (const name of readdirSync(dir)) {
    const full = path.join(dir, name);
    if (statSync(full).isDirectory()) walk(full);
    else {
      assert(!/\.(pem|key|log|map)$/i.test(name), `unexpected secret/build artifact in extension/: ${name}`);
    }
  }
}
walk(extension);

const jsFiles = [];
function collectJs(dir) {
  for (const name of readdirSync(dir)) {
    const full = path.join(dir, name);
    if (statSync(full).isDirectory()) collectJs(full);
    else if (name.endsWith(".js")) jsFiles.push(full);
  }
}
collectJs(extension);
for (const file of jsFiles) {
  const source = readFileSync(file, "utf8");
  assert(!/\beval\s*\(/.test(source), `eval() found in ${path.relative(root, file)}`);
  assert(!/new\s+Function\s*\(/.test(source), `new Function() found in ${path.relative(root, file)}`);
  for (const match of source.matchAll(/https?:\/\/([^'"`\s/)]+)/g)) {
    const host = match[1];
    if (host === "*.orithos.com.au" || host.includes("${")) continue;
    assert(host === "orithos.com.au" || host.endsWith(".orithos.com.au"),
      `unexpected absolute host ${host} in ${path.relative(root, file)}`);
  }
}

if (failures.length) {
  console.error(failures.map((failure) => `FAIL ${failure}`).join("\n"));
  process.exit(1);
}
console.log(`Extension check passed (${jsFiles.length} JS files, manifest ${manifest.version}).`);
