import { ENABLED_SITES_KEY, SITE_SCRIPT_ID, cleanEnabledSites } from "./lib/sites.js";
import { sessionFromHandoff, sessionNeedsRefresh } from "./lib/api.js";
import { clearOnboarding, getSession, loadOnboarding, loadPrefs, saveSession } from "./lib/storage.js";
import { fetchStoreReadiness } from "./lib/readiness.js";
import { badgeForReadiness, milestoneStateKey, ninetyDayHistoryReady } from "./lib/milestones.js";
import { advanceReminder, reminderKey } from "./lib/reminders.js";
import { resolveLanguage, translate } from "./lib/i18n.js";
import { createSessionRefresher } from "./lib/session-sync.js";
import { resolveStoreAction } from "./lib/actions.js";
import { adoptFromWebsite, storeFromWebUrl } from "./lib/web-session.js";

const CONTENT_SCRIPT_FILE = "content/content.js";
const READINESS_ALARM = "orithos-readiness-watch";
const VOICE_PERMISSION_PAGE = "voice-permission.html";
const MICROPHONE_SETTINGS_URL = "chrome://settings/content/microphone";
const sessionRefresher = createSessionRefresher();

async function ensureStoreOriginPermission(origin) {
  const pattern = `${origin}/*`;
  try {
    if (await chrome.permissions.contains({ origins: [pattern] })) return true;
    return await chrome.permissions.request({ origins: [pattern] });
  } catch {
    return false;
  }
}

async function openStorePageInBackground(session, route, label, windowId) {
  const action = resolveStoreAction(session, route, label);
  if (!action) return { ok: false, error: "invalid_route" };
  const origin = new URL(action.url).origin;
  if (!(await ensureStoreOriginPermission(origin))) {
    return { ok: false, error: "permission_denied" };
  }
  let tabs = await chrome.tabs.query({ url: `${origin}/*` });
  if (typeof windowId === "number") {
    const sameWindow = tabs.filter((tab) => tab.windowId === windowId);
    if (sameWindow.length) tabs = sameWindow;
  }
  const target = tabs.find((tab) => tab.url === action.url) || tabs[0];
  let tabId;
  if (target && typeof target.id === "number") {
    const updated = await chrome.tabs.update(target.id, { url: action.url, active: true });
    tabId = updated.id;
  } else {
    const created = await chrome.tabs.create({ url: action.url, active: true });
    tabId = created.id;
  }
  if (typeof tabId === "number") {
    try {
      const tab = await chrome.tabs.get(tabId);
      if (typeof tab.windowId === "number") {
        await chrome.windows.update(tab.windowId, { focused: true });
      }
    } catch {
      // Best-effort focus.
    }
  }
  return { ok: true, url: action.url };
}

async function setActionBadge(text) {
  try {
    await chrome.action.setBadgeText({ text });
    if (text) await chrome.action.setBadgeBackgroundColor({ color: "#236A55" });
  } catch {
    // Badge support can vary slightly between Chromium builds.
  }
}

async function ensureReadinessWatcher() {
  try {
    const session = await getSession();
    if (!session || session.user?.workspaceMode !== "AI_ONLY") {
      await chrome.alarms.clear(READINESS_ALARM);
      await setActionBadge("");
      return;
    }
    const existing = await chrome.alarms.get(READINESS_ALARM);
    if (!existing) {
      await chrome.alarms.create(READINESS_ALARM, { delayInMinutes: 1, periodInMinutes: 1 });
    }
    void checkReadinessMilestones();
  } catch {
    // Notifications are an enhancement and must never block the assistant UI.
  }
}

/**
 * When there is no extension session, adopt the signed-in tenant website into
 * one so a panel opened on (or after) registration immediately shows chat
 * instead of the sign-in view. A valid existing session is never replaced.
 */
