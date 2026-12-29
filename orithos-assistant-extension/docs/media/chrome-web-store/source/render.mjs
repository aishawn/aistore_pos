/**
 * Render the store-listing artwork from the local HTML sources at 1x.
 *
 * Usage (from this directory):
 *   node render.mjs promo-small.html 440 280 _raw-small.png
 *   node render.mjs promo-marquee.html 1400 560 _raw-marquee.png
 *   node render.mjs screenshot-01-ask.html 1280 800 _raw-screenshot-01.png
 *   node render.mjs screenshot-02-reorder.html 1280 800 _raw-screenshot-02.png
 *   node render.mjs screenshot-03-top-sellers.html 1280 800 _raw-screenshot-03.png
 *   node render.mjs screenshot-04-keep-pos.html 1280 800 _raw-screenshot-04.png
 *
 * The PNGs emitted here may be RGBA. `export-assets.py` converts the raw renders
 * to the 24-bit RGB PNGs accepted by the Chrome Web Store.
 */
import { chromium } from "playwright";
import path from "node:path";
import { pathToFileURL } from "node:url";

const [htmlFile, widthArg, heightArg, outFile] = process.argv.slice(2);
if (!htmlFile || !outFile) {
  throw new Error("Expected: node render.mjs <html> <width> <height> <out.png>");
}

const width = Number(widthArg);
const height = Number(heightArg);
const sourceDir = import.meta.dirname;

const browser = await chromium.launch({
  executablePath: "C:/Program Files/Google/Chrome/Application/chrome.exe",
  headless: true,
  args: ["--force-color-profile=srgb", "--hide-scrollbars"],
});

try {
  const page = await browser.newPage({
    viewport: { width, height },
    deviceScaleFactor: 1,
  });
  await page.goto(pathToFileURL(path.join(sourceDir, htmlFile)).href, {
    waitUntil: "load",
  });
  await page.evaluate(() => document.fonts.ready);
  await page.screenshot({
    path: path.join(sourceDir, outFile),
    type: "png",
    animations: "disabled",
  });
  console.log(`Rendered ${htmlFile} at ${width}x${height} -> ${outFile}`);
} finally {
  await browser.close();
}
