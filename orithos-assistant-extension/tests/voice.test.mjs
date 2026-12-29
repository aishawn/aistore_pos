import test from "node:test";
import assert from "node:assert/strict";

import {
  VOICE_AUDIO_BITS_PER_SECOND,
  buildRecorderOptions,
  canUseWebSpeech,
  getBrowserVoiceLang,
  getMicrophonePermission,
  mergeVoiceTranscript,
  pickRecorderMimeType,
  recognizeWithWebSpeech,
  resolveVoiceInputMode,
  startMediaRecording,
  voiceErrorKey,
} from "../extension/lib/voice.js";

test("voice mode prefers tenant cloud transcription, then browser speech fallback", () => {
  assert.equal(resolveVoiceInputMode(true, false), "cloud");
  assert.equal(resolveVoiceInputMode(true, true), "cloud");
  assert.equal(resolveVoiceInputMode(false, true), "browser");
  assert.equal(resolveVoiceInputMode(false, false), "unavailable");
  assert.equal(resolveVoiceInputMode(null, false), "unavailable");
});

test("voice transcript appends to an existing draft without sending or dropping either part", () => {
  assert.equal(mergeVoiceTranscript("", "What should I reorder?"), "What should I reorder?");
  assert.equal(mergeVoiceTranscript("  Show me ", " this week's sales  "), "Show me this week's sales");
  assert.equal(mergeVoiceTranscript("Keep this", ""), "Keep this");
  assert.equal(mergeVoiceTranscript(undefined, "hello"), "hello");
});

test("browser voice language follows the selected interface language", () => {
  assert.equal(getBrowserVoiceLang("en"), "en-AU");
  assert.equal(getBrowserVoiceLang("zh"), "zh-CN");
  assert.equal(getBrowserVoiceLang(undefined), "en-AU");
});

test("recorder options stay compact and omit an unsupported mime hint", () => {
  assert.deepEqual(buildRecorderOptions("audio/webm;codecs=opus"), {
    mimeType: "audio/webm;codecs=opus",
    audioBitsPerSecond: VOICE_AUDIO_BITS_PER_SECOND,
  });
  assert.deepEqual(buildRecorderOptions(undefined), { audioBitsPerSecond: VOICE_AUDIO_BITS_PER_SECOND });
});

test("recorder mime selection picks the first supported type and stops at a fallback", () => {
  const previous = globalThis.MediaRecorder;
  try {
    globalThis.MediaRecorder = { isTypeSupported: (type) => type === "audio/webm" || type === "audio/mp4" };
    assert.equal(pickRecorderMimeType(), "audio/webm");
    globalThis.MediaRecorder = { isTypeSupported: () => false };
    assert.equal(pickRecorderMimeType(), undefined);
    delete globalThis.MediaRecorder;
    assert.equal(pickRecorderMimeType(), undefined);
  } finally {
    if (previous === undefined) delete globalThis.MediaRecorder;
    else globalThis.MediaRecorder = previous;
  }
});

test("voice failures map to specific, recoverable composer messages", () => {
  const named = (name) => Object.assign(new Error(name), { name });
  assert.equal(voiceErrorKey(named("NotAllowedError")), "voiceDenied");
  assert.equal(voiceErrorKey(named("SecurityError")), "voiceDenied");
  assert.equal(voiceErrorKey(named("NotFoundError")), "voiceNoDevice");
  assert.equal(voiceErrorKey(named("NotReadableError")), "voiceBusy");
  assert.equal(voiceErrorKey(named("PermissionDismissedError")), "voicePermissionClosed");
  assert.equal(voiceErrorKey(named("NotSupportedError")), "voiceUnsupported");
  assert.equal(voiceErrorKey(Object.assign(new Error("x"), { code: "no-speech" })), "voiceNoSpeech");
  assert.equal(voiceErrorKey(Object.assign(new Error("x"), { code: "network" })), "voiceNetwork");
  assert.equal(voiceErrorKey(Object.assign(new Error("x"), { code: "timeout" })), "voiceTimedOut");
  assert.equal(voiceErrorKey(new Error("x")), "voiceFailed");
});

test("microphone permission is read without prompting and degrades safely", async () => {
  const calls = [];
  const permissions = (state) => ({
    query: async (descriptor) => {
      calls.push(descriptor);
      return { state };
    },
  });
  assert.equal(await getMicrophonePermission(permissions("granted")), "granted");
  assert.equal(await getMicrophonePermission(permissions("prompt")), "prompt");
  assert.equal(await getMicrophonePermission(permissions("denied")), "denied");
  assert.equal(await getMicrophonePermission(permissions("unexpected")), "unknown");
  assert.deepEqual(calls, Array.from({ length: 4 }, () => ({ name: "microphone" })));
  assert.equal(await getMicrophonePermission({ query: async () => { throw new Error("unsupported"); } }), "unknown");
  assert.equal(await getMicrophonePermission(null), "unknown");
  assert.equal(await getMicrophonePermission({}), "unknown");
});

test("voice helpers fail closed when browser media APIs do not exist", async () => {
  assert.equal(typeof window, "undefined");
  assert.equal(canUseWebSpeech(), false);
  assert.equal(await getMicrophonePermission(null), "unknown");
  await assert.rejects(
    () => startMediaRecording(),
    (error) => error.name === "NotSupportedError",
  );
  await assert.rejects(
    () => recognizeWithWebSpeech("en-AU").done,
    (error) => error.name === "NotSupportedError",
  );
});
