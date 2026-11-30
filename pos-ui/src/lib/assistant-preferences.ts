export type AssistantResponseLanguage = "auto" | "en" | "zh";
export type AssistantResponseLength = "concise" | "standard" | "detailed";

export interface AssistantPreferences {
  responseLanguage: AssistantResponseLanguage;
  responseLength: AssistantResponseLength;
}

export interface AssistantPreferenceStorage {
  getItem: (key: string) => string | null;
  setItem: (key: string, value: string) => void;
}

export const DEFAULT_ASSISTANT_PREFERENCES: AssistantPreferences = {
  responseLanguage: "en",
  responseLength: "standard",
};

const STORAGE_KEY = "orithos.ai.preferences";
const STORAGE_VERSION = 2;
const RESPONSE_LANGUAGES = new Set<AssistantResponseLanguage>(["auto", "en", "zh"]);
const RESPONSE_LENGTHS = new Set<AssistantResponseLength>(["concise", "standard", "detailed"]);

function browserStorage(): AssistantPreferenceStorage | null {
  if (typeof window === "undefined") return null;
  try {
    return window.localStorage;
  } catch {
    return null;
  }
}

export function loadAssistantPreferences(storage = browserStorage()): AssistantPreferences {
  if (!storage) return DEFAULT_ASSISTANT_PREFERENCES;
  try {
    const parsed: unknown = JSON.parse(storage.getItem(STORAGE_KEY) ?? "null");
    if (!parsed || typeof parsed !== "object") return DEFAULT_ASSISTANT_PREFERENCES;
    const value = parsed as Partial<AssistantPreferences> & { version?: number };
    if (!RESPONSE_LANGUAGES.has(value.responseLanguage as AssistantResponseLanguage)
      || !RESPONSE_LENGTHS.has(value.responseLength as AssistantResponseLength)) {
      return DEFAULT_ASSISTANT_PREFERENCES;
    }
    if (value.version != null && value.version !== STORAGE_VERSION) return DEFAULT_ASSISTANT_PREFERENCES;
    return {
      responseLanguage: value.version == null && value.responseLanguage === "auto"
        ? "en"
        : value.responseLanguage as AssistantResponseLanguage,
      responseLength: value.responseLength as AssistantResponseLength,
    };
  } catch {
    return DEFAULT_ASSISTANT_PREFERENCES;
  }
}

export function saveAssistantPreferences(storage: AssistantPreferenceStorage | null, preferences: AssistantPreferences): void {
  if (!storage) return;
  try {
    storage.setItem(STORAGE_KEY, JSON.stringify({ ...preferences, version: STORAGE_VERSION }));
  } catch {
    // Preferences remain usable for this session when browser storage is unavailable.
  }
}

export function persistAssistantPreferences(preferences: AssistantPreferences): void {
  saveAssistantPreferences(browserStorage(), preferences);
}
