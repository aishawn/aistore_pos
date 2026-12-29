"use client";

import type { RefObject } from "react";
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
  headingRef: RefObject<HTMLHeadingElement | null>;
  onRetry: () => void;
  onBroaden: () => void;
  onClear: () => void;
}) {
  const cards = kind === "wine" ? wineCards : groceryCards;
  const count = cards.length;
  // Keep the previous picks visible while the next profile loads; they are only
  // presented as the answer once the response for the current URL has arrived.
  const showCards = count > 0 && (status === "ready" || status === "loading");
  const showSkeleton = status === "loading" && count === 0;
  const outOfStock = kind === "wine"
    ? wineCards.filter((card) => Number(card.stockQuantity ?? 0) <= 0).length
    : groceryCards.filter((card) => Number(card.stockQuantity ?? 0) <= 0).length;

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
          {kind !== "wine" && showCards && status === "ready" ? (
            <p className="mt-1 text-[12px] leading-5 text-[var(--oh-muted)]">Prices in AUD, GST included.</p>
          ) : null}
        </div>
        {status === "loading" ? (
          <p className="text-[13px] text-[var(--oh-muted)]">Matching this store&apos;s stock…</p>
        ) : null}
      </div>

      {knowledge && showCards && status === "ready" ? (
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

      {showCards && status === "ready" && outOfStock > 0 ? (
        <p
          className={`mt-3 rounded-lg border px-3 py-2 text-[13px] leading-5 ${
            outOfStock === count
              ? "border-amber-200 bg-amber-50 text-amber-950"
              : "border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] text-[var(--oh-text-secondary)]"
          }`}
        >
          {outOfStock === count
            ? "Nothing is in stock for this search. These options are out of stock — check with the customer before offering them."
            : outOfStock === 1
              ? "1 of these picks is out of stock and cannot be added to the cart."
              : `${outOfStock} of these picks are out of stock and cannot be added to the cart.`}
        </p>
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
            {emptyReason ?? "No matching items."}
          </p>
          <p className="mt-1 text-[13px] leading-5 text-[var(--oh-muted)]">
            Nothing is suggested outside this store&apos;s catalogue.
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
        <div
          className={`mt-3 grid gap-4 @xl:grid-cols-2 @5xl:grid-cols-3 ${
            status === "loading" ? "opacity-60 transition-opacity" : ""
          }`}
        >
          {kind === "wine"
            ? wineCards.map((card) => <WineCard key={card.productId} card={card} />)
            : groceryCards.map((card) => <ProductRecommendCard key={card.productId} card={card} />)}
        </div>
      ) : null}
    </section>
  );
}
