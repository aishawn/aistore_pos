"use client";

import { useEffect, useId, useRef, useState } from "react";
import { SelectChevronIcon, XIcon } from "@/components/icons";
import { cn } from "@/lib/utils";
import { uniqueSelectOptions, type SelectOption } from "@/components/admin/FilterSelect";

/**
 * Single-select dropdown for admin filter rows. Custom popup list without checkboxes.
 */
export function FilterDropdownSelect({
  label,
  placeholder = "Select…",
  options,
  value,
  onChange,
  disabled = false,
  ariaBusy = false,
}: {
  label: string;
  placeholder?: string;
  options: SelectOption[];
  value: string;
  onChange: (value: string) => void;
  disabled?: boolean;
  ariaBusy?: boolean;
}) {
  const [open, setOpen] = useState(false);
  const wrapRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const optionRefs = useRef<Array<HTMLButtonElement | null>>([]);
  const listboxId = useId();

  const closeMenu = () => {
    setOpen(false);
    triggerRef.current?.focus();
  };

  useEffect(() => {
    if (!open) return;
    const selectedIndex = uniqueSelectOptions(options).findIndex((option) => option.value === value);
    const frame = window.requestAnimationFrame(() => {
      optionRefs.current[selectedIndex >= 0 ? selectedIndex : 0]?.focus();
    });
    const onDoc = (e: MouseEvent) => {
      if (wrapRef.current && !wrapRef.current.contains(e.target as Node)) {
        closeMenu();
      }
    };
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        e.preventDefault();
        closeMenu();
      }
    };
    document.addEventListener("mousedown", onDoc);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      window.cancelAnimationFrame(frame);
      document.removeEventListener("mousedown", onDoc);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open, options, value]);

  const uniqueOptions = uniqueSelectOptions(options);
  const display = value ? (uniqueOptions.find((o) => o.value === value)?.label ?? placeholder) : placeholder;

  return (
    <div ref={wrapRef} className="relative flex min-w-0 flex-1 flex-col font-sans">
      <span className="mb-1 block h-4 truncate whitespace-nowrap text-[13px] font-medium leading-4 text-[var(--oh-text-secondary)]">{label}</span>
      <div className="flex items-center gap-1.5">
        <button
          ref={triggerRef}
          type="button"
          aria-label={label}
          aria-expanded={open}
          aria-haspopup="listbox"
          aria-controls={listboxId}
          aria-busy={ariaBusy || undefined}
          disabled={disabled}
          onClick={() => setOpen((v) => !v)}
          onKeyDown={(event) => {
            if (event.key === "ArrowDown" || event.key === "ArrowUp") {
              event.preventDefault();
              setOpen(true);
            }
          }}
          className="flex min-h-11 min-w-0 flex-1 cursor-pointer items-center justify-between rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15 disabled:cursor-not-allowed disabled:opacity-60"
        >
          <span className={value ? "truncate text-[var(--oh-text)]" : "truncate text-[var(--oh-placeholder)]"}>{display}</span>
          <SelectChevronIcon size={14} className="shrink-0 text-[var(--oh-muted)]" />
        </button>
        {value && (
          <button
            type="button"
            aria-label={`Clear ${label}`}
            onClick={() => onChange("")}
            className="grid h-11 w-11 shrink-0 cursor-pointer place-items-center rounded-md text-[var(--oh-muted)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            <XIcon size={14} />
          </button>
        )}
      </div>

      {open && (
        <div id={listboxId} role="listbox" aria-label={label} className="absolute left-0 right-0 top-full z-20 mt-1 max-h-60 overflow-auto rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] py-1 shadow-lg">
          {uniqueOptions.map((o, index) => (
            <button
              key={o.value}
              ref={(element) => { optionRefs.current[index] = element; }}
              type="button"
              role="option"
              aria-selected={value === o.value}
              onKeyDown={(event) => {
                if (event.key === "Escape") {
                  event.preventDefault();
                  closeMenu();
                  return;
                }
                if (event.key === "Tab") {
                  closeMenu();
                  return;
                }
                if (event.key === "ArrowDown" || event.key === "ArrowUp" || event.key === "Home" || event.key === "End") {
                  event.preventDefault();
                  const nextIndex = event.key === "Home"
                    ? 0
                    : event.key === "End"
                      ? uniqueOptions.length - 1
                      : (index + (event.key === "ArrowDown" ? 1 : -1) + uniqueOptions.length) % uniqueOptions.length;
                  optionRefs.current[nextIndex]?.focus();
                }
              }}
              onClick={() => {
                onChange(o.value);
                closeMenu();
              }}
              className={cn(
                "flex min-h-11 w-full cursor-pointer items-center px-3 py-2 text-left text-sm text-[var(--oh-text)] hover:bg-[var(--oh-surface-muted)] focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)]",
                value === o.value && "bg-[var(--oh-surface-muted)] font-medium",
              )}
            >
              {o.label}
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
