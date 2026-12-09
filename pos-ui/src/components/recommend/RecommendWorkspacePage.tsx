"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import {
  ApiError,
  fetchAiClientConfig,
  groceryRecommend,
  sommelierRecommend,
  type GroceryRecommendCard,
  type SommelierRecommendCard,
} from "@/lib/api";
import { useAuth } from "@/lib/auth";
import {
  KIND_LABELS,
  applyPreset,
  budgetText,
  clearFilters,
  emptyGroceryFilters,
  emptyWineFilters,
  isActionable,
  parseRecommendParams,
  recommendProfileKey,
  recommendSummary,
  toGroceryPayload,
  toRecommendHref,
  toSommelierPayload,
  widenBudget,
  type GroceryFilters,
  type RecommendKind,
  type RecommendPreset,
  type RecommendState,
  type WineFilters,
} from "@/lib/recommend-profile";
import { RecommendPageHeader } from "@/components/recommend/RecommendPageHeader";
import { RecommendPresets } from "@/components/recommend/RecommendPresets";
import { RecommendFilters } from "@/components/recommend/RecommendFilters";
import {
  RecommendResults,
  type RecommendFailure,
  type RecommendStatus,
} from "@/components/recommend/RecommendResults";

const KIND_STORAGE_KEY = "orithos.recommend.lastKind";
const DEBOUNCE_MS = 400;

/**
 * One recommendation workspace for wine and grocery.
 *
 * The URL carries the profile, so Back undoes a filter, refresh keeps the
 * result, and an AI chat answer can deep-link into the same result. No filter is
 * preselected: a result only reflects what the cashier actually chose.
 */
