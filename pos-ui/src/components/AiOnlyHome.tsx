"use client";

import { useEffect, useState, useSyncExternalStore } from "react";
import Link from "next/link";
import { ArrowRight, BarChart3, Check, Link2, MessageCircle, PackageSearch, ShieldCheck } from "lucide-react";
import { useAuth } from "@/lib/auth";
import { ConnectionDataPanel } from "@/components/ConnectionDataPanel";
import { FirstInsightReport } from "@/components/FirstInsightReport";
import { OwnerFirstLookReport } from "@/components/OwnerFirstLookReport";
import { ShopfrontDataStatus } from "@/components/ShopfrontDataStatus";
import { AiOnlyAttention } from "@/components/ai-only/AiOnlyAttention";
import { AiOnlyWeekPulse } from "@/components/ai-only/AiOnlyWeekPulse";
import { api } from "@/lib/api";
import { shopfrontStage } from "@/lib/shopfront-sync-status";
import {
  acknowledgeSalesHistoryReady,
  salesHistoryReadyAcknowledged,
  salesHistoryReadyToken,
  subscribeSalesHistoryReadyAck,
} from "@/lib/shopfront-ready-signal";
import { consumeSnapshotReadyNotice } from "@/lib/shopfront-snapshot-handoff";
import { useShopfrontSyncStatus } from "@/lib/use-shopfront-sync-status";

const ADVICE_LINKS = [
  {
    href: "/stock/replenishment",
    icon: PackageSearch,
    title: "Inventory advice",
    description: "See what needs attention next, based on your imported stock and sales.",
  },
  {
    href: "/stock/price-suggestions",
    icon: BarChart3,
    title: "Pricing advice",
    description: "Review price candidates from shelf price, cost and recent sales.",
  },
  {
    href: "/assistant",
    icon: MessageCircle,
    title: "Ask Orithos",
    description: "Ask questions about your store data in plain language.",
  },
] as const;

type TrialState = {
  status: "NOT_STARTED" | "TRIAL" | "EXPIRED" | string;
  trialEndsAt?: string | null;
  daysRemaining?: number | null;
  canUseAi?: boolean;
  previewActive?: boolean;
  accessLevel?: "NONE" | "PREVIEW" | "FULL" | string;
};

type MigrationGuidance = {
  eligible: boolean;
  recommended: boolean;
  answersReceived: number;
  requiredAnswers: number;
  deepDataReady: boolean;
  coverageDays: number;
  why: string[];
};

