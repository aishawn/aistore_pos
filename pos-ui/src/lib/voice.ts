/** Browser voice helpers: MediaRecorder + VAD end-of-speech (cloud STT). */

export type VoiceLang = "en-AU" | "zh-CN";

export type VoiceInputMode = "cloud" | "browser" | "unavailable";

/** Silence after the last detected speech before a take auto-finishes.
 * Long enough for a natural breath between words, short enough to feel responsive. */
export const VOICE_VAD_SILENCE_MS = 700;

/** Hold-to-talk keeps the mic open until the finger or mouse button lifts. */
export const VOICE_HOLD_MAX_MS = 60_000;
/** Click/tap toggle listening keeps the shorter safety cap. */
export const VOICE_TAP_MAX_MS = 15_000;
/** A press shorter than this is a tap: it latches into hands-free tap-to-toggle listening. */
export const VOICE_HOLD_MIN_PRESS_MS = 300;
/** Sliding this far up (CSS px) while holding arms cancel-on-release. */
export const VOICE_HOLD_CANCEL_PX = 64;

const VOICE_PERMISSION_KEY = "orithos.voice.micGranted";

/** Opus speech is clear well below the browser's ~100 kbps default. */
export const VOICE_AUDIO_BITS_PER_SECOND = 32_000;

export function resolveVoiceInputMode(cloudAvailable: boolean, browserAvailable: boolean): VoiceInputMode {
  if (cloudAvailable) return "cloud";
  return browserAvailable ? "browser" : "unavailable";
}

export function mergeVoiceTranscript(draft: string, transcript: string): string {
  return [draft.trim(), transcript.trim()].filter(Boolean).join(" ");
}

export type VoicePermissionState = "granted" | "denied" | "prompt" | "unknown";

/** Ask the Permissions API for microphone state; Safari throws for this name, so treat that as unknown. */
export async function queryMicrophonePermission(): Promise<VoicePermissionState> {
  try {
    const permissions = typeof navigator !== "undefined" ? navigator.permissions : undefined;
    if (!permissions?.query) return "unknown";
    const status = await permissions.query({ name: "microphone" as PermissionName });
    return status.state === "granted" || status.state === "denied" ? status.state : "prompt";
  } catch {
    return "unknown";
  }
}

/** Hold-to-talk only activates after a capture has actually started in this browser.
 * Where the browser cannot report mic permission, fall back to that local memory. */
export function canUseHoldToTalk(permission: VoicePermissionState, remembered: boolean): boolean {
  return permission === "granted" || (permission === "unknown" && remembered);
}

export function hasRememberedVoicePermission(): boolean {
  if (typeof window === "undefined") return false;
  try {
    return window.localStorage.getItem(VOICE_PERMISSION_KEY) === "1";
  } catch {
    return false;
  }
}

/** Called only after getUserMedia/recognition start succeeded. */
export function rememberVoicePermission(): void {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.setItem(VOICE_PERMISSION_KEY, "1");
  } catch { /* Storage can be full or blocked; just stop remembering. */ }
}

/** Phones/tablets use hold-to-talk by default; desktop keeps click-to-toggle. */
export function canHoldToTalkOnThisDevice(): boolean {
  return (
    typeof window !== "undefined" &&
    typeof window.matchMedia === "function" &&
    window.matchMedia("(pointer: coarse)").matches
  );
}

export type VoiceReleaseIntent = "finish" | "latch" | "cancel";

/** What lifting a hold-to-talk press means.
 * - Cancel armed (slid up) always discards the take.
 * - A system interruption (pointercancel/blur/hidden tab) ends the take rather than latching.
 * - A short tap latches hands-free; a real hold finishes and transcribes. */
export function resolveVoiceReleaseIntent(input: {
  heldMs: number;
  cancelArmed: boolean;
  interrupted?: boolean;
}): VoiceReleaseIntent {
  if (input.cancelArmed) return "cancel";
  if (!input.interrupted && input.heldMs < VOICE_HOLD_MIN_PRESS_MS) return "latch";
  return "finish";
}

/** Upward drag on the mic button while holding arms "release to cancel". */
export function isVoiceCancelDrag(startY: number, currentY: number): boolean {
  return startY - currentY >= VOICE_HOLD_CANCEL_PX;
}

