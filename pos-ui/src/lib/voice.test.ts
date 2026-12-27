import assert from "node:assert/strict";
import { test } from "node:test";
import * as voice from "./voice.ts";
import {
  VOICE_AUDIO_BITS_PER_SECOND,
  VOICE_HOLD_CANCEL_PX,
  VOICE_HOLD_MAX_MS,
  VOICE_HOLD_MIN_PRESS_MS,
  VOICE_TAP_MAX_MS,
  VOICE_VAD_SILENCE_MS,
  buildRecorderOptions,
  canUseHoldToTalk,
  isVoiceCancelDrag,
  mergeVoiceTranscript,
  getBrowserVoiceLang,
  recognizeWithWebSpeech,
  resolveVoiceReleaseIntent,
  resolveVoiceInputMode,
  type SpeechRecognitionLike,
} from "./voice.ts";

test("voice capture defaults trade the long silence tail for a responsive upload at a lower bitrate", () => {
  assert.equal(VOICE_VAD_SILENCE_MS, 700);
  assert.equal(VOICE_AUDIO_BITS_PER_SECOND, 32_000);
  assert.deepEqual(buildRecorderOptions("audio/webm;codecs=opus"), {
    mimeType: "audio/webm;codecs=opus",
    audioBitsPerSecond: 32_000,
  });
  assert.deepEqual(buildRecorderOptions(undefined), { audioBitsPerSecond: 32_000 });
});

test("hold-to-talk keeps the mic open longer than tap-toggle listening", () => {
  assert.equal(VOICE_HOLD_MAX_MS, 60_000);
  assert.equal(VOICE_TAP_MAX_MS, 15_000);
  assert.equal(VOICE_HOLD_MIN_PRESS_MS, 300);
  assert.equal(VOICE_HOLD_CANCEL_PX, 64);
});

test("a short press taps hands-free, a hold finishes, sliding up cancels and interruptions end the take", () => {
  assert.equal(resolveVoiceReleaseIntent({ heldMs: 0, cancelArmed: false }), "latch");
  assert.equal(resolveVoiceReleaseIntent({ heldMs: 299, cancelArmed: false }), "latch");
  assert.equal(resolveVoiceReleaseIntent({ heldMs: 300, cancelArmed: false }), "finish");
  assert.equal(resolveVoiceReleaseIntent({ heldMs: 1200, cancelArmed: false }), "finish");
  assert.equal(resolveVoiceReleaseIntent({ heldMs: 299, cancelArmed: true }), "cancel");
  assert.equal(resolveVoiceReleaseIntent({ heldMs: 1200, cancelArmed: true }), "cancel");
  assert.equal(resolveVoiceReleaseIntent({ heldMs: 100, cancelArmed: false, interrupted: true }), "finish");
  assert.equal(resolveVoiceReleaseIntent({ heldMs: 100, cancelArmed: true, interrupted: true }), "cancel");
  assert.equal(isVoiceCancelDrag(200, 136), true);
  assert.equal(isVoiceCancelDrag(200, 137), false);
  assert.equal(isVoiceCancelDrag(200, 260), false);
});

test("hold-to-talk unlocks only for a granted microphone, or remembered capture where the browser cannot report permission", () => {
  assert.equal(canUseHoldToTalk("granted", false), true);
  assert.equal(canUseHoldToTalk("prompt", true), false);
  assert.equal(canUseHoldToTalk("denied", true), false);
  assert.equal(canUseHoldToTalk("unknown", false), false);
  assert.equal(canUseHoldToTalk("unknown", true), true);
});

test("voice input does not expose selectable or persisted language preferences", () => {
  assert.equal("getStoredVoiceLang" in voice, false);
  assert.equal("setStoredVoiceLang" in voice, false);
  assert.equal("toAsrLang" in voice, false);
});

test("browser voice fallback follows the preferred browser locale", () => {
  const originalNavigator = Object.getOwnPropertyDescriptor(globalThis, "navigator");
  try {
    Object.defineProperty(globalThis, "navigator", {
      configurable: true,
      value: { language: "en-AU", languages: ["zh-CN", "en-AU"] },
    });
    assert.equal(getBrowserVoiceLang(), "zh-CN");
    Object.defineProperty(globalThis, "navigator", {
      configurable: true,
      value: { language: "en-AU", languages: ["en-AU"] },
    });
    assert.equal(getBrowserVoiceLang(), "en-AU");
  } finally {
    if (originalNavigator) Object.defineProperty(globalThis, "navigator", originalNavigator);
    else Reflect.deleteProperty(globalThis, "navigator");
  }
});

test("cloud transcription is preferred and browser speech is a fallback", () => {
  assert.equal(resolveVoiceInputMode(true, true), "cloud");
  assert.equal(resolveVoiceInputMode(false, true), "browser");
  assert.equal(resolveVoiceInputMode(false, false), "unavailable");
});

test("voice transcripts append to a draft without losing words or adding empty spacing", () => {
  assert.equal(mergeVoiceTranscript("  sales yesterday  ", "  and gross profit "), "sales yesterday and gross profit");
  assert.equal(mergeVoiceTranscript("  sales yesterday  ", "  "), "sales yesterday");
  assert.equal(mergeVoiceTranscript("  ", "  库存有多少？  "), "库存有多少？");
});

