import { createHash } from "node:crypto";
import { existsSync, readFileSync, readdirSync, statSync, writeFileSync } from "node:fs";
import { deflateRawSync, inflateRawSync } from "node:zlib";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");

const crcTable = Array.from({ length: 256 }, (_, index) => {
  let value = index;
  for (let bit = 0; bit < 8; bit += 1) value = (value & 1) ? (0xEDB88320 ^ (value >>> 1)) : (value >>> 1);
  return value >>> 0;
});
function crc32(buffer) {
  let crc = 0xFFFFFFFF;
  for (const byte of buffer) crc = crcTable[(crc ^ byte) & 0xFF] ^ (crc >>> 8);
  return (crc ^ 0xFFFFFFFF) >>> 0;
}

function collectFiles(dir, prefix = "") {
  const files = [];
  for (const name of readdirSync(dir).sort()) {
    const full = path.join(dir, name);
    const relative = prefix ? `${prefix}/${name}` : name;
    if (statSync(full).isDirectory()) files.push(...collectFiles(full, relative));
    else files.push({ full, relative });
  }
  return files;
}

// Build the zip in Node so entry names always use forward slashes, independent of the Windows PowerShell/.NET version.
export function createZip(sourceDir, destination, { date = new Date() } = {}) {
  const files = collectFiles(sourceDir);
  const dosTime = ((date.getHours() << 11) | (date.getMinutes() << 5) | Math.floor(date.getSeconds() / 2)) & 0xFFFF;
  const dosDate = (((date.getFullYear() - 1980) << 9) | ((date.getMonth() + 1) << 5) | date.getDate()) & 0xFFFF;
  const chunks = [];
  const central = [];
  let offset = 0;
  for (const file of files) {
    const name = Buffer.from(file.relative, "utf8");
    const data = readFileSync(file.full);
    const compressed = deflateRawSync(data, { level: 9 });
    const crc = crc32(data);
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);
    local.writeUInt16LE(0x0800, 6); // UTF-8 entry names
    local.writeUInt16LE(8, 8);
    local.writeUInt16LE(dosTime, 10);
    local.writeUInt16LE(dosDate, 12);
    local.writeUInt32LE(crc, 14);
    local.writeUInt32LE(compressed.length, 18);
    local.writeUInt32LE(data.length, 22);
    local.writeUInt16LE(name.length, 26);
    local.writeUInt16LE(0, 28);
    chunks.push(local, name, compressed);
    const entry = Buffer.alloc(46);
    entry.writeUInt32LE(0x02014b50, 0);
    entry.writeUInt16LE(20, 4);
    entry.writeUInt16LE(20, 6);
    entry.writeUInt16LE(0x0800, 8);
    entry.writeUInt16LE(8, 10);
    entry.writeUInt16LE(dosTime, 12);
    entry.writeUInt16LE(dosDate, 14);
    entry.writeUInt32LE(crc, 16);
    entry.writeUInt32LE(compressed.length, 20);
    entry.writeUInt32LE(data.length, 24);
    entry.writeUInt16LE(name.length, 28);
    entry.writeUInt32LE(offset, 42);
    central.push(entry, name);
    offset += local.length + name.length + compressed.length;
  }
  const centralBuffer = Buffer.concat(central);
  const eocd = Buffer.alloc(22);
  eocd.writeUInt32LE(0x06054b50, 0);
  eocd.writeUInt16LE(files.length, 8);
  eocd.writeUInt16LE(files.length, 10);
  eocd.writeUInt32LE(centralBuffer.length, 12);
  eocd.writeUInt32LE(offset, 16);
  writeFileSync(destination, Buffer.concat([...chunks, centralBuffer, eocd]));
  return files.length;
}

function listZipEntries(buffer) {
  // End of central directory record: signature 0x06054b50, located in the last 65,557 bytes.
  let eocd = -1;
  for (let offset = buffer.length - 22; offset >= Math.max(0, buffer.length - 65557); offset -= 1) {
    if (buffer.readUInt32LE(offset) === 0x06054b50) {
      eocd = offset;
      break;
    }
  }
  if (eocd < 0) throw new Error("Not a zip archive (no end of central directory record)");
  const count = buffer.readUInt16LE(eocd + 10);
  const centralOffset = buffer.readUInt32LE(eocd + 16);
  const entries = [];
  let cursor = centralOffset;
  for (let index = 0; index < count; index += 1) {
    if (buffer.readUInt32LE(cursor) !== 0x02014b50) throw new Error("Corrupt zip central directory");
    const method = buffer.readUInt16LE(cursor + 10);
    const compressedSize = buffer.readUInt32LE(cursor + 20);
    const uncompressedSize = buffer.readUInt32LE(cursor + 24);
    const nameLength = buffer.readUInt16LE(cursor + 28);
    const extraLength = buffer.readUInt16LE(cursor + 30);
    const commentLength = buffer.readUInt16LE(cursor + 32);
    const localOffset = buffer.readUInt32LE(cursor + 42);
    const name = buffer.subarray(cursor + 46, cursor + 46 + nameLength).toString("utf8");
    entries.push({ name, method, compressedSize, uncompressedSize, localOffset });
    cursor += 46 + nameLength + extraLength + commentLength;
  }
  return entries;
}

