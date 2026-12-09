"use client";

import type { RefObject } from "react";
import Link from "next/link";
import { ProductRecommendCard } from "@/components/recommend/ProductRecommendCard";
import { WineCard } from "@/components/sommelier/WineCard";
import type { GroceryRecommendCard, SommelierRecommendCard } from "@/lib/api";
import type { RecommendKind } from "@/lib/recommend-profile";

export type RecommendStatus = "idle" | "loading" | "ready" | "error";

export interface RecommendFailure {
  tone: "forbidden" | "quota" | "unavailable";
  message: string;
  retryable: boolean;
}

export function RecommendResults({
  kind,
  status,
  wineCards,
  groceryCards,
  summary,
  emptyReason,
  failure,
  knowledge,
  announcement,
  broadenLabel,
  askHref,
  headingRef,
  onRetry,
  onBroaden,
  onClear,
}: {
  kind: RecommendKind;
  status: RecommendStatus;
  wineCards: SommelierRecommendCard[];
  groceryCards: GroceryRecommendCard[];
  summary: string;
  emptyReason: string | null;
  failure: RecommendFailure | null;
  knowledge: { verified: number } | null;
  announcement: string;
  broadenLabel: string;
  askHref: string | null;
  headingRef: RefObject<HTMLHeadingElement | null>;
  onRetry: () => void;
  onBroaden: () => void;
  onClear: () => void;
}) {
  const cards = kind === "wine" ? wineCards : groceryCards;
  const count = cards.length;
  const showCards = status === "ready" && count > 0;
  const showSkeleton = status === "loading" && (kind === "wine" ? wineCards.length : groceryCards.length) === 0;

  return (
    <section aria-busy={status === "loading"} className="@container min-w-0">
      <p role="status" aria-live="polite" className="sr-only">
        {announcement}
      </p>

      <div className="flex flex-wrap items-end justify-between gap-2">
        <div className="min-w-0">
          <h2
            ref={headingRef}
            tabIndex={-1}
            className="text-[16px] font-semibold text-[var(--oh-text)] outline-none"
          >
            {showCards ? `${count} ${count === 1 ? "pick" : "picks"}` : "Recommendations"}
          </h2>
          {summary && status === "ready" ? (
            <p className="mt-1 text-[13px] leading-5 text-[var(--oh-muted)]">For {summary}</p>
          ) : null}
        </div>
        {status === "loading" ? (
          <p className="text-[13px] text-[var(--oh-muted)]">Matching this store&apos;s stock…</p>
        ) : null}
      </div>

      {knowledge && showCards ? (
        <p className="mt-3 rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2 text-[13px] font-medium text-emerald-900">
          Ranked with approved wine knowledge · {knowledge.verified} verified{" "}
          {knowledge.verified === 1 ? "profile" : "profiles"}
        </p>
      ) : null}

      {failure ? (
        <div
          role="alert"
          className={`mt-3 rounded-lg border px-3 py-2.5 text-[13px] leading-5 ${
            failure.tone === "quota"
              ? "border-amber-200 bg-amber-50 text-amber-950"
              : "border-red-200 bg-red-50 text-red-900"
          }`}
        >
          <p>{failure.message}</p>
          <div className="mt-2 flex flex-wrap gap-3">
            {failure.retryable ? (
              <button
                type="button"
                onClick={onRetry}
                className="min-h-9 font-semibold underline underline-offset-2"
              >
                Try again
              </button>
            ) : null}
            <button type="button" onClick={onClear} className="min-h-9 font-semibold underline underline-offset-2">
              Start over
            </button>
          </div>
        </div>
      ) : null}

      {status === "idle" && !failure ? (
        <div className="mt-3 rounded-xl border border-dashed border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
          <p className="text-[14px] font-medium text-[var(--oh-text)]">
            Pick a {kind === "wine" ? "type or a budget" : "category or a budget"} to see in-stock picks.
          </p>
          <p className="mt-1 text-[13px] leading-5 text-[var(--oh-muted)]">
            Or start from a suggestion above. Results only include what this store can sell today.
          </p>
          {askHref ? (
            <Link
              href={askHref}
              className="mt-3 inline-flex min-h-9 items-center text-[13px] font-semibold text-[var(--oh-primary)] hover:underline"
            >
              Ask Orithos AI instead
            </Link>
          ) : null}
        </div>
      ) : null}

      {showSkeleton ? (
        <div className="mt-3 grid gap-4 @xl:grid-cols-2 @5xl:grid-cols-3" aria-hidden="true">
          {[0, 1, 2].map((index) => (
            <div
              key={index}
              className="h-56 animate-pulse rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]"
            />
          ))}
        </div>
      ) : null}

      {status === "ready" && count === 0 && !failure ? (
        <div className="mt-3 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
          <p className="text-[14px] font-medium text-[var(--oh-text)]">
            {emptyReason ?? "No matching in-stock items."}
          </p>
          <p className="mt-1 text-[13px] leading-5 text-[var(--oh-muted)]">
            Nothing is suggested outside this store&apos;s stock.
          </p>
          <div className="mt-3 flex flex-wrap gap-3">
            <button
              type="button"
              onClick={onBroaden}
              className="min-h-11 rounded-lg bg-[var(--oh-primary)] px-3 py-2 text-[14px] font-semibold text-white hover:bg-[var(--oh-primary-hover)]"
            >
              {broadenLabel}
            </button>
            <button
              type="button"
              onClick={onClear}
              className="min-h-11 rounded-lg border border-[var(--oh-border)] px-3 py-2 text-[14px] font-semibold text-[var(--oh-text)] hover:bg-slate-50"
            >
              Start over
            </button>
          </div>
        </div>
      ) : null}

      {showCards ? (
        <div className="mt-3 grid gap-4 @xl:grid-cols-2 @5xl:grid-cols-3">
          {kind === "wine"
            ? wineCards.map((card) => <WineCard key={card.productId} card={card} />)
            : groceryCards.map((card) => <ProductRecommendCard key={card.productId} card={card} />)}
        </div>
      ) : null}
    </section>
  );
}
