"use client";

import { useEffect, useId, useState } from "react";
import { createPortal } from "react-dom";
import {
  AlertCircle,
  CheckCircle2,
  Info,
  LoaderCircle,
  RefreshCw,
  ShieldCheck,
  Sparkles,
  X,
} from "lucide-react";
import { useDialogFocus } from "@/hooks/useDialogFocus";
import {
  fetchStoreSalesForecastExplanation,
  type StoreSalesForecast,
  type StoreSalesForecastExplanation,
} from "@/lib/store-sales-forecast";

export type ForecastExplanationTarget =
  | { scope: "HORIZON" }
  | { scope: "DAY"; date: string };

function dateObject(date: string) {
  return new Date(`${date}T00:00:00Z`);
}

function shortDate(date: string) {
  return new Intl.DateTimeFormat("en-AU", { timeZone: "UTC", day: "numeric", month: "short" }).format(dateObject(date));
}

function longDate(date: string) {
  return new Intl.DateTimeFormat("en-AU", {
    timeZone: "UTC", weekday: "short", day: "numeric", month: "short", year: "numeric",
  }).format(dateObject(date));
}

function money(value: number, currency: string) {
  return new Intl.NumberFormat("en-AU", {
    style: "currency", currency, minimumFractionDigits: 2, maximumFractionDigits: 2,
  }).format(value);
}

function sourceLabel(source: StoreSalesForecastExplanation["source"]) {
  if (source === "LLM_GENERATED") return "AI explanation";
  if (source === "RULE_BASED") return "Verified rule";
  return "Verified evidence";
}

type LoadState =
  | { phase: "loading" }
  | { phase: "ready"; result: StoreSalesForecastExplanation }
  | { phase: "error"; message: string };

