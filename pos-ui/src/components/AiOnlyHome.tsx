"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { ArrowRight, BarChart3, Check, Link2, MessageCircle, PackageSearch, ShieldCheck } from "lucide-react";
import { useAuth } from "@/lib/auth";
import { ConnectionDataPanel } from "@/components/ConnectionDataPanel";
import { api } from "@/lib/api";

const ADVICE_LINKS = [
  {
    href: "/stock/replenishment",
    icon: PackageSearch,
    title: "Inventory advice",
    description: "See which products need attention next, based on your imported stock and sales history.",
  },
  {
    href: "/stock/price-suggestions",
    icon: BarChart3,
    title: "Pricing advice",
    description: "Review price candidates using your shelf price, cost and recent sales. Missing costs limit margin advice.",
  },
  {
    href: "/assistant",
    icon: MessageCircle,
    title: "Ask Orithos",
    description: "Ask questions about your own store data in plain language.",
  },
] as const;

type TrialState = {
  status: "NOT_STARTED" | "TRIAL" | "EXPIRED" | string;
  trialEndsAt?: string | null;
  daysRemaining?: number | null;
  canUseAi?: boolean;
};

export function AiOnlyHome() {
  const { user } = useAuth();
  const [trial, setTrial] = useState<TrialState | null>(null);
  useEffect(() => {
    let active = true;
    void api.get<{ trial?: TrialState | null }>("/api/workspace/state")
      .then((state) => { if (active) setTrial(state.trial ?? null); })
      .catch(() => { if (active) setTrial(null); });
    return () => { active = false; };
  }, []);
  return (
    <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--oh-surface)] px-4 py-5 text-[var(--oh-text)] sm:px-6 sm:py-7">
      <div className="mx-auto w-full max-w-5xl">
        <header className="max-w-3xl">
          <div className="flex flex-wrap items-center gap-2">
            <p className="text-[13px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">AI Today</p>
            <span className="rounded-full border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-2.5 py-0.5 text-xs font-semibold text-[var(--oh-text-secondary)]">
              AI-only workspace
            </span>
          </div>
          <h1 className="oh-type-title mt-2">{user?.name ? `${user.name}, start with your real store data` : "Start with your real store data"}</h1>
          <p className="mt-2 max-w-2xl text-[15px] leading-6 text-[var(--oh-muted)]">
            Keep your current POS for checkout. Orithos reads the products, stock and sales you authorise, then gives you
            advice for this store. Nothing here writes back to your existing POS.
          </p>
          {trial ? (
            <p className="mt-3 inline-flex flex-wrap items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-2 text-sm text-[var(--oh-text-secondary)]" role="status">
              {trial.status === "TRIAL" ? (
                <>
                  <span className="font-semibold text-[var(--oh-text)]">AI trial active</span>
                  <span>
                    {trial.daysRemaining ?? 0} day{(trial.daysRemaining ?? 0) === 1 ? "" : "s"} remaining
                    {trial.trialEndsAt ? ` · ends ${new Date(trial.trialEndsAt).toLocaleDateString()}` : ""}
                  </span>
                </>
              ) : trial.status === "EXPIRED" ? (
                <>
                  <span className="font-semibold text-[var(--oh-text)]">AI trial ended</span>
                  <span>Your data stays viewable. AI generation and connector refresh are paused; this store is still AI-only.</span>
                </>
              ) : (
                <>
                  <span className="font-semibold text-[var(--oh-text)]">AI trial not started</span>
                  <span>It starts automatically after your mapped products, imported stock and sales history are ready.</span>
                </>
              )}
            </p>
          ) : null}
        </header>

        <section aria-labelledby="getting-started" className="mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[var(--oh-shadow-card)]">
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <h2 id="getting-started" className="text-base font-semibold">Get useful advice from your existing POS</h2>
              <p className="mt-1 text-sm text-[var(--oh-text-secondary)]">
                The data connection is the first step. Until real data has arrived, AI suggestions will say they are waiting for data.
              </p>
            </div>
            <Link
              href="/connections"
              className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white no-underline hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
            >
              <Link2 size={17} aria-hidden="true" />
              Connect your POS
            </Link>
          </div>
          <ol className="mt-5 grid gap-3 md:grid-cols-3">
            <li className="rounded-lg border border-[var(--oh-border)] p-3">
              <span className="flex items-center gap-2 text-sm font-semibold"><Check size={16} className="text-[var(--oh-primary)]" aria-hidden="true" />1. Workspace created</span>
              <p className="mt-1.5 text-sm text-[var(--oh-text-secondary)]">Your Orithos account and store exist. No register or fake data was created.</p>
            </li>
            <li className="rounded-lg border border-[var(--oh-border)] p-3">
              <span className="flex items-center gap-2 text-sm font-semibold"><Link2 size={16} className="text-[var(--oh-primary)]" aria-hidden="true" />2. Authorise read-only access</span>
              <p className="mt-1.5 text-sm text-[var(--oh-text-secondary)]">Choose your POS and let Orithos import products, stock, sales and, where available, cost.</p>
            </li>
            <li className="rounded-lg border border-[var(--oh-border)] p-3">
              <span className="flex items-center gap-2 text-sm font-semibold"><BarChart3 size={16} className="text-[var(--oh-primary)]" aria-hidden="true" />3. Review evidence-backed advice</span>
              <p className="mt-1.5 text-sm text-[var(--oh-text-secondary)]">Each suggestion states its data date and limits. Accepting or dismissing only records your feedback.</p>
            </li>
          </ol>
          <div className="mt-5 border-t border-[var(--oh-border)] pt-4">
            <h3 className="text-sm font-semibold">Your imported data</h3>
            <div className="mt-2">
              <ConnectionDataPanel allowActions={false} />
            </div>
          </div>
        </section>

        <section aria-labelledby="ai-areas" className="mt-7">
          <h2 id="ai-areas" className="text-base font-semibold">Your AI workspace</h2>
          <div className="mt-3 grid gap-3 md:grid-cols-3">
            {ADVICE_LINKS.map((item) => {
              const Icon = item.icon;
              return (
                <Link
                  key={item.href}
                  href={item.href}
                  className="group rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 text-[var(--oh-text)] no-underline transition-colors hover:border-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                >
                  <div className="flex items-center justify-between gap-3">
                    <span className="inline-flex h-9 w-9 items-center justify-center rounded-lg bg-[var(--oh-orange-light)] text-[var(--oh-primary)]">
                      <Icon size={19} aria-hidden="true" />
                    </span>
                    <ArrowRight size={17} className="text-[var(--oh-muted)] transition-transform group-hover:translate-x-0.5" aria-hidden="true" />
                  </div>
                  <h3 className="mt-3 text-sm font-semibold">{item.title}</h3>
                  <p className="mt-1 text-sm leading-5 text-[var(--oh-text-secondary)]">{item.description}</p>
                </Link>
              );
            })}
          </div>
        </section>

        <section className="mt-6 flex gap-3 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4" aria-label="Read-only boundary">
          <ShieldCheck size={20} className="mt-0.5 shrink-0 text-[var(--oh-primary)]" aria-hidden="true" />
          <div className="text-sm text-[var(--oh-text-secondary)]">
            <p className="font-semibold text-[var(--oh-text)]">Your current POS stays the register.</p>
            <p className="mt-1">
              Checkout, refunds, stock adjustments and price changes are not available in this workspace. Make those changes in
              your existing POS. If you later choose to move checkout to Orithos, you can do it from this same store without
              creating a new account.
            </p>
          </div>
        </section>
      </div>
    </main>
  );
}
