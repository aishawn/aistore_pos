"use client";

import {
  GROCERY_PRESETS,
  WINE_PRESETS,
  type RecommendKind,
  type RecommendPreset,
} from "@/lib/recommend-profile";

/**
 * One tap from a cold landing to real results. These replace the old static
 * "Wine / Grocery" navigation cards: same discoverability, but the tap now
 * carries a usable profile instead of another menu page.
 */
export function RecommendPresets({
  kind,
  onPick,
}: {
  kind: RecommendKind;
  onPick: (preset: RecommendPreset) => void;
}) {
  const presets: readonly RecommendPreset[] = kind === "wine" ? WINE_PRESETS : GROCERY_PRESETS;
  return (
    <div className="flex flex-wrap items-center gap-2">
      <span className="text-[13px] font-semibold text-[var(--oh-muted)]">Start with</span>
      {presets.map((preset) => (
        <button
          key={preset.id}
          type="button"
          onClick={() => onPick(preset)}
          className="min-h-10 rounded-full border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-1.5 text-left text-[13px] font-medium text-[var(--oh-text)] transition outline-none hover:border-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
        >
          {preset.label}
        </button>
      ))}
    </div>
  );
}