async function pullWebSessionInBackground() {
  try {
    const existing = await getSession();
    if (existing) return null;
    const prefs = await loadPrefs().catch(() => ({}));
    const adopted = await adoptFromWebsite({ lastStore: prefs?.lastStore }).catch(() => null);
    if (!adopted) return null;
    const stored = await getSession().catch(() => null);
    if (stored) return stored;
    await saveSession(adopted);
    await ensureReadinessWatcher();
    return adopted;
  } catch {
    return null;
  }
}

chrome.tabs.onUpdated.addListener((tabId, changeInfo, tab) => {
  if (changeInfo.status !== "complete") return;
  if (!storeFromWebUrl(tab?.url || tab?.pendingUrl)) return;
  void pullWebSessionInBackground();
});

async function checkReadinessMilestones() {
  try {
    let session = await getSession();
    if (!session || session.user?.workspaceMode !== "AI_ONLY") {
      await chrome.alarms.clear(READINESS_ALARM);
      await setActionBadge("");
      return;
    }
    if (sessionNeedsRefresh(session)) {
      try {
        // Coordinated with the side panel: adopts tokens it already rotated and
        // drops a session only after an auth error proves it is dead.
        session = await sessionRefresher.refresh(session);
      } catch (error) {
        if (error?.kind === "auth") {
          await chrome.alarms.clear(READINESS_ALARM);
          await setActionBadge("");
        }
        return;
      }
    }
    const readiness = await fetchStoreReadiness(session);
    const key = milestoneStateKey(session.store);
    const stored = await chrome.storage.local.get(key);
    const previous = stored[key];
    const deepSeen = previous?.deepSeen === true || (Array.isArray(previous?.notified) && previous.notified.includes("deep"));
    const badge = badgeForReadiness(readiness, { deepSeen });
    if (badge) {
      // A panel-open check may have acknowledged this milestone while the
      // readiness request was in flight. Re-read before lighting the dot.
      const latestStored = await chrome.storage.local.get(key);
      const latest = latestStored[key] || previous || {};
      if (latest.deepSeen !== true) {
        if (latest.dotShown !== true) {
          // Opening before the dot appears must not silently consume it.
          await chrome.storage.local.set({ [key]: { ...latest, dotShown: true } });
        }
        await setActionBadge("•");
      } else {
        await setActionBadge("");
      }
    } else {
      await setActionBadge("");
    }

    // Completion stays quiet by default: the badge above is the only passive
    // hint. A system notification is sent once only for an explicitly saved
    // "remind me" question, and it never sends that question.
    const savedKey = reminderKey(session.store);
    const saved = await chrome.storage.local.get(savedKey);
    const advanced = advanceReminder(saved[savedKey], readiness);
    if (advanced.notify && advanced.reminder) {
      await chrome.storage.local.set({ [savedKey]: advanced.reminder });
    }
    if (advanced.notify) {
      const prefs = await loadPrefs();
      const language = resolveLanguage(prefs.language || "", globalThis.navigator?.language || "");
      try {
        await chrome.notifications.create(`orithos:first-look:${session.store}`, {
          type: "basic",
          iconUrl: chrome.runtime.getURL("icons/icon128.png"),
          title: translate(language, "remindReadyTitle"),
          message: translate(language, "remindReadyMessage"),
          contextMessage: "Orithos Assistant",
          priority: 2,
        });
      } catch {
        // A browser-level notification block should not stop the passive badge or sync.
      }
    }
    if (ninetyDayHistoryReady(readiness) || readiness.state === "expired"
        || readiness.state === "no_source" || readiness.sync?.stage === "limited") {
      await chrome.alarms.clear(READINESS_ALARM);
    }
  } catch {
    // Network/auth interruptions are retried by the next alarm.
  }
}

