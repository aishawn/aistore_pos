"use client";

import { useRef, useState } from "react";
import { X } from "lucide-react";
import { useDialogFocus } from "@/hooks/useDialogFocus";
import { parseRegisterDiscount } from "@/lib/register-discount";
import { cn } from "@/lib/utils";

type DiscountMode = "percent" | "amount";

/**
 * Line-discount dialog for the register. The Orithos checkout API stores a
 * percentage, so an amount entry is converted to the equivalent percentage
 * against the line total before it is submitted.
 */
export function RegisterSellDiscountDialog({
  lineName,
  baseTotal,
  currentPercent,
  currentReason,
  reasonRequired,
  onApply,
  onClear,
  onCancel,
}: {
  lineName: string;
  baseTotal: number;
  currentPercent: number;
  currentReason: string;
  reasonRequired: boolean;
  onApply: (percent: number, reason: string | undefined) => void;
  onClear: () => void;
  onCancel: () => void;
}) {
  const inputRef = useRef<HTMLInputElement>(null);
  const [mode, setMode] = useState<DiscountMode>("percent");
  const [value, setValue] = useState(currentPercent > 0 ? String(currentPercent) : "");
  const [reason, setReason] = useState(currentReason);
  const [validationError, setValidationError] = useState<string | null>(null);

  useDialogFocus(true, onCancel, "register-sell-discount", inputRef);

  const cleanedValue = value.trim().replace(/^\$/, "").replace(/%$/, "").trim();
  const parsedValue = /^\d+(\.\d{1,2})?$/.test(cleanedValue) ? Number(cleanedValue) : Number.NaN;
  const previewDiscount = Number.isFinite(parsedValue) && parsedValue > 0
    ? mode === "percent"
      ? Math.min(baseTotal, Math.round(baseTotal * (parsedValue / 100) * 100) / 100)
      : Math.min(baseTotal, Math.round(parsedValue * 100) / 100)
    : 0;

  function apply() {
    const parsed = parseRegisterDiscount(value, mode, baseTotal);
    if (!parsed.ok) {
      setValidationError(parsed.error);
      return;
    }
    const cleanReason = reason.trim();
    if (reasonRequired && !cleanReason) {
      setValidationError("A discount reason is required.");
      return;
    }
    if (cleanReason.length > 255) {
      setValidationError("Discount reason must be 255 characters or fewer.");
      return;
    }
    setValidationError(null);
    onApply(parsed.percent, cleanReason || undefined);
  }

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="register-sell-discount-title"
      className="fixed inset-0 z-[85] grid place-items-center bg-slate-950/40 p-4"
      onMouseDown={(event) => { if (event.target === event.currentTarget) onCancel(); }}
    >
      <section className="w-full max-w-md rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-2xl sm:p-6">
        <header className="flex items-start justify-between gap-3">
          <div className="min-w-0">
            <h2 id="register-sell-discount-title" className="text-lg font-semibold text-[var(--oh-text)]">Discount</h2>
            <p className="mt-1 truncate text-sm text-[var(--oh-muted)]" title={lineName}>{lineName} · ${baseTotal.toFixed(2)} line total</p>
          </div>
          <button type="button" onClick={onCancel} aria-label="Close discount dialog" className="grid h-11 w-11 shrink-0 place-items-center rounded-lg text-[var(--oh-muted)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
            <X size={18} />
          </button>
        </header>

        <div className="mt-4 flex gap-2" role="group" aria-label="Discount type">
          {(["percent", "amount"] as const).map((option) => (
            <button
              key={option}
              type="button"
              aria-pressed={mode === option}
              onClick={() => { setMode(option); setValue(""); setValidationError(null); }}
              className={cn(
                "min-h-11 flex-1 cursor-pointer rounded-lg border px-3 text-sm font-semibold transition-colors",
                mode === option
                  ? "border-[var(--oh-primary)] bg-[var(--oh-orange-light)] text-[var(--oh-primary)]"
                  : "border-[var(--oh-border)] text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface)]",
              )}
            >
              {option === "percent" ? "Percent (%)" : "Dollar ($)"}
            </button>
          ))}
        </div>

        <label className="mt-4 grid gap-1.5 text-sm font-medium text-[var(--oh-text)]">
          {mode === "percent" ? "Discount percent" : "Discount amount (AUD)"}
          <input
            ref={inputRef}
            value={value}
            onChange={(event) => { setValue(event.target.value); setValidationError(null); }}
            onKeyDown={(event) => { if (event.key === "Enter") { event.preventDefault(); apply(); } }}
            inputMode="decimal"
            autoComplete="off"
            aria-invalid={Boolean(validationError)}
            placeholder={mode === "percent" ? "0" : "0.00"}
            className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal tabular-nums text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15"
          />
        </label>

        <label className="mt-3 grid gap-1.5 text-sm font-medium text-[var(--oh-text)]">
          Reason {reasonRequired ? <span className="text-red-700">*</span> : <span className="font-normal text-[var(--oh-muted)]">(optional)</span>}
          <input
            value={reason}
            onChange={(event) => { setReason(event.target.value); setValidationError(null); }}
            maxLength={255}
            placeholder="e.g. Staff discount, price match…"
            className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15"
          />
        </label>

        {previewDiscount > 0 && !validationError && (
          <p className="mt-3 text-sm text-[var(--oh-text-secondary)]">
            New line total: <span className="font-semibold tabular-nums">${Math.max(0, baseTotal - previewDiscount).toFixed(2)}</span> (−${previewDiscount.toFixed(2)})
          </p>
        )}
        {validationError && <p role="alert" className="mt-3 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-900">{validationError}</p>}

        <footer className="mt-5 flex flex-col-reverse gap-2 border-t border-[var(--oh-border)] pt-4 sm:flex-row sm:items-center sm:justify-between">
          {currentPercent > 0 ? (
            <button type="button" onClick={onClear} className="min-h-11 cursor-pointer rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
              Remove discount
            </button>
          ) : <span />}
          <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
            <button type="button" onClick={onCancel} className="min-h-11 cursor-pointer rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
              Cancel
            </button>
            <button type="button" onClick={apply} className="min-h-11 cursor-pointer rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
              Apply
            </button>
          </div>
        </footer>
      </section>
    </div>
  );
}
