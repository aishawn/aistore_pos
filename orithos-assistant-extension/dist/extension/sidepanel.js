import {
  MAX_QUESTION_LENGTH,
  OrithosApiError,
  askAssistant,
  cancelCommand,
  confirmCommand,
  fetchAiClientConfig,
  isSessionExpiredError,
  login,
  logoutSession,
  parseCommand,
  sessionNeedsRefresh,
  transcribeAudio,
} from "./lib/api.js";
import { createSessionRefresher, reconcileSessionChange } from "./lib/session-sync.js";
import { adoptFromWebsite } from "./lib/web-session.js";
import {
  StoreAddressError,
  normalizeStoreAddress,
  storeAssistantUrl,
  storeLabelFromInput,
  storeOrigin,
} from "./lib/store.js";
import { isPasswordSpaceKey, stripPasswordWhitespace } from "./lib/password-input.js";
import {
  ENABLED_SITES_KEY,
  canOfferOverlayOnUrl,
  cleanEnabledSites,
  hostFromPattern,
  isOrithosOwnedHost,
  permissionPatternForUrl,
} from "./lib/sites.js";
import {
  clearChat,
  clearSession,
  chatKey,
  getSession,
  loadChat,
  loadPrefs,
  saveOnboarding,
  loadOnboarding,
  clearOnboarding,
  SESSION_KEY,
  saveChat,
  savePrefs,
  saveSession,
} from "./lib/storage.js";
import { resolveStoreAction } from "./lib/actions.js";
import { fetchStoreReadiness, nativeReadiness, readinessViewState } from "./lib/readiness.js";
import {
  QUICK_PROMPTS,
  normalizeAnswerPreference,
  resolveAnswerLanguage,
  resolveLanguage,
  translate,
} from "./lib/i18n.js";
import { snapshotTimingView, syncStagesFromApi } from "./lib/sync-stages.js";
import {
  cardItemLines,
  columnLabel,
  formatAsOf,
  formatCell,
  greetingName,
  initialFor,
  storageSafeResponse,
} from "./lib/format.js";
import { renderMarkdown } from "./lib/markdown.js";
import { buildAnswerBriefs, uncoveredAnswerCards } from "./lib/answer-brief.js";
import { normalizeAssistantAnswerText } from "./lib/answer-display.js";
import {
  COMMAND_RENDER_LIMIT,
  commandCanCancel,
  commandConfirmationText,
  commandErrorText,
  commandExcludedReason,
  commandIsReplenishment,
  commandRequiresConfirmation,
  compactCommandResponse,
  effectiveCommandStatus,
  formatCommandValue,
  isCommandConfirmation,
  looksLikeAssistantWriteCommand,
  operationsPreviewIntent,
} from "./lib/answer-command.js";
import {
  VOICE_VAD_SILENCE_MS,
  canUseMediaRecorder,
  canUseWebSpeech,
  getBrowserVoiceLang,
  getMicrophonePermission,
  mergeVoiceTranscript,
  recognizeWithWebSpeech,
  resolveVoiceInputMode,
  startMediaRecording,
  voiceErrorKey,
} from "./lib/voice.js";
import { withChatLock } from "./lib/chat-lock.js";
import { newReminder, normalizeReminder, reminderKey } from "./lib/reminders.js";
import { ninetyDayHistoryReady } from "./lib/milestones.js";
import {
  newTurnId,
  retryRequestForMessage,
  sanitizePendingTurn,
  sanitizeTurnRequest,
} from "./lib/turns.js";

const MAX_VISIBLE_TABLE_ROWS = 40;
const MAX_THREAD_MESSAGES = 40;

class SessionEndedError extends Error {
  constructor() {
    super("Session ended");
    this.name = "SessionEndedError";
  }
}

const state = {
  lang: "en",
  prefs: { lastStore: "", language: "", answerLanguage: "auto", responseLength: "standard", safetyNotesSeen: false },
  session: null,
  messages: [],
  threadId: null,
  pending: null,
  busy: false,
  abortController: null,
  requestStartedAt: 0,
  activeTab: null,
  activeSite: null,
  enabledSites: [],
  siteBusy: false,
  signingIn: false,
  onboardingWaiting: false,
  onboardingUrl: "",
  onboardingTabId: null,
  readiness: null,
  readinessLoading: false,
  readinessError: false,
  readinessRequest: 0,
  readinessTimer: null,
  firstLookReminder: null,
  returnPos: null,
  posPromptHidden: false,
  hasHadAnswer: false,
  view: "signin",
  thinkingTimer: null,
  toastTimer: null,
  dialogToastTimer: null,
  voiceCloudAvailable: null,
  voicePhase: "idle",
  voiceErrorKey: "",
  voiceSession: 0,
  voiceStop: null,
  voiceAbortController: null,
  voicePermissionPending: false,
  voicePermissionAbort: null,
};

const $ = (selector, root = document) => root.querySelector(selector);
const $$ = (selector, root = document) => [...root.querySelectorAll(selector)];

const els = {
  signinView: $("#signin-view"),
  chatView: $("#chat-view"),
  signinForm: $("#signin-form"),
  signinFormError: $("#signin-form-error"),
  storeInput: $("#store-input"),
  storeError: $("#store-error"),
  usernameInput: $("#username-input"),
  usernameError: $("#username-error"),
  passwordInput: $("#password-input"),
  passwordError: $("#password-error"),
  passwordToggle: $("#password-toggle"),
  passwordToggleIcon: $("#password-toggle-icon"),
  signinSubmit: $("#signin-submit"),
  signinSubmitLabel: $("#signin-submit-label"),
  signinSpinner: $("#signin-spinner"),
  createWorkspace: $("#create-workspace"),
  signinStartNote: $(".signin-start-note"),
  onboardingWaiting: $("#onboarding-waiting"),
  reopenOnboarding: $("#reopen-onboarding"),
  cancelOnboarding: $("#cancel-onboarding"),
  existingStoreToggle: $("#existing-store-toggle"),
  newChat: $("#new-chat"),
  openSettings: $("#open-settings"),
  accountInitial: $("#account-initial"),
  storeLabel: $("#store-label"),
  chatScroll: $("#chat-scroll"),
  returnBanner: $("#return-banner"),
  returnBannerText: $("#return-banner-text"),
  returnToPos: $("#return-to-pos"),
  emptyState: $("#empty-state"),
  readinessCard: $("#readiness-card"),
  greetingLine: $("#greeting-line"),
  quickGrid: $("#quick-grid"),
  messageList: $("#message-list"),
  posPrompt: $("#pos-prompt"),
  posPromptEnable: $("#pos-prompt-enable"),
  posPromptDismiss: $("#pos-prompt-dismiss"),
  composerForm: $("#composer-form"),
  composerInput: $("#composer-input"),
  composerVoice: $("#composer-voice"),
  composerVoiceIcon: $("#composer-voice-icon"),
  composerSend: $("#composer-send"),
  composerSendIcon: $("#composer-send-icon"),
  composerFoot: $("#composer-foot"),
  dismissSafetyNotes: $("#dismiss-safety-notes"),
  showSafetyNotes: $("#show-safety-notes"),
  voiceStatus: $("#voice-status"),
  voiceStatusText: $("#voice-status-text"),
  voiceRetry: $("#voice-retry"),
  voiceCancel: $("#voice-cancel"),
  settingsDialog: $("#settings-dialog"),
  closeSettings: $("#close-settings"),
  settingsAvatar: $("#settings-avatar"),
  settingsName: $("#settings-name"),
  settingsHandle: $("#settings-handle"),
  signOut: $("#sign-out"),
  answerLength: $("#answer-length"),
  currentSiteHost: $("#current-site-host"),
  toggleSite: $("#toggle-site"),
  toggleSiteLabel: $("#toggle-site-label"),
  currentSiteNote: $("#current-site-note"),
  enabledSitesEmpty: $("#enabled-sites-empty"),
  enabledSitesList: $("#enabled-sites-list"),
  openFullAssistant: $("#open-full-assistant"),
  openConnections: $("#open-connections"),
  dialogToast: $("#dialog-toast"),
  toast: $("#toast"),
  srAnnouncer: $("#sr-announcer"),
};

function t(key, vars) {
  return translate(state.lang, key, vars);
}

function uid(prefix) {
  return `${prefix}-${crypto.randomUUID()}`;
}

function prefersReducedMotion() {
  return window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ?? false;
}

function capitalize(value) {
  return value.charAt(0).toUpperCase() + value.slice(1);
}

/* ---------- Language and static copy ---------- */

function applyI18n() {
  document.documentElement.lang = state.lang === "zh" ? "zh-CN" : "en";
  document.title = t("assistantName");
  $$("[data-i18n]").forEach((element) => {
    element.textContent = t(element.dataset.i18n);
  });
  for (const [dataAttribute, targetAttribute] of [
    ["data-i18n-placeholder", "placeholder"],
    ["data-i18n-title", "title"],
    ["data-i18n-aria-label", "aria-label"],
  ]) {
    $$(`[${dataAttribute}]`).forEach((element) => {
      element.setAttribute(targetAttribute, t(element.getAttribute(dataAttribute)));
    });
  }
  if (els.answerLength) els.answerLength.value = state.prefs.responseLength || "standard";
  updatePasswordToggleLabel();
  updateVoiceUI();
  renderSafetyNotes();
}

// The read-only + check-the-figures note is an introduction, not permanent chrome:
// it stays until the first question is sent (or the user dismisses it) and can
// be brought back from Assistant settings.
function renderSafetyNotes() {
  if (!els.composerFoot) return;
  els.composerFoot.hidden = Boolean(state.prefs.safetyNotesSeen);
}

function markSafetyNotesSeen() {
  if (state.prefs.safetyNotesSeen) return;
  state.prefs.safetyNotesSeen = true;
  void savePrefs(state.prefs).catch(() => {});
  renderSafetyNotes();
}

function updatePasswordToggleLabel() {
  const showing = els.passwordInput.type === "text";
  const label = t(showing ? "hidePassword" : "showPassword");
  els.passwordToggle.setAttribute("aria-label", label);
  els.passwordToggle.title = label;
}

function togglePasswordVisibility() {
  const showing = els.passwordInput.type === "text";
  els.passwordInput.type = showing ? "password" : "text";
  els.passwordToggleIcon.setAttribute("href", showing ? "#icon-eye" : "#icon-eye-off");
  updatePasswordToggleLabel();
  els.passwordInput.focus({ preventScroll: true });
}

async function setLanguage(language) {
  if (language !== "en" && language !== "zh") return;
  if (state.lang === language) return;
  state.lang = language;
  state.prefs.language = language;
  await savePrefs(state.prefs).catch(() => {});
  const scrollTop = els.chatScroll.scrollTop;
  applyI18n();
  renderQuickCards();
  if (els.settingsDialog.open) renderSettings();
  updateHeader();
  renderReturnBanner();
  renderPosPrompt();
  updateBusyUI();
  if (state.session) {
    renderMessages();
    els.chatScroll.scrollTop = scrollTop;
  }
}

async function setAnswerLanguage(language) {
  const next = normalizeAnswerPreference(language);
  if (state.prefs.answerLanguage === next) return;
  state.prefs.answerLanguage = next;
  await savePrefs(state.prefs).catch(() => {});
  renderSettings();
}

/* ---------- Views ---------- */

function showView(view) {
  state.view = view;
  els.signinView.hidden = view !== "signin";
  els.chatView.hidden = view !== "chat";
  document.body.dataset.view = view;
  document.body.classList.remove("booting");
  renderReturnBanner();
  renderPosPrompt();
}

function updateHeader() {
  if (!state.session) return;
  const user = state.session.user || {};
  const displayName = user.name || user.username || "";
  els.accountInitial.textContent = initialFor(displayName, "O");
  els.accountInitial.setAttribute("aria-hidden", "true");
  els.storeLabel.textContent = state.session.store;
  els.greetingLine.textContent = displayName
    ? t("greetingHello", { name: greetingName(displayName) })
    : t("greetingNoName");
}

/* ---------- Store readiness ---------- */

function quickPromptAllowed(id) {
  if (state.session?.user?.workspaceMode !== "AI_ONLY") return true;
  // Preview is now a report-first moment. The owner may still type a question,
  // but every such turn returns the honest wait from the server. No starter
  // prompt is advertised as answerable until the 90-day stage is ready — a
  // started trial alone does not mean the full-history data has arrived.
  const view = readinessViewState(state.readiness, {
    error: state.readinessError,
    loading: state.readinessLoading,
  });
  if (view !== "ready") return false;
  const caps = state.readiness?.capabilities;
  if (!caps || !state.readiness?.canUseAi) return false;
  if (id === "inventory") return Boolean(caps.stock);
  if (id === "sales" || id === "growth") return Boolean(caps.sales);
  // Reorder advice is a deep capability. It stays hidden until the full
  // comparison window is ready, even while basic questions are usable.
  if (id === "purchase") return Boolean(caps.restock);
  return true;
}

function isWaitingReply(message) {
  return message?.role === "assistant" && message?.response?.intent === "first_look_wait";
}

function hasRealAssistantAnswer(messages) {
  return messages.some((message) => message?.role === "assistant" && !isWaitingReply(message));
}

function readinessCheckRow(labelKey, done, pendingLabelKey) {
  const li = document.createElement("li");
  li.className = `readiness-check${done ? " is-done" : ""}`;
  const icon = document.createElement("span");
  icon.className = "readiness-check-icon";
  icon.setAttribute("aria-hidden", "true");
  if (done) {
    icon.innerHTML = '<svg class="icon"><use href="#icon-check"></use></svg>';
  } else {
    const dot = document.createElement("span");
    dot.className = "readiness-empty-dot";
    icon.append(dot);
  }
  const text = document.createElement("span");
  text.textContent = t(done ? labelKey : (pendingLabelKey || labelKey));
  li.append(icon, text);
  return li;
}

function readinessActionButton(label, { primary = false, busy = false, onClick }) {
  const button = document.createElement("button");
  button.type = "button";
  button.className = primary ? "primary-button" : "secondary-button";
  button.textContent = busy ? t("readinessRefreshBusy") : label;
  button.disabled = busy;
  button.addEventListener("click", onClick);
  return button;
}