async function openMilestoneNotification(notificationId) {
  const match = /^orithos:first-look:([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)$/.exec(String(notificationId || ""));
  if (!match) return;
  const [, store] = match;
  const origin = `https://${store}.orithos.com.au`;
  try {
    // Prefer the panel that holds the saved question. Some Chromium builds
    // refuse sidePanel.open outside a direct click; opening the store is a
    // safe fallback, and the saved question stays in extension storage.
    const [tab] = await chrome.tabs.query({ active: true, lastFocusedWindow: true });
    if (tab?.windowId != null) {
      try {
        await chrome.sidePanel.open({ windowId: tab.windowId });
        return;
      } catch { /* fall through to the store page */ }
    }
    await chrome.tabs.create({ url: `${origin}/ai#first-report` });
  } finally {
    try { await chrome.notifications.clear(notificationId); } catch { /* ignore */ }
  }
}

async function ensureSidePanelBehavior() {
  try {
    await chrome.sidePanel.setPanelBehavior({ openPanelOnActionClick: true });
  } catch {
    // Older Chromium builds may not expose setPanelBehavior; the action still opens the panel
    // through the manifest default where supported.
  }
}

function voicePermissionPageUrl() {
  return chrome.runtime.getURL(VOICE_PERMISSION_PAGE);
}

function isVoicePermissionUrl(url) {
  return String(url || "").startsWith(voicePermissionPageUrl());
}

/**
 * Chrome only shows the microphone prompt on a regular extension tab. Reuse an
 * existing permission tab so repeated clicks don't stack settings pages.
 */
async function openVoicePermissionTab(lang, mode = "microphone") {
  const permissionUrl = voicePermissionPageUrl();
  const tabMode = mode === "browser" ? "browser" : "microphone";
  const tabs = await chrome.tabs.query({});
  const existing = tabs.find((tab) => {
    const url = tab.url || tab.pendingUrl || "";
    if (!isVoicePermissionUrl(url)) return false;
    try {
      const tabHasBrowserMode = new URL(url).searchParams.get("mode") === "browser";
      return tabHasBrowserMode === (tabMode === "browser");
    } catch {
      return false;
    }
  });
  if (existing?.id != null) {
    await chrome.tabs.update(existing.id, { active: true });
    if (existing.windowId != null) {
      try { await chrome.windows.update(existing.windowId, { focused: true }); } catch { /* window may be closing */ }
    }
    return existing.id;
  }
  const query = `lang=${lang === "zh" ? "zh" : "en"}${tabMode === "browser" ? "&mode=browser" : ""}`;
  const created = await chrome.tabs.create({
    url: `${permissionUrl}?${query}`,
  });
  return created.id;
}

async function closeVoicePermissionTab(tabId) {
  if (typeof tabId !== "number") return false;
  const tab = await chrome.tabs.get(tabId);
  if (!isVoicePermissionUrl(tab.url || tab.pendingUrl)) return false;
  await chrome.tabs.remove(tabId);
  return true;
}

async function unregisterLauncher() {
  try {
    await chrome.scripting.unregisterContentScripts({ ids: [SITE_SCRIPT_ID] });
  } catch {
    // Registration is expected to be absent on first run and after permission removal.
  }
}

/**
 * Reconciles the user's enabled-site list with Chrome's granted permissions and
 * (re)registers the single optional launcher content script.
 */
async function syncSiteScripts() {
  const stored = await chrome.storage.local.get(ENABLED_SITES_KEY);
  const configured = cleanEnabledSites(stored[ENABLED_SITES_KEY]);
  const allowed = [];

  for (const pattern of configured) {
    let granted = false;
    try {
      granted = await chrome.permissions.contains({ origins: [pattern] });
    } catch {
      granted = false;
    }
    if (granted) allowed.push(pattern);
  }

  if (allowed.length !== configured.length) {
    await chrome.storage.local.set({ [ENABLED_SITES_KEY]: allowed });
  }

  await unregisterLauncher();
  if (allowed.length) {
    await chrome.scripting.registerContentScripts([{
      id: SITE_SCRIPT_ID,
      matches: allowed,
      js: [CONTENT_SCRIPT_FILE],
      runAt: "document_idle",
      allFrames: false,
      persistAcrossSessions: true,
    }]);
  }
  return allowed;
}

async function enableAutoOpenOnAction() {
  await ensureSidePanelBehavior();
}

ensureSidePanelBehavior();

chrome.runtime.onInstalled.addListener(() => {
  void (async () => {
    await enableAutoOpenOnAction();
    await ensureReadinessWatcher();
    const stored = await chrome.storage.local.get(ENABLED_SITES_KEY);
    if (!Array.isArray(stored[ENABLED_SITES_KEY])) {
      await chrome.storage.local.set({ [ENABLED_SITES_KEY]: [] });
    }
    try {
      await syncSiteScripts();
    } catch {
      // A broken optional script registration must never prevent the side panel opening.
    }
    void pullWebSessionInBackground();
  })();
});

chrome.runtime.onStartup.addListener(() => {
  void enableAutoOpenOnAction();
  void syncSiteScripts().catch(() => {});
  void ensureReadinessWatcher();
  void pullWebSessionInBackground();
});

chrome.alarms.onAlarm.addListener((alarm) => {
  if (alarm.name === READINESS_ALARM) void checkReadinessMilestones();
});

chrome.notifications.onClicked.addListener((notificationId) => {
  void openMilestoneNotification(notificationId);
});

chrome.permissions.onAdded.addListener(() => {
  void syncSiteScripts().catch(() => {});
});

chrome.permissions.onRemoved.addListener(() => {
  void syncSiteScripts().catch(() => {});
});

chrome.runtime.onMessage.addListener((message, sender, sendResponse) => {
  if (sender.id !== chrome.runtime.id || !message || typeof message !== "object") return false;

  if (message.type === "ORITHOS_OPEN_STORE") {
    void (async () => {
      const session = message.session && typeof message.session === "object"
        ? message.session
        : await getSession();
      if (!session?.store) {
        sendResponse({ ok: false, error: "no_session" });
        return;
      }
      try {
        const result = await openStorePageInBackground(
          session,
          typeof message.route === "string" ? message.route : "",
          typeof message.label === "string" ? message.label : "",
          typeof message.windowId === "number" ? message.windowId : undefined,
        );
        sendResponse(result);
      } catch {
        sendResponse({ ok: false, error: "open_failed" });
      }
    })();
    return true;
  }

  if (message.type === "ORITHOS_OPEN_PANEL") {
    const tabId = sender.tab?.id;
    if (typeof tabId !== "number") {
      sendResponse({ ok: false, error: "no_tab" });
      return false;
    }
    chrome.sidePanel.open({ tabId }).then(
      () => sendResponse({ ok: true }),
      () => sendResponse({ ok: false, error: "open_failed" }),
    );
    return true;
  }

  if (message.type === "ORITHOS_SYNC_SITE_SCRIPTS") {
    syncSiteScripts().then(
      (sites) => sendResponse({ ok: true, sites }),
      () => sendResponse({ ok: false, sites: [] }),
    );
    return true;
  }

  if (message.type === "ORITHOS_GET_ENABLED_SITES") {
    chrome.storage.local.get(ENABLED_SITES_KEY).then(
      (stored) => sendResponse({ ok: true, sites: cleanEnabledSites(stored[ENABLED_SITES_KEY]) }),
      () => sendResponse({ ok: false, sites: [] }),
    );
    return true;
  }

  if (message.type === "ORITHOS_VOICE_OPEN_PERMISSION") {
    openVoicePermissionTab(message.lang, message.mode).then(
      (tabId) => sendResponse({ ok: true, tabId }),
      () => sendResponse({ ok: false, error: "permission_tab_failed" }),
    );
    return true;
  }

  if (message.type === "ORITHOS_VOICE_CLOSE_PERMISSION") {
    closeVoicePermissionTab(message.tabId).then(
      (closed) => sendResponse({ ok: true, closed }),
      () => sendResponse({ ok: false, error: "permission_tab_failed" }),
    );
    return true;
  }

  if (message.type === "ORITHOS_OPEN_MICROPHONE_SETTINGS") {
    chrome.tabs.create({ url: MICROPHONE_SETTINGS_URL }).then(
      (tab) => sendResponse({ ok: true, tabId: tab.id }),
      () => sendResponse({ ok: false, error: "settings_tab_failed" }),
    );
    return true;
  }

  if (message.type === "ORITHOS_VOICE_PERMISSION_RESULT") {
    if (!isVoicePermissionUrl(sender.url || sender.tab?.url) || typeof sender.tab?.id !== "number") {
      sendResponse({ ok: false, error: "not_permission_page" });
      return false;
    }
    const reason = typeof message.reason === "string" ? message.reason.slice(0, 32) : "";
    const transcript = typeof message.transcript === "string" ? message.transcript.slice(0, 4000) : "";
    chrome.runtime.sendMessage({
      type: "ORITHOS_VOICE_PERMISSION_CHANGED",
      tabId: sender.tab.id,
      granted: message.granted === true,
      reason,
      transcript,
    }).catch(() => {}).then(() => sendResponse({ ok: true }));
    return true;
  }

  if (message.type === "ORITHOS_SESSION_UPDATED") {
    void ensureReadinessWatcher();
    sendResponse({ ok: true });
    return false;
  }

  if (message.type === "ORITHOS_PANEL_OPENED") {
    void (async () => {
      const session = await getSession();
      if (!session?.store) return;
      const key = milestoneStateKey(session.store);
      const stored = await chrome.storage.local.get(key);
      const previous = stored[key] || {};
      let ready = false;
      try {
        ready = ninetyDayHistoryReady(await fetchStoreReadiness(session));
      } catch {
        // Keep the existing dot until the next successful check.
        ready = false;
      }
      if (previous.dotShown === true || ready) {
        await chrome.storage.local.set({ [key]: { ...previous, deepSeen: true, dotShown: false } });
        await setActionBadge("");
      }
    })().catch(() => {});
    sendResponse({ ok: true });
    return true;
  }

  return false;
});

function isAllowedOrithosOrigin(sender) {
  let origin = sender?.origin;
  if (!origin && sender?.url) {
    try {
      origin = new URL(sender.url).origin;
    } catch {
      return false;
    }
  }
  if (!origin) return false;
  try {
    const parsed = new URL(origin);
    if (parsed.protocol !== "https:") return false;
    return parsed.hostname === "orithos.com.au" || parsed.hostname.endsWith(".orithos.com.au");
  } catch {
    return false;
  }
}

/**
 * The hosted Orithos onboarding page delivers a freshly-created store session
 * to the extension. This is the only external message we accept. The state
 * nonce was created by this extension before the tab opened, is browser-session
 * bound, expires quickly, and the page origin is restricted by both the manifest
 * and this runtime check.
 */
chrome.runtime.onMessageExternal.addListener((message, sender, sendResponse) => {
  if (!message || message.type !== "ORITHOS_ONBOARDING_READY") return false;

  void (async () => {
    try {
      if (!isAllowedOrithosOrigin(sender)) {
        sendResponse({ ok: false, error: "origin_not_allowed" });
        return;
      }
      const state = typeof message.state === "string" ? message.state : "";
      const onboarding = await loadOnboarding();
      const created = Number(onboarding?.createdAt || 0);
      if (!state || !onboarding || onboarding.state !== state || !created || Date.now() - created > 30 * 60_000) {
        sendResponse({ ok: false, error: "onboarding_state_invalid" });
        return;
      }
      const session = sessionFromHandoff(message.session);
      await saveSession(session);
      await clearOnboarding();
      sendResponse({ ok: true, store: session.store });
    } catch {
      sendResponse({ ok: false, error: "onboarding_failed" });
    }
  })();
  return true;
});