export function RecommendWorkspacePage() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const { ready, hasPermission } = useAuth();

  const searchKey = searchParams.toString();
  const state = useMemo(() => parseRecommendParams(new URLSearchParams(searchKey)), [searchKey]);
  const key = recommendProfileKey(state);

  const canWine = hasPermission("ai.recommend") || hasPermission("ai.sommelier");
  const canGrocery = hasPermission("ai.recommend") || hasPermission("ai.grocery");
  const kindAllowed = state.kind === "wine" ? canWine : canGrocery;
  const allowedKinds = useMemo<RecommendKind[]>(
    () => [canWine ? "wine" : null, canGrocery ? "grocery" : null].filter((kind): kind is RecommendKind => kind != null),
    [canWine, canGrocery],
  );

  const [status, setStatus] = useState<RecommendStatus>("idle");
  const [resultKey, setResultKey] = useState<string | null>(null);
  const [wineCards, setWineCards] = useState<SommelierRecommendCard[]>([]);
  const [groceryCards, setGroceryCards] = useState<GroceryRecommendCard[]>([]);
  const [emptyReason, setEmptyReason] = useState<string | null>(null);
  const [failure, setFailure] = useState<RecommendFailure | null>(null);
  const [knowledge, setKnowledge] = useState<{ verified: number } | null>(null);
  const [announcement, setAnnouncement] = useState("");
  const [aiEnabled, setAiEnabled] = useState<boolean | null>(null);
  const [retryTick, setRetryTick] = useState(0);

  const headingRef = useRef<HTMLHeadingElement | null>(null);
  const focusedInitialRef = useRef(false);
  const mountedKeyRef = useRef(key);
  const bootstrappedRef = useRef(false);

  // Recommendations load immediately, including the unfiltered landing: an
  // empty page until the cashier picks something is not a useful start.
  const canFetch = ready && kindAllowed;
  const hasFilters = isActionable(state);
  // Only a link that arrived with filters pulls the reader into the results.
  const initialHadFiltersRef = useRef(hasFilters);

  // Last-used tab is a convenience only: an explicit ?kind= always wins.
  useEffect(() => {
    if (bootstrappedRef.current) return;
    bootstrappedRef.current = true;
    if (searchParams.get("kind")) return;
    if (window.localStorage.getItem(KIND_STORAGE_KEY) === "grocery") {
      router.replace("/recommend?kind=grocery");
    }
  }, [router, searchParams]);

  useEffect(() => {
    let cancelled = false;
    void fetchAiClientConfig()
      .then((config) => {
        if (!cancelled) setAiEnabled(config.enabled);
      })
      .catch(() => {
        if (!cancelled) setAiEnabled(null);
      });
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    // Nothing is requested before the reader has access; stale results are
    // hidden by displayStatus.
    if (!canFetch) return;

    const controller = new AbortController();
    let cancelled = false;
    const timer = window.setTimeout(async () => {
      setStatus("loading");
      setFailure(null);
      const current = state;
      const summary = recommendSummary(current);
      try {
        if (current.kind === "wine") {
          const result = await sommelierRecommend(toSommelierPayload(current), { signal: controller.signal });
          if (cancelled) return;
          const cards = result.recommendations ?? [];
          setWineCards(cards);
          setGroceryCards([]);
          setEmptyReason(result.emptyReason ?? null);
          setKnowledge(result.knowledgeBased ? { verified: result.verifiedProfileCount ?? 0 } : null);
          setAnnouncement(announcementFor(cards.length, summary));
        } else {
          const result = await groceryRecommend(toGroceryPayload(current), { signal: controller.signal });
          if (cancelled) return;
          const cards = result.recommendations ?? [];
          setGroceryCards(cards);
          setWineCards([]);
          setEmptyReason(result.emptyReason ?? null);
          setKnowledge(null);
          setAnnouncement(announcementFor(cards.length, summary));
        }
        setStatus("ready");
        setResultKey(key);
      } catch (error) {
        if (cancelled || isAbortError(error)) return;
        setStatus("error");
        setResultKey(key);
        setFailure(failureFor(error));
        setAnnouncement("Recommendations could not be loaded.");
      }
    }, DEBOUNCE_MS);

    return () => {
      cancelled = true;
      controller.abort();
      window.clearTimeout(timer);
    };
  }, [key, state, canFetch, retryTick]);

  // Landing straight on a filtered result (chat CTA / shared link) puts the
  // reader in it; a plain visit keeps the normal page reading order.
  useEffect(() => {
    if (status !== "ready") return;
    if (focusedInitialRef.current) return;
    if (!initialHadFiltersRef.current) return;
    if (mountedKeyRef.current !== key) return;
    focusedInitialRef.current = true;
    headingRef.current?.focus();
  }, [status, key]);

  const navigate = useCallback(
    (next: RecommendState) => {
      router.push(toRecommendHref(next));
    },
    [router],
  );

  const handleWineChange = useCallback(
    (patch: Partial<WineFilters>) => {
      navigate({ ...state, wine: { ...state.wine, ...patch } });
    },
    [navigate, state],
  );

  const handleGroceryChange = useCallback(
    (patch: Partial<GroceryFilters>) => {
      navigate({ ...state, grocery: { ...state.grocery, ...patch } });
    },
    [navigate, state],
  );

  const handleKind = useCallback(
    (kind: RecommendKind) => {
      if (kind === state.kind) return;
      window.localStorage.setItem(KIND_STORAGE_KEY, kind);
      navigate({ kind, wine: emptyWineFilters(), grocery: emptyGroceryFilters() });
    },
    [navigate, state.kind],
  );

  const handlePreset = useCallback(
    (preset: RecommendPreset) => {
      window.localStorage.setItem(KIND_STORAGE_KEY, preset.kind);
      navigate(applyPreset(preset));
    },
    [navigate],
  );

  const handleClear = useCallback(() => navigate(clearFilters(state)), [navigate, state]);

  const widenedState = widenBudget(state);
  const widenedLabel = widenedState
    ? widenedState.kind === "wine"
      ? budgetText(widenedState.wine.min, widenedState.wine.max)
      : budgetText(widenedState.grocery.min, widenedState.grocery.max)
    : null;
  const broadenLabel = widenedLabel
    ? `Widen to ${widenedLabel}`
    : `Any ${state.kind === "wine" ? "type" : "category"}`;

  const handleBroaden = useCallback(() => {
    navigate(widenedState ?? clearFilters(state));
  }, [navigate, state, widenedState]);

  // The unfiltered landing answers with the store's default picks, so it still
  // needs a readable description of what was asked for.
  const summary = hasFilters
    ? recommendSummary(state)
    : state.kind === "wine"
      ? "Any style · in stock first"
      : "Any category · in stock first";

  // A URL change is an immediate, visible request; never show the previous
  // profile's results (or its error) as if they answered the new one.
  const stale = resultKey !== key;
  const displayStatus: RecommendStatus = !canFetch ? "idle" : stale ? "loading" : status;
  const displayFailure = stale ? null : failure;

  return (
    <div className="flex h-full min-h-0 flex-col overflow-y-auto">
      <div className="mx-auto w-full max-w-[1440px] p-4 pb-24 md:p-6 md:pb-24">
        <RecommendPageHeader
          title="Recommend"
          subtitle="Find what the customer wants from this store's stock on hand. Out-of-stock options are marked, not sold."
        >
          {state.kind === "wine" && kindAllowed ? (
            <nav aria-label="Wine tools" className="flex flex-wrap items-center gap-x-4 gap-y-2 text-[13px] font-semibold">
              <Link href="/sommelier/catalogue" className="text-[var(--oh-primary)] hover:underline">
                Wine catalogue
              </Link>
              <Link href="/sommelier/identify" className="text-[var(--oh-primary)] hover:underline">
                Identify a label
              </Link>
            </nav>
          ) : null}
        </RecommendPageHeader>

        {aiEnabled === false ? (
          <p className="mt-4 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2.5 text-[13px] leading-5 text-amber-950">
            Chat, voice and label photos are off for this store. Recommendations still match this store&apos;s
            catalogue and in-stock items.
          </p>
        ) : null}

        {!ready ? (
          <p role="status" className="mt-6 text-sm text-[var(--oh-muted)]">
            Loading recommendation access…
          </p>
        ) : allowedKinds.length === 0 ? (
          <div className="mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
            <h2 className="text-[16px] font-semibold text-[var(--oh-text)]">Recommendations are not enabled for your role</h2>
            <p className="mt-1 text-[14px] leading-6 text-[var(--oh-muted)]">
              Ask a store administrator for the Recommend permission (or the AI Workspace task permissions).
            </p>
            <Link
              href="/ai"
              className="mt-3 inline-flex min-h-11 items-center rounded-lg border border-[var(--oh-border)] px-3 text-[14px] font-semibold text-[var(--oh-text)] hover:bg-slate-50"
            >
              Back to Orithos AI
            </Link>
          </div>
        ) : (
          <>
            <div role="tablist" aria-label="Recommendation type" className="mt-5 flex flex-wrap gap-2">
              {(["wine", "grocery"] as const).map((kind) => {
                const enabled = allowedKinds.includes(kind);
                const selected = state.kind === kind;
                return (
                  <button
                    key={kind}
                    type="button"
                    role="tab"
                    id={`recommend-tab-${kind}`}
                    aria-selected={selected}
                    aria-controls="recommend-panel"
                    disabled={!enabled}
                    title={enabled ? undefined : "Your role does not have this permission"}
                    onClick={() => handleKind(kind)}
                    className={`min-h-11 rounded-lg border px-4 py-2 text-[14px] font-semibold transition outline-none focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-40 ${
                      selected
                        ? "border-[var(--oh-primary)] bg-[var(--oh-orange-light)] text-[var(--oh-primary)]"
                        : "border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] text-[var(--oh-text)] hover:border-[var(--oh-primary)]"
                    }`}
                  >
                    {KIND_LABELS[kind]}
                  </button>
                );
              })}
            </div>

            {!kindAllowed ? (
              <div className="mt-6 rounded-xl border border-amber-200 bg-amber-50 p-5 text-amber-950">
                <h2 className="text-[16px] font-semibold">
                  Your role cannot use {KIND_LABELS[state.kind].toLowerCase()} recommendations
                </h2>
                <p className="mt-1 text-[13px] leading-5">
                  Ask an administrator for the matching permission, or switch to a recommendation type you can use.
                </p>
                {allowedKinds[0] ? (
                  <button
                    type="button"
                    onClick={() => handleKind(allowedKinds[0])}
                    className="mt-3 min-h-11 rounded-lg bg-[var(--oh-primary)] px-3 py-2 text-[14px] font-semibold text-white hover:bg-[var(--oh-primary-hover)]"
                  >
                    Switch to {KIND_LABELS[allowedKinds[0]]}
                  </button>
                ) : null}
              </div>
            ) : (
              <div
                role="tabpanel"
                id="recommend-panel"
                aria-labelledby={`recommend-tab-${state.kind}`}
                className="mt-4"
              >
                <RecommendPresets kind={state.kind} onPick={handlePreset} />

                <div className="mt-5 grid gap-5 lg:grid-cols-[320px_minmax(0,1fr)]">
                  <div className="order-2 lg:order-none lg:sticky lg:top-4 lg:self-start">
                    <RecommendFilters
                      state={state}
                      onWineChange={handleWineChange}
                      onGroceryChange={handleGroceryChange}
                      onClear={handleClear}
                    />
                  </div>
                  <div className="order-1 min-w-0 lg:order-none">
                    <RecommendResults
                      kind={state.kind}
                      status={displayStatus}
                      wineCards={wineCards}
                      groceryCards={groceryCards}
                      summary={summary}
                      emptyReason={emptyReason}
                      failure={displayFailure}
                      knowledge={knowledge}
                      announcement={announcement}
                      broadenLabel={broadenLabel}
                      headingRef={headingRef}
                      onRetry={() => setRetryTick((tick) => tick + 1)}
                      onBroaden={handleBroaden}
                      onClear={handleClear}
                    />
                  </div>
                </div>
              </div>
            )}
          </>
        )}
      </div>
    </div>
  );
}

