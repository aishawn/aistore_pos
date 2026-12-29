import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

import { MESSAGES } from "../extension/lib/i18n.js";
import { DEFAULT_PREFS } from "../extension/lib/storage.js";

test("the read-only and data reminder is shown until it has been acknowledged", () => {
  assert.equal(DEFAULT_PREFS.safetyNotesSeen, false);
});

test("the safety notes can be dismissed and reopened in both languages", () => {
  for (const language of ["en", "zh"]) {
    for (const key of ["readOnlyFooter", "checkFigures", "dismissSafetyNotes", "showSafetyNotes"]) {
      assert.ok(MESSAGES[language][key], `${language} ${key}`);
    }
  }
});

test("the side panel wires the footer, its dismiss button and the settings link", () => {
  const html = readFileSync(new URL("../extension/sidepanel.html", import.meta.url), "utf8");
  const source = readFileSync(new URL("../extension/sidepanel.js", import.meta.url), "utf8");
  for (const id of ["composer-foot", "dismiss-safety-notes", "show-safety-notes"]) {
    assert.ok(html.includes(`id="${id}"`), `missing #${id}`);
  }
  for (const selector of ["#composer-foot", "#dismiss-safety-notes", "#show-safety-notes"]) {
    assert.ok(source.includes(`$("${selector}")`), `missing element handle for ${selector}`);
  }
});
