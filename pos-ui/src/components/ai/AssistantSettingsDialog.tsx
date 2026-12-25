"use client";

import { useId, useRef } from "react";
import { X } from "lucide-react";
import { useDialogFocus } from "@/hooks/useDialogFocus";
import type { AssistantPreferences, AssistantResponseLanguage, AssistantResponseLength } from "@/lib/assistant-preferences";

const languageOptions: { value: AssistantResponseLanguage; label: string; description: string }[] = [
  { value: "auto", label: "Auto", description: "Match the language of your question" },
  { value: "en", label: "English", description: "Reply in English unless your question is in Chinese" },
  { value: "zh", label: "中文", description: "始终使用简体中文回答" },
];

const lengthOptions: { value: AssistantResponseLength; label: string; description: string }[] = [
  { value: "concise", label: "Concise", description: "A short, direct answer" },
  { value: "standard", label: "Standard", description: "A balanced level of detail" },
  { value: "detailed", label: "Detailed", description: "More context and useful steps" },
];

export function AssistantSettingsDialog({ open, preferences, onChange, onClose }: {
  open: boolean;
  preferences: AssistantPreferences;
  onChange: (preferences: AssistantPreferences) => void;
  onClose: () => void;
}) {
  const titleId = useId();
  const closeButton = useRef<HTMLButtonElement>(null);
  useDialogFocus(open, onClose, "assistant-settings", closeButton);
  if (!open) return null;

  return (
    <div
      className="fixed inset-0 z-[9999] flex items-end justify-start bg-slate-950/35 p-3 backdrop-blur-sm sm:items-center sm:justify-center sm:p-6"
      onMouseDown={(event) => { if (event.target === event.currentTarget) onClose(); }}
    >
      <section role="dialog" aria-modal="true" aria-labelledby={titleId} className="w-full max-w-[440px] overflow-hidden rounded-2xl border border-white/80 bg-[var(--oh-surface-elevated)] shadow-[0_24px_80px_rgba(20,34,57,.24)]">
        <header className="flex items-center justify-between border-b border-[var(--oh-border)] px-5 py-4">
          <div>
            <p className="text-xs font-semibold uppercase tracking-[.14em] text-[var(--oh-primary)]">Orithos AI</p>
            <h2 id={titleId} className="mt-1 text-lg font-semibold text-[var(--oh-text)]">Settings</h2>
          </div>
          <button ref={closeButton} type="button" aria-label="Close settings" onClick={onClose} className="flex h-10 w-10 items-center justify-center rounded-full text-[var(--oh-muted)] transition hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"><X size={18} /></button>
        </header>

        <div className="space-y-6 px-5 py-5">
          <fieldset>
            <legend className="text-sm font-semibold text-[var(--oh-text)]">Response language</legend>
            <p className="mt-1 text-xs leading-5 text-[var(--oh-muted)]">Choose Auto to follow the language of your question.</p>
            <div role="radiogroup" aria-label="Response language" className="mt-3 grid gap-2">
              {languageOptions.map((option) => {
                const selected = preferences.responseLanguage === option.value;
                return <button key={option.value} type="button" role="radio" aria-checked={selected} onClick={() => onChange({ ...preferences, responseLanguage: option.value })} className={`flex min-h-12 items-center justify-between gap-3 rounded-xl border px-3 py-2.5 text-left transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] ${selected ? "border-[var(--oh-primary)] bg-[var(--oh-orange-light)]/70" : "border-[var(--oh-border)] bg-white/70 hover:border-[var(--oh-border-strong)]"}`}>
                  <span><span className="block text-sm font-medium text-[var(--oh-text)]">{option.label}</span><span className="mt-0.5 block text-xs text-[var(--oh-muted)]">{option.description}</span></span>
                  <span aria-hidden="true" className={`flex h-4 w-4 shrink-0 items-center justify-center rounded-full border ${selected ? "border-[var(--oh-primary)]" : "border-[var(--oh-border-strong)]"}`}>{selected && <span className="h-2 w-2 rounded-full bg-[var(--oh-primary)]" />}</span>
                </button>;
              })}
            </div>
          </fieldset>

          <fieldset>
            <legend className="text-sm font-semibold text-[var(--oh-text)]">Answer length</legend>
            <div role="radiogroup" aria-label="Answer length" className="mt-3 grid grid-cols-3 gap-2">
              {lengthOptions.map((option) => {
                const selected = preferences.responseLength === option.value;
                return <button key={option.value} type="button" role="radio" aria-checked={selected} onClick={() => onChange({ ...preferences, responseLength: option.value })} className={`min-h-[76px] rounded-xl border px-2.5 py-2 text-left transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] ${selected ? "border-[var(--oh-primary)] bg-[var(--oh-orange-light)]/70" : "border-[var(--oh-border)] bg-white/70 hover:border-[var(--oh-border-strong)]"}`}>
                  <span className="block text-sm font-medium text-[var(--oh-text)]">{option.label}</span><span className="mt-1 block text-[11px] leading-4 text-[var(--oh-muted)]">{option.description}</span>
                </button>;
              })}
            </div>
          </fieldset>
        </div>

        <footer className="border-t border-[var(--oh-border)] px-5 py-3 text-xs text-[var(--oh-muted)]">Changes save automatically in this browser.</footer>
      </section>
    </div>
  );
}
