"use client";

import Link from "next/link";
import { useSyncExternalStore } from "react";
import { ArrowRight, LockKeyhole, ShieldCheck } from "lucide-react";
import { useAuth } from "@/lib/auth";

const subscribeToLocation = () => () => {};

/**
 * Explains why an AI-only outlet cannot open a POS workspace page. Read-only
 * AI reports stay available; switching store mode is the administrator's
 * explicit, reversible decision rather than a silent redirect.
 */
export function AiOnlyRouteGate({ pathname }: { pathname: string }) {
  const { user } = useAuth();
  const isAdmin = Boolean(user?.isAdmin);
  const search = useSyncExternalStore(
    subscribeToLocation,
    () => window.location.search,
    () => "",
  );
  const returnTo = `${pathname}${search}`;
  const storeModeHref = `/settings/store-mode?next=${encodeURIComponent(returnTo)}`;

  return (
    <div className="h-full overflow-y-auto bg-[var(--oh-surface)] px-4 py-10 sm:px-6">
      <section
        aria-labelledby="ai-only-gate-title"
        className="mx-auto w-full max-w-2xl rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-6 shadow-sm sm:p-8"
      >
        <div className="flex h-11 w-11 items-center justify-center rounded-full bg-[var(--oh-primary-soft,var(--oh-surface-muted))] text-[var(--oh-primary)]">
          <LockKeyhole aria-hidden="true" size={22} />
        </div>
        <p className="mt-5 text-xs font-semibold uppercase tracking-[0.14em] text-[var(--oh-muted)]">
          AI-only workspace
        </p>
        <h1
          id="ai-only-gate-title"
          className="mt-2 text-2xl font-semibold tracking-tight text-[var(--oh-text)]"
        >
          This page needs Orithos POS
        </h1>
        <p className="mt-3 text-[15px] leading-6 text-[var(--oh-text-secondary)]">
          This outlet is in AI-only mode, which is read-only. Checkout and other POS workspace
          pages are not available here. Nothing has been changed.
        </p>
        <div className="mt-5 flex flex-wrap gap-3">
          <Link
            href="/ai"
            className="inline-flex min-h-11 items-center gap-2 rounded-lg bg-[var(--oh-primary)] px-4 py-2 text-sm font-semibold text-white hover:opacity-90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            Back to AI Today
            <ArrowRight aria-hidden="true" size={16} />
          </Link>
        </div>
        <div className="mt-6 border-t border-[var(--oh-border)] pt-5 text-sm leading-6 text-[var(--oh-text-secondary)]">
          <p className="flex gap-2">
            <ShieldCheck
              aria-hidden="true"
              size={18}
              className="mt-0.5 shrink-0 text-[var(--oh-primary)]"
            />
            <span>
              Summaries, AI advice and read-only AI reports are still available. For example,
              choose <strong>View full report</strong> on an AI answer.
            </span>
          </p>
          {isAdmin ? (
            <p className="mt-3">
              Need this page? Store mode is a store-wide decision.{" "}
              <Link
                href={storeModeHref}
                className="font-semibold text-[var(--oh-primary)] underline underline-offset-2 hover:no-underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
              >
                Review store mode
              </Link>{" "}
              to switch this outlet to Orithos POS.
            </p>
          ) : (
            <p className="mt-3">
              Need this page? Ask a store administrator to review the outlet&apos;s store mode.
            </p>
          )}
        </div>
      </section>
    </div>
  );
}