export function AiOnlyHome() {
  const { user, hasPermission } = useAuth();
  const [trial, setTrial] = useState<TrialState | null>(null);
  const [guidance, setGuidance] = useState<MigrationGuidance | null>(null);
  const [nativePreview, setNativePreview] = useState(false);
  const [snapshotNoticeOpen, setSnapshotNoticeOpen] = useState(false);
  const canManageStore = Boolean(user?.isAdmin || hasPermission("settings.store"));
  const trialActive = trial?.status === "TRIAL";
  const previewActive = trial?.previewActive === true;
  const firstName = user?.name?.trim().split(/\s+/)[0] || "";
  const { sync: readinessSync } = useShopfrontSyncStatus();
  const salesReadyToken = salesHistoryReadyToken(shopfrontStage(readinessSync, "sales90d"));
  const salesReadyAcknowledged = useSyncExternalStore(
    subscribeSalesHistoryReadyAck,
    () => salesHistoryReadyAcknowledged(salesReadyToken),
    () => true,
  );
  const showSalesReadyDot = Boolean(salesReadyToken) && !salesReadyAcknowledged;
  useEffect(() => {
    const timer = window.setTimeout(() => {
      if (consumeSnapshotReadyNotice()) setSnapshotNoticeOpen(true);
    }, 0);
    return () => window.clearTimeout(timer);
  }, []);
  useEffect(() => {
    if (!snapshotNoticeOpen) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") setSnapshotNoticeOpen(false);
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [snapshotNoticeOpen]);
  useEffect(() => {
    let active = true;
    let timer: number | undefined;
    const load = () => {
      void api.get<{ trial?: TrialState | null; aiOnlyPreview?: boolean }>("/api/workspace/state")
        .then((state) => {
          if (!active) return;
          const nextTrial = state.trial ?? null;
          setTrial(nextTrial);
          setNativePreview(state.aiOnlyPreview === true);
          if (nextTrial?.status === "TRIAL") {
            if (timer) window.clearInterval(timer);
            timer = undefined;
          }
        })
        .catch(() => { if (active) setTrial(null); });
    };
    load();
    timer = window.setInterval(load, 20000);
    return () => {
      active = false;
      if (timer) window.clearInterval(timer);
    };
  }, []);
  useEffect(() => {
    if (!canManageStore || nativePreview || trial?.status !== "TRIAL") return;
    let active = true;
    void api.get<MigrationGuidance>("/api/pos-activation/guidance")
      .then((next) => { if (active) setGuidance(next); })
      .catch(() => { if (active) setGuidance(null); });
    return () => { active = false; };
  }, [canManageStore, nativePreview, trial?.status]);
  return (
    <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--brand-canvas)] px-4 py-5 text-[var(--oh-text)] sm:px-6 sm:py-7">
      {snapshotNoticeOpen ? (
        <div
          className="fixed inset-0 z-50 grid place-items-center bg-black/40 p-4"
          role="dialog"
          aria-modal="true"
          aria-labelledby="snapshot-ready-title"
          aria-describedby="snapshot-ready-body"
        >
          <div className="w-full max-w-md rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 text-[var(--oh-text)] shadow-xl">
            <p className="text-[11px] font-semibold uppercase tracking-[.14em] text-[var(--oh-primary)]">
              Snapshot ready
            </p>
            <h2 id="snapshot-ready-title" className="mt-1.5 text-lg font-semibold">
              Your store snapshot is in.
            </h2>
            <div id="snapshot-ready-body" className="mt-2 space-y-2 text-sm leading-6 text-[var(--oh-text-secondary)]">
              <p>
                Your first snapshot report is ready. Open the Orithos Assistant extension in the right-hand
                browser sidebar to view it.
              </p>
              <p>
                The 90-day sales history and earlier sales keep syncing in the background. Full questions and
                detailed reports unlock automatically when the 90-day history is ready.
              </p>
            </div>
            <div className="mt-4 flex justify-end">
              <button
                type="button"
                autoFocus
                onClick={() => setSnapshotNoticeOpen(false)}
                className="inline-flex min-h-11 items-center justify-center rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
              >
                Got it
              </button>
            </div>
          </div>
        </div>
      ) : null}
      <div className="mx-auto w-full max-w-6xl">
        <header className="flex flex-col gap-4 lg:flex-row lg:items-end lg:justify-between">
          <div className="max-w-3xl">
            <div className="flex flex-wrap items-center gap-2">
              <p className="text-[12px] font-semibold uppercase tracking-[.13em] text-[var(--oh-primary)]">AI Today</p>
              <span className="rounded-full border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-2.5 py-0.5 text-[11.5px] font-semibold text-[var(--oh-text-secondary)]">
                {nativePreview ? "AI-only preview" : "AI-only workspace"}
              </span>
            </div>
            <h1 className="oh-type-title mt-2">{firstName ? `Welcome back, ${firstName}` : "Welcome to your AI workspace"}</h1>
            <p className="mt-2 max-w-2xl text-[15px] leading-6 text-[var(--oh-muted)]">
              Here&apos;s what changed and what deserves a closer look, using the data this outlet has connected.
            </p>
          </div>
          <div className="flex shrink-0 flex-wrap items-center gap-2">
            <ShopfrontDataStatus />
            <Link
              href="/assistant"
              onClick={() => acknowledgeSalesHistoryReady(salesReadyToken)}
              className="relative inline-flex min-h-11 items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white no-underline hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
            >
              <MessageCircle size={16} aria-hidden="true" />
              Ask Orithos
              {showSalesReadyDot ? (
                <>
                  <span className="h-2 w-2 rounded-full bg-emerald-300 ring-2 ring-[var(--oh-primary)]" aria-hidden="true" />
                  <span className="sr-only">90-day answers ready</span>
                </>
              ) : null}
            </Link>
            <Link
              href="/connections"
              className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md border border-[var(--oh-border-strong)] bg-[var(--oh-surface-elevated)] px-4 text-sm font-semibold text-[var(--oh-text)] no-underline hover:border-[var(--oh-primary)] hover:text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
            >
              <Link2 size={16} aria-hidden="true" />
              Data connection
            </Link>
          </div>
        </header>

        {nativePreview ? (
          <p className="mt-4 flex w-fit max-w-full flex-wrap items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-2 text-sm text-[var(--oh-text-secondary)]" role="status">
            <span className="font-semibold text-[var(--oh-text)]">AI-only preview</span>
            <span>Read-only view of this outlet&apos;s Orithos data. Checkout stays in Orithos POS; switch back from Settings → Store mode.</span>
          </p>
        ) : trial ? (
          <p className="mt-4 flex w-fit max-w-full flex-wrap items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-2 text-sm text-[var(--oh-text-secondary)]" role="status">
            {trial.status === "TRIAL" ? (
              <>
                <span className="font-semibold text-[var(--oh-text)]">AI trial active</span>
                <span>
                  {trial.daysRemaining ?? 0} day{(trial.daysRemaining ?? 0) === 1 ? "" : "s"} remaining
                  {trial.trialEndsAt ? ` · ends ${new Date(trial.trialEndsAt).toLocaleDateString()}` : ""}
                </span>
              </>
            ) : trial.status === "NOT_STARTED" && trial.canUseAi ? (
              <>
                <span className="font-semibold text-[var(--oh-text)]">Your first store snapshot is ready</span>
                <span>AI answers unlock when the 90-day sales history is ready. Your 14-day trial has not started yet.</span>
              </>
            ) : trial.status === "EXPIRED" ? (
              <>
                <span className="font-semibold text-[var(--oh-text)]">AI trial ended</span>
                <span>Your data stays viewable. AI generation and connector refresh are paused; this store is still AI-only.</span>
              </>
            ) : (
              <>
                <span className="font-semibold text-[var(--oh-text)]">AI trial not started</span>
                <span>Your snapshot report unlocks after the quick stock and sales snapshot. AI answers and the 14-day trial start when the 90-day history is ready.</span>
              </>
            )}
          </p>
        ) : null}

        {trialActive ? (
          <div className="mt-6 flex flex-col gap-4">
            <AiOnlyWeekPulse />
            <AiOnlyAttention />
            <FirstInsightReport />
            <OwnerFirstLookReport />
          </div>
        ) : previewActive ? (
          <OwnerFirstLookReport />
        ) : null}

        {!trialActive && !previewActive ? <section aria-labelledby="getting-started" className="mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 shadow-[var(--oh-shadow-card)]">
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <h2 id="getting-started" className="text-base font-semibold">Bring in your store data</h2>
              <p className="mt-1 text-sm text-[var(--oh-text-secondary)]">
                Until your POS is connected, AI suggestions will wait for data.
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
              <p className="mt-1.5 text-sm text-[var(--oh-text-secondary)]">Your account and store are ready. No fake data was added.</p>
            </li>
            <li className="rounded-lg border border-[var(--oh-border)] p-3">
              <span className="flex items-center gap-2 text-sm font-semibold"><Link2 size={16} className="text-[var(--oh-primary)]" aria-hidden="true" />2. Authorise read-only access</span>
              <p className="mt-1.5 text-sm text-[var(--oh-text-secondary)]">Choose your POS and import products, stock, sales and, where available, cost.</p>
            </li>
            <li className="rounded-lg border border-[var(--oh-border)] p-3">
              <span className="flex items-center gap-2 text-sm font-semibold"><BarChart3 size={16} className="text-[var(--oh-primary)]" aria-hidden="true" />3. Review advice</span>
              <p className="mt-1.5 text-sm text-[var(--oh-text-secondary)]">Each suggestion shows its data date and limits. Accepting or dismissing only records feedback.</p>
            </li>
          </ol>
          <div className="mt-5 border-t border-[var(--oh-border)] pt-4">
            <h3 className="text-sm font-semibold">Your imported data</h3>
            <div className="mt-2">
              <ConnectionDataPanel allowActions={false} />
            </div>
          </div>
        </section> : null}

        {!previewActive ? <section aria-labelledby="ai-areas" className="mt-7">
          <div className="flex items-end justify-between gap-3">
            <div>
              <p className="text-[12px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">Go deeper</p>
              <h2 id="ai-areas" className="mt-1 text-base font-semibold">Explore your AI workspace</h2>
            </div>
          </div>
          <div className="mt-3 grid gap-3 md:grid-cols-3">
            {ADVICE_LINKS.map((item) => {
              const Icon = item.icon;
              return (
                <Link
                  key={item.href}
                  href={item.href}
                  onClick={item.href === "/assistant" ? () => acknowledgeSalesHistoryReady(salesReadyToken) : undefined}
                  className="group rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 text-[var(--oh-text)] no-underline transition-colors hover:border-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                >
                  <div className="flex items-center justify-between gap-3">
                    <span className="inline-flex h-9 w-9 items-center justify-center rounded-lg bg-[var(--oh-orange-light)] text-[var(--oh-primary)]">
                      <Icon size={19} aria-hidden="true" />
                    </span>
                    <span className="inline-flex items-center gap-1.5">
                      {showSalesReadyDot && item.href === "/assistant" ? (
                        <span className="h-2 w-2 rounded-full bg-emerald-500" aria-hidden="true" />
                      ) : null}
                      <ArrowRight size={17} className="text-[var(--oh-muted)] transition-transform group-hover:translate-x-0.5" aria-hidden="true" />
                    </span>
                  </div>
                  <h3 className="mt-3 text-sm font-semibold">{item.title}</h3>
                  <p className="mt-1 text-sm leading-5 text-[var(--oh-text-secondary)]">{item.description}</p>
                  {showSalesReadyDot && item.href === "/assistant" ? <span className="sr-only">90-day answers ready</span> : null}
                </Link>
              );
            })}
          </div>
        </section> : null}

        {canManageStore && !nativePreview && guidance?.eligible && trialActive ? (
          <section
            aria-labelledby="migration-guidance-title"
            className="mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5"
          >
            {guidance.recommended ? (
              <div className="flex flex-wrap items-start justify-between gap-4">
                <div className="max-w-2xl">
                  <p className="text-xs font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">Optional next step</p>
                  <h2 id="migration-guidance-title" className="mt-1.5 text-base font-semibold">Orithos is already answering real questions.</h2>
                  <p className="mt-1 text-sm leading-6 text-[var(--oh-text-secondary)]">
                    You&apos;ve received {guidance.answersReceived} answers with the full store picture. If you want Orithos
                    checkout next, preview switching this outlet only. Nothing changes until you confirm, and you can undo
                    before the first native sale.
                  </p>
                </div>
                <Link
                  href="/activate-pos"
                  className="inline-flex min-h-11 shrink-0 items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white no-underline hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                >
                  Review this outlet&apos;s POS preview
                  <ArrowRight size={16} aria-hidden="true" />
                </Link>
              </div>
            ) : (
              <div>
                <p className="text-xs font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">Keep your current POS</p>
                <h2 id="migration-guidance-title" className="mt-1.5 text-base font-semibold">Moving checkout is your choice, not a setup task.</h2>
                <p className="mt-1 max-w-3xl text-sm leading-6 text-[var(--oh-text-secondary)]">
                  We&apos;ll suggest checkout after the full data picture is ready and Orithos has answered at least{" "}
                  {guidance.requiredAnswers} questions. So far:{" "}
                  <span className="font-semibold text-[var(--oh-text)]">{guidance.answersReceived} of {guidance.requiredAnswers} answers</span>.
                  {guidance.why[0] ? ` ${guidance.why[0]}` : ""}
                </p>
                <progress
                  className="mt-3 h-2 w-full max-w-md accent-[var(--oh-primary)]"
                  max={guidance.requiredAnswers}
                  value={Math.min(guidance.answersReceived, guidance.requiredAnswers)}
                  aria-label="Questions answered before Orithos suggests a POS preview"
                />
                <p className="mt-2 text-xs text-[var(--oh-muted)]">
                  No action needed now. If you already want to explore, you can <Link href="/activate-pos" className="font-semibold text-[var(--oh-primary)] underline">review a preview anyway</Link>.
                </p>
              </div>
            )}
          </section>
        ) : null}

        <section className="mt-6 flex gap-3 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4" aria-label="Read-only boundary">
          <ShieldCheck size={20} className="mt-0.5 shrink-0 text-[var(--oh-primary)]" aria-hidden="true" />
          <div className="text-sm text-[var(--oh-text-secondary)]">
            <p className="font-semibold text-[var(--oh-text)]">{nativePreview ? "Checkout stays in Orithos POS." : "Your current POS stays the register."}</p>
            {nativePreview ? (
              <p className="mt-1">
                Checkout, refunds, stock adjustments and price changes are disabled. Your Orithos ledger is unchanged —
                switch back from Settings → Store mode.
              </p>
            ) : (
              <p className="mt-1">
                Checkout, refunds, stock adjustments and price changes stay in your existing POS. Orithos only reads the
                data you connect.
              </p>
            )}
          </div>
        </section>
      </div>
    </main>
  );
}
