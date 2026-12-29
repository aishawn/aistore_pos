import { translate } from "./lib/i18n.js";
import { getBrowserVoiceLang, recognizeWithWebSpeech } from "./lib/voice.js";

const params = new URLSearchParams(location.search);
const lang = params.get("lang") === "zh" ? "zh" : "en";
const mode = params.get("mode") === "browser" ? "browser" : "microphone";
const t = (key) => translate(lang, key);

const card = document.getElementById("voice-permission-card");
const title = document.getElementById("voice-permission-title");
const message = document.getElementById("voice-permission-message");
const detail = document.getElementById("voice-permission-detail");
const retryButton = document.getElementById("voice-permission-retry");
const settingsButton = document.getElementById("voice-permission-settings");
const closeButton = document.getElementById("voice-permission-close");
const steps = document.getElementById("voice-permission-steps");

const MICROPHONE_SETTINGS_URL = "chrome://settings/content/microphone";

let busy = false;

function applyStaticTranslations() {
  document.documentElement.lang = lang === "zh" ? "zh-CN" : "en";
  document.querySelectorAll("[data-i18n]").forEach((element) => {
    element.textContent = t(element.dataset.i18n);
  });
  document.title = t("voicePermissionPageTitle");
}

function show({ state, titleKey, messageKey, detailKey = "", retry = false, settings = false, showSteps = false }) {
  card.dataset.state = state;
  title.textContent = t(titleKey);
  message.textContent = t(messageKey);
  detail.textContent = detailKey ? t(detailKey) : "";
  detail.hidden = !detailKey;
  retryButton.hidden = !retry;
  retryButton.disabled = busy;
  settingsButton.hidden = !settings;
  steps.hidden = !showSteps;
}

function describeFailure(error) {
  const name = error?.name || "";
  const code = error?.code || "";
  if (["NotAllowedError", "SecurityError", "PermissionDeniedError"].includes(name)
    || ["not-allowed", "service-not-allowed"].includes(code)) {
    return {
      reason: "denied",
      state: "denied",
      titleKey: "voicePermissionPageDeniedTitle",
      messageKey: "voicePermissionPageDeniedBody",
      retry: true,
      settings: true,
      showSteps: true,
    };
  }
  if (["NotFoundError", "DevicesNotFoundError"].includes(name)) {
    return {
      reason: "no-device",
      state: "no-device",
      titleKey: "voicePermissionPageNoDeviceTitle",
      messageKey: "voicePermissionPageNoDeviceBody",
      retry: true,
    };
  }
  if (["NotReadableError", "TrackStartError"].includes(name)) {
    return {
      reason: "device-busy",
      state: "device-busy",
      titleKey: "voicePermissionPageBusyTitle",
      messageKey: "voicePermissionPageBusyBody",
      retry: true,
    };
  }
  if (["NotSupportedError", "TypeError"].includes(name) || !navigator.mediaDevices?.getUserMedia) {
    return {
      reason: "unsupported",
      state: "unsupported",
      titleKey: "voicePermissionPageUnsupportedTitle",
      messageKey: "voicePermissionPageUnsupportedBody",
    };
  }
  return {
    reason: "failed",
    state: "failed",
    titleKey: "voicePermissionPageFailedTitle",
    messageKey: "voicePermissionPageFailedBody",
    retry: true,
    settings: true,
    showSteps: true,
  };
}

async function report(granted, reason = "", transcript = "") {
  try {
    await chrome.runtime.sendMessage({
      type: "ORITHOS_VOICE_PERMISSION_RESULT",
      granted,
      reason,
      transcript,
    });
  } catch {
    // The side panel may already be closed. The permission page must still work.
  }
}

async function closeThisTab() {
  try {
    const tab = await chrome.tabs.getCurrent();
    if (tab?.id != null) {
      await chrome.tabs.remove(tab.id);
      return;
    }
  } catch {
    // Fall through to window.close().
  }
  window.close();
}

async function requestMicrophone() {
  if (busy) return;
  busy = true;
  show({
    state: "requesting",
    titleKey: "voicePermissionPageTitle",
    messageKey: "voicePermissionPageIntro",
    detailKey: "voicePermissionPageRequesting",
  });
  try {
    if (!navigator.mediaDevices?.getUserMedia) {
      const error = new Error("getUserMedia is unavailable");
      error.name = "NotSupportedError";
      throw error;
    }
    const stream = await navigator.mediaDevices.getUserMedia({
      audio: {
        echoCancellation: true,
        noiseSuppression: true,
        autoGainControl: true,
      },
    });
    stream.getTracks().forEach((track) => track.stop());
    if (mode === "browser") {
      show({
        state: "listening",
        titleKey: "voicePermissionPageListeningTitle",
        messageKey: "voicePermissionPageListeningBody",
      });
      const recognition = recognizeWithWebSpeech(getBrowserVoiceLang(lang), { maxMs: 15_000 });
      const transcript = await recognition.done;
      busy = false;
      await report(true, "", transcript);
      await closeThisTab();
      return;
    }
    busy = false;
    show({
      state: "granted",
      titleKey: "voicePermissionPageGrantedTitle",
      messageKey: "voicePermissionPageGranted",
    });
    await report(true);
    await closeThisTab();
  } catch (error) {
    busy = false;
    const view = describeFailure(error);
    show(view);
    await report(false, view.reason);
  }
}

retryButton.addEventListener("click", () => { void requestMicrophone(); });
settingsButton.addEventListener("click", () => {
  void chrome.tabs.create({ url: MICROPHONE_SETTINGS_URL }).catch(() => {});
});
closeButton.addEventListener("click", () => { void closeThisTab(); });

applyStaticTranslations();
void requestMicrophone();
