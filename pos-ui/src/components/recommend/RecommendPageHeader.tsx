import Link from "next/link";
import type { ReactNode } from "react";

/**
 * The app's page-header convention (eyebrow / title / one-line subtitle) so the
 * recommendation workspace and the wine tool pages stop stacking a second
 * centred title band below the store chrome.
 */
export function RecommendPageHeader({
  eyebrow = "Customer help",
  title,
  subtitle,
  back,
  children,
}: {
  eyebrow?: string;
  title: string;
  subtitle?: string | null;
  back?: { href: string; label: string } | null;
  children?: ReactNode;
}) {
  return (
    <header className="flex flex-wrap items-start justify-between gap-3">
      <div className="min-w-0">
        {back ? (
          <Link
            href={back.href}
            className="mb-1 inline-flex min-h-8 items-center text-[13px] font-semibold text-[var(--oh-primary)] hover:underline"
          >
            {back.label}
          </Link>
        ) : null}
        <p className="text-xs font-semibold uppercase tracking-[.12em] text-[var(--oh-muted)]">{eyebrow}</p>
        <h1 className="mt-1 text-2xl font-semibold tracking-tight text-[var(--oh-text)]">{title}</h1>
        {subtitle ? <p className="mt-1 max-w-2xl text-sm leading-5 text-[var(--oh-muted)]">{subtitle}</p> : null}
      </div>
      {children ? <div className="flex flex-wrap items-center gap-2">{children}</div> : null}
    </header>
  );
}