function announcementFor(count: number, summary: string): string {
  if (count === 0) return `No matching picks for ${summary}.`;
  return `${count} ${count === 1 ? "pick" : "picks"} for ${summary}.`;
}

function isAbortError(error: unknown): boolean {
  return typeof error === "object" && error != null && "name" in error && (error as { name?: string }).name === "AbortError";
}

function failureFor(error: unknown): RecommendFailure {
  if (error instanceof ApiError) {
    if (error.code === 40300) {
      return {
        tone: "forbidden",
        message:
          "Your role cannot read this store's catalogue for grocery recommendations. Ask an administrator for AI Report Query access.",
        retryable: false,
      };
    }
    if (error.code === 42901) {
      return {
        tone: "quota",
        message:
          "This store has reached its AI request limit for the hour. Try again after the hour resets, or use product search.",
        retryable: false,
      };
    }
    if (error.status === 401) {
      return { tone: "forbidden", message: "Your session expired. Sign in again to continue.", retryable: false };
    }
    if (error.code === 40000) {
      return {
        tone: "unavailable",
        message: error.message || "Sign in to a store before requesting recommendations.",
        retryable: true,
      };
    }
    return {
      tone: "unavailable",
      message: error.message || "Recommendations are unavailable right now.",
      retryable: true,
    };
  }
  return {
    tone: "unavailable",
    message: "Recommendations could not be reached. Check the connection and try again.",
    retryable: true,
  };
}