function readZipEntry(buffer, entry) {
  if (buffer.readUInt32LE(entry.localOffset) !== 0x04034b50) throw new Error(`Corrupt local header: ${entry.name}`);
  const nameLength = buffer.readUInt16LE(entry.localOffset + 26);
  const extraLength = buffer.readUInt16LE(entry.localOffset + 28);
  const start = entry.localOffset + 30 + nameLength + extraLength;
  const data = buffer.subarray(start, start + entry.compressedSize);
  if (entry.method === 0) return data;
  if (entry.method === 8) return inflateRawSync(data);
  throw new Error(`Unsupported zip compression method ${entry.method} for ${entry.name}`);
}

export function verifyPackage(rootDir = root) {
  const extensionManifest = JSON.parse(readFileSync(path.join(rootDir, "extension", "manifest.json"), "utf8"));
  const zipPath = path.join(rootDir, "dist", `orithos-assistant-extension-${extensionManifest.version}.zip`);
  const failures = [];
  if (!existsSync(zipPath)) return { zipPath, failures: [`missing package ${path.relative(rootDir, zipPath)}`], entryCount: 0 };
  const buffer = readFileSync(zipPath);
  let entries;
  try {
    entries = listZipEntries(buffer);
  } catch (error) {
    return { zipPath, failures: [String(error.message || error)], entryCount: 0 };
  }
  const names = entries.map((entry) => entry.name);
  const check = (condition, message) => { if (!condition) failures.push(message); };
  check(names.includes("manifest.json"), "zip root must contain manifest.json");
  check(!names.some((name) => /^extension[\\/]/i.test(name)), "zip must not wrap files in an extension/ folder");
  check(names.includes("sidepanel.html") && names.includes("background.js"), "zip must contain sidepanel.html and background.js at root");
  for (const file of ["icon16.png", "icon32.png", "icon48.png", "icon128.png"]) {
    check(names.includes(`icons/${file}`), `zip is missing icons/${file}`);
  }
  for (const name of names) {
    check(!/\.(map|pem|key|log)$/i.test(name), `zip must not contain ${name}`);
    check(!/(^|\/)(tests?|node_modules|dist|\.env)(\/|$)/i.test(name), `zip must not contain ${name}`);
    check(!name.startsWith("/") && !name.startsWith("\\") && !name.split(/[\\/]/).includes(".."), `zip has unsafe path ${name}`);
  }
  if (names.includes("manifest.json")) {
    try {
      const manifest = JSON.parse(readZipEntry(buffer, entries.find((entry) => entry.name === "manifest.json")).toString("utf8"));
      check(manifest.version === extensionManifest.version, `zip manifest version ${manifest.version} != ${extensionManifest.version}`);
      check(manifest.manifest_version === 3, "zip manifest must be MV3");
    } catch (error) {
      failures.push(`zip manifest unreadable: ${error.message || error}`);
    }
  }
  const checksumPath = path.join(rootDir, "dist", `orithos-assistant-extension-${extensionManifest.version}.sha256`);
  if (!existsSync(checksumPath)) {
    failures.push("missing .sha256 checksum file");
  } else {
    const digest = createHash("sha256").update(buffer).digest("hex");
    const recorded = readFileSync(checksumPath, "utf8").trim().split(/\s+/)[0];
    check(recorded === digest, "sha256 checksum does not match zip");
  }
  return { zipPath, failures, entryCount: entries.length, names, digest: createHash("sha256").update(buffer).digest("hex") };
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const result = verifyPackage();
  if (result.failures.length) {
    console.error(result.failures.map((failure) => `FAIL ${failure}`).join("\n"));
    process.exit(1);
  }
  console.log(`Package verified: ${path.relative(root, result.zipPath)} (${result.entryCount} entries, ${result.digest})`);
}