function snapshotNumber(value) {
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

function snapshotMoney(value) {
  const parsed = snapshotNumber(value);
  if (parsed === null) return "—";
  return new Intl.NumberFormat(state.lang === "zh" ? "zh-CN" : "en-AU", {
    style: "currency", currency: "AUD",
  }).format(parsed);
}

function snapshotDay(value) {
  if (!value) return "";
  const parsed = new Date(`${value}T00:00:00Z`);
  if (Number.isNaN(parsed.getTime())) return String(value);
  return parsed.toLocaleDateString(state.lang === "zh" ? "zh-CN" : "en-AU", {
    day: "numeric", month: "short", year: "numeric", timeZone: "UTC",
  });
}

function firstLookWaitText(wait) {
  const min = snapshotNumber(wait?.minutesMin);
  const max = snapshotNumber(wait?.minutesMax);
  if (min === null || max === null || min < 1 || max < min) return t("readinessWaitUnknown");
  if (min === max) return t("readinessWaitExact", { minutes: min });
  return t("readinessWaitRange", { min, max });
}

function appendReadinessSnapshot(card, firstLook) {
  const report = firstLook?.available && firstLook.report;
  if (!report) return;
  const block = document.createElement("div");
  block.className = "readiness-snapshot";

  const date = document.createElement("p");
  date.className = "readiness-snapshot-date";
  date.textContent = t("readinessSnapshotDate", { date: snapshotDay(report.businessDate) });
  block.append(date);

  const metrics = document.createElement("dl");
  metrics.className = "readiness-snapshot-metrics";
  for (const [labelKey, value] of [
    ["readinessSnapshotTakings", snapshotMoney(report.revenue)],
    ["readinessSnapshotTransactions", report.transactions ?? "—"],
    ["readinessSnapshotAverage", snapshotMoney(report.averageSale)],
  ]) {
    const item = document.createElement("div");
    item.className = "readiness-snapshot-metric";
    const label = document.createElement("dt");
    label.textContent = t(labelKey);
    const amount = document.createElement("dd");
    amount.textContent = String(value);
    item.append(label, amount);
    metrics.append(item);
  }
  block.append(metrics);

  const top = Array.isArray(report.topProducts)
    ? report.topProducts.find((item) => item && item.name)
    : null;
  if (top?.name) {
    const seller = document.createElement("p");
    seller.className = "readiness-snapshot-seller";
    seller.textContent = t("readinessSnapshotTopSeller", { name: String(top.name) });
    block.append(seller);
  }

  if (firstLook.wait) {
    const wait = document.createElement("p");
    wait.className = "readiness-wait";
    wait.setAttribute("role", "status");
    wait.textContent = firstLookWaitText(firstLook.wait);
    block.append(wait);
    const hint = document.createElement("p");
    hint.className = "readiness-snapshot-hint";
    hint.textContent = t("readinessSnapshotHint");
    block.append(hint);
  }
  card.append(block);
}

function readinessClockTime(value) {
  const milliseconds = typeof value === "string" ? Date.parse(value) : NaN;
  if (!Number.isFinite(milliseconds)) return "";
  try {
    return new Intl.DateTimeFormat(state.lang === "zh" ? "zh-CN" : "en-AU", {
      hour: "numeric",
      minute: "2-digit",
      timeZoneName: "short",
    }).format(milliseconds);
  } catch {
    return "";
  }
}

function appendSnapshotTiming(card) {
  const stages = syncStagesFromApi(state.readiness?.sync);
  const snapshot = stages.find((stage) => stage.key === "snapshot");
  const timing = snapshotTimingView(snapshot);
  if (!timing) return;

  const box = document.createElement("div");
  box.className = "readiness-timing";
  box.setAttribute("role", "status");
  const estimate = document.createElement("p");
  estimate.className = "readiness-timing-estimate";
  estimate.textContent = t(timing.estimateKey, timing.vars);
  box.append(estimate);

  const meta = document.createElement("p");
  meta.className = "readiness-timing-meta";
  const parts = [t("snapshotWaitTypical")];
  if (timing.elapsedKey) parts.push(t(timing.elapsedKey, timing.elapsedVars));
  meta.textContent = parts.join(" · ");
  box.append(meta);

  const earliest = readinessClockTime(timing.earliestReadyAt);
  const latest = readinessClockTime(timing.latestReadyAt);
  const hasCountdown = Boolean(timing.vars.minutes || timing.vars.min);
  if (hasCountdown && earliest && latest) {
    const windowLine = document.createElement("p");
    windowLine.className = "readiness-timing-window";
    windowLine.textContent = t("snapshotWaitBetween", { earliest, latest });
    box.append(windowLine);
  } else if (hasCountdown && latest) {
    const windowLine = document.createElement("p");
    windowLine.className = "readiness-timing-window";
    windowLine.textContent = t("snapshotWaitBy", { latest });
    box.append(windowLine);
  }
  card.append(box);
}

function renderReadiness() {
  if (!els.readinessCard) return;
  const session = state.session;
  const isAiOnly = Boolean(session && session.user?.workspaceMode === "AI_ONLY");
  const hasMessages = state.messages.length > 0 || state.busy;
  if (!isAiOnly || !session || hasMessages) {
    els.readinessCard.hidden = true;
    els.readinessCard.replaceChildren();
    els.emptyState.classList.remove("is-onboarding", "is-no-prompts");
    renderQuickCards();
    return;
  }

  const viewState = readinessViewState(state.readiness, {
    error: state.readinessError,
    loading: state.readinessLoading,
  });
  const showReadinessState = ["no_source", "syncing", "partial", "preparing", "history", "preview", "ready", "expired", "loading", "unavailable"].includes(viewState);
  // Deep-ready is a success state, not onboarding: keep the normal greeting
  // hero visible below the report card.
  els.emptyState.classList.toggle("is-onboarding", showReadinessState && viewState !== "ready");
  if (!showReadinessState) {
    els.readinessCard.hidden = true;
    els.readinessCard.replaceChildren();
    els.emptyState.classList.remove("is-no-prompts");
    renderQuickCards();
    return;
  }

  const caps = state.readiness?.capabilities || {};
  const card = els.readinessCard;
  card.replaceChildren();
  card.hidden = false;

  const eyebrow = document.createElement("p");
  eyebrow.className = "readiness-eyebrow";
  eyebrow.textContent = t("readinessEyebrow");
  card.append(eyebrow);

  const title = document.createElement("h2");
  title.className = "readiness-title";
  const body = document.createElement("p");
  body.className = "readiness-body";
  // Products, stock and one day's sales arrive at different times, but the
  // owner sees one quiet card until the snapshot is actually ready.
  const preparingSnapshot = ["syncing", "partial", "preparing", "loading"].includes(viewState);
  const titleKey = preparingSnapshot
    ? "readinessSyncingTitle"
      : viewState === "preview"
      ? "readinessPreviewTitle"
      : viewState === "history"
        ? "readinessHistoryTitle"
      : viewState === "ready"
        ? "readinessReadyTitle"
        : viewState === "expired"
          ? "readinessExpiredTitle"
          : viewState === "unavailable"
            ? "readinessUnavailableTitle"
            : "readinessNoSourceTitle";
  const bodyKey = preparingSnapshot
    ? "readinessSyncingBody"
    : viewState === "preview"
      ? "readinessPreviewBody"
      : viewState === "history"
        ? "readinessHistoryBody"
      : viewState === "ready"
        ? "readinessReadyBody"
        : viewState === "expired"
          ? "readinessExpiredBody"
          : viewState === "unavailable"
            ? "readinessUnavailableBody"
            : "readinessNoSourceBody";
  eyebrow.textContent = t(preparingSnapshot ? "readinessEyebrowSnapshot" : viewState === "preview" ? "readinessEyebrowPreview" : viewState === "history" ? "readinessEyebrowHistory" : viewState === "ready" ? "readinessEyebrowReady" : "readinessEyebrow");
  title.textContent = t(titleKey);
  body.textContent = t(bodyKey);
  card.append(title, body);
  if (preparingSnapshot) appendSnapshotTiming(card);
  if (viewState === "history") {
    const report = state.readiness?.firstLook?.available && state.readiness.firstLook.report;
    appendReadinessSnapshot(card, state.readiness?.firstLook);
    if (!report) {
      // A trial may start before this render. The stage ETA is still the only
      // source of minutes; never reuse the snapshot's old one-day guess.
      const stage = state.readiness?.sync?.stages?.find((item) => item?.key === "sales90d");
      const note = document.createElement("p");
      note.className = "readiness-wait";
      note.setAttribute("role", "status");
      note.textContent = firstLookWaitText(stage?.eta);
      card.append(note);
    }
  }

  const actions = document.createElement("div");
  actions.className = "readiness-actions";
  if (viewState === "no_source" || viewState === "partial") {
    actions.append(readinessActionButton(t("readinessConnect"), {
      primary: viewState === "no_source",
      onClick: () => { void openStorePage("/connections", t("dataConnections")); },
    }));
  }
  if (viewState === "ready") {
    actions.append(readinessActionButton(t("readinessOpenReport"), {
      primary: true,
      onClick: () => { void openStorePage("/ai#first-report", t("readinessOpenReport")); },
    }));
  }
  if (viewState === "preview" || viewState === "history") {
    actions.append(readinessActionButton(t("readinessOpenSnapshot"), {
      primary: true,
      onClick: () => { void openStorePage("/ai#first-report", t("readinessOpenSnapshot")); },
    }));
  }
  if (viewState === "expired") {
    actions.append(readinessActionButton(t("readinessOpenStore"), {
      primary: true,
      onClick: () => { void openStorePage("/ai", t("readinessOpenStore")); },
    }));
  }
  if (viewState === "unavailable" || viewState === "no_source") {
    actions.append(readinessActionButton(t("readinessRefresh"), {
      primary: viewState === "unavailable",
      busy: state.readinessLoading,
      onClick: () => { void refreshReadiness(); },
    }));
  }
  if (viewState === "unavailable") {
    actions.append(readinessActionButton(t("readinessOpenStore"), {
      onClick: () => { void openStorePage("/connections", t("dataConnections")); },
    }));
  }
  if (actions.childElementCount) card.append(actions);

  if (viewState === "unavailable") {
    const note = document.createElement("p");
    note.className = "readiness-note";
    note.textContent = t("readinessUnavailableBody");
    card.append(note);
  } else {
    if (state.readiness?.sourceName && ["preview", "history", "ready"].includes(viewState)) {
      const source = document.createElement("p");
      source.className = "readiness-data-time";
      source.textContent = t("readinessSource", { name: state.readiness.sourceName });
      card.append(source);
    }
    if (state.readiness?.dataAsOf && ["preview", "history", "ready"].includes(viewState)) {
      const time = document.createElement("p");
      time.className = "readiness-data-time";
      time.textContent = t("readinessLastSync", {
        when: formatAsOf(state.readiness.dataAsOf, null, state.lang),
      });
      card.append(time);
    }
    if (["no_source", "preview", "history", "ready"].includes(viewState)) {
      const note = document.createElement("p");
      note.className = "readiness-note";
      note.textContent = t("readinessConnectionsHint");
      card.append(note);
    }
  }
  renderQuickCards();
  const hasPrompts = Boolean(els.quickGrid.childElementCount);
  els.emptyState.classList.toggle("is-no-prompts", !hasPrompts);
}

async function refreshReadiness({ quiet = false } = {}) {
  if (!state.session) return;
  if (state.session.user?.workspaceMode !== "AI_ONLY") {
    state.readiness = nativeReadiness();
    state.readinessError = false;
    state.readinessLoading = false;
    renderReadiness();
    return;
  }
  const requestId = ++state.readinessRequest;
  const wasHistoryReady = ninetyDayHistoryReady(state.readiness);
  state.readinessLoading = true;
  if (!quiet) renderReadiness();
  try {
    let next;
    try {
      next = await fetchStoreReadiness(state.session);
    } catch (error) {
      if (!isSessionExpiredError(error)) throw error;
      const refreshed = await refreshForRequest();
      next = await fetchStoreReadiness(refreshed);
    }
    if (requestId !== state.readinessRequest) return;
    state.readiness = next;
    if (!wasHistoryReady && ninetyDayHistoryReady(next)) {
      // The panel is already in front of the owner when the 90-day stage
      // completes; acknowledge the passive dot without a later flicker.
      void chrome.runtime.sendMessage({ type: "ORITHOS_PANEL_OPENED" }).catch(() => {});
    }
    state.readinessError = false;
  } catch (error) {
    if (requestId !== state.readinessRequest) return;
    if (error instanceof SessionEndedError) return;
    if (!(error instanceof OrithosApiError) || error.kind !== "aborted") {
      state.readinessError = true;
    }
  } finally {
    if (requestId === state.readinessRequest) {
      state.readinessLoading = false;
      if (state.session) renderReadiness();
    }
  }
}

function startReadinessPolling() {
  stopReadinessPolling();
  state.readinessTimer = window.setInterval(() => {
    const readiness = state.readiness;
    const syncActive = Array.isArray(readiness?.sync?.stages)
      && readiness.sync.stages.some((stage) => ["running", "queued", "retrying"].includes(stage?.state));
    if (
      state.view === "chat"
      && state.session?.user?.workspaceMode === "AI_ONLY"
      && !state.busy
      && readiness?.state !== "expired"
      && readiness?.sync?.stage !== "limited"
      // A ready assistant may still be importing earlier history. Keep the
      // status drawer factual until every remaining stage has settled.
      && (readiness?.state !== "ready" || syncActive)
    ) {
      void refreshReadiness({ quiet: true });
    }
  }, 20_000);
}

function stopReadinessPolling() {
  if (state.readinessTimer) {
    window.clearInterval(state.readinessTimer);
    state.readinessTimer = null;
  }
}

function renderPosPrompt() {
  if (!els.posPrompt) return;
  const site = state.activeSite;
  const hasAnswer = hasRealAssistantAnswer(state.messages);
  const show = Boolean(
    state.view === "chat"
    && state.session
    && state.hasHadAnswer
    && hasAnswer
    && !state.busy
    && !state.posPromptHidden
    && site?.canOffer
    && site.pattern
    && !state.enabledSites.includes(site.pattern)
  );
  els.posPrompt.hidden = !show;
}

/* ---------- Sign in ---------- */

function storeErrorKey(reason) {
  if (reason === "empty") return "errorStoreEmpty";
  if (reason === "reserved") return "errorStoreReserved";
  return "errorStoreInvalid";
}

function setFieldError(field, key) {
  const input = field === "store" ? els.storeInput : field === "username" ? els.usernameInput : els.passwordInput;
  const error = field === "store" ? els.storeError : field === "username" ? els.usernameError : els.passwordError;
  error.textContent = key ? t(key) : "";
  error.hidden = !key;
  if (key) input.setAttribute("aria-invalid", "true");
  else input.removeAttribute("aria-invalid");
}

function clearSigninErrors() {
  setFieldError("store", null);
  setFieldError("username", null);
  setFieldError("password", null);
  els.signinFormError.hidden = true;
  els.signinFormError.textContent = "";
}

function showFormError(key) {
  els.signinFormError.textContent = key ? t(key) : "";
  els.signinFormError.hidden = !key;
}

function setSigningIn(active) {
  state.signingIn = active;
  els.signinSubmit.disabled = active;
  els.signinSubmitLabel.textContent = t(active ? "signingIn" : "signIn");
  els.signinSpinner.hidden = !active;
  els.signinForm.setAttribute("aria-busy", active ? "true" : "false");
}

function resetSigninStartUi() {
  state.onboardingWaiting = false;
  state.onboardingUrl = "";
  state.onboardingTabId = null;
  els.createWorkspace.hidden = false;
  els.signinStartNote.hidden = false;
  els.onboardingWaiting.hidden = true;
  els.existingStoreToggle.hidden = false;
  els.existingStoreToggle.setAttribute("aria-expanded", "false");
  els.signinForm.hidden = true;
}

function setExistingStoreForm(open) {
  if (state.onboardingWaiting) return;
  els.signinForm.hidden = !open;
  els.existingStoreToggle.setAttribute("aria-expanded", String(open));
  if (open) {
    requestAnimationFrame(() => {
      if (els.storeInput.value) els.usernameInput.focus();
      else els.storeInput.focus();
    });
  }
}

function showOnboardingWaiting(active, url = "") {
  state.onboardingWaiting = active;
  if (url) state.onboardingUrl = url;
  els.createWorkspace.hidden = active;
  els.signinStartNote.hidden = active;
  els.onboardingWaiting.hidden = !active;
  els.existingStoreToggle.hidden = active;
  if (active) els.signinForm.hidden = true;
}

async function startCreateWorkspace() {
  if (state.onboardingWaiting) return;
  const nonce = crypto.randomUUID();
  const url = new URL("https://orithos.com.au/assistant/start");
  url.searchParams.set("source", "chrome");
  url.searchParams.set("state", nonce);
  url.searchParams.set("ext", chrome.runtime.id);
  try {
    await saveOnboarding({ state: nonce, createdAt: Date.now(), mode: "create" });
  } catch {
    showToast(t("onboardingOpenFailed"));
    return;
  }
  let tab;
  try {
    tab = await chrome.tabs.create({ url: url.toString() });
  } catch {
    await clearOnboarding().catch(() => {});
    showToast(t("onboardingOpenFailed"));
    return;
  }
  state.onboardingTabId = tab?.id ?? null;
  closeToast();
  clearSigninErrors();
  showOnboardingWaiting(true, url.toString());
}

async function reopenOnboarding() {
  if (!state.onboardingUrl) return;
  try {
    const tab = await chrome.tabs.create({ url: state.onboardingUrl });
    state.onboardingTabId = tab?.id ?? null;
  } catch {
    showToast(t("onboardingOpenFailed"));
  }
}

async function cancelOnboarding() {
  await clearOnboarding().catch(() => {});
  closeToast();
  resetSigninStartUi();
  requestAnimationFrame(() => els.createWorkspace.focus());
}

function signInErrorDetails(error) {
  if (error instanceof StoreAddressError) {
    return { field: "store", key: storeErrorKey(error.reason) };
  }
  if (error instanceof OrithosApiError) {
    if (error.kind === "auth") {
      return {
        form: true,
        key: error.authReason === "invalid_credentials" ? "errorInvalidCredentials" : "errorSessionExpired",
      };
    }
    if (error.kind === "network") return { form: true, key: "errorNetwork" };
    if (error.kind === "timeout") return { form: true, key: "errorTimeout" };
    if (error.kind === "disabled") return { form: true, key: "errorDisabled" };
    if (error.kind === "forbidden") return { form: true, key: "errorForbidden" };
    if (error.kind === "server") return { form: true, key: "errorServer" };
  }
  return { form: true, key: "errorGeneric" };
}

async function handleSignIn(event) {
  event.preventDefault();
  if (state.signingIn) return;
  clearSigninErrors();

  const username = els.usernameInput.value.trim();
  const password = stripPasswordWhitespace(els.passwordInput.value);
  let slug = "";
  try {
    slug = normalizeStoreAddress(els.storeInput.value);
  } catch (error) {
    const reason = error instanceof StoreAddressError ? error.reason : "invalid";
    setFieldError("store", storeErrorKey(reason));
    els.storeInput.focus();
    return;
  }
  if (!username) {
    setFieldError("username", "errorUsernameRequired");
    els.usernameInput.focus();
    return;
  }
  if (!password) {
    setFieldError("password", "errorPasswordRequired");
    els.passwordInput.focus();
    return;
  }

  setSigningIn(true);
  try {
    const session = await login({ store: slug, username, password });
    await completeSignIn(session);
  } catch (error) {
    setSigningIn(false);
    const details = signInErrorDetails(error);
    if (details.field === "store") {
      setFieldError("store", details.key);
      els.storeInput.focus();
    } else {
      showFormError(details.key);
      if (error instanceof OrithosApiError && error.kind === "auth") {
        els.passwordInput.focus();
        els.passwordInput.select();
      }
    }
  }
}

async function completeSignIn(session) {
  await enterChatWithSession(session, { alreadySaved: false });
}

async function enterChatWithSession(session, { alreadySaved = false } = {}) {
  cancelVoice({ quiet: true });
  state.session = session;
  const savedReminder = await chrome.storage.local.get(reminderKey(session.store)).catch(() => ({}));
  state.firstLookReminder = normalizeReminder(savedReminder[reminderKey(session.store)]);
  state.voiceCloudAvailable = null;
  state.voiceErrorKey = "";
  state.prefs.lastStore = session.store;
  if (!alreadySaved) await saveSession(session).catch(() => {});
  await savePrefs(state.prefs).catch(() => {});
  void chrome.runtime.sendMessage({ type: "ORITHOS_SESSION_UPDATED" }).catch(() => {});

  els.passwordInput.value = "";
  els.passwordInput.type = "password";
  els.passwordToggleIcon.setAttribute("href", "#icon-eye");
  setSigningIn(false);
  await clearOnboarding().catch(() => {});
  resetSigninStartUi();

  stopReadinessPolling();
  state.readiness = null;
  state.readinessError = false;
  state.readinessLoading = session.user?.workspaceMode === "AI_ONLY";
  state.returnPos = null;
  state.posPromptHidden = false;

  const saved = await loadChat(session.store).catch(() => ({ messages: [], threadId: null, pending: null }));
  applyStoredChat(saved, session);
  state.busy = false;
  state.abortController = null;
  if (state.firstLookReminder?.question && !els.composerInput.value.trim()) {
    els.composerInput.value = state.firstLookReminder.question;
    autosizeComposer();
  }
  closeDialog();
  updateHeader();
  showView("chat");
  updateVoiceUI();
  updateBusyUI();
  renderMessages();
  renderReturnBanner();
  renderReadiness();
  scrollToBottom("auto");
  els.composerInput.focus({ preventScroll: true });
  void chrome.runtime.sendMessage({ type: "ORITHOS_PANEL_OPENED" }).catch(() => {});
  void refreshReadiness();
  void refreshVoiceConfig();
  startReadinessPolling();
}

function sanitizeStoredMessages(messages) {
  if (!Array.isArray(messages)) return [];
  return messages
    .filter((message) => message && ["user", "assistant", "error"].includes(message.role)
      && typeof message.text === "string")
    .slice(-MAX_THREAD_MESSAGES)
    .map((message) => {
      const next = {
        ...message,
        id: typeof message.id === "string" ? message.id : uid("m"),
        createdAt: Number.isFinite(message.createdAt) ? message.createdAt : Date.now(),
      };
      delete next.commandError;
      if (next.command !== undefined) {
        const command = compactCommandResponse(next.command);
        if (command) next.command = command;
        else delete next.command;
      }
      return next;
    });
}

function applyStoredChat(saved, session) {
  state.messages = sanitizeStoredMessages(saved?.messages);
  state.threadId = saved?.threadId || null;
  state.pending = sanitizePendingTurn(saved?.pending, session);
  state.hasHadAnswer = hasRealAssistantAnswer(state.messages);
}

/* ---------- Session lifecycle ---------- */

const sessionRefresher = createSessionRefresher();
let refreshInFlight = null;
let endSessionInFlight = null;

function stoppedError() {
  return new OrithosApiError("Request stopped", { kind: "aborted" });
}

function waitForRefresh(promise, signal) {
  if (!signal) return promise;
  if (signal.aborted) return Promise.reject(stoppedError());
  return new Promise((resolve, reject) => {
    const onAbort = () => reject(stoppedError());
    signal.addEventListener("abort", onAbort, { once: true });
    promise.then(
      (value) => { signal.removeEventListener("abort", onAbort); resolve(value); },
      (error) => { signal.removeEventListener("abort", onAbort); reject(error); },
    );
  });
}

// One shared in-flight refresh for every caller in the panel (ask, recovery,
// readiness, boot, voice). The network request is not tied to a single caller's
// abort signal: stopping one question must not starve every other waiter.
function refreshSessionOnce() {
  if (!refreshInFlight) {
    refreshInFlight = sessionRefresher.refresh(state.session)
      .then((next) => {
        // Do not resurrect a session that was signed out or switched stores mid-refresh.
        if (state.session && state.session.store === next.store && state.session.user?.id === next.user?.id) {
          state.session = next;
        }
        return next;
      })
      .finally(() => { refreshInFlight = null; });
  }
  return refreshInFlight;
}

async function refreshInBackground() {
  if (!state.session) return;
  try {
    await refreshSessionOnce();
  } catch (error) {
    if (error instanceof OrithosApiError && error.kind === "auth") {
      await endSession({ reason: "expired" });
    }
    // Network trouble at boot is non-fatal: the next question will refresh again.
  }
}

function endSession(options = {}) {
  if (endSessionInFlight) return endSessionInFlight;
  endSessionInFlight = endSessionNow(options).finally(() => { endSessionInFlight = null; });
  return endSessionInFlight;
}

async function endSessionNow({ reason = "expired" } = {}) {
  cancelVoice({ quiet: true });
  if (state.abortController) {
    state.abortController.abort();
    state.abortController = null;
  }
  stopThinkingTicker();
  state.busy = false;
  state.siteBusy = false;
  state.requestStartedAt = 0;
  const previousStore = state.session?.store || state.prefs.lastStore || "";
  const previousUserId = state.session?.user?.id ?? null;
  // The website may still be signed in (for example right after registration
  // or while the extension's own refresh token has expired). Reuse that
  // sign-in before falling back to the manual sign-in form.
  if (reason === "expired") {
    const adopted = await adoptFromWebsite({
      preferredStore: previousStore || undefined,
      lastStore: state.prefs.lastStore,
    }).catch(() => null);
    if (adopted) {
      if (previousUserId != null && adopted.user?.id != null && adopted.user.id !== previousUserId) {
        await clearChat(adopted.store).catch(() => {});
      }
      await enterChatWithSession(adopted, { alreadySaved: false });
      return;
    }
  }
  if (state.session?.store) await clearChat(state.session.store).catch(() => {});
  await clearSession().catch(() => {});
  await clearOnboarding().catch(() => {});
  void chrome.runtime.sendMessage({ type: "ORITHOS_SESSION_UPDATED" }).catch(() => {});
  stopReadinessPolling();

  state.session = null;
  state.messages = [];
  state.threadId = null;
  state.pending = null;
  state.readiness = null;
  state.firstLookReminder = null;
  state.readinessError = false;
  state.readinessLoading = false;
  state.hasHadAnswer = false;
  state.voiceCloudAvailable = null;
  state.voiceErrorKey = "";
  state.returnPos = null;
  state.posPromptHidden = false;
  closeDialog();
  closeToast();
  updateBusyUI();
  resetSigninStartUi();
  showView("signin");

  els.storeInput.value = state.prefs.lastStore || previousStore;
  els.passwordInput.value = "";
  els.passwordInput.type = "password";
  els.passwordToggleIcon.setAttribute("href", "#icon-eye");
  clearSigninErrors();
  if (reason === "expired") showFormError("errorSessionExpired");
  if (reason === "signout") {
    els.usernameInput.value = "";
    showToast(t("signOutDone"));
  }
  if (reason === "expired") setExistingStoreForm(true);
  requestAnimationFrame(() => {
    if (!els.signinForm.hidden) {
      if (els.storeInput.value && els.usernameInput.value) els.passwordInput.focus();
      else if (els.storeInput.value) els.usernameInput.focus();
      else els.storeInput.focus();
    } else {
      els.createWorkspace.focus();
    }
  });
}

async function revokeSessionBeforeSignOut() {
  const initial = state.session;
  if (!initial) return;
  let timer = null;
  const revoke = (async () => {
    let session = initial;
    let refreshed = false;
    try {
      if (sessionNeedsRefresh(session)) {
        session = await refreshSessionOnce();
        refreshed = true;
      }
    } catch {
      return;
    }
    try {
      await logoutSession(session);
    } catch (error) {
      if (!isSessionExpiredError(error) || refreshed) return;
      try {
        const next = await refreshSessionOnce();
        await logoutSession(next);
      } catch {
        // Local sign-out must still finish if the server cannot be reached.
      }
    }
  })();
  const capped = new Promise((resolve) => { timer = window.setTimeout(resolve, 4000); });
  try {
    await Promise.race([revoke, capped]);
  } finally {
    if (timer) window.clearTimeout(timer);
  }
}

async function handleSignOut() {
  if (state.busy) return;
  const store = state.session?.store;
  if (!store) return;
  const result = await withChatLock(store, async () => {
    if (state.busy || !state.session || state.session.store !== store) return;
    await revokeSessionBeforeSignOut();
    closeDialog();
    await endSession({ reason: "signout" });
  }, { ifAvailable: true });
  if (!result.acquired) showToast(t("errorWindowBusy"));
}

async function refreshForRequest(signal) {
  try {
    return await waitForRefresh(refreshSessionOnce(), signal);
  } catch (error) {
    if (error instanceof OrithosApiError && error.kind === "auth") {
      await endSession({ reason: "expired" });
      if (state.session) return state.session;
      throw new SessionEndedError();
    }
    throw error;
  }
}

async function askWithRecovery(request, signal) {
  if (!state.session) throw new SessionEndedError();
  let session = state.session;
  if (sessionNeedsRefresh(session)) session = await refreshForRequest(signal);
  const options = { signal, readiness: state.readiness?.state || "unknown" };
  try {
    return await askAssistant(session, request, options);
  } catch (error) {
    if (!isSessionExpiredError(error)) throw error;
    session = await refreshForRequest(signal);
    try {
      return await askAssistant(session, request, options);
    } catch (retryError) {
      if (isSessionExpiredError(retryError)) {
        await endSession({ reason: "expired" });
        throw new SessionEndedError();
      }
      throw retryError;
    }
  }
}

/* ---------- Voice input ---------- */

function voiceMode() {
  if (state.voiceCloudAvailable === true) {
    if (canUseMediaRecorder()) return "cloud";
    return canUseWebSpeech() ? "browser" : "unavailable";
  }
  if (state.voiceCloudAvailable === false) {
    return canUseWebSpeech() ? "browser" : "unavailable";
  }
  return "checking";
}

async function refreshVoiceConfig() {
  const sessionAtRequest = state.session;
  if (!sessionAtRequest) return;
  try {
    const config = await fetchAiClientConfig(sessionAtRequest);
    if (!state.session || state.session.store !== sessionAtRequest.store) return;
    state.voiceCloudAvailable = config.transcriptionAvailable === true;
  } catch {
    if (!state.session || state.session.store !== sessionAtRequest.store) return;
    // Browser speech, where available, remains a local fallback. The next
    // explicit voice action still gets a clear, recoverable error if not.
    state.voiceCloudAvailable = false;
  }
  updateVoiceUI();
  updateSendState();
}

async function withSessionRecovery(signal, request) {
  if (!state.session) throw new SessionEndedError();
  let session = state.session;
  if (sessionNeedsRefresh(session)) session = await refreshForRequest(signal);
  try {
    return await request(session, signal);
  } catch (error) {
    if (!isSessionExpiredError(error)) throw error;
    session = await refreshForRequest(signal);
    try {
      return await request(session, signal);
    } catch (retryError) {
      if (isSessionExpiredError(retryError)) {
        await endSession({ reason: "expired" });
        throw new SessionEndedError();
      }
      throw retryError;
    }
  }
}

const VOICE_RETRY_ERROR_KEYS = new Set([
  "voiceNoDevice",
  "voiceBusy",
  "voiceNoSpeech",
  "voiceNetwork",
  "voiceTimedOut",
  "voiceFailed",
  "voicePermissionClosed",
]);

function updateVoiceUI() {
  if (!els.composerVoice || !els.voiceStatus) return;
  const active = state.voicePhase !== "idle";
  const idleMode = voiceMode();
  const hasError = Boolean(state.voiceErrorKey);
  const isListening = state.voicePhase === "listening";
  const isProcessing = state.voicePhase === "requesting" || state.voicePhase === "transcribing";
  els.composerVoice.disabled = state.busy
    || isProcessing
    || (!active && (idleMode === "unavailable" || idleMode === "checking"));
  els.composerVoice.classList.toggle("is-listening", isListening);
  els.composerVoice.classList.toggle("is-processing", isProcessing);
  els.composerVoice.setAttribute("aria-pressed", isListening ? "true" : "false");
  els.composerVoiceIcon.setAttribute("href", isListening ? "#icon-stop" : isProcessing ? "#icon-spinner" : "#icon-mic");

  let labelKey = "voiceInput";
  if (isListening) labelKey = "voiceStop";
  else if (state.voicePhase === "requesting") labelKey = "voiceRequesting";
  else if (state.voicePhase === "transcribing") labelKey = "voiceTranscribing";
  else if (!state.busy && idleMode === "checking") labelKey = "voiceChecking";
  else if (!state.busy && idleMode === "unavailable") labelKey = "voiceUnsupported";
  els.composerVoice.setAttribute("aria-label", t(labelKey));
  els.composerVoice.title = t(labelKey);
  els.composerInput.disabled = active;

  const showStatus = active || hasError;
  els.voiceStatus.hidden = !showStatus;
  if (showStatus) {
    const error = hasError;
    els.voiceStatus.dataset.state = error ? "error" : state.voicePhase;
    els.voiceStatus.setAttribute("role", error ? "alert" : "status");
    const statusKey = error ? state.voiceErrorKey
      : state.voicePhase === "requesting" ? (state.voicePermissionPending ? "voicePermissionTab" : "voiceRequesting")
        : state.voicePhase === "transcribing" ? "voiceTranscribing"
          : "voiceListening";
    els.voiceStatusText.textContent = t(statusKey);
    els.voiceCancel.textContent = error ? t("close") : t("cancel");
    els.voiceCancel.dataset.voiceAction = error ? "dismiss" : "cancel";
    const retryAction = !error ? ""
      : state.voiceErrorKey === "voiceDenied" ? "settings"
        : VOICE_RETRY_ERROR_KEYS.has(state.voiceErrorKey) ? "retry"
          : "";
    if (els.voiceRetry) {
      els.voiceRetry.hidden = !retryAction;
      els.voiceRetry.dataset.voiceAction = retryAction;
      els.voiceRetry.textContent = retryAction ? t(retryAction === "settings" ? "voiceOpenSettings" : "voiceRetry") : "";
    }
  } else if (els.voiceRetry) {
    els.voiceRetry.hidden = true;
    els.voiceRetry.dataset.voiceAction = "";
  }
}

function clearVoiceError() {
  if (!state.voiceErrorKey) return;
  state.voiceErrorKey = "";
  updateVoiceUI();
}

function cancelVoice({ quiet = false } = {}) {
  state.voiceSession += 1;
  const stop = state.voiceStop;
  state.voiceStop = null;
  try { stop?.(); } catch { /* The recorder or recogniser may already be closed. */ }
  state.voicePermissionPending = false;
  state.voicePermissionAbort?.({ closeTab: true });
  state.voicePermissionAbort = null;
  state.voiceAbortController?.abort();
  state.voiceAbortController = null;
  const wasActive = state.voicePhase !== "idle";
  state.voicePhase = "idle";
  if (wasActive) {
    if (!quiet) announce(t("cancel"));
    updateBusyUI();
  } else if (quiet) {
    updateVoiceUI();
  }
}

function completeVoice(id, { transcript = "", errorKey = "" } = {}) {
  if (id !== state.voiceSession) return;
  state.voiceStop = null;
  state.voiceAbortController = null;
  state.voicePermissionPending = false;
  state.voicePermissionAbort = null;
  state.voicePhase = "idle";
  state.voiceErrorKey = "";
  if (transcript.trim()) {
    const next = mergeVoiceTranscript(els.composerInput.value, transcript);
    if (next.length > MAX_QUESTION_LENGTH) {
      state.voiceErrorKey = "voiceTooLong";
      announce(t("voiceTooLong"));
    } else {
      els.composerInput.value = next;
      autosizeComposer();
      announce(t("voiceReady"));
      requestAnimationFrame(() => {
        els.composerInput.focus({ preventScroll: true });
        els.composerInput.setSelectionRange(next.length, next.length);
      });
    }
  } else {
    state.voiceErrorKey = errorKey || "voiceNoSpeech";
    announce(t(state.voiceErrorKey));
  }
  updateBusyUI();
}

async function startBrowserVoice(id) {
  state.voicePhase = "listening";
  updateBusyUI();
  try {
    const recognition = recognizeWithWebSpeech(getBrowserVoiceLang(state.lang), { maxMs: 15_000 });
    state.voiceStop = recognition.stop;
    if (id !== state.voiceSession) {
      recognition.stop();
      return;
    }
    const transcript = await recognition.done;
    if (id !== state.voiceSession) return;
    state.voiceStop = null;
    if (!transcript.trim()) {
      completeVoice(id, { errorKey: "voiceNoSpeech" });
      return;
    }
    completeVoice(id, { transcript });
  } catch (error) {
    if (id !== state.voiceSession) return;
    if (error instanceof SessionEndedError) return;
    completeVoice(id, { errorKey: voiceErrorKey(error) });
  }
}

function voicePermissionError(reason = "") {
  const error = new Error(reason || "microphone_permission");
  if (reason === "denied") error.name = "NotAllowedError";
  else if (reason === "no-device") error.name = "NotFoundError";
  else if (reason === "device-busy") error.name = "NotReadableError";
  else if (reason === "unsupported") error.name = "NotSupportedError";
  else if (reason === "tab-closed" || reason === "timeout" || reason === "cancelled") {
    error.name = "PermissionDismissedError";
  }
  return error;
}

function waitForVoicePermission(tabId) {
  return new Promise((resolve) => {
    let settled = false;
    let timer = null;
    const cleanup = () => {
      chrome.runtime.onMessage.removeListener(onMessage);
      chrome.tabs.onRemoved.removeListener(onRemoved);
      if (timer !== null) window.clearTimeout(timer);
      if (state.voicePermissionAbort === abort) state.voicePermissionAbort = null;
    };
    const finish = (result) => {
      if (settled) return;
      settled = true;
      cleanup();
      resolve(result);
    };
    const abort = ({ closeTab = false } = {}) => {
      if (settled) return;
      if (closeTab) {
        void chrome.runtime.sendMessage({ type: "ORITHOS_VOICE_CLOSE_PERMISSION", tabId }).catch(() => {});
      }
      finish({ granted: false, reason: "cancelled" });
    };
    const onMessage = (message) => {
      if (message?.type !== "ORITHOS_VOICE_PERMISSION_CHANGED" || message.tabId !== tabId) return;
      finish({
        granted: message.granted === true,
        reason: message.reason || "",
        transcript: typeof message.transcript === "string" ? message.transcript : "",
      });
    };
    const onRemoved = (removedId) => {
      if (removedId !== tabId || settled) return;
      void getMicrophonePermission().then((permission) => {
        finish({
          granted: permission === "granted",
          reason: permission === "granted" ? "" : "tab-closed",
        });
      });
    };
    timer = window.setTimeout(() => finish({ granted: false, reason: "timeout" }), 120_000);
    chrome.runtime.onMessage.addListener(onMessage);
    chrome.tabs.onRemoved.addListener(onRemoved);
    state.voicePermissionAbort = abort;
  });
}

async function requestMicrophoneInTab(id, mode = "microphone") {
  let response;
  try {
    response = await chrome.runtime.sendMessage({
      type: "ORITHOS_VOICE_OPEN_PERMISSION",
      lang: state.lang === "zh" ? "zh" : "en",
      mode,
    });
  } catch {
    throw new Error("permission_tab_failed");
  }
  if (!response?.ok || typeof response.tabId !== "number") throw new Error("permission_tab_failed");
  if (id !== state.voiceSession) {
    void chrome.runtime.sendMessage({ type: "ORITHOS_VOICE_CLOSE_PERMISSION", tabId: response.tabId }).catch(() => {});
    return { granted: false, reason: "cancelled" };
  }
  return waitForVoicePermission(response.tabId);
}

/**
 * Chrome does not show a microphone prompt for a side panel. Query first so we
 * never turn a "prompt" state into a lasting block, and ask in a regular
 * extension tab when permission has not been granted yet.
 */
async function captureWithMicrophone(id) {
  let openedPermissionTab = false;
  const permission = await getMicrophonePermission();
  if (id !== state.voiceSession) return null;
  if (permission === "denied") throw voicePermissionError("denied");
  if (permission !== "granted") {
    openedPermissionTab = true;
    state.voicePermissionPending = true;
    updateVoiceUI();
    let result;
    try {
      result = await requestMicrophoneInTab(id);
    } finally {
      state.voicePermissionPending = false;
      if (id === state.voiceSession) updateVoiceUI();
    }
    if (id !== state.voiceSession || result?.cancelled) return null;
    if (!result?.granted) throw voicePermissionError(result?.reason || "timeout");
  }
  for (let attempt = 0; ; attempt += 1) {
    if (id !== state.voiceSession) return null;
    try {
      return await startMediaRecording({
        maxMs: 15_000,
        vad: { silenceMs: VOICE_VAD_SILENCE_MS },
      });
    } catch (error) {
      if (id !== state.voiceSession) return null;
      if (error?.name !== "NotAllowedError" || openedPermissionTab || attempt > 0) throw error;
      // The permission was reported as granted, but Chrome still blocked the
      // side panel. Ask in a regular extension tab, then try exactly once more.
      openedPermissionTab = true;
      state.voicePermissionPending = true;
      updateVoiceUI();
      let result;
      try {
        result = await requestMicrophoneInTab(id);
      } finally {
        state.voicePermissionPending = false;
        if (id === state.voiceSession) updateVoiceUI();
      }
      if (id !== state.voiceSession || result?.cancelled) return null;
      if (!result?.granted) throw voicePermissionError(result?.reason || "timeout");
    }
  }
}

async function startVoice() {
  if (!state.session || state.busy || state.voicePhase !== "idle") return;
  const mode = voiceMode();
  if (mode === "checking") return;
  if (mode === "unavailable") {
    state.voiceErrorKey = "voiceUnsupported";
    updateVoiceUI();
    updateSendState();
    announce(t("voiceUnsupported"));
    return;
  }
  state.voiceErrorKey = "";
  const id = ++state.voiceSession;
  if (mode === "browser") {
    state.voicePhase = "requesting";
    state.voicePermissionPending = false;
    updateBusyUI();
    try {
      const permission = await getMicrophonePermission();
      if (id !== state.voiceSession) return;
      if (permission === "denied") throw voicePermissionError("denied");
      if (permission !== "granted") {
        state.voicePermissionPending = true;
        updateVoiceUI();
        let result;
        try {
          result = await requestMicrophoneInTab(id, "browser");
        } finally {
          state.voicePermissionPending = false;
          if (id === state.voiceSession) updateVoiceUI();
        }
        if (id !== state.voiceSession) return;
        if (result?.granted) {
          // Web Speech ran in the extension tab where Chrome allowed the mic prompt.
          completeVoice(id, {
            transcript: result.transcript || "",
            errorKey: result.transcript ? "" : "voiceNoSpeech",
          });
          return;
        }
        if (result?.reason === "cancelled") return;
        throw voicePermissionError(result?.reason || "timeout");
      }
      await startBrowserVoice(id);
    } catch (error) {
      if (id !== state.voiceSession) return;
      if (error instanceof SessionEndedError) return;
      completeVoice(id, { errorKey: voiceErrorKey(error) });
    }
    return;
  }
  state.voicePhase = "requesting";
  state.voicePermissionPending = false;
  updateBusyUI();
  try {
    const capture = await captureWithMicrophone(id);
    if (!capture) return;
    if (id !== state.voiceSession) {
      capture.stop();
      return;
    }
    state.voiceStop = capture.stop;
    state.voicePhase = "listening";
    updateBusyUI();
    const { blob, mimeType, hadSpeech } = await capture.done;
    if (id !== state.voiceSession) return;
    state.voiceStop = null;
    if (!hadSpeech && blob.size < 1200) {
      completeVoice(id, { errorKey: "voiceNoSpeech" });
      return;
    }
    state.voicePhase = "transcribing";
    updateBusyUI();
    const controller = new AbortController();
    state.voiceAbortController = controller;
    const ext = mimeType.includes("mp4") ? "mp4" : mimeType.includes("ogg") ? "ogg" : "webm";
    const result = await withSessionRecovery(controller.signal, (session, signal) => transcribeAudio(session, {
      blob,
      filename: `voice.${ext}`,
      lang: "auto",
    }, { signal }));
    if (id !== state.voiceSession) return;
    const transcript = String(result.text || "").trim();
    if (!transcript) {
      completeVoice(id, { errorKey: "voiceNoSpeech" });
      return;
    }
    completeVoice(id, { transcript });
  } catch (error) {
    if (id !== state.voiceSession) return;
    if (error instanceof SessionEndedError) return;
    if (error instanceof OrithosApiError && (error.kind === "aborted" || error.kind === "auth")) {
      if (error.kind === "auth") await endSession({ reason: "expired" });
      return;
    }
    if (error?.name === "AbortError") return;
    let key = "voiceFailed";
    if (error instanceof OrithosApiError) {
      if (error.kind === "disabled") key = "voiceUnavailableStore";
      else if (error.kind === "forbidden") key = "voiceFailed";
      else if (error.kind === "invalid") key = "voiceNoSpeech";
    } else {
      key = voiceErrorKey(error);
    }
    completeVoice(id, { errorKey: key });
  }
}

function handleVoiceClick() {
  if (state.voicePhase === "idle") {
    void startVoice();
    return;
  }
  if (state.voicePhase === "listening") {
    // Clicking the stop button finishes the take and transcribes it; it never
    // sends. The draft remains editable in the composer.
    state.voicePhase = "transcribing";
    updateBusyUI();
    try { state.voiceStop?.(); } catch { /* The capture may have just ended. */ }
  }
}

function handleVoiceCancel() {
  if (state.voiceErrorKey) {
    clearVoiceError();
  } else {
    cancelVoice();
  }
  requestAnimationFrame(() => els.composerInput.focus({ preventScroll: true }));
}

function handleVoiceRetry() {
  if (state.voicePhase !== "idle") return;
  if (state.voiceErrorKey === "voiceDenied") {
    void chrome.runtime.sendMessage({ type: "ORITHOS_OPEN_MICROPHONE_SETTINGS" }).then(
      (response) => { if (!response?.ok) showToast(t("errorGeneric")); },
      () => showToast(t("errorGeneric")),
    );
    return;
  }
  if (!VOICE_RETRY_ERROR_KEYS.has(state.voiceErrorKey)) return;
  state.voiceErrorKey = "";
  void startVoice();
  requestAnimationFrame(() => els.composerInput.focus({ preventScroll: true }));
}

function handleVoicePermissionBroadcast(message) {
  if (message?.type !== "ORITHOS_VOICE_PERMISSION_CHANGED" || message.granted !== true) return;
  if (state.voicePhase !== "idle" || state.voiceErrorKey !== "voiceDenied") return;
  // The user changed the block in another tab. Clear the stale error; don't
  // start recording until they explicitly click the microphone again.
  state.voiceErrorKey = "";
  updateVoiceUI();
}

/* ---------- Quick prompts and empty state ---------- */

function renderQuickCards() {
  els.quickGrid.replaceChildren();
  for (const prompt of QUICK_PROMPTS) {
    if (!quickPromptAllowed(prompt.id)) continue;
    const prefix = `quick${capitalize(prompt.id)}`;
    // Preview has no answerable starters. These four are offered only after
    // the backend confirms full-history access.
    const title = t(`${prefix}Title`);
    const description = t(`${prefix}Desc`);
    const question = t(`${prefix}Question`);

    const button = document.createElement("button");
    button.type = "button";
    button.className = `quick-card quick-card--${prompt.tone}`;
    button.dataset.question = question;
    button.setAttribute("aria-label", `${title}. ${description}`);
    button.disabled = state.busy;

    const top = document.createElement("span");
    top.className = "quick-card-top";
    const iconBox = document.createElement("span");
    iconBox.className = "quick-icon";
    iconBox.setAttribute("aria-hidden", "true");
    iconBox.innerHTML = `<svg class="icon"><use href="#${prompt.icon}"></use></svg>`;
    const arrow = document.createElement("span");
    arrow.className = "quick-arrow";
    arrow.setAttribute("aria-hidden", "true");
    arrow.innerHTML = '<svg class="icon"><use href="#icon-arrow-up-right"></use></svg>';
    top.append(iconBox, arrow);

    const eyebrow = document.createElement("span");
    eyebrow.className = "quick-eyebrow";
    eyebrow.textContent = t(`${prefix}Eyebrow`);

    const titleEl = document.createElement("span");
    titleEl.className = "quick-title";
    titleEl.textContent = title;

    const descEl = document.createElement("span");
    descEl.className = "quick-desc";
    descEl.textContent = description;

    button.append(top, eyebrow, titleEl, descEl);
    button.addEventListener("click", () => {
      if (!state.busy) void sendQuestion(question);
    });
    els.quickGrid.append(button);
  }
  els.emptyState.classList.toggle("is-no-prompts", els.quickGrid.childElementCount === 0);
}

/* ---------- Message rendering ---------- */

function currentStoreBase() {
  const store = state.session?.store || state.prefs.lastStore || "";
  if (!store) return "https://orithos.com.au/";
  try {
    return `${storeAssistantUrl(store, "/")}`;
  } catch {
    return "https://orithos.com.au/";
  }
}

function renderMessage(message) {
  if (message.role === "user") return renderUserMessage(message);
  if (message.role === "assistant") return renderAssistantMessage(message);
  return renderErrorMessage(message);
}

function node(tag, className = "", text = undefined) {
  const element = document.createElement(tag);
  if (className) element.className = className;
  if (text !== undefined && text !== null) element.textContent = String(text);
  return element;
}

function appendIcon(parent, iconId, className = "icon") {
  const template = document.createElement("template");
  template.innerHTML = '<svg aria-hidden="true"><use></use></svg>';
  const svg = template.content.firstElementChild.cloneNode(true);
  svg.setAttribute("class", className);
  svg.querySelector("use").setAttribute("href", `#${iconId}`);
  parent.append(svg);
  return svg;
}

function appendBriefMeta(parent, meta) {
  if (!meta) return;
  const items = [];
  if (meta.source) items.push({ icon: "icon-database", text: meta.source });
  if (meta.period) items.push({ icon: "icon-calendar", text: meta.period });
  if (meta.timestamp) {
    items.push({
      icon: "icon-clock",
      text: `${t("dataAsOf", { when: meta.timestamp })}${meta.timeZone ? ` · ${meta.timeZone}` : ""}`,
    });
  }
  if (!items.length) return;
  const footer = node("footer", "brief-meta");
  for (const item of items) {
    const span = node("span", "brief-meta-item");
    appendIcon(span, item.icon, "icon icon--tiny");
    const copy = node("span", "", item.text);
    span.append(copy);
    footer.append(span);
  }
  parent.append(footer);
}

function appendBriefHeader(card, brief, iconId) {
  const header = node("header", "brief-head");
  const mark = node("span", "brief-mark");
  mark.setAttribute("aria-hidden", "true");
  appendIcon(mark, iconId);
  const copy = node("div", "brief-head-copy");
  const titleLine = node("div", "brief-title-line");
  titleLine.append(node("h3", "brief-title", brief.title));
  if (brief.status) {
    const pill = node("span", `brief-status brief-status--${brief.status.tone}`, brief.status.label);
    titleLine.append(pill);
  }
  copy.append(titleLine);
  if (brief.subtitle) copy.append(node("p", "brief-subtitle", brief.subtitle));
  header.append(mark, copy);
  card.append(header);
}

function appendBriefActions(card, brief, base) {
  if (!brief.cta?.route) return;
  const actions = node("div", "brief-actions");
  if (!appendCtaLink(actions, brief.cta.route, brief.cta.label || t("openInOrithos"), base)) return;
  actions.lastElementChild.classList.add("brief-cta");
  card.append(actions);
}

function appendBriefQuality(card, quality) {
  if (!quality || (!quality.items?.length && !quality.notes?.length)) return;
  const section = node("section", "brief-quality");
  if (quality.title) section.append(node("h4", "brief-section-label", quality.title));
  if (quality.items?.length) {
    const list = node("ul", "brief-quality-list");
    for (const item of quality.items) {
      const li = node("li", "", item);
      list.append(li);
    }
    section.append(list);
  }
  for (const note of quality.notes || []) section.append(node("p", "brief-quality-note", note));
  card.append(section);
}

function appendBriefDetails(card, brief) {
  if (!brief.details?.length && !brief.rawAnswer) return;
  const details = node("details", "brief-details");
  details.append(node("summary", "brief-details-summary", brief.detailsTitle || t("briefDetailsTitle")));
  const body = node("div", "brief-details-body");
  if (brief.details?.length) {
    const list = node("ul", "brief-detail-list");
    for (const line of brief.details) list.append(node("li", "", line));
    body.append(list);
  }
  if (brief.rawAnswer) {
    const original = node("div", "brief-original");
    original.append(node("p", "brief-original-label", brief.originalLabel || t("briefOriginalAnswer")));
    original.append(node("p", "brief-original-text", brief.rawAnswer));
    body.append(original);
  }
  details.append(body);
  card.append(details);
}

function appendSalesBrief(card, brief) {
  const metrics = node("dl", "brief-metrics");
  for (const metric of brief.metrics) {
    const item = node("div", "brief-metric");
    item.append(node("dt", "brief-metric-label", metric.label));
    item.append(node("dd", "brief-metric-value", metric.value));
    metrics.append(item);
  }
  card.append(metrics);
  if (brief.profit) {
    const callout = node("div", `brief-profit brief-profit--${brief.profit.tone}`);
    appendIcon(callout, "icon-info", "icon icon--small");
    const copy = node("div", "brief-profit-copy");
    copy.append(node("span", "brief-profit-label", brief.profit.label));
    if (brief.profit.note) copy.append(node("span", "brief-profit-note", brief.profit.note));
    callout.append(copy, node("strong", "brief-profit-value", brief.profit.value));
    card.append(callout);
  }
  for (const note of brief.notes || []) {
    const line = node("p", "brief-note");
    appendIcon(line, "icon-info", "icon icon--tiny");
    line.append(node("span", "", note));
    card.append(line);
  }
}

function appendRankingBrief(card, brief) {
  if (brief.highlight) {
    const highlight = node("p", "brief-highlight");
    appendIcon(highlight, "icon-trophy", "icon icon--small");
    highlight.append(node("span", "", brief.highlight));
    card.append(highlight);
  }
  const list = node("ol", "brief-ranking");
  brief.items.forEach((item, index) => {
    const row = node("li", "brief-rank-row");
    const rank = node("span", `brief-rank-index${index === 0 ? " brief-rank-index--top" : ""}`, String(index + 1));
    rank.setAttribute("aria-hidden", "true");
    const main = node("div", "brief-rank-main");
    main.append(node("span", "brief-rank-name", item.name));
    if (item.salesAmount !== null && item.salesAmount !== undefined) {
      main.append(node("span", "brief-rank-sales", moneyLabel(item.salesAmount)));
    }
    const units = node("div", "brief-rank-units");
    if (item.unitsSold !== null && item.unitsSold !== undefined) {
      units.append(node("strong", "", new Intl.NumberFormat(state.lang === "zh" ? "zh-CN" : "en-AU", { maximumFractionDigits: 2 }).format(item.unitsSold)));
      units.append(node("span", "", brief.unitsLabel || t("briefUnits")));
    }
    row.append(rank, main, units);
    list.append(row);
  });
  card.append(list);
}

function moneyLabel(value) {
  const number = Number(value);
  if (!Number.isFinite(number)) return "";
  return `A$${new Intl.NumberFormat(state.lang === "zh" ? "zh-CN" : "en-AU", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(number)}`;
}

function appendRestockBrief(card, brief) {
  if (brief.headline) {
    const line = node("p", "brief-statline");
    line.append(node("strong", "brief-stat-value", brief.headline.value));
    line.append(node("span", "brief-stat-label", brief.headline.label));
    line.append(node("span", "brief-stat-badge", brief.headline.badge));
    card.append(line);
  }
  for (const notice of brief.notices || []) {
    const row = node("p", "brief-guidance");
    appendIcon(row, "icon-info", "icon icon--small");
    row.append(node("span", "", notice));
    card.append(row);
  }
  if (brief.items?.length) {
    const list = node("ul", "brief-stock-list");
    list.setAttribute("aria-label", brief.title);
    for (const item of brief.items) {
      const row = node("li", "brief-stock-row");
      const main = node("div", "brief-stock-main");
      main.append(node("span", "brief-stock-name", item.name));
      if (item.stock) main.append(node("span", `brief-stock-tag brief-stock-tag--${item.stock.tone}`, item.stock.label));
      row.append(main);
      if (item.qtyLabel) row.append(node("span", "brief-order", item.qtyLabel));
      if (item.note) {
        const note = node("p", "brief-stock-note");
        appendIcon(note, "icon-info", "icon icon--tiny");
        note.append(node("span", "", item.note));
        row.append(note);
      }
      list.append(row);
    }
    card.append(list);
  }
  appendBriefQuality(card, brief.quality);
}

function appendIssueBrief(card, brief) {
  if (brief.flagged?.length) {
    const section = node("section", "brief-flagged");
    section.append(node("h4", "brief-section-label", brief.flaggedTitle));
    const list = node("ul", "brief-issue-list");
    for (const item of brief.flagged) {
      const row = node("li", "brief-issue-row");
      const head = node("div", "brief-issue-head");
      head.append(node("span", "brief-issue-name", item.name));
      if (item.reason) head.append(node("span", "brief-issue-tag", item.reason));
      row.append(head);
      if (item.note) row.append(node("p", "brief-issue-note", item.note));
      list.append(row);
    }
    section.append(list);
    card.append(section);
  }
  appendBriefQuality(card, brief.quality);
  if (brief.nextStep) {
    const next = node("section", "brief-next-step");
    next.append(node("span", "brief-next-step-label", brief.nextStepLabel));
    next.append(node("p", "", brief.nextStep));
    card.append(next);
  }
}

function wholeNumberLabel(value) {
  const number = Number(value);
  if (!Number.isFinite(number)) return "—";
  return new Intl.NumberFormat(state.lang === "zh" ? "zh-CN" : "en-AU", { maximumFractionDigits: 0 }).format(number);
}

function appendPricingBrief(card, brief) {
  if (brief.targetMarginPct !== null) {
    const callout = node("div", "brief-highlight");
    appendIcon(callout, "icon-tag", "icon icon--small");
    callout.append(node("span", "", t("briefPricingTarget", { pct: brief.targetMarginPct })));
    card.append(callout);
  }
  const list = node("ol", "brief-price-list");
  brief.items.forEach((item, index) => {
    const row = node("li", "brief-price-row");
    row.append(node("span", `brief-price-index${index === 0 ? " brief-price-index--top" : ""}`, String(index + 1)));
    const main = node("div", "brief-price-main");
    const head = node("div", "brief-price-head");
    head.append(node("span", "brief-price-name", item.name));
    if (item.status) head.append(node("span", "brief-price-status", item.status));
    main.append(head);
    const prices = node("div", "brief-price-prices");
    if (item.suggestedPrice !== null) {
      if (item.currentPrice !== null) prices.append(node("span", "brief-price-current", moneyLabel(item.currentPrice)));
      prices.append(node("span", "brief-price-arrow", "→"));
      prices.append(node("span", "brief-price-suggested", moneyLabel(item.suggestedPrice)));
      if (item.deltaPct !== null) {
        prices.append(node("span", `brief-price-delta${item.deltaPct > 0 ? " brief-price-delta--up" : ""}`, `${item.deltaPct > 0 ? "+" : ""}${item.deltaPct}%`));
      }
    } else if (item.currentPrice !== null) {
      prices.append(node("span", "brief-price-current", moneyLabel(item.currentPrice)));
    }
    main.append(prices);
    row.append(main);
    list.append(row);
  });
  card.append(list);
  const note = node("p", "brief-note");
  appendIcon(note, "icon-info", "icon icon--tiny");
  note.append(node("span", "", brief.guardrail));
  card.append(note);
}

function appendRecommendationBrief(card, brief) {
  const list = node("ul", "brief-rec-list");
  for (const item of brief.items) {
    const row = node("li", "brief-rec-row");
    const main = node("div", "brief-rec-main");
    const top = node("div", "brief-rec-top");
    const badge = node("span", "brief-rec-badge");
    appendIcon(badge, "icon-lightbulb", "icon icon--tiny");
    badge.append(node("span", "", item.badge));
    top.append(badge);
    if (item.matchPct !== null) {
      top.append(node("span", "brief-rec-match", t("briefRecommendMatch", { pct: item.matchPct })));
    }
    main.append(top);
    main.append(node("div", "brief-rec-name", item.name));
    const notes = [];
    if (item.tags.length) notes.push(item.tags.join(" · "));
    if (item.saleQuantity !== null && item.saleQuantity > 1) {
      notes.push(t("briefRecommendSaleQty", { count: wholeNumberLabel(item.saleQuantity) }));
    }
    if (item.note) notes.push(item.note);
    if (notes.length) main.append(node("p", "brief-rec-notes", notes.join(" · ")));
    if (item.matchPct !== null) {
      const track = node("div", "brief-rec-bar");
      const fill = node("div", "brief-rec-bar-fill");
      fill.style.width = `${Math.max(0, Math.min(100, item.matchPct))}%`;
      track.append(fill);
      main.append(track);
    }
    row.append(main);
    const side = node("div", "brief-rec-side");
    if (item.price !== null) side.append(node("span", "brief-rec-price", moneyLabel(item.price)));
    if (item.stock) {
      const label = item.stock === "out"
        ? t("briefStockOut")
        : item.stockQuantity !== null
          ? t("briefStockCount", { count: wholeNumberLabel(item.stockQuantity) })
          : t("briefStockIn");
      side.append(node("span", `brief-stock-tag brief-stock-tag--${item.stock === "out" ? "out" : "in"}`, label));
    }
    row.append(side);
    list.append(row);
  }
  card.append(list);
}

function appendProductCountBrief(card, brief) {
  const block = node("div", "brief-count-block");
  block.append(node("span", "brief-count-label", brief.label));
  const valueRow = node("div", "brief-count-value-row");
  valueRow.append(node("span", "brief-count-value", wholeNumberLabel(brief.count)));
  valueRow.append(node("span", "brief-count-unit", brief.unit));
  block.append(valueRow);
  card.append(block);
  const note = node("p", "brief-note");
  appendIcon(note, "icon-info", "icon icon--tiny");
  note.append(node("span", "", brief.note));
  card.append(note);
}

function renderBriefCard(brief, base) {
  if (!brief) return null;
  const card = node("article", `brief-card brief-card--${brief.kind}`);
  card.dataset.answerBrief = brief.kind;
  const icons = {
    sales: "icon-chart",
    ranking: "icon-trophy",
    replenishment: "icon-clipboard",
    replenishment_issue: "icon-alert",
    pricing: "icon-tag",
    wine: "icon-wine",
    grocery: "icon-basket",
    product_count: "icon-box",
  };
  appendBriefHeader(card, brief, icons[brief.kind] || "icon-info");
  if (brief.kind === "sales") appendSalesBrief(card, brief);
  if (brief.kind === "ranking") appendRankingBrief(card, brief);
  if (brief.kind === "replenishment") appendRestockBrief(card, brief);
  if (brief.kind === "replenishment_issue") appendIssueBrief(card, brief);
  if (brief.kind === "pricing") appendPricingBrief(card, brief);
  if (brief.kind === "wine" || brief.kind === "grocery") appendRecommendationBrief(card, brief);
  if (brief.kind === "product_count") appendProductCountBrief(card, brief);
  appendBriefActions(card, brief, base);
  appendBriefDetails(card, brief);
  appendBriefMeta(card, brief.meta);
  return card;
}

// Which generic card types each brief already renders. A response can carry a
// brief-worthy card plus plain cards (e.g. a replenishment summary and a table
// note); only the first card of a covered type is consumed by the brief.
// Shared with the unit tests via uncoveredAnswerCards().
function leftoverCards(cards, briefs) {
  return uncoveredAnswerCards(cards, briefs);
}

function renderAnswerBriefs(payload, base, lang = state.lang) {
  const briefs = buildAnswerBriefs(payload, lang);
  if (!briefs.length) return null;
  const wrap = node("div", "answer-briefs");
  for (const brief of briefs) {
    const card = renderBriefCard(brief, base);
    if (card) wrap.append(card);
  }
  return wrap.childElementCount ? { element: wrap, briefs } : null;
}

function appendReportLink(container, response, base) {
  let reportId = Number.isFinite(response?.reportId) ? response.reportId : null;
  if (reportId === null && Array.isArray(response?.parts)) {
    reportId = response.parts.map((part) => part?.reportId).find((value) => Number.isFinite(value)) ?? null;
  }
  if (reportId === null) return;
  appendCtaLink(container, `/reports/ai/${reportId}`, t("viewFullReport"), base);
}

function appendFollowUps(container, response) {
  const followUps = Array.isArray(response?.suggestedFollowUps) ? response.suggestedFollowUps : [];
  if (!followUps.length) return;
  const wrap = node("div", "follow-ups");
  wrap.append(node("span", "follow-ups-label", t("followUpsLabel")));
  for (const suggestion of followUps) {
    const text = String(suggestion || "").trim();
    if (!text) continue;
    const button = node("button", "follow-up-chip", text);
    button.type = "button";
    button.dataset.action = "follow-up";
    button.dataset.question = text;
    wrap.append(button);
  }
  if (wrap.childElementCount > 1) container.append(wrap);
}

function renderCommandCard(message) {
  const command = message.command;
  const status = effectiveCommandStatus(command);
  const replenishment = commandIsReplenishment(command);
  const card = node("section", `command-card command-card--${replenishment ? "replenishment" : "edit"}`);
  card.dataset.commandStatus = status;
  card.setAttribute("aria-label", t("commandPreviewLabel"));

  const head = node("div", "command-head");
  const mark = node("span", "brief-mark");
  appendIcon(mark, replenishment ? "icon-clipboard" : "icon-info", "icon");
  head.append(mark);
  const heading = node("div", "command-heading");
  heading.append(node("p", "command-eyebrow", t(replenishment ? "commandReplenishmentTitle" : "commandEditTitle")));
  heading.append(node("p", "command-summary", String(command.summary || "")));
  head.append(heading);
  head.append(node("span", "command-status", status));
  card.append(head);

  const items = Array.isArray(command.items) ? command.items.slice(0, COMMAND_RENDER_LIMIT) : [];
  if (items.length) {
    const wrap = node("div", "command-table-wrap");
    const table = document.createElement("table");
    table.className = "command-table";
    const thead = document.createElement("thead");
    const headRow = document.createElement("tr");
    const columns = replenishment
      ? [t("commandItem"), t("commandStock"), t("commandSuggestedOrder")]
      : [t("commandItem"), t("commandBefore"), t("commandAfter")];
    for (const label of columns) {
      const th = document.createElement("th");
      th.scope = "col";
      th.textContent = label;
      headRow.append(th);
    }
    thead.append(headRow);
    table.append(thead);
    const tbody = document.createElement("tbody");
    for (const item of items) {
      const row = document.createElement("tr");
      const first = document.createElement("td");
      first.append(node("span", "command-item-name", String(item.name || "")));
      if (item.reason) first.append(node("span", "command-item-reason", String(item.reason)));
      row.append(first);
      row.append(node("td", "", formatCommandValue(item.before)));
      row.append(node("td", "", formatCommandValue(item.after)));
      tbody.append(row);
    }
    table.append(tbody);
    wrap.append(table);
    card.append(wrap);
  }

  const excluded = commandExcludedReason(command);
  if (excluded) card.append(node("p", "command-excluded", `${t("commandExcluded")} ${excluded}`));

  if (message.commandError) {
    const alert = node("p", "command-error", String(message.commandError));
    alert.setAttribute("role", "alert");
    card.append(alert);
  }

  if (commandCanCancel(command)) {
    const actions = node("div", "command-actions");
    if (commandRequiresConfirmation(command)) {
      const confirm = node("button", "brief-cta command-confirm", t("commandConfirm"));
      confirm.type = "button";
      confirm.dataset.action = "command-confirm";
      confirm.dataset.messageId = message.id;
      confirm.disabled = state.busy;
      actions.append(confirm);
    }
    const cancel = node("button", "secondary-button command-cancel", t("commandCancel"));
    cancel.type = "button";
    cancel.dataset.action = "command-cancel";
    cancel.dataset.messageId = message.id;
    cancel.disabled = state.busy;
    actions.append(cancel);
    card.append(actions);
  }

  if (replenishment) {
    const foot = node("div", "command-actions");
    if (appendCtaLink(foot, "/stock/replenishment", t("commandOpenReplenishment"), currentStoreBase())) {
      foot.lastElementChild.classList.add("command-open");
      card.append(foot);
    }
  }
  return card;
}

function renderUserMessage(message) {
  const li = document.createElement("li");
  li.className = "message message--user";
  const p = document.createElement("p");
  p.className = "message-text";
  p.textContent = message.text;
  li.append(p);
  return li;
}

async function saveFirstLookReminder(message) {
  const store = state.session?.store;
  const question = message?.question || state.messages
    .slice(0, state.messages.indexOf(message))
    .reverse()
    .find((entry) => entry?.role === "user")?.text || "";
  if (!store || !question) return;
  const key = reminderKey(store);
  try {
    const stored = await chrome.storage.local.get(key);
    const existing = normalizeReminder(stored[key]);
    // One reminder per store; once saved (or once it became ready), keep it.
    if (existing?.question === question) {
      state.firstLookReminder = existing;
      return;
    }
    const next = newReminder(question);
    await chrome.storage.local.set({ [key]: next });
    state.firstLookReminder = next;
    renderMessages();
    showToast(t("remindSavedToast"));
  } catch {
    showToast(t("remindSaveError"));
  }
}

function renderAssistantMessage(message) {
  const li = document.createElement("li");
  li.className = "message message--assistant";

  const body = document.createElement("div");
  body.className = "assistant-body";

  const response = message.response && typeof message.response === "object" ? message.response : null;
  const base = currentStoreBase();
  // The panel language and the answer language are independent. Use the
  // language that was resolved for this turn so briefs and tables match the
  // answer text, including after the user switches the interface language.
  const answerLang = message.answerLanguage === "zh" || message.answerLanguage === "en"
    ? message.answerLanguage
    : state.lang;
  let usedBrief = false;
  if (response?.intent === "first_look_wait") {
    // Keep one quiet card here. The side panel stays usable, and the owner
    // chooses whether a one-off reminder is useful for this store.
    li.classList.add("message--waiting");
    const card = document.createElement("div");
    card.className = "capability-wait-card";
    const title = document.createElement("p");
    title.className = "capability-wait-title";
    title.textContent = t("capabilityWaitTitle");
    card.append(title);
    const slots = response.slots && typeof response.slots === "object" ? response.slots : {};
    const min = Number(slots.waitMinutesMin);
    const max = Number(slots.waitMinutesMax);
    const eta = document.createElement("p");
    eta.className = "capability-wait-eta";
    if (Number.isFinite(min) && Number.isFinite(max) && min > 0 && max >= min) {
      eta.textContent = min === max
        ? t("readinessWaitExact", { minutes: Math.round(min) })
        : t("readinessWaitRange", { min: Math.round(min), max: Math.round(max) });
    } else {
      eta.textContent = t("readinessWaitUnknown");
    }
    card.append(eta);
    const keep = document.createElement("p");
    keep.className = "capability-wait-note";
    keep.textContent = t("capabilityWaitKeep");
    card.append(keep);
    const actions = document.createElement("div");
    actions.className = "capability-wait-actions";
    const snapshot = document.createElement("button");
    snapshot.type = "button";
    snapshot.className = "secondary-button first-look-wait-action";
    snapshot.dataset.action = "open-first-snapshot";
    snapshot.textContent = t("readinessOpenSnapshot");
    snapshot.addEventListener("click", () => {
      void openStorePage("/ai#first-report", t("readinessOpenSnapshot"));
    });
    actions.append(snapshot);
    const question = message.question || state.messages
      .slice(0, state.messages.indexOf(message))
      .reverse()
      .find((entry) => entry?.role === "user")?.text || "";
    const saved = state.firstLookReminder;
    if (question && state.session?.store) {
      const mine = saved && saved.question === question;
      const remind = document.createElement("button");
      remind.type = "button";
      remind.className = "secondary-button secondary-button--quiet first-look-wait-action";
      remind.dataset.action = "remind-first-look";
      remind.dataset.messageId = message.id;
      remind.textContent = t(mine ? (saved.state === "ready" ? "remindReadyButton" : "remindSavedButton") : "remindMeButton");
      remind.disabled = Boolean(mine);
      actions.append(remind);
    }
    card.append(actions);
    body.append(card);
    li.append(body);
    return li;
  }
  if (message.command && typeof message.command === "object") {
    body.append(renderCommandCard(message));
    li.append(body);
    return li;
  }
  const parts = Array.isArray(response?.parts)
    ? response.parts.filter((part) => part && typeof part.answer === "string" && part.answer.trim())
    : [];

  if (parts.length) {
    parts.forEach((part, index) => {
      const partEl = document.createElement("div");
      partEl.className = "answer-part";
      if (parts.length > 1) {
        const q = document.createElement("p");
        q.className = "part-question";
        q.textContent = part.question ? part.question : String(index + 1);
        partEl.append(q);
      }
      const briefs = response ? renderAnswerBriefs({ ...response, ...part }, base, answerLang) : null;
      if (briefs) {
        partEl.append(briefs.element);
        usedBrief = true;
        const leftovers = leftoverCards(part.cards, briefs.briefs);
        if (leftovers.length) appendResponseExtras(partEl, { cards: leftovers, table: part.table }, base, part.answer);
      } else {
        const md = document.createElement("div");
        md.className = "md";
        renderMarkdown(md, part.answer, { base });
        partEl.append(md);
        appendResponseExtras(partEl, { cards: part.cards, table: part.table }, base);
      }
      body.append(partEl);
    });
  } else {
    const needsClarification = Boolean(response?.clarificationRequired && response?.clarifyingQuestion);
    const answerText = needsClarification
      ? String(response.clarifyingQuestion)
      : normalizeAssistantAnswerText(response, message.text || response?.answer || "", answerLang);
    let displayedText = answerText;
    if (!needsClarification && response?.ui?.route && response.ui.view && /^(opened\b|已打开)/i.test(answerText.trim())) {
      displayedText = t("readyToOpenView", { view: columnLabel(response.ui.view) });
    }
    const briefs = response ? renderAnswerBriefs({ ...response, answer: displayedText }, base, answerLang) : null;
    if (briefs) {
      body.append(briefs.element);
      usedBrief = true;
      const leftovers = leftoverCards(response.cards, briefs.briefs);
      if (leftovers.length) appendResponseExtras(body, { cards: leftovers, table: response.table }, base, answerText);
    } else {
      const md = document.createElement("div");
      md.className = "md";
      renderMarkdown(md, displayedText, { base });
      body.append(md);
      if (response) appendResponseExtras(body, response, base, answerText);
    }
  }

  if (response) {
    appendReportLink(body, response, base);
    appendFollowUps(body, response);
  }

  const writeRequests = Array.isArray(response?.writeRequests) ? response.writeRequests : [];
  if (writeRequests.length) {
    const notice = document.createElement("div");
    notice.className = "action-notice";
    notice.innerHTML = '<svg class="icon icon--small" aria-hidden="true"><use href="#icon-info"></use></svg>';
    const text = document.createElement("span");
    text.textContent = t("suggestedActions");
    notice.append(text);
    body.append(notice);
  }

  if (!usedBrief && response && (response.dataAsOf || response.dataSource)) {
    const meta = document.createElement("div");
    meta.className = "message-meta";
    meta.innerHTML = '<svg class="icon icon--tiny" aria-hidden="true"><use href="#icon-shield"></use></svg>';
    const source = document.createElement("span");
    source.textContent = t("orithosStoreData");
    meta.append(source);
    if (response.dataAsOf) {
      const dot = document.createElement("span");
      dot.className = "meta-dot";
      dot.textContent = "·";
      const asOf = document.createElement("span");
      asOf.textContent = t("dataAsOf", {
        when: formatAsOf(response.dataAsOf, response.reportTimeZone, state.lang),
      });
      meta.append(dot, asOf);
    }
    body.append(meta);
  }

  const actions = document.createElement("div");
  actions.className = "message-actions";
  const copy = document.createElement("button");
  copy.type = "button";
  copy.className = "message-action";
  copy.dataset.action = "copy";
  copy.dataset.messageId = message.id;
  copy.setAttribute("aria-label", t("copy"));
  copy.innerHTML = '<svg class="icon icon--tiny" aria-hidden="true"><use href="#icon-copy"></use></svg>';
  const copyLabel = document.createElement("span");
  copyLabel.textContent = t("copy");
  copy.append(copyLabel);
  actions.append(copy);
  body.append(actions);

  li.append(body);
  return li;
}

function normalizeComparable(value) {
  return String(value || "").replace(/\s+/g, " ").trim().toLowerCase();
}

function summaryOverlapsParent(summary, parentText) {
  const a = normalizeComparable(summary);
  const b = normalizeComparable(parentText);
  if (!a || !b) return false;
  if (a === b) return true;
  const shorter = a.length <= b.length ? a : b;
  const longer = a.length <= b.length ? b : a;
  if (shorter.length < 80) return false;
  return longer.includes(shorter.slice(0, Math.min(180, shorter.length)));
}

function appendCtaLink(container, route, label, base) {
  const action = resolveStoreAction(state.session, route, label);
  if (!action) return false;
  const anchor = document.createElement("button");
  anchor.type = "button";
  anchor.className = "card-cta";
  anchor.dataset.action = "open-store";
  anchor.dataset.route = action.path;
  anchor.dataset.label = action.label || "";
  anchor.innerHTML = '<svg class="icon icon--tiny" aria-hidden="true"><use href="#icon-external"></use></svg>';
  const text = document.createElement("span");
  text.textContent = label || t("openInOrithos");
  anchor.append(text);
  container.append(anchor);
  return true;
}

function appendResponseExtras(container, response, base, parentText = "") {
  if (!response) return;
  const linkedRoutes = appendCards(container, response.cards, base, parentText);
  if (response.ui?.route && !linkedRoutes.has(response.ui.route)) {
    const label = response.ui.view
      ? t("openInOrithosView", { view: columnLabel(response.ui.view) })
      : t("openInOrithos");
    appendCtaLink(container, response.ui.route, label, base);
  }
  appendTable(container, response.table);
}

function appendCards(container, cards, base, parentText = "") {
  const linkedRoutes = new Set();
  if (!Array.isArray(cards) || !cards.length) return linkedRoutes;
  for (const card of cards) {
    if (!card || typeof card !== "object" || !card.title) continue;
    const section = document.createElement("section");
    section.className = "answer-card";

    const head = document.createElement("div");
    head.className = "answer-card-head";
    const title = document.createElement("strong");
    title.className = "answer-card-title";
    title.textContent = String(card.title);
    head.append(title);
    if (card.type) {
      const eyebrow = document.createElement("span");
      eyebrow.className = "answer-card-eyebrow";
      eyebrow.textContent = columnLabel(card.type);
      head.append(eyebrow);
    }
    section.append(head);

    const summaryText = String(card.summary || "");
    const showSummary = Boolean(summaryText) && !summaryOverlapsParent(summaryText, parentText);
    if (showSummary) {
      const summary = document.createElement("div");
      summary.className = "md";
      renderMarkdown(summary, summaryText, { base });
      section.append(summary);
    }

    const items = Array.isArray(card.items) ? card.items.slice(0, 5).map(cardItemLines) : [];
    const duplicateSource = showSummary ? summaryText : String(parentText || "");
    const visibleItems = items.filter((item) => item.title
      && !(duplicateSource && duplicateSource.includes(item.title)));
    if (visibleItems.length) {
      const list = document.createElement("ul");
      list.className = "answer-card-items";
      for (const item of visibleItems.slice(0, 3)) {
        const li = document.createElement("li");
        li.className = "answer-card-item";
        const main = document.createElement("span");
        main.textContent = item.title;
        li.append(main);
        if (item.details.length) {
          const detail = document.createElement("small");
          detail.textContent = item.details.join(" · ");
          li.append(detail);
        }
        list.append(li);
      }
      section.append(list);
    } else if (!showSummary && !summaryText) {
      const empty = document.createElement("p");
      empty.className = "answer-card-empty";
      empty.textContent = card.emptyReason ? String(card.emptyReason) : t("cardEmpty");
      section.append(empty);
    }
    if (card.cta?.route && appendCtaLink(section, card.cta.route, card.cta.label || t("openInOrithos"), base)) {
      linkedRoutes.add(card.cta.route);
    }
    container.append(section);
  }
  return linkedRoutes;
}

function rowValue(row, column, index, totalColumns) {
  if (!row || typeof row !== "object") return undefined;
  if (Object.prototype.hasOwnProperty.call(row, column)) return row[column];
  const lower = column.toLowerCase();
  const found = Object.keys(row).find((key) => key.toLowerCase() === lower);
  if (found !== undefined) return row[found];
  const values = Object.values(row);
  if (values.length === totalColumns && index < values.length) return values[index];
  return undefined;
}

function appendTable(container, table) {
  if (!table || !Array.isArray(table.columns) || !Array.isArray(table.rows)) return;
  const columns = table.columns.map(String).filter(Boolean);
  if (!columns.length || !table.rows.length) return;

  const wrap = document.createElement("div");
  wrap.className = "table-wrap";
  wrap.tabIndex = 0;
  wrap.setAttribute("role", "region");
  wrap.setAttribute("aria-label", t("tableCaption"));

  const tableEl = document.createElement("table");
  tableEl.className = "answer-table";
  const caption = document.createElement("caption");
  caption.className = "sr-only";
  caption.textContent = t("tableCaption");
  tableEl.append(caption);

  const thead = document.createElement("thead");
  const headRow = document.createElement("tr");
  for (const column of columns) {
    const th = document.createElement("th");
    th.scope = "col";
    th.textContent = columnLabel(column);
    headRow.append(th);
  }
  thead.append(headRow);

  const tbody = document.createElement("tbody");
  for (const row of table.rows.slice(0, MAX_VISIBLE_TABLE_ROWS)) {
    const tr = document.createElement("tr");
    columns.forEach((column, index) => {
      const raw = rowValue(row, column, index, columns.length);
      const td = document.createElement("td");
      td.textContent = formatCell(raw, state.lang);
      td.title = td.textContent;
      if (typeof raw === "number") td.classList.add("is-numeric");
      tr.append(td);
    });
    tbody.append(tr);
  }
  tableEl.append(thead, tbody);
  wrap.append(tableEl);

  const totalRows = Number.isFinite(Number(table.totalRows)) ? Number(table.totalRows) : table.rows.length;
  if (totalRows > MAX_VISIBLE_TABLE_ROWS) {
    const more = document.createElement("p");
    more.className = "table-more";
    more.textContent = t("moreRows", { count: totalRows - MAX_VISIBLE_TABLE_ROWS });
    wrap.append(more);
  }
  container.append(wrap);
}

function renderErrorMessage(message) {
  const li = document.createElement("li");
  li.className = "message message--error";
  li.setAttribute("role", "alert");
  const text = document.createElement("span");
  text.className = "error-text";
  text.textContent = message.text || t("errorGeneric");
  li.append(text);
  if (message.retryQuestion) {
    const retry = document.createElement("button");
    retry.type = "button";
    retry.className = "retry-button";
    retry.dataset.action = "retry";
    retry.dataset.messageId = message.id;
    retry.textContent = t("retry");
    li.append(retry);
  }
  return li;
}

function thinkingText() {
  const elapsed = Date.now() - state.requestStartedAt;
  if (elapsed < 4500) return t("thinking0");
  if (elapsed < 13000) return t("thinking1");
  return t("thinking2");
}

function renderThinkingItem() {
  const li = document.createElement("li");
  li.id = "thinking-row";
  li.className = "message message--thinking";
  li.setAttribute("role", "status");
  const dots = document.createElement("span");
  dots.className = "typing-dots";
  dots.setAttribute("aria-hidden", "true");
  dots.innerHTML = "<span></span><span></span><span></span>";
  const text = document.createElement("span");
  text.id = "thinking-text";
  text.textContent = thinkingText();
  li.append(dots, text);
  return li;
}

function renderMessages() {
  els.messageList.replaceChildren();
  const pending = !state.busy ? sanitizeTurnRequest(state.pending) : null;
  const visible = pending ? [...state.messages, {
    id: "pending-turn",
    role: "error",
    text: t("responseInterrupted"),
    retryQuestion: pending.question,
    retryRequest: pending,
    createdAt: state.pending?.startedAt || Date.now(),
  }] : state.messages;
  for (const message of visible) els.messageList.append(renderMessage(message));
  if (state.busy) els.messageList.append(renderThinkingItem());
  const hasContent = visible.length > 0 || state.busy;
  els.emptyState.hidden = hasContent;
  els.chatScroll.classList.toggle("has-messages", hasContent);
  renderReadiness();
  renderPosPrompt();
  updateBusyUI();
}

function scrollToBottom(behavior = prefersReducedMotion() ? "auto" : "smooth") {
  requestAnimationFrame(() => {
    els.chatScroll.scrollTo({ top: els.chatScroll.scrollHeight, behavior });
  });
}

function scrollToLatestAnswer(behavior = prefersReducedMotion() ? "auto" : "smooth") {
  requestAnimationFrame(() => {
    const answers = els.messageList.querySelectorAll(".message--assistant");
    const last = answers[answers.length - 1];
    if (!last) {
      scrollToBottom(behavior);
      return;
    }
    // A short answer still reveals the question above it. When a structured
    // answer is taller than the chat viewport (typically 320px wide), start at
    // its heading instead of dropping the reader at the bottom of the card.
    const scrollerRect = els.chatScroll.getBoundingClientRect();
    const answerRect = last.getBoundingClientRect();
    if (answerRect.height <= els.chatScroll.clientHeight - 24) {
      scrollToBottom(behavior);
      return;
    }
    const top = els.chatScroll.scrollTop + answerRect.top - scrollerRect.top - 12;
    els.chatScroll.scrollTo({ top: Math.max(0, top), behavior });
  });
}

/* ---------- Sending ---------- */

function errorKeyForChat(error) {
  if (error instanceof OrithosApiError) {
    if (error.kind === "network") return "errorNetwork";
    if (error.kind === "timeout") return "errorTimeout";
    if (error.kind === "disabled") return "errorDisabled";
    if (error.kind === "ai_not_ready") return "errorAiNotReady";
    if (error.kind === "ai_trial_ended") return "errorTrialEnded";
    if (error.kind === "ai_in_progress") return "errorTurnInProgress";
    if (error.kind === "turn_conflict") return "errorTurnConflict";
    if (error.kind === "forbidden") return "errorForbidden";
    if (error.kind === "auth") return "errorSessionExpired";
    if (error.kind === "invalid") return "errorQuestionTooLong";
    if (error.kind === "server") return "errorServer";
  }
  return "errorGeneric";
}

function trimThread() {
  if (state.messages.length > MAX_THREAD_MESSAGES) {
    state.messages = state.messages.slice(-MAX_THREAD_MESSAGES);
  }
}

async function persistChat() {
  if (!state.session?.store) return;
  await saveChat(state.session.store, state.threadId, state.messages, state.pending).catch(() => {});
}

async function sendQuestion(rawQuestion, { addUser = true, retryRequest = null, errorMessageId = null } = {}) {
  if (state.busy || state.voicePhase !== "idle" || state.view !== "chat" || !state.session) return;
  const question = String(rawQuestion ?? "").trim();
  if (!question) {
    showToast(t("errorQuestionEmpty"));
    return;
  }
  if (question.length > MAX_QUESTION_LENGTH) {
    showToast(t("errorQuestionTooLong"));
    return;
  }
  const requestedRetry = retryRequest ? sanitizeTurnRequest(retryRequest) : null;
  if (retryRequest && !requestedRetry) {
    showToast(t("errorTurnConflict"));
    return;
  }
  if (!requestedRetry && state.pending) {
    showToast(t("responseInterrupted"));
    return;
  }
  const store = state.session.store;
  const result = await withChatLock(store, async () => {
    if (state.busy || state.voicePhase !== "idle" || state.view !== "chat"
      || !state.session || state.session.store !== store) return;
    const latest = await loadChat(store).catch(() => null);
    if (!latest || !state.session || state.session.store !== store || state.busy) return;
    applyStoredChat(latest, state.session);
    if (requestedRetry) {
      if (state.pending && state.pending.clientTurnId !== requestedRetry.clientTurnId) {
        renderMessages();
        showToast(t("responseInterrupted"));
        return;
      }
      if (errorMessageId && !state.messages.some((message) => message.id === errorMessageId && message.role === "error")) {
        renderMessages();
        return;
      }
    } else if (state.pending) {
      renderMessages();
      showToast(t("responseInterrupted"));
      return;
    }

    const request = requestedRetry || {
      question,
      threadId: state.threadId,
      clientTurnId: newTurnId(),
      responseLanguage: normalizeAnswerPreference(state.prefs.answerLanguage),
      responseLength: state.prefs.responseLength || "standard",
    };
    if (errorMessageId) {
      const index = state.messages.findIndex((message) => message.id === errorMessageId && message.role === "error");
      if (index >= 0) state.messages.splice(index, 1);
    }
    markSafetyNotesSeen();
    if (addUser) {
      state.messages.push({ id: uid("u"), role: "user", text: request.question, createdAt: Date.now() });
      trimThread();
    }

    // Web POS write-command parity: a pending preview is confirmed by typing
    // the confirmation phrase, and write-like text goes to the server-held
    // command preview instead of the read-only assistant endpoint. Neither
    // branch executes a write locally; the backend owns permissions/execution.
    const commandText = String(request.question || "").trim();
    const pendingPreview = state.messages
      .filter((entry) => entry?.role === "assistant" && entry.command
        && effectiveCommandStatus(entry.command) === "PREVIEWED")
      .map((entry) => entry.command)
      .pop() || null;
    const confirmingCommand = Boolean(pendingPreview && isCommandConfirmation(commandText));
    const preparingCommand = !requestedRetry && !confirmingCommand
      && looksLikeAssistantWriteCommand(commandText)
      && !operationsPreviewIntent(commandText);
    if (confirmingCommand || preparingCommand) {
      const targetMessage = pendingPreview
        ? state.messages.find((entry) => entry?.role === "assistant"
          && entry.command?.commandId === pendingPreview.commandId)
        : null;
      if (targetMessage) delete targetMessage.commandError;
      state.busy = true;
      state.requestStartedAt = Date.now();
      const commandController = new AbortController();
      state.abortController = commandController;
      els.composerInput.value = "";
      autosizeComposer();
      updateBusyUI();
      renderMessages();
      scrollToBottom();
      await persistChat();
      try {
        const data = confirmingCommand
          ? await withSessionRecovery(commandController.signal, (session, signal) => confirmCommand(session, {
            commandId: pendingPreview.commandId,
            confirmationText: commandText,
            confirmationMode: "TEXT",
            expectedVersion: pendingPreview.version,
          }, { signal }))
          : await withSessionRecovery(commandController.signal, (session, signal) => parseCommand(session, {
            text: commandText,
            threadId: state.threadId,
          }, { signal }));
        if (!state.session || state.session.store !== store || state.abortController !== commandController) return;
        const command = compactCommandResponse(data);
        if (confirmingCommand) {
          if (targetMessage && command) {
            targetMessage.command = command;
            targetMessage.text = command.summary;
            delete targetMessage.commandError;
          }
        } else if (command) {
          state.messages.push({
            id: uid("a"),
            role: "assistant",
            text: command.summary,
            command,
            createdAt: Date.now(),
          });
          trimThread();
          state.hasHadAnswer = true;
        }
        await persistChat();
      } catch (error) {
        if (error instanceof SessionEndedError) {
          // endSession already cleared the chat and moved the UI back to sign-in.
        } else if (isSessionExpiredError(error)) {
          await endSession({ reason: "expired" });
        } else if (confirmingCommand && targetMessage) {
          targetMessage.commandError = commandErrorText(error, "confirm", state.lang);
          await persistChat();
          announce(t("requestFailedAnnouncement"));
        } else {
          state.messages.push({
            id: uid("a"),
            role: "assistant",
            text: commandErrorText(error, "parse", state.lang),
            createdAt: Date.now(),
          });
          trimThread();
          await persistChat();
          announce(t("requestFailedAnnouncement"));
        }
      } finally {
        if (state.abortController === commandController) state.abortController = null;
        state.busy = false;
        state.requestStartedAt = 0;
        updateBusyUI();
        if (state.view === "chat" && state.session?.store === store) {
          renderMessages();
          scrollToBottom();
          els.composerInput.focus({ preventScroll: true });
        }
      }
      return;
    }

    const retryMeta = sanitizeTurnRequest(request);
    state.pending = {
      ...request,
      userId: state.session.user?.id ?? null,
      startedAt: Date.now(),
    };
    state.busy = true;
    state.requestStartedAt = Date.now();
    const controller = new AbortController();
    state.abortController = controller;
    els.composerInput.value = "";
    autosizeComposer();
    updateBusyUI();
    renderMessages();
    scrollToBottom();
    startThinkingTicker();
    await persistChat();

    let waitingQuestion = null;
    try {
      const data = await askWithRecovery(request, controller.signal);
      if (!state.session || state.session.store !== store || state.abortController !== controller) return;
      const response = storageSafeResponse(data) || { answer: String(data?.answer || "") };
      let text = response.answer || "";
      if (!text && Array.isArray(response.parts)) {
        text = response.parts.map((part) => part.answer).filter(Boolean).join("\n\n");
      }
      const waitingReply = response.intent === "first_look_wait" || data?.intent === "first_look_wait";
      state.pending = null;
      state.messages.push({
        id: uid("a"),
        role: "assistant",
        text,
        response,
        answerLanguage: resolveAnswerLanguage(request.responseLanguage, request.question),
        createdAt: Date.now(),
      });
      if (!waitingReply) {
        state.hasHadAnswer = true;
        if (response.threadId) state.threadId = response.threadId;
      } else {
        // A capability wait is not a failed question. Put it back in the
        // composer so the owner can edit it later or use it when reminded.
        waitingQuestion = request.question;
      }
      trimThread();
      await persistChat();
      announce(t(waitingReply ? "waitingReplyAnnouncement" : "answerReceived"));
      if (waitingReply) void refreshReadiness({ quiet: true });
    } catch (error) {
      if (error instanceof SessionEndedError) {
        // endSession already cleared the chat and moved the UI back to sign-in.
      } else if (isSessionExpiredError(error)) {
        await endSession({ reason: "expired" });
      } else {
        const conflict = error instanceof OrithosApiError && error.kind === "turn_conflict";
        const aborted = (error instanceof OrithosApiError && error.kind === "aborted")
          || error?.name === "AbortError" || error?.code === 20;
        const retry = conflict ? {} : {
          retryQuestion: request.question,
          retryRequest: retryMeta,
        };
        state.pending = null;
        state.messages.push({
          id: uid("e"),
          role: "error",
          text: t(aborted ? "responseStopped" : errorKeyForChat(error)),
          ...retry,
          createdAt: Date.now(),
        });
        await persistChat();
        if (!aborted) announce(t("requestFailedAnnouncement"));
      }
    } finally {
      if (state.abortController === controller) state.abortController = null;
      state.busy = false;
      state.requestStartedAt = 0;
      stopThinkingTicker();
      if (waitingQuestion && state.session?.store === store && !els.composerInput.value.trim()) {
        els.composerInput.value = waitingQuestion;
        autosizeComposer();
        updateSendState();
      }
      updateBusyUI();
      if (state.view === "chat" && state.session?.store === store) {
        renderMessages();
        if (state.messages[state.messages.length - 1]?.role === "assistant") scrollToLatestAnswer();
        else scrollToBottom();
        els.composerInput.focus({ preventScroll: true });
      }
    }
  }, { ifAvailable: true });
  if (!result.acquired) showToast(t("errorWindowBusy"));
}

async function handleCommandAction(messageId, action) {
  if (action !== "confirm" && action !== "cancel") return;
  if (state.busy || state.voicePhase !== "idle" || state.view !== "chat" || !state.session) return;
  const store = state.session.store;
  const result = await withChatLock(store, async () => {
    if (state.busy || state.voicePhase !== "idle" || state.view !== "chat"
      || !state.session || state.session.store !== store) return;
    const latest = await loadChat(store).catch(() => null);
    if (!latest || !state.session || state.session.store !== store || state.busy) return;
    applyStoredChat(latest, state.session);
    if (state.pending) {
      renderMessages();
      showToast(t("responseInterrupted"));
      return;
    }
    const message = state.messages.find((entry) => entry?.role === "assistant" && entry.id === messageId);
    if (!message?.command) return;
    const command = message.command;
    if (effectiveCommandStatus(command) !== "PREVIEWED") {
      renderMessages();
      return;
    }
    if (action === "confirm" && !commandRequiresConfirmation(command)) return;
    delete message.commandError;
    state.busy = true;
    state.requestStartedAt = Date.now();
    const controller = new AbortController();
    state.abortController = controller;
    updateBusyUI();
    renderMessages();
    await persistChat();
    try {
      const data = action === "confirm"
        ? await withSessionRecovery(controller.signal, (session, signal) => confirmCommand(session, {
          commandId: command.commandId,
          confirmationText: commandConfirmationText(command, state.lang),
          confirmationMode: "TEXT",
          expectedVersion: command.version,
        }, { signal }))
        : await withSessionRecovery(controller.signal, (session, signal) => cancelCommand(session, command.commandId, { signal }));
      if (!state.session || state.session.store !== store || state.abortController !== controller) return;
      const next = compactCommandResponse(data);
      if (next) {
        message.command = next;
        message.text = next.summary;
        delete message.commandError;
      }
      await persistChat();
    } catch (error) {
      if (error instanceof SessionEndedError) {
        // endSession already handled the sign-in transition.
      } else if (isSessionExpiredError(error)) {
        await endSession({ reason: "expired" });
      } else {
        message.commandError = commandErrorText(error, action === "confirm" ? "confirm" : "cancel", state.lang);
        await persistChat();
        showToast(message.commandError);
        announce(t("requestFailedAnnouncement"));
      }
    } finally {
      if (state.abortController === controller) state.abortController = null;
      state.busy = false;
      state.requestStartedAt = 0;
      updateBusyUI();
      if (state.view === "chat" && state.session?.store === store) {
        renderMessages();
        scrollToBottom();
        els.composerInput.focus({ preventScroll: true });
      }
    }
  }, { ifAvailable: true });
  if (!result.acquired) showToast(t("errorWindowBusy"));
}

function startThinkingTicker() {
  stopThinkingTicker();
  const tick = () => {
    const text = $("#thinking-text");
    if (text) text.textContent = thinkingText();
  };
  tick();
  state.thinkingTimer = window.setInterval(tick, 2000);
}

function stopThinkingTicker() {
  if (state.thinkingTimer) {
    window.clearInterval(state.thinkingTimer);
    state.thinkingTimer = null;
  }
}

function autosizeComposer() {
  const input = els.composerInput;
  input.style.height = "auto";
  input.style.height = `${Math.min(Math.max(input.scrollHeight, 36), 132)}px`;
}

function updateSendState() {
  const hasText = els.composerInput.value.trim().length > 0;
  els.composerSend.disabled = state.busy ? false : !hasText || state.voicePhase !== "idle" || Boolean(state.pending);
  const label = t(state.busy ? "stop" : "send");
  els.composerSend.setAttribute("aria-label", label);
  els.composerSend.title = label;
  els.composerSendIcon.setAttribute("href", state.busy ? "#icon-stop" : "#icon-send");
}

function updateBusyUI() {
  const voiceActive = state.voicePhase !== "idle";
  const unfinished = Boolean(state.pending) && !state.busy;
  const locked = state.busy || voiceActive;
  document.body.classList.toggle("is-busy", state.busy);
  document.body.classList.toggle("is-voice-active", voiceActive);
  $$(".quick-card", els.quickGrid).forEach((card) => { card.disabled = locked || unfinished; });
  els.newChat.disabled = locked || state.messages.length === 0;
  updateSendState();
  updateVoiceUI();
}

function retryMessage(messageId) {
  if (state.busy) return;
  if (messageId === "pending-turn") {
    const request = sanitizeTurnRequest(state.pending);
    if (request) void sendQuestion(request.question, { addUser: false, retryRequest: request });
    return;
  }
  const index = state.messages.findIndex((message) => message.id === messageId && message.role === "error");
  if (index < 0) return;
  const request = retryRequestForMessage(state.messages[index], {
    responseLanguage: normalizeAnswerPreference(state.prefs.answerLanguage),
    responseLength: state.prefs.responseLength || "standard",
  });
  if (!request) return;
  void sendQuestion(request.question, { addUser: false, retryRequest: request, errorMessageId: messageId });
}

async function copyMessageAnswer(messageId) {
  const message = state.messages.find((item) => item.id === messageId && item.role === "assistant");
  if (!message) return;
  const text = message.response?.answer || message.text || "";
  try {
    await navigator.clipboard.writeText(text);
    showToast(t("copied"));
  } catch {
    showToast(t("copyFailed"));
  }
}

async function startNewChat() {
  if (state.busy || state.voicePhase !== "idle" || !state.session) return;
  if (!state.messages.length && !state.pending) return;
  const store = state.session.store;
  const result = await withChatLock(store, async () => {
    if (state.busy || state.voicePhase !== "idle" || !state.session || state.session.store !== store) return;
    try {
      await clearChat(store);
    } catch {
      showToast(t("errorGeneric"));
      return;
    }
    state.messages = [];
    state.threadId = null;
    state.pending = null;
    state.hasHadAnswer = false;
    renderMessages();
    updateHeader();
    scrollToBottom("auto");
    els.composerInput.focus({ preventScroll: true });
  }, { ifAvailable: true });
  if (!result.acquired) showToast(t("errorWindowBusy"));
}

/* ---------- Settings and optional POS launcher ---------- */

function openSettings() {
  if (!state.session) return;
  closeToast();
  renderSettings();
  if (typeof els.settingsDialog.showModal === "function") {
    els.settingsDialog.showModal();
    requestAnimationFrame(() => els.closeSettings.focus({ preventScroll: true }));
  }
}

function closeDialog() {
  if (els.settingsDialog.open) els.settingsDialog.close();
  if (els.dialogToast) {
    els.dialogToast.hidden = true;
    if (state.dialogToastTimer) {
      window.clearTimeout(state.dialogToastTimer);
      state.dialogToastTimer = null;
    }
  }
}

function renderSettings() {
  if (!state.session) return;
  const user = state.session.user || {};
  const name = user.name || user.username || t("storeFallbackName");
  els.settingsAvatar.textContent = initialFor(name, "O");
  els.settingsName.textContent = name;
  els.settingsHandle.textContent = `@${user.username || "account"} · ${state.session.store}.orithos.com.au`;

  $$("[data-set-language]", els.settingsDialog).forEach((button) => {
    button.setAttribute("aria-pressed", String(button.dataset.setLanguage === state.lang));
  });
  $$("[data-set-answer-language]", els.settingsDialog).forEach((button) => {
    button.setAttribute("aria-pressed", String(
      button.dataset.setAnswerLanguage === normalizeAnswerPreference(state.prefs.answerLanguage)));
  });
  els.answerLength.value = state.prefs.responseLength || "standard";
  els.openFullAssistant.title = t("openFullAssistantHint");
  renderCurrentSite();
  renderEnabledSites();
}

function siteReasonText(reason) {
  return reason === "orithos" ? "currentSiteOrithos" : "currentSiteUnsupported";
}

function renderCurrentSite() {
  const site = state.activeSite;
  els.currentSiteHost.textContent = site?.hostname || "—";
  els.toggleSite.hidden = true;
  els.currentSiteNote.hidden = true;
  if (!site) {
    els.currentSiteNote.textContent = t("currentSiteUnsupported");
    els.currentSiteNote.hidden = false;
    return;
  }
  if (!site.canOffer) {
    els.currentSiteNote.textContent = t(siteReasonText(site.reason));
    els.currentSiteNote.hidden = false;
    return;
  }
  const enabled = state.enabledSites.includes(site.pattern);
  els.toggleSite.hidden = false;
  els.toggleSite.disabled = state.siteBusy;
  els.toggleSite.dataset.enabled = enabled ? "true" : "false";
  els.toggleSiteLabel.textContent = t(enabled ? "removeFromSite" : "enableOnSite");
}

function renderEnabledSites() {
  els.enabledSitesList.replaceChildren();
  for (const pattern of state.enabledSites) {
    const host = hostFromPattern(pattern);
    const li = document.createElement("li");
    li.className = "enabled-site";
    const label = document.createElement("span");
    label.textContent = host;
    const button = document.createElement("button");
    button.type = "button";
    button.className = "remove-site";
    button.dataset.removeSite = pattern;
    button.setAttribute("aria-label", t("removeSite", { site: host }));
    button.title = t("removeSite", { site: host });
    button.innerHTML = '<svg class="icon icon--small" aria-hidden="true"><use href="#icon-trash"></use></svg>';
    li.append(label, button);
    els.enabledSitesList.append(li);
  }
  els.enabledSitesEmpty.hidden = state.enabledSites.length > 0;
}

async function refreshActiveTab() {
  let tab = null;
  try {
    const tabs = await chrome.tabs.query({ active: true, currentWindow: true });
    tab = tabs[0] || null;
  } catch {
    tab = null;
  }
  state.activeTab = tab;
  if (!tab) {
    state.activeSite = null;
  } else {
    const rawUrl = tab.url || tab.pendingUrl || "";
    if (!rawUrl) {
      state.activeSite = { url: "", hostname: "", pattern: null, canOffer: false, reason: "unavailable" };
    } else {
      let hostname = "";
      try {
        hostname = new URL(rawUrl).hostname;
      } catch {
        hostname = "";
      }
      const pattern = permissionPatternForUrl(rawUrl);
      const canOffer = Boolean(pattern) && canOfferOverlayOnUrl(rawUrl);
      state.activeSite = {
        url: rawUrl,
        hostname,
        pattern,
        canOffer,
        reason: canOffer ? null : (isOrithosOwnedHost(hostname) ? "orithos" : "unsupported"),
      };
    }
  }
  if (els.settingsDialog.open) renderCurrentSite();
  syncReturnPosWithActiveTab(tab);
  renderPosPrompt();
}

async function refreshEnabledSites() {
  try {
    const stored = await chrome.storage.local.get(ENABLED_SITES_KEY);
    state.enabledSites = cleanEnabledSites(stored[ENABLED_SITES_KEY]);
  } catch {
    state.enabledSites = [];
  }
}

async function saveEnabledSites(next) {
  state.enabledSites = cleanEnabledSites(next);
  try {
    await chrome.storage.local.set({ [ENABLED_SITES_KEY]: state.enabledSites });
  } catch {
    // The in-memory list is still useful for this panel session.
  }
  if (els.settingsDialog.open) renderEnabledSites();
}

async function syncBackgroundSites() {
  try {
    await chrome.runtime.sendMessage({ type: "ORITHOS_SYNC_SITE_SCRIPTS" });
  } catch {
    // Registration is also reconciled when the service worker next starts.
  }
}

async function toggleCurrentSite() {
  const site = state.activeSite;
  const pattern = site?.pattern;
  if (!pattern || !site?.canOffer) {
    showToast(t("permissionUnavailable"));
    return;
  }
  if (state.siteBusy) return;
  state.siteBusy = true;
  renderCurrentSite();

  if (state.enabledSites.includes(pattern)) {
    try {
      await chrome.permissions.remove({ origins: [pattern] });
    } catch {
      // If Chrome already dropped the permission, still clean the list.
    }
    await saveEnabledSites(state.enabledSites.filter((item) => item !== pattern));
    await syncBackgroundSites();
    if (typeof state.activeTab?.id === "number") {
      try {
        await chrome.tabs.sendMessage(state.activeTab.id, { type: "ORITHOS_REMOVE_LAUNCHER" });
      } catch {
        // The page may have navigated or never received the launcher.
      }
    }
    state.siteBusy = false;
    if (els.settingsDialog.open) renderSettings();
    renderPosPrompt();
    showToast(t("siteRemovedToast"));
    return;
  }

  let granted = false;
  try {
    // Called synchronously from the click handler, before any other await.
    granted = await chrome.permissions.request({ origins: [pattern] });
  } catch {
    granted = false;
  }
  if (!granted) {
    state.siteBusy = false;
    if (els.settingsDialog.open) renderCurrentSite();
    renderPosPrompt();
    showToast(t("permissionDeniedToast"));
    return;
  }

  await saveEnabledSites([...state.enabledSites, pattern]);
  await syncBackgroundSites();
  if (typeof state.activeTab?.id === "number") {
    try {
      await chrome.scripting.executeScript({
        target: { tabId: state.activeTab.id },
        files: ["content/content.js"],
      });
    } catch {
      // The registered content script will appear on the next page load.
    }
  }
  state.siteBusy = false;
  if (els.settingsDialog.open) renderSettings();
  renderPosPrompt();
  showToast(t("siteEnabledToast"));
}

async function removeSite(pattern) {
  if (state.siteBusy || !state.enabledSites.includes(pattern)) return;
  state.siteBusy = true;
  if (els.settingsDialog.open) renderSettings();
  try {
    await chrome.permissions.remove({ origins: [pattern] });
  } catch {
    // Clean up the visible list even if Chrome already forgot the origin.
  }
  await saveEnabledSites(state.enabledSites.filter((item) => item !== pattern));
  await syncBackgroundSites();
  if (typeof state.activeTab?.id === "number" && state.activeSite?.pattern === pattern) {
    try {
      await chrome.tabs.sendMessage(state.activeTab.id, { type: "ORITHOS_REMOVE_LAUNCHER" });
    } catch {
      // No launcher on the current page.
    }
  }
  state.siteBusy = false;
  if (els.settingsDialog.open) renderSettings();
  renderPosPrompt();
  showToast(t("siteRemovedToast"));
}

function renderReturnBanner() {
  const show = Boolean(state.session && state.returnPos && state.view === "chat");
  document.body.dataset.returnTabId = state.returnPos ? String(state.returnPos.tabId) : "";
  els.returnBanner.hidden = !show;
  if (show) els.returnBannerText.textContent = t("returnBannerOpened");
}

function syncReturnPosWithActiveTab(tab) {
  if (!state.returnPos || !tab) return;
  if (tab.id === state.returnPos.tabId) {
    state.returnPos = null;
    renderReturnBanner();
    return;
  }
  // tabs.onActivated fires before a newly-created tab has its final URL.
  // Don't drop the return target on that transient blank state.
  if (!tab.url || /^(about:|chrome:|chrome-extension:)/i.test(tab.url)) return;
  let origin = "";
  try {
    origin = storeOrigin(state.returnPos.store);
  } catch {
    origin = "";
  }
  if (!origin || !tab.url.startsWith(`${origin}/`)) {
    state.returnPos = null;
    renderReturnBanner();
  }
}

async function returnToPos() {
  const returnPos = state.returnPos;
  if (!returnPos) return;
  try {
    await chrome.tabs.update(returnPos.tabId, { active: true });
  } catch {
    // The original POS tab was closed. Hide the stale action.
  }
  state.returnPos = null;
  renderReturnBanner();
}

/**
 * Opens or focuses an allowlisted page on the signed-in store's canonical
 * origin. The surrounding POS tab is remembered so the user can jump back
 * without finding it in the tab strip.
 */
async function openStorePage(route, label = "") {
  if (!state.session) {
    showToast(t("errorSessionExpired"));
    return false;
  }
  const action = resolveStoreAction(state.session, route, label);
  if (!action) {
    showToast(t("openStoreInvalidRoute"));
    return false;
  }
  const origin = new URL(action.url).origin;
  const current = state.activeTab;
  if (current && typeof current.id === "number" && !(current.url || "").startsWith(`${origin}/`)) {
    state.returnPos = {
      tabId: current.id,
      title: current.title || current.url || "POS",
      store: state.session.store,
    };
    renderReturnBanner();
  }

  const pattern = `${origin}/*`;
  try {
    if (!(await chrome.permissions.contains({ origins: [pattern] }))) {
      const granted = await chrome.permissions.request({ origins: [pattern] });
      if (!granted) {
        showToast(t("permissionDeniedToast"));
        return false;
      }
    }
  } catch {
    showToast(t("permissionDeniedToast"));
    return false;
  }

  try {
    const result = await chrome.runtime.sendMessage({
      type: "ORITHOS_OPEN_STORE",
      route,
      label,
      session: state.session,
      windowId: typeof current?.windowId === "number" ? current.windowId : undefined,
    });
    if (!result?.ok) {
      if (result?.error === "permission_denied") {
        showToast(t("permissionDeniedToast"));
      } else if (result?.error === "no_session") {
        showToast(t("errorSessionExpired"));
      } else {
        showToast(t("openStoreFailed"));
      }
      return false;
    }
    closeDialog();
    return true;
  } catch {
    showToast(t("openStoreFailed"));
    return false;
  }
}

async function openFullAssistant() {
  await openStorePage("/assistant", t("openFullAssistant"));
}

/* ---------- Toasts ---------- */

function closeToast() {
  if (state.toastTimer) {
    window.clearTimeout(state.toastTimer);
    state.toastTimer = null;
  }
  if (els.toast) els.toast.hidden = true;
}

function showToast(message) {
  if (!message) return;
  if (els.settingsDialog.open) {
    if (state.dialogToastTimer) window.clearTimeout(state.dialogToastTimer);
    els.dialogToast.textContent = message;
    els.dialogToast.hidden = false;
    state.dialogToastTimer = window.setTimeout(() => {
      els.dialogToast.hidden = true;
      state.dialogToastTimer = null;
    }, 3800);
    return;
  }
  closeToast();
  els.toast.textContent = message;
  els.toast.hidden = false;
  state.toastTimer = window.setTimeout(() => {
    els.toast.hidden = true;
    state.toastTimer = null;
  }, 3800);
}

function announce(message) {
  if (!els.srAnnouncer) return;
  els.srAnnouncer.textContent = "";
  window.setTimeout(() => { els.srAnnouncer.textContent = message; }, 30);
}

/* ---------- Events and boot ---------- */

// Keep the field showing only the editable store label. Pasting a full Orithos
// link drops the scheme, domain and path; typing elsewhere leaves the caret put.
function collapseStoreAddressInput(input) {
  const previous = input.value;
  const next = storeLabelFromInput(previous);
  if (next === previous) return;
  const caret = input.selectionStart;
  input.value = next;
  if (document.activeElement === input) {
    const position = next.length === previous.length && caret !== null ? caret : next.length;
    input.setSelectionRange(position, position);
  }
}

function clearFieldOnInput(field, input) {
  input.addEventListener("input", () => {
    setFieldError(field, null);
    if (!els.signinFormError.hidden) showFormError(null);
  });
}

// Passwords never accept spaces. Strip whitespace on every input event so
// pasted or autofilled values are cleaned too, and keep the caret in place
// after characters before it are removed.
function stripPasswordInputSpaces(input) {
  const previous = input.value;
  const next = stripPasswordWhitespace(previous);
  if (next === previous) return;
  const caret = input.selectionStart;
  const removedBeforeCaret = caret === null
    ? 0
    : previous.slice(0, caret).length - stripPasswordWhitespace(previous.slice(0, caret)).length;
  input.value = next;
  if (document.activeElement === input && caret !== null) {
    const position = Math.max(0, Math.min(next.length, caret - removedBeforeCaret));
    input.setSelectionRange(position, position);
  }
}

function bindEvents() {
  els.signinForm.addEventListener("submit", (event) => { void handleSignIn(event); });
  els.createWorkspace.addEventListener("click", () => { void startCreateWorkspace(); });
  els.existingStoreToggle.addEventListener("click", () => {
    setExistingStoreForm(els.signinForm.hidden);
  });
  els.reopenOnboarding.addEventListener("click", () => { void reopenOnboarding(); });
  els.cancelOnboarding.addEventListener("click", () => { void cancelOnboarding(); });
  els.passwordToggle.addEventListener("click", togglePasswordVisibility);
  els.passwordInput.addEventListener("keydown", (event) => {
    if (isPasswordSpaceKey(event.key)) event.preventDefault();
  });
  els.passwordInput.addEventListener("input", () => {
    stripPasswordInputSpaces(els.passwordInput);
  });
  els.storeInput.addEventListener("input", () => { collapseStoreAddressInput(els.storeInput); });
  els.storeInput.closest(".store-address-field")?.addEventListener("click", (event) => {
    if (event.target !== els.storeInput) els.storeInput.focus();
  });
  clearFieldOnInput("store", els.storeInput);
  clearFieldOnInput("username", els.usernameInput);
  clearFieldOnInput("password", els.passwordInput);

  els.newChat.addEventListener("click", () => { void startNewChat(); });
  els.openSettings.addEventListener("click", openSettings);
  els.closeSettings.addEventListener("click", closeDialog);
  els.settingsDialog.addEventListener("click", (event) => {
    if (event.target === els.settingsDialog) closeDialog();
  });
  els.signOut.addEventListener("click", () => { void handleSignOut(); });
  els.answerLength.addEventListener("change", () => {
    const value = ["concise", "standard", "detailed"].includes(els.answerLength.value)
      ? els.answerLength.value
      : "standard";
    state.prefs.responseLength = value;
    void savePrefs(state.prefs).catch(() => {});
  });
  $$("[data-set-language]", els.settingsDialog).forEach((button) => {
    button.addEventListener("click", () => { void setLanguage(button.dataset.setLanguage); });
  });
  $$("[data-set-answer-language]", els.settingsDialog).forEach((button) => {
    button.addEventListener("click", () => { void setAnswerLanguage(button.dataset.setAnswerLanguage); });
  });
  els.toggleSite.addEventListener("click", () => { void toggleCurrentSite(); });
  els.enabledSitesList.addEventListener("click", (event) => {
    const button = event.target.closest?.("[data-remove-site]");
    if (button) void removeSite(button.dataset.removeSite);
  });
  els.openFullAssistant.addEventListener("click", () => { void openFullAssistant(); });
  els.openConnections.addEventListener("click", () => {
    void openStorePage("/connections", t("dataConnections"));
  });
  els.dismissSafetyNotes.addEventListener("click", () => {
    markSafetyNotesSeen();
  });
  els.showSafetyNotes.addEventListener("click", () => {
    state.prefs.safetyNotesSeen = false;
    void savePrefs(state.prefs).catch(() => {});
    renderSafetyNotes();
    closeDialog();
  });
  els.returnToPos.addEventListener("click", () => { void returnToPos(); });
  els.posPromptEnable.addEventListener("click", () => { void toggleCurrentSite(); });
  els.posPromptDismiss.addEventListener("click", () => {
    state.posPromptHidden = true;
    renderPosPrompt();
  });

  els.composerForm.addEventListener("submit", (event) => {
    event.preventDefault();
    if (state.busy) {
      state.abortController?.abort();
      return;
    }
    if (state.voicePhase !== "idle") return;
    void sendQuestion(els.composerInput.value);
  });
  els.composerVoice.addEventListener("click", handleVoiceClick);
  els.voiceRetry.addEventListener("click", handleVoiceRetry);
  els.voiceCancel.addEventListener("click", handleVoiceCancel);
  els.composerInput.addEventListener("keydown", (event) => {
    if (event.key !== "Enter" || event.shiftKey || event.isComposing) return;
    event.preventDefault();
    if (state.busy || state.voicePhase !== "idle") return;
    if (!els.composerInput.value.trim()) {
      showToast(t("errorQuestionEmpty"));
      return;
    }
    els.composerForm.requestSubmit();
  });
  els.composerInput.addEventListener("input", () => {
    clearVoiceError();
    autosizeComposer();
    updateSendState();
  });
  els.messageList.addEventListener("click", (event) => {
    const action = event.target.closest?.("[data-action]");
    if (!action) return;
    if (action.dataset.action === "copy") void copyMessageAnswer(action.dataset.messageId);
    if (action.dataset.action === "retry") retryMessage(action.dataset.messageId);
    if (action.dataset.action === "open-store") {
      void openStorePage(action.dataset.route || "", action.dataset.label || "");
    }
    if (action.dataset.action === "follow-up") {
      const question = action.dataset.question || "";
      if (question.trim()) void sendQuestion(question);
    }
    if (action.dataset.action === "command-confirm") {
      void handleCommandAction(action.dataset.messageId || "", "confirm");
    }
    if (action.dataset.action === "command-cancel") {
      void handleCommandAction(action.dataset.messageId || "", "cancel");
    }
    if (action.dataset.action === "remind-first-look") {
      const message = state.messages.find((entry) => entry?.id === action.dataset.messageId);
      if (message) void saveFirstLookReminder(message);
    }
  });

  chrome.tabs.onActivated.addListener(() => {
    void refreshActiveTab();
    if (state.session?.user?.workspaceMode === "AI_ONLY") void refreshReadiness({ quiet: true });
  });
  chrome.tabs.onUpdated.addListener((tabId, changeInfo, tab) => {
    if (tab?.active && (changeInfo.url || changeInfo.status === "complete")) {
      void refreshActiveTab();
      if (state.session?.user?.workspaceMode === "AI_ONLY") void refreshReadiness({ quiet: true });
    }
  });
  window.addEventListener("focus", () => {
    if (state.session?.user?.workspaceMode === "AI_ONLY") void refreshReadiness({ quiet: true });
    if (state.voicePhase === "idle" && state.voiceErrorKey === "voiceDenied") {
      void getMicrophonePermission().then((permission) => {
        if (permission === "granted" && state.voicePhase === "idle" && state.voiceErrorKey === "voiceDenied") {
          state.voiceErrorKey = "";
          updateVoiceUI();
        }
      });
    }
  });
  chrome.runtime.onMessage.addListener(handleVoicePermissionBroadcast);
  chrome.storage.onChanged.addListener((changes, areaName) => {
    if (areaName === "local" && ENABLED_SITES_KEY in changes) {
      state.enabledSites = cleanEnabledSites(changes[ENABLED_SITES_KEY].newValue);
      if (els.settingsDialog.open) {
        renderCurrentSite();
        renderEnabledSites();
      }
      renderPosPrompt();
    }
    if (areaName === "session" && SESSION_KEY in changes) {
      const next = changes[SESSION_KEY].newValue || null;
      const change = reconcileSessionChange(state.session, next);
      if (change.type === "enter") {
        void enterChatWithSession(change.session, { alreadySaved: true });
      } else if (change.type === "adopt") {
        // The background alarm rotated the tokens for the same signed-in account.
        // Take the new credentials in place: do NOT reload the chat or clear state.busy.
        state.session = change.session;
      } else if (change.type === "ended" && state.session) {
        void endSession({ reason: "expired" });
      }
    }
    const store = state.session?.store;
    if (areaName === "session" && store && !state.busy && chatKey(store) in changes) {
      const next = changes[chatKey(store)].newValue;
      applyStoredChat(next || { messages: [], threadId: null, pending: null }, state.session);
      if (state.view === "chat") {
        renderMessages();
        updateHeader();
        scrollToBottom("auto");
      }
    }
    if (areaName === "local" && store && reminderKey(store) in changes) {
      const next = normalizeReminder(changes[reminderKey(store)].newValue);
      state.firstLookReminder = next;
      if (next?.state === "ready" && state.view === "chat" && state.session?.store === store
          && !els.composerInput.value.trim()) {
        els.composerInput.value = next.question;
        autosizeComposer();
        updateSendState();
      }
      if (state.view === "chat") renderMessages();
    }
  });
}

async function init() {
  bindEvents();
  try {
    await chrome.storage.session.setAccessLevel?.({ accessLevel: "TRUSTED_CONTEXTS" });
  } catch {
    // Access level defaults are safe in browsers without this API.
  }

  try {
    state.prefs = { ...state.prefs, ...(await loadPrefs()) };
  } catch {
    state.prefs = { ...state.prefs };
  }
  state.lang = resolveLanguage(state.prefs.language, navigator.language || "");
  applyI18n();
  renderQuickCards();
  await refreshEnabledSites();
  void refreshActiveTab();

  let session = null;
  try {
    session = await getSession();
  } catch {
    session = null;
  }

  if (session && typeof session.store === "string") {
    try {
      normalizeStoreAddress(session.store);
      await enterChatWithSession(session, { alreadySaved: true });
      if (sessionNeedsRefresh(session)) void refreshInBackground();
      return;
    } catch {
      state.session = null;
    }
  }

  state.session = null;
  {
    const adopted = await adoptFromWebsite({ lastStore: state.prefs.lastStore }).catch(() => null);
    if (adopted) {
      await enterChatWithSession(adopted, { alreadySaved: false });
      return;
    }
  }
  resetSigninStartUi();
  els.storeInput.value = state.prefs.lastStore || "";
  showView("signin");
  updateBusyUI();
  requestAnimationFrame(() => {
    els.createWorkspace.focus();
  });
}

void init();