/** The browser speech fallback needs a locale; cloud transcription auto-detects. */
export function getBrowserVoiceLang(): VoiceLang {
  if (typeof navigator === "undefined") return "en-AU";
  const preferredLanguage = navigator.languages?.[0] || navigator.language;
  return preferredLanguage?.toLowerCase().startsWith("zh") ? "zh-CN" : "en-AU";
}

export function pickRecorderMimeType(): string | undefined {
  if (typeof MediaRecorder === "undefined") return undefined;
  const candidates = ["audio/webm;codecs=opus", "audio/webm", "audio/mp4", "audio/ogg"];
  return candidates.find((t) => MediaRecorder.isTypeSupported(t));
}

/** Keep the upload small without changing the spoken capture path. */
export function buildRecorderOptions(mimeType: string | undefined): MediaRecorderOptions {
  return {
    ...(mimeType ? { mimeType } : {}),
    audioBitsPerSecond: VOICE_AUDIO_BITS_PER_SECOND,
  };
}

export function canUseMediaRecorder(): boolean {
  return (
    typeof window !== "undefined" &&
    typeof navigator !== "undefined" &&
    !!navigator.mediaDevices?.getUserMedia &&
    typeof MediaRecorder !== "undefined"
  );
}

export type SpeechRecognitionLike = {
  lang: string;
  interimResults: boolean;
  maxAlternatives: number;
  onresult: ((event: { results: { length: number; [i: number]: { [j: number]: { transcript: string } } } }) => void) | null;
  onerror: ((event?: { error?: string }) => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
};

export function getSpeechRecognitionCtor(): (new () => SpeechRecognitionLike) | undefined {
  if (typeof window === "undefined") return undefined;
  const w = window as unknown as {
    SpeechRecognition?: new () => SpeechRecognitionLike;
    webkitSpeechRecognition?: new () => SpeechRecognitionLike;
  };
  return w.SpeechRecognition || w.webkitSpeechRecognition;
}

export function canUseWebSpeech(): boolean {
  return !!getSpeechRecognitionCtor();
}

export type VoiceEndpointPhase = "listening" | "speech" | "ending";

type VadOptions = {
  /** Stop after this much continuous silence once speech was heard (ms).
   * Null disables silence auto-stop while hold-to-talk is waiting for the finger to lift. */
  silenceMs?: number | null;
  /** Ignore very short energy blips (ms). */
  minSpeechMs?: number;
  /** Give up if user never speaks (ms). */
  noSpeechTimeoutMs?: number;
  /** Absolute RMS floor (0–1). */
  minRms?: number;
  onPhaseChange?: (phase: VoiceEndpointPhase) => void;
};

export type VoiceCapture = {
  stop: () => void;
  done: Promise<{ blob: Blob; mimeType: string; hadSpeech: boolean }>;
  /** Switch VAD silence auto-stop on/off mid-take (e.g. a short hold that latches into tap mode). */
  setSilenceMs: (ms: number | null) => void;
};

/**
 * Record with end-of-speech VAD: after the user speaks, silence auto-stops the mic.
 * Manual `stop()` still works (cancel / force end).
 */
export async function startMediaRecording(opts: {
  maxMs?: number;
  onStarted?: () => void;
  vad?: VadOptions;
}): Promise<VoiceCapture> {
  const stream = await navigator.mediaDevices.getUserMedia({
    audio: {
      echoCancellation: true,
      noiseSuppression: true,
      autoGainControl: true,
    },
  });
  const mimeType = pickRecorderMimeType();
  let recorder: MediaRecorder;
  try {
    recorder = new MediaRecorder(stream, buildRecorderOptions(mimeType));
  } catch {
    // Some browsers reject audioBitsPerSecond or a hinted MIME type. Keep the
    // default recorder behaviour rather than failing the whole voice input.
    recorder = mimeType ? new MediaRecorder(stream, { mimeType }) : new MediaRecorder(stream);
  }
  const chunks: BlobPart[] = [];
  let maxTimer: ReturnType<typeof setTimeout> | null = null;
  let noSpeechTimer: ReturnType<typeof setTimeout> | null = null;
  let rafId = 0;
  let audioCtx: AudioContext | null = null;
  let stopped = false;
  let hadSpeech = false;

  const vad = opts.vad ?? {};
  let silenceMs = vad.silenceMs === undefined ? VOICE_VAD_SILENCE_MS : vad.silenceMs;
  const minSpeechMs = vad.minSpeechMs ?? 160;
  const noSpeechTimeoutMs = vad.noSpeechTimeoutMs ?? 12_000;
  const minRms = vad.minRms ?? 0.006;
  const onPhaseChange = vad.onPhaseChange;

  const done = new Promise<{ blob: Blob; mimeType: string; hadSpeech: boolean }>((resolve, reject) => {
    recorder.ondataavailable = (e) => {
      if (e.data.size > 0) chunks.push(e.data);
    };
    recorder.onerror = () => {
      cleanup();
      reject(new Error("MediaRecorder error"));
    };
    recorder.onstop = () => {
      cleanup();
      const type = recorder.mimeType || mimeType || "audio/webm";
      resolve({ blob: new Blob(chunks, { type }), mimeType: type, hadSpeech });
    };
  });

  function cleanup() {
    if (maxTimer) clearTimeout(maxTimer);
    if (noSpeechTimer) clearTimeout(noSpeechTimer);
    if (rafId) cancelAnimationFrame(rafId);
    stream.getTracks().forEach((t) => t.stop());
    if (audioCtx) {
      void audioCtx.close().catch(() => {});
      audioCtx = null;
    }
  }

  function stopRecorder() {
    if (stopped) return;
    stopped = true;
    if (recorder.state === "recording" || recorder.state === "paused") {
      recorder.stop();
    }
  }

  function markSpeech() {
    if (hadSpeech) return;
    hadSpeech = true;
    if (noSpeechTimer) {
      clearTimeout(noSpeechTimer);
      noSpeechTimer = null;
    }
  }

  async function startVad() {
    try {
      const Ctx =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      audioCtx = new Ctx();
      // Browsers often start AudioContext suspended — resume or RMS stays ~0.
      if (audioCtx.state === "suspended") {
        await audioCtx.resume();
      }

      const source = audioCtx.createMediaStreamSource(stream);
      const analyser = audioCtx.createAnalyser();
      analyser.fftSize = 1024;
      analyser.smoothingTimeConstant = 0.5;
      source.connect(analyser);

      const timeBuf = new Float32Array(analyser.fftSize);
      const freqBuf = new Uint8Array(analyser.frequencyBinCount);
      const sampleRate = audioCtx.sampleRate;
      const binHz = sampleRate / analyser.fftSize;
      const speechBinStart = Math.max(1, Math.floor(250 / binHz));
      const speechBinEnd = Math.min(analyser.frequencyBinCount - 1, Math.ceil(3500 / binHz));

      let noiseFloor = 0.004;
      let speechBandNoise = 12;
      let calibrated = false;
      const calibrateUntil = performance.now() + 280;
      let speechStartedAt: number | null = null;
      let lastSpeechAt: number | null = null;
      let heardSpeech = false;
      let phase: VoiceEndpointPhase = "listening";

      const setPhase = (next: VoiceEndpointPhase) => {
        if (phase === next) return;
        phase = next;
        onPhaseChange?.(next);
      };
      setPhase("listening");

      const tick = () => {
        if (stopped || !audioCtx) return;
        if (audioCtx.state === "suspended") {
          void audioCtx.resume();
        }

        analyser.getFloatTimeDomainData(timeBuf);
        analyser.getByteFrequencyData(freqBuf);

        let sum = 0;
        let peak = 0;
        for (let i = 0; i < timeBuf.length; i++) {
          const s = timeBuf[i]!;
          sum += s * s;
          const a = Math.abs(s);
          if (a > peak) peak = a;
        }
        const rms = Math.sqrt(sum / timeBuf.length);

        let band = 0;
        let bandN = 0;
        for (let i = speechBinStart; i <= speechBinEnd; i++) {
          band += freqBuf[i]!;
          bandN++;
        }
        const speechBand = bandN > 0 ? band / bandN : 0;

        const now = performance.now();

        if (!calibrated) {
          noiseFloor = Math.min(0.02, Math.max(noiseFloor * 0.85, rms));
          speechBandNoise = Math.min(40, Math.max(speechBandNoise * 0.85, speechBand));
          if (now >= calibrateUntil) {
            calibrated = true;
            noiseFloor = Math.min(Math.max(noiseFloor, 0.002), 0.015);
            speechBandNoise = Math.min(Math.max(speechBandNoise, 6), 35);
          }
        } else if (!heardSpeech) {
          noiseFloor = Math.min(0.015, noiseFloor * 0.98 + rms * 0.02);
          speechBandNoise = Math.min(35, speechBandNoise * 0.98 + speechBand * 0.02);
        }

        const rmsThreshold = Math.max(minRms, noiseFloor * 2.0);
        const bandThreshold = Math.max(18, speechBandNoise + 10);
        const speaking =
          rms >= rmsThreshold || peak >= Math.max(0.025, rmsThreshold * 2.2) || speechBand >= bandThreshold;

        if (speaking) {
          if (speechStartedAt == null) speechStartedAt = now;
          lastSpeechAt = now;
          if (!heardSpeech && now - speechStartedAt >= minSpeechMs) {
            heardSpeech = true;
            markSpeech();
            setPhase("speech");
          } else if (heardSpeech) {
            setPhase("speech");
          }
        } else if (heardSpeech && lastSpeechAt != null && silenceMs != null) {
          const silentFor = now - lastSpeechAt;
          if (silentFor >= silenceMs * 0.5) setPhase("ending");
          if (silentFor >= silenceMs) {
            stopRecorder();
            return;
          }
        } else {
          speechStartedAt = null;
        }

        rafId = requestAnimationFrame(tick);
      };

      rafId = requestAnimationFrame(tick);
    } catch {
      // VAD unavailable — fall back to max-duration / manual stop; still upload audio.
      markSpeech();
    }
  }

  // Timeslice keeps data flowing; final stop still assembles a complete blob.
  recorder.start(250);
  opts.onStarted?.();
  void startVad();

  const maxMs = opts.maxMs ?? 15_000;
  maxTimer = setTimeout(() => stopRecorder(), maxMs);
  noSpeechTimer = setTimeout(() => {
    if (!stopped) stopRecorder();
  }, noSpeechTimeoutMs);

  return {
    stop: () => stopRecorder(),
    done,
    setSilenceMs: (ms) => { silenceMs = ms; },
  };
}

/** One-shot Web Speech recognition. */
export function recognizeWithWebSpeech(lang: VoiceLang, options: { maxMs?: number } = {}): {
  stop: () => void;
  done: Promise<string>;
} {
  const Ctor = getSpeechRecognitionCtor();
  if (!Ctor) {
    return {
      stop: () => {},
      done: Promise.reject(new Error("Web Speech API is not supported")),
    };
  }

  const recognition = new Ctor();
  recognition.lang = lang;
  recognition.interimResults = false;
  recognition.maxAlternatives = 1;

  let transcript = "";
  let settled = false;
  let timeout: ReturnType<typeof setTimeout> | null = null;

  const done = new Promise<string>((resolve, reject) => {
    const clearTimeoutIfNeeded = () => {
      if (timeout) clearTimeout(timeout);
      timeout = null;
    };
    const finish = (value: string) => {
      if (settled) return;
      settled = true;
      clearTimeoutIfNeeded();
      resolve(value);
    };
    const fail = (err: Error) => {
      if (settled) return;
      settled = true;
      clearTimeoutIfNeeded();
      reject(err);
    };

    recognition.onresult = (event) => {
      const segments = Array.from({ length: event.results.length }, (_, index) =>
        event.results[index]?.[0]?.transcript?.trim() ?? "",
      ).filter(Boolean);
      transcript = segments.join(lang === "zh-CN" ? "" : " ");
    };
    recognition.onerror = (event) => {
      const err = event?.error ?? "speech-error";
      if (err === "aborted" || err === "no-speech") {
        finish("");
        return;
      }
      fail(new Error(err));
    };
    recognition.onend = () => {
      finish(transcript);
    };

    timeout = setTimeout(() => {
      fail(new Error("Browser voice recognition timed out."));
      try { recognition.stop(); } catch { /* Session may already be closed. */ }
    }, options.maxMs ?? 15_000);
    try {
      recognition.start();
    } catch (error) {
      fail(error instanceof Error ? error : new Error("Browser voice recognition could not start."));
    }
  });

  return {
    stop: () => {
      try { recognition.stop(); } catch { /* Recognition may have ended already. */ }
    },
    done,
  };
}
