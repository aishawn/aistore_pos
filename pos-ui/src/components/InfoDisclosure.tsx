import type { ReactNode } from "react";
import { ChevronDown } from "lucide-react";

/**
 * A native disclosure for secondary help and safety details. The summary stays
 * keyboard-accessible and visible while long explanations stay out of the
 * primary reading path.
 */
export function InfoDisclosure({
  summary,
  children,
  className = "",
}: {
  summary: string;
  children: ReactNode;
  className?: string;
}) {
  return (
    <details className={`group overflow-hidden rounded-xl border border-[var(--oh-border)] ${className}`}>
      <summary className="flex min-h-12 cursor-pointer list-none items-center justify-between gap-3 px-4 py-3 text-sm font-semibold text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-[var(--oh-primary)] sm:px-5 [&::-webkit-details-marker]:hidden">
        <span>{summary}</span>
        <ChevronDown
          size={16}
          aria-hidden="true"
          className="shrink-0 text-[var(--oh-muted)] transition-transform group-open:rotate-180"
        />
      </summary>
      <div className="border-t border-[var(--oh-border)] px-4 py-4 text-sm leading-6 text-[var(--oh-text-secondary)] sm:px-5">
        {children}
      </div>
    </details>
  );
}