test("browser speech recognition receives the selected language and returns its transcript", async () => {
  const originalWindow = Object.getOwnPropertyDescriptor(globalThis, "window");
  class MockSpeechRecognition implements SpeechRecognitionLike {
    static lang = "";
    static interimResults = true;
    static maxAlternatives = 0;
    static onresult: SpeechRecognitionLike["onresult"] = null;
    static onerror: SpeechRecognitionLike["onerror"] = null;
    static onend: SpeechRecognitionLike["onend"] = null;
    get lang() { return MockSpeechRecognition.lang; }
    set lang(value: string) { MockSpeechRecognition.lang = value; }
    get interimResults() { return MockSpeechRecognition.interimResults; }
    set interimResults(value: boolean) { MockSpeechRecognition.interimResults = value; }
    get maxAlternatives() { return MockSpeechRecognition.maxAlternatives; }
    set maxAlternatives(value: number) { MockSpeechRecognition.maxAlternatives = value; }
    get onresult() { return MockSpeechRecognition.onresult; }
    set onresult(value: SpeechRecognitionLike["onresult"]) { MockSpeechRecognition.onresult = value; }
    get onerror() { return MockSpeechRecognition.onerror; }
    set onerror(value: SpeechRecognitionLike["onerror"]) { MockSpeechRecognition.onerror = value; }
    get onend() { return MockSpeechRecognition.onend; }
    set onend(value: SpeechRecognitionLike["onend"]) { MockSpeechRecognition.onend = value; }
    start() {}
    stop() {}
  }

  Object.defineProperty(globalThis, "window", {
    configurable: true,
    value: { SpeechRecognition: MockSpeechRecognition },
  });
  try {
    const result = recognizeWithWebSpeech("zh-CN");
    assert.equal(MockSpeechRecognition.lang, "zh-CN");
    assert.equal(MockSpeechRecognition.interimResults, false);
    assert.equal(MockSpeechRecognition.maxAlternatives, 1);
    MockSpeechRecognition.onresult?.({ results: { length: 2, 0: { 0: { transcript: "库存还有" } }, 1: { 0: { transcript: "多少？" } } } });
    MockSpeechRecognition.onend?.();
    assert.equal(await result.done, "库存还有多少？");
  } finally {
    if (originalWindow) Object.defineProperty(globalThis, "window", originalWindow);
    else Reflect.deleteProperty(globalThis, "window");
  }
});

test("browser speech recognition keeps every final segment with language-appropriate spacing", async () => {
  const originalWindow = Object.getOwnPropertyDescriptor(globalThis, "window");
  class MockSpeechRecognition implements SpeechRecognitionLike {
    static lang = "";
    static interimResults = true;
    static maxAlternatives = 0;
    static onresult: SpeechRecognitionLike["onresult"] = null;
    static onerror: SpeechRecognitionLike["onerror"] = null;
    static onend: SpeechRecognitionLike["onend"] = null;
    get lang() { return MockSpeechRecognition.lang; }
    set lang(value: string) { MockSpeechRecognition.lang = value; }
    get interimResults() { return MockSpeechRecognition.interimResults; }
    set interimResults(value: boolean) { MockSpeechRecognition.interimResults = value; }
    get maxAlternatives() { return MockSpeechRecognition.maxAlternatives; }
    set maxAlternatives(value: number) { MockSpeechRecognition.maxAlternatives = value; }
    get onresult() { return MockSpeechRecognition.onresult; }
    set onresult(value: SpeechRecognitionLike["onresult"]) { MockSpeechRecognition.onresult = value; }
    get onerror() { return MockSpeechRecognition.onerror; }
    set onerror(value: SpeechRecognitionLike["onerror"]) { MockSpeechRecognition.onerror = value; }
    get onend() { return MockSpeechRecognition.onend; }
    set onend(value: SpeechRecognitionLike["onend"]) { MockSpeechRecognition.onend = value; }
    start() {}
    stop() {}
  }

  Object.defineProperty(globalThis, "window", {
    configurable: true,
    value: { SpeechRecognition: MockSpeechRecognition },
  });
  try {
    const english = recognizeWithWebSpeech("en-AU");
    MockSpeechRecognition.onresult?.({ results: { length: 2, 0: { 0: { transcript: "sales yesterday" } }, 1: { 0: { transcript: "and today" } } } });
    MockSpeechRecognition.onend?.();
    assert.equal(await english.done, "sales yesterday and today");

    const chinese = recognizeWithWebSpeech("zh-CN");
    MockSpeechRecognition.onresult?.({ results: { length: 2, 0: { 0: { transcript: "昨天销售" } }, 1: { 0: { transcript: "和今天" } } } });
    MockSpeechRecognition.onend?.();
    assert.equal(await chinese.done, "昨天销售和今天");
  } finally {
    if (originalWindow) Object.defineProperty(globalThis, "window", originalWindow);
    else Reflect.deleteProperty(globalThis, "window");
  }
});

test("browser speech recognition stops and reports a timeout when the browser never ends the session", async () => {
  const originalWindow = Object.getOwnPropertyDescriptor(globalThis, "window");
  let stopCount = 0;
  class MockSpeechRecognition implements SpeechRecognitionLike {
    lang = "";
    interimResults = true;
    maxAlternatives = 0;
    onresult: SpeechRecognitionLike["onresult"] = null;
    onerror: SpeechRecognitionLike["onerror"] = null;
    onend: SpeechRecognitionLike["onend"] = null;
    start() {}
    stop() { stopCount++; }
  }

  Object.defineProperty(globalThis, "window", {
    configurable: true,
    value: { SpeechRecognition: MockSpeechRecognition },
  });
  try {
    const result = recognizeWithWebSpeech("en-AU", { maxMs: 5 });
    const outcome = await Promise.race([
      result.done.then(() => "resolved", (error: Error) => `rejected:${error.message}`),
      new Promise<string>((resolve) => setTimeout(() => resolve("still-listening"), 25)),
    ]);
    assert.equal(outcome, "rejected:Browser voice recognition timed out.");
    assert.equal(stopCount, 1);
  } finally {
    if (originalWindow) Object.defineProperty(globalThis, "window", originalWindow);
    else Reflect.deleteProperty(globalThis, "window");
  }
});
