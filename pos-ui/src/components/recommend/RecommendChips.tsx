"use client";

import type { ReactNode } from "react";

/** Shared chip control: 44px tall so it stays a comfortable counter target. */
export function RecommendChip({
  label,
  active,
  onClick,
  disabled = false,
}: {
  label: string;
  active: boolean;
  onClick: () => void;
  disabled?: boolean;
}) {
  return (
    <button
      type="button"
      aria-pressed={active}
      disabled={disabled}
      onClick={onClick}
      className={`min-h-11 rounded-lg border px-3.5 py-2 text-left text-[14px] font-medium transition outline-none focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-50 ${
        active
          ? "border-[var(--oh-primary)] bg-[var(--oh-orange-light)] text-[var(--oh-primary)]"
          : "border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] text-[var(--oh-text)] hover:border-[var(--oh-primary)]"
      }`}
    >
      {label}
    </button>
  );
}

export function RecommendFilterGroup({
  label,
  hint,
  children,
}: {
  label: string;
  hint?: string;
  children: ReactNode;
}) {
  return (
    <section>
      <h3 className="text-[13px] font-semibold text-[var(--oh-text)]">{label}</h3>
      {hint ? <p className="mt-0.5 text-[12px] leading-4 text-[var(--oh-muted)]">{hint}</p> : null}
      <div className="mt-2 flex flex-wrap gap-2" role="group" aria-label={label}>
        {children}
      </div>
    </section>
  );
}