export function ForecastExplanationDialog({
  data,
  target,
  onClose,
}: {
  data: StoreSalesForecast;
  target: ForecastExplanationTarget;
  onClose: () => void;
}) {
  const titleId = useId();
  const narrativeId = useId();
  const evidenceId = useId();
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<LoadState>({ phase: "loading" });
  const selectedDate = target.scope === "DAY" ? target.date : null;
  useDialogFocus(true, onClose, `${data.horizonDays}:${target.scope}:${selectedDate ?? "horizon"}`);

  useEffect(() => {
    const controller = new AbortController();
    void fetchStoreSalesForecastExplanation(data.horizonDays === 7 ? 7 : 28, selectedDate ?? undefined, controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) setState({ phase: "ready", result });
      })
      .catch((cause) => {
        if (controller.signal.aborted) return;
        setState({
          phase: "error",
          message: cause instanceof Error ? cause.message : "The forecast explanation is unavailable right now.",
        });
      });
    return () => controller.abort();
  }, [attempt, data.horizonDays, selectedDate]);

  useEffect(() => {
    const previous = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => { document.body.style.overflow = previous; };
  }, []);

  const selectedDay = selectedDate
    ? data.forecast.find((day) => day.date === selectedDate) ?? null
    : null;
  const previewValue = selectedDate
    ? selectedDay
      ? selectedDay.closed ? money(0, data.currency) : money(selectedDay.netRevenueP50, data.currency)
      : "—"
    : money(data.totals?.netRevenue.p50 ?? 0, data.currency);
  const previewContext = selectedDate
    ? selectedDay?.closed
      ? "Closed day — net sales and units are fixed at zero."
      : selectedDay
        ? `Daily median · P90 upper planning bound ${money(selectedDay.netRevenueP90, data.currency)}`
        : "This date is not part of the current outlook."
    : `Next ${data.horizonDays} days · P90 upper planning bound ${money(data.totals?.netRevenue.p90 ?? 0, data.currency)}`;
  const scopeLabel = selectedDate
    ? `${longDate(selectedDate)}${selectedDay?.closed ? " · Closed" : " · Daily median"}`
    : `Next ${data.horizonDays === 7 ? "7 days" : "4 weeks"} · ${shortDate(data.forecastStartDate)} – ${shortDate(data.forecastEndDate)}`;
  const result = state.phase === "ready" ? state.result : null;
  const leadEvidence = result?.evidence[0];
  const heading = selectedDate ? (selectedDay?.closed ? "Why is this day zero?" : "Why this day's forecast?") : "Why this forecast?";

  return createPortal(
    <div
      className="fixed inset-0 z-[95] grid place-items-center overflow-y-auto bg-slate-950/45 p-3 sm:p-5"
      onMouseDown={(event) => { if (event.target === event.currentTarget) onClose(); }}
    >
      <section
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        className="my-auto max-h-[calc(100dvh-1.5rem)] w-full max-w-2xl overflow-y-auto rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-2xl"
      >
        <header className="flex items-start gap-3 border-b border-[var(--oh-border)] px-4 py-4 sm:px-6 sm:py-5">
          <span className="grid size-11 shrink-0 place-items-center rounded-2xl text-[var(--oh-primary)]" style={{ background: "color-mix(in srgb, var(--oh-primary) 12%, var(--oh-surface-elevated))" }}>
            <Sparkles size={21} aria-hidden="true" />
          </span>
          <div className="min-w-0 flex-1">
            <p className="text-[11px] font-semibold uppercase tracking-[0.14em] text-[var(--oh-primary)]">Forecast explainer</p>
            <h2 id={titleId} className="mt-0.5 text-xl font-semibold tracking-[-0.02em] text-[var(--oh-text)]">{heading}</h2>
            <p className="mt-1 text-sm text-[var(--oh-muted)]">{scopeLabel}</p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close forecast explanation"
            className="grid size-11 shrink-0 place-items-center rounded-xl text-[var(--oh-muted)] hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            <X size={19} aria-hidden="true" />
          </button>
        </header>

        <div className="space-y-4 px-4 py-4 sm:px-6 sm:py-5">
          <div className="rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface)] px-4 py-4">
            <p className="text-[11px] font-semibold uppercase tracking-[0.12em] text-[var(--oh-muted)]">
              {leadEvidence?.label ?? (selectedDate ? "Selected day median" : "Median forecast")}
            </p>
            <p className="mt-1.5 text-2xl font-semibold tracking-[-0.03em] text-[var(--oh-text)] tabular-nums sm:text-3xl">
              {leadEvidence?.value ?? previewValue}
            </p>
            <p className="mt-1.5 text-xs leading-5 text-[var(--oh-muted)] sm:text-sm">{leadEvidence?.context ?? previewContext}</p>
          </div>

          {state.phase === "loading" && (
            <div role="status" aria-live="polite" className="rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
              <div className="flex items-center gap-3">
                <LoaderCircle size={19} className="shrink-0 animate-spin text-[var(--oh-primary)] motion-reduce:animate-none" aria-hidden="true" />
                <div>
                  <p className="text-sm font-semibold text-[var(--oh-text)]">Reading the verified forecast evidence…</p>
                  <p className="mt-0.5 text-xs leading-5 text-[var(--oh-muted)]">Preparing a plain-language explanation. No forecast numbers are generated by the AI.</p>
                </div>
              </div>
              <div className="mt-4 space-y-2" aria-hidden="true">
                <div className="h-3.5 w-4/5 animate-pulse rounded bg-[var(--oh-border)] motion-reduce:animate-none" />
                <div className="h-3 w-full animate-pulse rounded bg-[var(--oh-border)] motion-reduce:animate-none" />
                <div className="h-3 w-2/3 animate-pulse rounded bg-[var(--oh-border)] motion-reduce:animate-none" />
              </div>
            </div>
          )}

          {state.phase === "error" && (
            <div role="alert" className="flex flex-wrap items-start justify-between gap-3 rounded-2xl border border-red-200 bg-red-50 px-4 py-3.5 text-sm text-red-900">
              <span className="flex min-w-0 flex-1 items-start gap-2.5">
                <AlertCircle size={18} className="mt-0.5 shrink-0" aria-hidden="true" />
                <span><strong className="block font-semibold">The explanation could not be loaded.</strong><span className="mt-0.5 block text-xs leading-5 text-red-800">{state.message}</span></span>
              </span>
              <button
                type="button"
                onClick={() => {
                  setState({ phase: "loading" });
                  setAttempt((value) => value + 1);
                }}
                className="inline-flex min-h-10 items-center gap-1.5 rounded-lg border border-red-300 bg-white/70 px-3 text-xs font-semibold hover:bg-red-100 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-red-800"
              >
                <RefreshCw size={13} aria-hidden="true" /> Retry
              </button>
            </div>
          )}

          {result?.source === "EVIDENCE_ONLY" && (
            <div role="status" className="flex items-start gap-2.5 rounded-2xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm leading-6 text-amber-950">
              <AlertCircle size={17} className="mt-1 shrink-0" aria-hidden="true" />
              <span><strong className="font-semibold">AI wording is unavailable right now.</strong> The verified facts below still show exactly what the forecast is built from.</span>
            </div>
          )}

          {result?.explanation && (
            <section aria-labelledby={narrativeId} className="rounded-2xl border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4 sm:p-5">
              <div className="flex flex-wrap items-center gap-2">
                <span className="inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-[11px] font-semibold text-[var(--oh-primary)]" style={{ background: "color-mix(in srgb, var(--oh-primary) 12%, var(--oh-surface-elevated))" }}>
                  {result.source === "LLM_GENERATED" ? <Sparkles size={13} aria-hidden="true" /> : <ShieldCheck size={13} aria-hidden="true" />}
                  {sourceLabel(result.source)}
                </span>
                {result.cached && <span className="text-[11px] text-[var(--oh-muted)]">Reused for an identical forecast</span>}
                <span className="ml-auto inline-flex items-center gap-1 text-[11px] text-[var(--oh-muted)]"><ShieldCheck size={12} aria-hidden="true" /> Grounded in server-verified facts</span>
              </div>
              <h3 id={narrativeId} className="mt-3 text-base font-semibold leading-6 text-[var(--oh-text)]">{result.explanation.headline}</h3>
              <p className="mt-1.5 text-sm leading-6 text-[var(--oh-text)]">{result.explanation.summary}</p>
              <ol className="mt-4 space-y-3 border-t border-[var(--oh-border)] pt-3.5">
                {result.explanation.drivers.map((driver) => (
                  <li key={`${driver.title}:${driver.detail}`} className="flex items-start gap-2.5">
                    <CheckCircle2 size={16} className="mt-0.5 shrink-0 text-[var(--oh-primary)]" aria-hidden="true" />
                    <div className="min-w-0">
                      <p className="text-sm font-semibold text-[var(--oh-text)]">{driver.title}</p>
                      <p className="mt-0.5 text-sm leading-6 text-[var(--oh-muted)]">{driver.detail}</p>
                      <p className="mt-1 text-[11px] font-medium text-[var(--oh-muted)]">
                        Evidence {driver.evidenceIds.map((id) => result.evidence.findIndex((item) => item.id === id) + 1).filter((index) => index > 0).join(", ")}
                      </p>
                    </div>
                  </li>
                ))}
              </ol>
            </section>
          )}

          {result && (
            <section aria-labelledby={evidenceId}>
              <div className="flex items-end justify-between gap-3">
                <div>
                  <h3 id={evidenceId} className="text-sm font-semibold text-[var(--oh-text)]">Verified evidence</h3>
                  <p className="mt-0.5 text-xs leading-5 text-[var(--oh-muted)]">Exact facts supplied to the explanation by the Orithos forecast engine.</p>
                </div>
                <span className="hidden shrink-0 items-center gap-1 text-[11px] font-medium text-[var(--oh-muted)] sm:inline-flex"><ShieldCheck size={13} aria-hidden="true" /> Not AI-authored</span>
              </div>
              <ol className="mt-2.5 space-y-2">
                {result.evidence.map((item, index) => (
                  <li key={item.id} className="flex items-start gap-3 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-3">
                    <span className="grid size-6 shrink-0 place-items-center rounded-full bg-[var(--oh-surface)] text-[11px] font-semibold tabular-nums text-[var(--oh-muted)]">{index + 1}</span>
                    <div className="min-w-0 flex-1">
                      <p className="text-[11px] font-semibold uppercase tracking-[0.09em] text-[var(--oh-muted)]">{item.label}</p>
                      <p className="mt-0.5 break-words text-sm font-semibold text-[var(--oh-text)]">{item.value}</p>
                      <p className="mt-1 break-words text-xs leading-5 text-[var(--oh-muted)]">{item.context}</p>
                    </div>
                  </li>
                ))}
              </ol>
            </section>
          )}

          <div className="flex items-start gap-2 rounded-xl bg-[var(--oh-surface)] px-3.5 py-3 text-xs leading-5 text-[var(--oh-muted)]">
            <Info size={15} className="mt-0.5 shrink-0 text-[var(--oh-primary)]" aria-hidden="true" />
            <p>{result?.disclaimer ?? "The explanation translates the statistical forecast and cannot guarantee an outcome. Promotions, weather, stock availability, staffing and local events are not model inputs."}</p>
          </div>

          <footer className="flex items-center justify-between gap-3 border-t border-[var(--oh-border)] pt-4">
            <span className="text-[11px] text-[var(--oh-muted)]">Forecast {result?.modelVersion || data.modelVersion} · data through {shortDate(result?.completeThrough || data.completeThrough)}</span>
            <button type="button" onClick={onClose} className="min-h-11 rounded-xl bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
              Close
            </button>
          </footer>
        </div>
      </section>
    </div>,
    document.body,
  );
}
