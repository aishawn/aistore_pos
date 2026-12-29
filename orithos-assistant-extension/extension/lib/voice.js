/**
 * Voice input helpers shared by the side panel.
 *
 * Cloud STT uses the same tenant endpoint as the in-POS assistant. When cloud
 * transcription is not configured for a store, Chrome's on-device/browser
 * speech recognition is an optional fallback; otherwise the mic is disabled.
 * These are browser APIs: the extension never requests a new host permission.
 */

export const VOICE_VAD_SILENCE_MS = 700;
export const VOICE_AUDIO_BITS_PER_SECOND = 32_000;
export const VOICE_MAX_MS = 15_000;
export const VOICE_NO_SPEECH_TIMEOUT_MS = 12_000;

export function resolveVoiceInputMode(cloudAvailable, browserAvailable) {
  if (cloudAvailable === true) return "cloud";
  return browserAvailable === true ? "browser" : "unavailable";
}

export function mergeVoiceTranscript(draft, transcript) {
  return [String(draft ?? "").trim(), String(transcript ?? "").trim()].filter(Boolean).join(" ");
}

export function getBrowserVoiceLang(uiLanguage) {
  return uiLanguage === "zh" ? "zh-CN" : "en-AU";
}

export function pickRecorderMimeType() {
  if (typeof MediaRecorder === "undefined") return undefined;
  const candidates = ["audio/webm;codecs=opus", "audio/webm", "audio/mp4", "audio/ogg"];
  return candidates.find((type) => MediaRecorder.isTypeSupported(type));
}

export function buildRecorderOptions(mimeType) {
  return {
    ...(mimeType ? { mimeType } : {}),
    audioBitsPerSecond: VOICE_AUDIO_BITS_PER_SECOND,
  };
}

export function canUseMediaRecorder() {
  return typeof window !== "undefined"
    && typeof navigator !== "undefined"
    && Boolean(navigator.mediaDevices?.getUserMedia)
    && typeof MediaRecorder !== "undefined";
}

export function getSpeechRecognitionCtor() {
  if (typeof window === "undefined") return undefined;
  return window.SpeechRecognition || window.webkitSpeechRecognition;
}

export function canUseWebSpeech() {
  return Boolean(getSpeechRecognitionCtor());
}

/**
 * Reads the current microphone permission without prompting. Chrome does not
 * show a permission dialog for getUserMedia() called from a side panel, so the
 * panel uses this to decide when to send the user to a regular extension tab.
 */
export async function getMicrophonePermission(permissions = globalThis.navigator?.permissions) {
  if (!permissions || typeof permissions.query !== "function") return "unknown";
  try {
    const status = await permissions.query({ name: "microphone" });
    return ["granted", "prompt", "denied"].includes(status?.state) ? status.state : "unknown";
  } catch {
    return "unknown";
  }
}

function inputError(name, message) {
  const error = new Error(message);
  error.name = name;
  return error;
}

function speechError(code, message) {
  const error = new Error(message || `Speech recognition failed: ${code}`);
  error.code = code;
  return error;
}

/**
 * Records one short voice take with end-of-speech detection. The returned
 * `stop` can be called to finish immediately (the promise still resolves).
 * Callers that want to cancel simply ignore the resolved blob.
 */
