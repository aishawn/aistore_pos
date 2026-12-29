import path from "node:path";
import { chromium } from "playwright";
import { locateChromium, projectRoot } from "../tests/e2e/helpers.mjs";

const outDir = path.resolve(projectRoot, "..", "deliverables", "2026-12-26-legacy-pos-assistant-extension", "evidence");
const fixture = path.join(projectRoot, "tests", "fixtures", "legacy-pos.html");

const browser = await chromium.launch({ executablePath: locateChromium(), headless: true });
const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
await page.goto(`file:///${fixture.replaceAll("\\", "/")}`);
await page.screenshot({ path: path.join(outDir, "preview-legacy-pos-1440.png") });
await browser.close();
console.log("Wrote preview-legacy-pos-1440.png");
