export const SESSION_KEY = "orithos.session.v1";
export const PREFS_KEY = "orithos.prefs.v1";
export const ONBOARDING_KEY = "orithos.onboarding.v1";
export const CHAT_PREFIX = "orithos.chat.v1.";
export const MAX_THREAD_MESSAGES = 40;

export const DEFAULT_PREFS = Object.freeze({
  lastStore: "",
  language: "en",
  answerLanguage: "auto",
  responseLength: "standard",
  safetyNotesSeen: false,
});

export function chatKey(store) {
  return `${CHAT_PREFIX}${store}`;
}

export async function getSession() {
  const result = await chrome.storage.session.get(SESSION_KEY);
  return result[SESSION_KEY] || null;
}

export async function saveSession(session) {
  await chrome.storage.session.set({ [SESSION_KEY]: session });
}

export async function clearSession() {
  await chrome.storage.session.remove(SESSION_KEY);
}

export async function loadPrefs() {
  const result = await chrome.storage.local.get(PREFS_KEY);
  return { ...DEFAULT_PREFS, ...(result[PREFS_KEY] || {}) };
}

export async function savePrefs(prefs) {
  await chrome.storage.local.set({ [PREFS_KEY]: prefs });
}

export async function loadChat(store) {
  if (!store) return { threadId: null, messages: [], pending: null };
  const key = chatKey(store);
  const result = await chrome.storage.session.get(key);
  const stored = result[key];
  if (!stored || !Array.isArray(stored.messages)) return { threadId: null, messages: [], pending: null };
  return {
    threadId: typeof stored.threadId === "string" ? stored.threadId : null,
    messages: stored.messages.slice(-MAX_THREAD_MESSAGES),
    pending: stored.pending && typeof stored.pending === "object" ? stored.pending : null,
  };
}

export async function saveChat(store, threadId, messages, pending = null) {
  if (!store) return;
  const key = chatKey(store);
  await chrome.storage.session.set({
    [key]: {
      threadId: threadId || null,
      messages: messages.slice(-MAX_THREAD_MESSAGES),
      pending: pending || null,
    },
  });
}

export async function clearChat(store) {
  if (!store) return;
  await chrome.storage.session.remove(chatKey(store));
}

export async function saveOnboarding(onboarding) {
  await chrome.storage.session.set({ [ONBOARDING_KEY]: onboarding });
}

export async function loadOnboarding() {
  const result = await chrome.storage.session.get(ONBOARDING_KEY);
  return result[ONBOARDING_KEY] || null;
}

export async function clearOnboarding() {
  await chrome.storage.session.remove(ONBOARDING_KEY);
}