export async function startMediaRecording({
  maxMs = VOICE_MAX_MS,
  vad = {},
} = {}) {
  if (!canUseMediaRecorder()) {
    throw inputError("NotSupportedError", "Microphone recording is not available in this browser.");
  }
  let stream;
  try {
    stream = await navigator.mediaDevices.getUserMedia({
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
    });
  } catch (error) {
    if (error?.name === "NotAllowedError" || error?.name === "SecurityError") {
      throw inputError("NotAllowedError", "Microphone access was blocked.");
    }
    if (error?.name === "NotFoundError" || error?.name === "DevicesNotFoundError") {
      throw inputError("NotFoundError", "No microphone was found.");
    }
    throw error;
  }
  const mimeType = pickRecorderMimeType();
  let recorder;
  try {
    recorder = new MediaRecorder(stream, buildRecorderOptions(mimeType));
  } catch {
    try {
      recorder = mimeType ? new MediaRecorder(stream, { mimeType }) : new MediaRecorder(stream);
    } catch {
      stream.getTracks().forEach((track) => track.stop());
      throw inputError("NotSupportedError", "This browser cannot record audio.");
    }
  }

  const chunks = [];
  let maxTimer = null;
  let noSpeechTimer = null;
  let rafId = 0;
  let audioContext = null;
  let stopped = false;
  let hadSpeech = false;
  const silenceMs = vad.silenceMs ?? VOICE_VAD_SILENCE_MS;
  const minSpeechMs = vad.minSpeechMs ?? 160;
  const noSpeechTimeoutMs = vad.noSpeechTimeoutMs ?? VOICE_NO_SPEECH_TIMEOUT_MS;
  const minRms = vad.minRms ?? 0.006;
  const onPhaseChange = vad.onPhaseChange;

  const done = new Promise((resolve, reject) => {
    recorder.ondataavailable = (event) => {
      if (event.data.size > 0) chunks.push(event.data);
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
    stream.getTracks().forEach((track) => track.stop());
    if (audioContext) {
      void audioContext.close().catch(() => {});
      audioContext = null;
    }
  }

  function stopRecorder() {
    if (stopped) return;
    stopped = true;
    if (recorder.state === "recording" || recorder.state === "paused") recorder.stop();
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
      const AudioContextCtor = window.AudioContext || window.webkitAudioContext;
      if (!AudioContextCtor) throw new Error("AudioContext unavailable");
      audioContext = new AudioContextCtor();
      if (audioContext.state === "suspended") await audioContext.resume();
      const source = audioContext.createMediaStreamSource(stream);
      const analyser = audioContext.createAnalyser();
      analyser.fftSize = 1024;
      analyser.smoothingTimeConstant = 0.5;
      source.connect(analyser);
      const timeBuf = new Float32Array(analyser.fftSize);
      const freqBuf = new Uint8Array(analyser.frequencyBinCount);
      const binHz = audioContext.sampleRate / analyser.fftSize;
      const speechBinStart = Math.max(1, Math.floor(250 / binHz));
      const speechBinEnd = Math.min(analyser.frequencyBinCount - 1, Math.ceil(3500 / binHz));
      let noiseFloor = 0.004;
      let speechBandNoise = 12;
      let calibrated = false;
      const calibrateUntil = performance.now() + 280;
      let speechStartedAt = null;
      let lastSpeechAt = null;
      let heardSpeech = false;
      let phase = "listening";
      const setPhase = (next) => {
        if (phase === next) return;
        phase = next;
        onPhaseChange?.(next);
      };
      setPhase("listening");
      const tick = () => {
        if (stopped || !audioContext) return;
        if (audioContext.state === "suspended") void audioContext.resume();
        analyser.getFloatTimeDomainData(timeBuf);
        analyser.getByteFrequencyData(freqBuf);
        let sum = 0;
        let peak = 0;
        for (const sample of timeBuf) {
          sum += sample * sample;
          if (Math.abs(sample) > peak) peak = Math.abs(sample);
        }
        const rms = Math.sqrt(sum / timeBuf.length);
        let band = 0;
        let bandN = 0;
        for (let i = speechBinStart; i <= speechBinEnd; i += 1) {
          band += freqBuf[i];
          bandN += 1;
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
        const rmsThreshold = Math.max(minRms, noiseFloor * 2);
        const bandThreshold = Math.max(18, speechBandNoise + 10);
        const speaking = rms >= rmsThreshold || peak >= Math.max(0.025, rmsThreshold * 2.2) || speechBand >= bandThreshold;
        if (speaking) {
          if (speechStartedAt === null) speechStartedAt = now;
          lastSpeechAt = now;
          if (!heardSpeech && now - speechStartedAt >= minSpeechMs) {
            heardSpeech = true;
            markSpeech();
            setPhase("speech");
          } else if (heardSpeech) {
            setPhase("speech");
          }
        } else if (heardSpeech && lastSpeechAt !== null) {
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
      // VAD is optional: without it the take still ends at maxMs or a manual stop.
      markSpeech();
    }
  }

  recorder.start(250);
  void startVad();
  maxTimer = setTimeout(() => stopRecorder(), maxMs);
  noSpeechTimer = setTimeout(() => stopRecorder(), noSpeechTimeoutMs);

  return { stop: stopRecorder, done };
}

/** One-shot Web Speech fallback. Results are editable in the composer, never auto-sent. */
export function recognizeWithWebSpeech(lang, { maxMs = VOICE_MAX_MS } = {}) {
  const RecognitionCtor = getSpeechRecognitionCtor();
  if (!RecognitionCtor) {
    return {
      stop: () => {},
      done: Promise.reject(inputError("NotSupportedError", "Web Speech API is not supported")),
    };
  }
  const recognition = new RecognitionCtor();
  recognition.lang = lang;
  recognition.interimResults = false;
  recognition.maxAlternatives = 1;
  let transcript = "";
  let settled = false;
  let timeout = null;

  const done = new Promise((resolve, reject) => {
    const finish = (value) => {
      if (settled) return;
      settled = true;
      if (timeout) clearTimeout(timeout);
      resolve(value);
    };
    const fail = (error) => {
      if (settled) return;
      settled = true;
      if (timeout) clearTimeout(timeout);
      reject(error);
    };
    recognition.onresult = (event) => {
      const segments = Array.from({ length: event.results.length }, (_, index) => event.results[index]?.[0]?.transcript?.trim() ?? "").filter(Boolean);
      transcript = segments.join(lang === "zh-CN" ? "" : " ");
    };
    recognition.onerror = (event) => {
      const code = event?.error || "speech-error";
      if (code === "aborted" || code === "no-speech") {
        finish("");
        return;
      }
      fail(speechError(code));
    };
    recognition.onend = () => finish(transcript);
    timeout = setTimeout(() => {
      const error = speechError("timeout", "Browser voice recognition timed out.");
      fail(error);
      try { recognition.stop(); } catch { /* Recognition may already be closed. */ }
    }, maxMs);
    try {
      recognition.start();
    } catch (error) {
      fail(error instanceof Error ? error : speechError("speech-error"));
    }
  });

  return {
    stop: () => {
      try { recognition.stop(); } catch { /* Recognition may already be closed. */ }
    },
    done,
  };
}

/** Maps browser/recognition failures to a translation key shown near the composer. */
export function voiceErrorKey(error) {
  const name = error?.name || "";
  const code = error?.code || "";
  if (name === "NotAllowedError" || name === "SecurityError" || name === "PermissionDeniedError" || code === "not-allowed" || code === "service-not-allowed") {
    return "voiceDenied";
  }
  if (name === "NotFoundError" || name === "DevicesNotFoundError") return "voiceNoDevice";
  if (name === "NotReadableError" || name === "TrackStartError") return "voiceBusy";
  if (name === "PermissionDismissedError") return "voicePermissionClosed";
  if (code === "no-speech" || code === "aborted") return "voiceNoSpeech";
  if (code === "network") return "voiceNetwork";
  if (code === "timeout") return "voiceTimedOut";
  if (name === "NotSupportedError") return "voiceUnsupported";
  return "voiceFailed";
}
