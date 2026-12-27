"use client";

import {
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
  type KeyboardEvent as ReactKeyboardEvent,
  type MouseEvent as ReactMouseEvent,
  type PointerEvent as ReactPointerEvent,
  type RefObject,
} from "react";
import { Mic, Paperclip, Send, Square, X } from "lucide-react";
import { transcribeAudio } from "@/lib/api";
import {
  canHoldToTalkOnThisDevice,
  canUseMediaRecorder,
  canUseWebSpeech,
  getBrowserVoiceLang,
  isVoiceCancelDrag,
  mergeVoiceTranscript,
  recognizeWithWebSpeech,
  resolveVoiceInputMode,
  resolveVoiceReleaseIntent,
  startMediaRecording,
  VOICE_HOLD_MAX_MS,
  VOICE_TAP_MAX_MS,
  VOICE_VAD_SILENCE_MS,
} from "@/lib/voice";

type VoiceGesture = "hold" | "tap";
type VoicePhase = "idle" | "requesting" | "holding" | "listening" | "transcribing";
type HoldPress = {
  pointerId: number;
  startY: number;
  startedAt: number;
  releasedAt: number | null;
  interrupted: boolean;
};

/** Grow with wrapped lines up to the CSS max-height; the native scrollbar takes over after that. */
function resizeComposerField(field: HTMLTextAreaElement | null) {
  if (!field) return;
  if (field.value.length === 0) {
    // A wrapped placeholder can inflate scrollHeight; an empty composer should
    // always rest at its single-row height instead of growing around the hint.
    field.style.height = "";
    field.dataset.overflow = "false";
    field.scrollTop = 0;
    return;
  }
  field.style.height = "auto";
  field.style.height = `${field.scrollHeight}px`;
  const overflowing = field.scrollHeight > field.clientHeight + 1;
  field.dataset.overflow = overflowing ? "true" : "false";
  if (!overflowing) field.scrollTop = 0;
}

