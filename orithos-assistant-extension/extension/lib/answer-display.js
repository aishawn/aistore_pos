import { translate } from "./i18n.js";

const PLACEHOLDER_ANSWERS = new Set([
  "entity lookup",
  "search product",
  "search customer",
  "navigate",
  "ok",
  "opening…",
  "opening...",
  "searching…",
  "searching...",
  "opened customers.",
  "opened suppliers.",
]);

/**
 * API answers that are intent labels or router placeholders should not be shown
 * as the only chat text when a CTA is present.
 */
export function normalizeAssistantAnswerText(response, fallbackText, lang = "en") {
  const language = lang === "zh" ? "zh" : "en";
  const text = String(fallbackText ?? response?.answer ?? "").trim();
  if (!text) return text;
  if (!PLACEHOLDER_ANSWERS.has(text.toLowerCase())) return text;
  const hasLink = Boolean(response?.ui?.route)
    || (Array.isArray(response?.cards) && response.cards.some((card) => card?.cta?.route));
  if (hasLink) return translate(language, "answerNavigationPlaceholder");
  return translate(language, "answerGenericPlaceholder");
}