/** Shared, editable composer. Attachments are included as text in the chat request. */
export function AssistantComposer({ value, onChange, onSend, onCancel, cancelable = false, disabled = false, voiceAvailable, inputRef, placeholder = "Ask Orithos AI…", variant = "default" }: {
  value: string;
  onChange: (value: string) => void;
  onSend: (question: string) => void | Promise<void>;
  onCancel?: () => void;
  cancelable?: boolean;
  disabled?: boolean;
  voiceAvailable: boolean | null;
  inputRef?: RefObject<HTMLTextAreaElement | null>;
  placeholder?: string;
  /** "workspace" opts into the dedicated assistant page's paper-and-ink composer. */
  variant?: "default" | "workspace";
}) {
  const fallbackRef = useRef<HTMLTextAreaElement>(null);
  const field = inputRef ?? fallbackRef;
  const picker = useRef<HTMLInputElement>(null);
  const [files, setFiles] = useState<File[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [voicePhase, setVoicePhase] = useState<VoicePhase>("idle");
  const [voiceGesture, setVoiceGesture] = useState<VoiceGesture | null>(null);
  const [cancelArmed, setCancelArmed] = useState(false);
  const [holdCapable, setHoldCapable] = useState(false);
  const [sending, setSending] = useState(false);
  const stop = useRef<(() => void) | null>(null);
  const session = useRef(0);
  const voiceBusy = useRef(false);
  const sendBusy = useRef(false);
  const latestValue = useRef(value);
  const [browserSpeechAvailable, setBrowserSpeechAvailable] = useState(false);

  // Refs mirror the voice state for pointer/async handlers that need the latest value immediately.
  const voicePhaseRef = useRef<VoicePhase>("idle");
  const voiceGestureRef = useRef<VoiceGesture | null>(null);
  const cancelArmedRef = useRef(false);
  const holdPressRef = useRef<HoldPress | null>(null);
  const discardVoiceRef = useRef(false);
  const silenceRef = useRef<((ms: number | null) => void) | null>(null);
  const lastVoicePointerAtRef = useRef(Number.NEGATIVE_INFINITY);
  // Touch gestures are fully handled through pointer events on hold-capable devices.
  // Remember which touch pointers we consumed so the browser's follow-up click cannot toggle the mic again.
  const handledTouchPointersRef = useRef<Set<number>>(new Set());

  useEffect(() => { latestValue.current = value; }, [value]);
  useEffect(() => {
    setBrowserSpeechAvailable(canUseWebSpeech());
    setHoldCapable(canHoldToTalkOnThisDevice());
  }, []);

  useEffect(() => () => { session.current++; stop.current?.(); }, []);
  useLayoutEffect(() => {
    resizeComposerField(field.current);
  }, [field, value]);
  useEffect(() => {
    const node = field.current;
    if (!node) return;
    let active = true;
    let lastWidth = node.clientWidth;
    const resizeForWidth = () => {
      if (!active || node.clientWidth === lastWidth) return;
      lastWidth = node.clientWidth;
      resizeComposerField(node);
    };
    const observer = new ResizeObserver(resizeForWidth);
    observer.observe(node);
    const frame = window.requestAnimationFrame(resizeForWidth);
    void document.fonts?.ready.then(() => {
      if (!active) return;
      lastWidth = -1;
      resizeForWidth();
    });
    return () => {
      active = false;
      window.cancelAnimationFrame(frame);
      observer.disconnect();
    };
  }, [field]);
  useEffect(() => {
    if (!disabled) return;
    session.current++;
    stop.current?.();
    stop.current = null;
    voiceBusy.current = false;
    silenceRef.current = null;
    discardVoiceRef.current = false;
    cancelArmedRef.current = false;
    setCancelArmed(false);
    holdPressRef.current = null;
    voiceGestureRef.current = null;
    setVoiceGesture(null);
    voicePhaseRef.current = "idle";
    setVoicePhase("idle");
  }, [disabled]);

  // Leaving the app/tab mid-hold must end the take instead of leaving the mic hot.
  // Hands-free tap listening also ends safely when the tab is hidden.
  useEffect(() => {
    if (voicePhase !== "holding" && voicePhase !== "listening") return;
    const finishOnInterruption = () => {
      const phase = voicePhaseRef.current;
      if (phase !== "holding" && phase !== "listening") return;
      if (phase === "holding") {
        const press = holdPressRef.current;
        if (press && press.releasedAt == null) {
          press.releasedAt = performance.now();
          press.interrupted = true;
        }
        if (cancelArmedRef.current) discardVoiceRef.current = true;
      }
      holdPressRef.current = null;
      voicePhaseRef.current = "transcribing";
      setVoicePhase("transcribing");
      stop.current?.();
    };
    const onVisibilityChange = () => {
      if (document.visibilityState === "hidden") finishOnInterruption();
    };
    window.addEventListener("blur", finishOnInterruption);
    document.addEventListener("visibilitychange", onVisibilityChange);
    return () => {
      window.removeEventListener("blur", finishOnInterruption);
      document.removeEventListener("visibilitychange", onVisibilityChange);
    };
  }, [voicePhase]);

  const locked = disabled || sending;
  const voiceEnabled = resolveVoiceInputMode(voiceAvailable === true, browserSpeechAvailable) !== "unavailable";
  const recording = voicePhase === "holding" || voicePhase === "listening";
  const voiceBusyState = voicePhase !== "idle";
  // On touch devices the hold gesture itself is the affordance: show it before the
  // browser has been asked for microphone access. A first press opens the permission
  // prompt; we never make the user discover a separate tap-to-enable step.
  const showVoicePill = holdCapable && voiceEnabled;
  const voiceStatus =
    voicePhase === "requesting"
      ? (cancelArmed ? "Release to cancel voice input." : "Allow microphone access to speak…")
      : voicePhase === "holding"
        ? (cancelArmed ? "Listening… release to cancel." : "Listening… release to finish · slide up to cancel.")
        : voicePhase === "listening"
          ? "Listening… tap the mic again to finish."
          : voicePhase === "transcribing"
            ? "Transcribing…"
            : null;
  const voicePillText =
    voicePhase === "holding"
      ? (cancelArmed ? "Release to cancel" : "Release to finish")
      : voicePhase === "listening"
        ? "Tap to stop"
        : voicePhase === "transcribing"
          ? "Transcribing…"
          : voicePhase === "requesting"
            ? (voiceGesture === "hold" ? (cancelArmed ? "Release to cancel" : "Release to finish") : "Starting…")
            : "Hold to talk";
  const voiceAriaLabel = showVoicePill ? voicePillText : recording ? "Stop voice input" : "Voice input";
  const voiceTitle = !voiceEnabled
    ? (voiceAvailable == null ? "Checking voice availability…" : "Voice transcription is unavailable for this store")
    : showVoicePill && voicePhase === "holding"
      ? (cancelArmed ? "Release to cancel voice input" : "Release to finish. Slide up to cancel voice input.")
      : showVoicePill && recording
        ? "Tap the mic again to finish voice input"
        : showVoicePill && voicePhase === "transcribing"
          ? "Transcribing voice input"
          : showVoicePill && voicePhase === "requesting"
            ? "Starting voice input"
            : holdCapable
              ? "Hold to talk. Release to finish; tap to start hands-free."
              : "Click to speak; click again to finish";
  const voicePlaceholder = !disabled && voiceEnabled && voicePhase === "idle" && holdCapable
    ? `${placeholder} · hold to talk`
    : placeholder;
  const voiceButtonDisabled =
    locked || !voiceEnabled || voicePhase === "transcribing" || (voicePhase === "requesting" && voiceGesture !== "hold");
  const buttonBase = "flex h-11 shrink-0 items-center justify-center rounded-full cursor-pointer transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-40";
  const button = `${buttonBase} w-11`;
  const voiceButtonClass = [
    buttonBase,
    showVoicePill ? "w-auto gap-1.5 px-3.5" : "w-11",
    "touch-none select-none [-webkit-touch-callout:none]",
    cancelArmed
      ? "bg-[var(--oh-danger)] text-white"
      : recording
        ? "bg-[var(--oh-orange-light)] text-[var(--oh-primary)]"
        : "text-[var(--oh-muted)] hover:bg-[var(--oh-orange-light)]",
  ].join(" ");

  function updateVoicePhase(phase: VoicePhase) {
    voicePhaseRef.current = phase;
    setVoicePhase(phase);
  }

  function updateVoiceGesture(gesture: VoiceGesture | null) {
    voiceGestureRef.current = gesture;
    setVoiceGesture(gesture);
  }

  function settleVoiceSession() {
    voiceBusy.current = false;
    stop.current = null;
    silenceRef.current = null;
    discardVoiceRef.current = false;
    cancelArmedRef.current = false;
    setCancelArmed(false);
    holdPressRef.current = null;
    updateVoiceGesture(null);
    updateVoicePhase("idle");
  }

  function stopVoiceCapture() {
    if (!stop.current) return;
    if (voicePhaseRef.current === "holding" || voicePhaseRef.current === "listening") updateVoicePhase("transcribing");
    stop.current();
  }

  function latchVoiceToListening() {
    updateVoiceGesture("tap");
    holdPressRef.current = null;
    cancelArmedRef.current = false;
    setCancelArmed(false);
    silenceRef.current?.(VOICE_VAD_SILENCE_MS);
    updateVoicePhase("listening");
  }

  async function voice() {
    if (recording) { stopVoiceCapture(); return; }
    await startVoice("tap");
  }

  async function startVoice(mode: VoiceGesture) {
    const inputMode = resolveVoiceInputMode(voiceAvailable === true, browserSpeechAvailable);
    if (disabled || voiceBusy.current || inputMode === "unavailable") return;
    setError(null);
    if (inputMode === "browser" || !canUseMediaRecorder()) {
      if (browserSpeechAvailable) {
        await runBrowserSpeech(mode);
        return;
      }
      setError("Microphone recording requires HTTPS or localhost and a supported browser.");
      return;
    }
    voiceBusy.current = true;
    discardVoiceRef.current = false;
    updateVoiceGesture(mode);
    updateVoicePhase("requesting");
    const id = ++session.current;
    try {
      const captureStartedAt = performance.now();
      const capture = await startMediaRecording({
        maxMs: mode === "hold" ? VOICE_HOLD_MAX_MS : VOICE_TAP_MAX_MS,
        vad: {
          // Holding the button is the end signal: never let a pause cut a hold short.
          // Latching a short tap back into hands-free mode re-enables this below.
          silenceMs: mode === "hold" ? null : VOICE_VAD_SILENCE_MS,
          minSpeechMs: 160,
          noSpeechTimeoutMs: 12000,
          minRms: 0.006,
        },
      });
      if (id !== session.current) { capture.stop(); return; }
      stop.current = capture.stop;
      silenceRef.current = capture.setSilenceMs;
      if (mode === "hold" && voiceGestureRef.current === "hold") {
        if (discardVoiceRef.current || cancelArmedRef.current || document.visibilityState === "hidden") {
          // Cancelled while the recorder was starting: release it and drop the take.
          if (cancelArmedRef.current) discardVoiceRef.current = true;
          holdPressRef.current = null;
          capture.stop();
          updateVoicePhase("transcribing");
        } else if (holdPressRef.current?.releasedAt != null) {
          // The finger lifted while getUserMedia was still starting (most likely the
          // first-use permission prompt). Latch to hands-free so the user can speak as
          // soon as access is granted instead of ending an empty, never-live capture.
          // A cancelled drag is handled above, and a hidden tab above ends the take.
          latchVoiceToListening();
        }
      }
      if (voicePhaseRef.current === "requesting") updateVoicePhase(mode === "hold" ? "holding" : "listening");
      const { blob, mimeType, hadSpeech } = await capture.done;
      const captureMs = Math.round(performance.now() - captureStartedAt);
      if (id !== session.current) return;
      stop.current = null;
      silenceRef.current = null;
      if (discardVoiceRef.current) return;
      if (!hadSpeech && blob.size < 1500) throw new Error("No speech captured. Please try again.");
      updateVoicePhase("transcribing");
      const ext = mimeType.includes("mp4") ? "mp4" : mimeType.includes("ogg") ? "ogg" : "webm";
      const transcribeStartedAt = performance.now();
      const result = await transcribeAudio(blob, null, `voice.${ext}`);
      if (id !== session.current) return;
      // Local-only observability: no audio/transcript text, just stage timings.
      // Read with window.addEventListener("orithos:voice-timing", e => console.log(e.detail)).
      window.dispatchEvent(new CustomEvent("orithos:voice-timing", {
        detail: {
          captureMs,
          transcribeMs: Math.round(performance.now() - transcribeStartedAt),
          bytes: blob.size,
          mimeType,
          silenceMs: mode === "hold" ? null : VOICE_VAD_SILENCE_MS,
        },
      }));
      onChange(mergeVoiceTranscript(latestValue.current, result.text));
      field.current?.focus();
    } catch (e) {
      if (id === session.current) setError(e instanceof Error ? e.message : "Voice input failed. Please try again.");
    } finally {
      if (id === session.current) settleVoiceSession();
    }
  }

  async function runBrowserSpeech(mode: VoiceGesture = "tap") {
    if (disabled || voiceBusy.current || !browserSpeechAvailable) return;
    voiceBusy.current = true;
    discardVoiceRef.current = false;
    updateVoiceGesture(mode);
    updateVoicePhase(mode === "hold" ? "holding" : "listening");
    setError(null);
    const id = ++session.current;
    try {
      const recognition = recognizeWithWebSpeech(getBrowserVoiceLang(), {
        maxMs: mode === "hold" ? VOICE_HOLD_MAX_MS : VOICE_TAP_MAX_MS,
      });
      stop.current = recognition.stop;
      const transcript = await recognition.done;
      if (id !== session.current) return;
      stop.current = null;
      if (discardVoiceRef.current) return;
      if (!transcript.trim()) throw new Error("No speech was recognised. Please try again.");
      onChange(mergeVoiceTranscript(latestValue.current, transcript));
      field.current?.focus();
    } catch (e) {
      if (id === session.current) setError(e instanceof Error ? e.message : "Browser voice input failed. Please try again.");
    } finally {
      if (id === session.current) settleVoiceSession();
    }
  }

  async function send() {
    if (disabled || sendBusy.current || voiceBusy.current || (!value.trim() && !files.length)) return;
    sendBusy.current = true;
    setSending(true);
    setError(null);
    try {
      const attachments = await Promise.all(files.map(async file => {
        const text = await file.text();
        if (text.includes("\u0000")) throw new Error(`${file.name} is not a text file.`);
        return `Attachment: ${file.name}\n${text}`;
      }));
      const question = [value.trim() || "Please analyse the attached files.", ...attachments].join("\n\n");
      if (question.length > 4000) throw new Error("Message and attachments must be under 4,000 characters.");
      await onSend(question);
      setFiles([]);
    } catch (e) {
      setError(e instanceof Error ? e.message : "Could not send. Please try again.");
    } finally { sendBusy.current = false; setSending(false); }
  }

  function handleVoiceClick(event: ReactMouseEvent<HTMLButtonElement>) {
    // Pointer presses are owned by the pointer handlers above on hold-capable devices.
    // Keyboard and assistive-technology clicks (detail 0) still use the original toggle path.
    if (event.detail > 0 && performance.now() - lastVoicePointerAtRef.current < 800) return;
    void voice();
  }

  function handleFieldKeyDown(event: ReactKeyboardEvent<HTMLTextAreaElement>) {
    if (event.key !== "Enter") return;
    if (event.nativeEvent.isComposing) {
      event.preventDefault();
      return;
    }
    if (event.shiftKey || event.altKey) return;
    // Keep the return key as a newline on phone/tablet keyboards. Hardware keyboards
    // keep the familiar Enter-to-send behaviour; Shift+Enter inserts a new line.
    if (window.matchMedia("(hover: none) and (pointer: coarse)").matches) return;
    event.preventDefault();
    void send();
  }

  function handleVoicePointerDown(event: ReactPointerEvent<HTMLButtonElement>) {
    if (event.pointerType !== "touch" || !holdCapable) return;
    if (disabled || !event.isPrimary) return;
    handledTouchPointersRef.current.add(event.pointerId);
    lastVoicePointerAtRef.current = performance.now();
    if (recording) {
      // A tap-started (latched) take finishes on the next press of the mic button.
      if (voiceGestureRef.current === "tap") {
        event.preventDefault();
        stopVoiceCapture();
      }
      return;
    }
    if (voiceBusy.current) return;
    event.preventDefault();
    cancelArmedRef.current = false;
    setCancelArmed(false);
    holdPressRef.current = {
      pointerId: event.pointerId,
      startY: event.clientY,
      startedAt: performance.now(),
      releasedAt: null,
      interrupted: false,
    };
    try {
      event.currentTarget.setPointerCapture(event.pointerId);
    } catch { /* Older browsers may not support pointer capture. */ }
    void startVoice("hold");
  }

  function handleVoicePointerMove(event: ReactPointerEvent<HTMLButtonElement>) {
    const press = holdPressRef.current;
    if (!press || press.pointerId !== event.pointerId || press.releasedAt != null) return;
    if (voiceGestureRef.current !== "hold") return;
    const armed = isVoiceCancelDrag(press.startY, event.clientY);
    if (armed !== cancelArmedRef.current) {
      cancelArmedRef.current = armed;
      setCancelArmed(armed);
    }
  }

  function handleVoicePointerEnd(event: ReactPointerEvent<HTMLButtonElement>, interrupted: boolean) {
    // Suppress the synthetic click even if the take already auto-ended (60s cap) and the press was cleared.
    if (event.pointerType === "touch" && handledTouchPointersRef.current.delete(event.pointerId)) {
      lastVoicePointerAtRef.current = performance.now();
    }
    const press = holdPressRef.current;
    if (!press || press.pointerId !== event.pointerId || press.releasedAt != null) return;
    press.releasedAt = performance.now();
    if (interrupted) press.interrupted = true;
    try {
      event.currentTarget.releasePointerCapture?.(event.pointerId);
    } catch { /* The browser may have released it already. */ }
    if (voiceGestureRef.current !== "hold" || voicePhaseRef.current !== "holding") {
      // Still requesting the recorder: startVoice() applies this release once capture is ready.
      return;
    }
    const intent = resolveVoiceReleaseIntent({
      heldMs: press.releasedAt - press.startedAt,
      cancelArmed: cancelArmedRef.current,
      interrupted,
    });
    if (intent === "latch") {
      latchVoiceToListening();
      return;
    }
    holdPressRef.current = null;
    if (intent === "cancel") discardVoiceRef.current = true;
    stopVoiceCapture();
  }

  return (
    <div className={`w-full min-w-0${variant === "workspace" ? " ai-composer" : ""}`} data-assistant-composer data-variant={variant}>
      {files.length > 0 && <div className="mb-2 flex flex-wrap gap-2 px-3">{files.map((file, index) => <span key={index} className="flex max-w-full items-center gap-1 rounded-full border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-xs text-[var(--oh-text)]"><span className="truncate">{file.name}</span><button type="button" disabled={locked} aria-label={`Remove ${file.name}`} onClick={() => setFiles(files.filter((_, i) => i !== index))} className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full"><X size={14} /></button></span>)}</div>}
      <form className="flex min-w-0 items-end gap-1 rounded-[26px] border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-1.5 shadow-[0_16px_40px_rgba(65,87,126,.16)] transition focus-within:border-[var(--oh-primary)]/50 focus-within:shadow-[0_16px_40px_rgba(65,87,126,.16),0_0_0_3px_var(--oh-orange-muted)] sm:gap-2" onSubmit={event => { event.preventDefault(); void send(); }}>
        <input ref={picker} type="file" multiple accept=".txt,.csv,.md,.json,.tsv,.log" className="hidden" aria-label="Choose attachments" onChange={event => {
          const selected = [...files, ...Array.from(event.target.files ?? [])];
          event.target.value = "";
          if (selected.length > 3 || selected.some(file => !/\.(txt|csv|md|json|tsv|log)$/i.test(file.name) || file.size > 20000) || selected.reduce((sum, file) => sum + file.size, 0) > 20000) {
            setError("Attach up to 3 text, CSV, Markdown or JSON files (20 KB total; message limit 4,000 characters)."); return;
          }
          setFiles(selected); setError(null);
        }} />
        <button type="button" aria-label="Attach files" title="Attach text, CSV, Markdown or JSON (20 KB total; message limit 4,000 characters)" disabled={locked || voiceBusyState} onClick={() => picker.current?.click()} className={`${button} text-[var(--oh-muted)] hover:bg-[var(--oh-orange-light)]`}><Paperclip size={18} /></button>
        <textarea ref={field} rows={1} aria-label="Ask Orithos AI" value={value} disabled={locked || voicePhase !== "idle"} onChange={event => onChange(event.target.value)} onKeyDown={handleFieldKeyDown} placeholder={voicePlaceholder} className="ai-composer-field min-w-0 flex-1 resize-none bg-transparent text-[14px] text-[var(--oh-text)] outline-none placeholder:text-[var(--oh-placeholder)]" />
        <button
          type="button"
          aria-label={voiceAriaLabel}
          aria-pressed={recording}
          title={voiceTitle}
          disabled={voiceButtonDisabled}
          data-voice-pill={showVoicePill ? "true" : undefined}
          onClick={handleVoiceClick}
          onPointerDown={handleVoicePointerDown}
          onPointerMove={handleVoicePointerMove}
          onPointerUp={(event) => handleVoicePointerEnd(event, false)}
          onPointerCancel={(event) => handleVoicePointerEnd(event, true)}
          onLostPointerCapture={(event) => {
            if (holdPressRef.current?.releasedAt == null) handleVoicePointerEnd(event, true);
          }}
          onContextMenu={(event) => event.preventDefault()}
          className={voiceButtonClass}
        >
          {voicePhase === "holding"
            ? <Mic size={16} className="animate-pulse" />
            : recording ? <Square size={15} /> : <Mic size={showVoicePill ? 16 : 18} />}
          {showVoicePill && <span className="whitespace-nowrap text-xs font-semibold">{voicePillText}</span>}
        </button>
        {cancelable ? (
          <button type="button" aria-label="Cancel request" title="Cancel request" onClick={onCancel} className={`${button} bg-[var(--oh-danger)] text-white hover:opacity-90`}><Square size={16} fill="currentColor" /></button>
        ) : (
          <button type="submit" aria-label="Send message" title="Send message" disabled={locked || voicePhase !== "idle" || (!value.trim() && !files.length)} className={`${button} bg-[var(--oh-primary)] text-white hover:bg-[var(--oh-primary-hover)]`}><Send size={18} /></button>
        )}
      </form>
      {voiceStatus && <p role="status" className="px-4 pt-2 text-xs text-[var(--oh-primary)]">{voiceStatus}</p>}
      {error && <div className="flex flex-wrap items-center gap-2 px-4 pt-2">
        <p role="alert" className="text-xs text-[var(--oh-danger)]">{error}</p>
        {browserSpeechAvailable && voiceAvailable === true && <button type="button" title="Uses your browser's speech recognition service." disabled={locked || voiceBusyState} onClick={() => void runBrowserSpeech()} className="min-h-9 text-xs font-medium text-[var(--oh-primary)] underline">Use browser voice recognition</button>}
      </div>}
    </div>
  );
}
