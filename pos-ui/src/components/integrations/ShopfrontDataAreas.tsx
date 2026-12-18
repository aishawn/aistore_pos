import { AlertTriangle, CheckCircle2, Info, LoaderCircle } from "lucide-react";
import type {
  ShopfrontArea,
  ShopfrontWarning,
} from "@/lib/shopfront-overview";
import type { PosIntegrationCounts } from "./shopfront-display";
import {
  AREA_STATE_LABELS,
  addPosMetrics,
  areaTone,
  formatDateTime,
  formatRelative,
} from "./shopfront-display";
import { ShopfrontStatusPill } from "./ShopfrontStatusPill";

export function ShopfrontDataAreas({
  areas,
  warnings,
  timezone,
  posCounts,
  canManage,
  busyAction,
  syncDisabledReason,
  onSyncSettings,
}: {
  areas: ShopfrontArea[];
  warnings: ShopfrontWarning[];
  timezone: string;
  posCounts: PosIntegrationCounts;
  canManage: boolean;
  busyAction: string | null;
  syncDisabledReason: string | null;
  onSyncSettings?: () => void;
}) {
  return (
    <div>
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <div>
          <h3 className="text-sm font-semibold text-[var(--oh-text)]">What Shopfront sent</h3>
          <p className="mt-0.5 text-xs text-[var(--oh-muted)]">
            Latest recorded run and what is in Orithos now.
          </p>
        </div>
        <p className="text-xs text-[var(--oh-muted)]">Times in {timezone}</p>
      </div>

      <div className="mt-3 grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
        {areas.map((area) => {
          const metrics = addPosMetrics(area, posCounts);
          const settingsAction = area.key === "settings"
            && canManage
            && onSyncSettings !== undefined;
          const settingsBusy = busyAction === "sync:settings";
          return (
            <article
              key={area.key}
              className="flex min-w-0 flex-col rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4"
            >
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div className="min-w-0">
                  <h4 className="text-sm font-semibold text-[var(--oh-text)]">{area.label}</h4>
                  <p className="mt-0.5 text-xs leading-5 text-[var(--oh-muted)]">{area.description}</p>
                </div>
                <ShopfrontStatusPill
                  label={AREA_STATE_LABELS[area.state]}
                  tone={areaTone(area.state)}
                  spinning={area.state === "syncing"}
                />
              </div>

              <div className="mt-3 grid gap-2">
                {metrics.length > 0 ? metrics.map((metric) => (
                  <div key={`${metric.label}-${metric.value}`}>
                    <p className="text-[11px] font-medium uppercase tracking-wide text-[var(--oh-muted)]">
                      {metric.label}
                    </p>
                    <p className="mt-0.5 text-sm font-semibold tabular-nums text-[var(--oh-text)]">
                      {metric.value}
                    </p>
                    {metric.hint ? (
                      <p className="mt-0.5 text-xs leading-5 text-[var(--oh-muted)]">{metric.hint}</p>
                    ) : null}
                  </div>
                )) : (
                  <p className="text-sm leading-5 text-[var(--oh-muted)]">
                    No counts recorded for the latest run.
                  </p>
                )}
              </div>

              {settingsAction ? (
                <div className="mt-3">
                  <button
                    type="button"
                    disabled={busyAction !== null || syncDisabledReason !== null}
                    title={syncDisabledReason ?? undefined}
                    onClick={onSyncSettings}
                    className="inline-flex min-h-11 items-center justify-center gap-2 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-xs font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50"
                  >
                    {settingsBusy ? <LoaderCircle size={14} className="animate-spin" aria-hidden="true" /> : null}
                    Sync settings now
                  </button>
                </div>
              ) : null}

              <div className="mt-3 flex flex-wrap items-center justify-between gap-x-2 gap-y-1 border-t border-[var(--oh-border)] pt-3 text-xs text-[var(--oh-muted)]">
                <span>Last success: {formatDateTime(area.lastSuccessAt, timezone)}</span>
                {area.latestRunAt && (area.state === "warnings" || area.state === "attention") ? (
                  <span>Latest attempt {formatRelative(area.latestRunAt)}</span>
                ) : null}
              </div>
            </article>
          );
        })}
      </div>

      <ShopfrontWarnings warnings={warnings} />
    </div>
  );
}

export function ShopfrontWarnings({ warnings }: { warnings: ShopfrontWarning[] }) {
  const review = warnings.filter((warning) => warning.severity === "review");
  const limitations = warnings.filter((warning) => warning.severity === "limitation");

  if (warnings.length === 0) {
    return (
      <div className="mt-5 flex items-center gap-2 rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2.5 text-sm text-emerald-800">
        <CheckCircle2 size={16} className="shrink-0" aria-hidden="true" />
        No Shopfront sync warnings.
      </div>
    );
  }

  return (
    <div className="mt-5 grid gap-3 lg:grid-cols-2">
      {review.length > 0 ? (
        <WarningGroup
          title={`Needs attention (${review.length})`}
          warnings={review}
          tone="review"
        />
      ) : null}
      {limitations.length > 0 ? (
        <WarningGroup
          title={`Shopfront limitations (${limitations.length})`}
          warnings={limitations}
          tone="limitation"
        />
      ) : null}
    </div>
  );
}

function WarningGroup({
  title,
  warnings,
  tone,
}: {
  title: string;
  warnings: ShopfrontWarning[];
  tone: "review" | "limitation";
}) {
  const isReview = tone === "review";
  return (
    <section
      aria-label={title}
      className={isReview
        ? "rounded-lg border border-amber-200 bg-amber-50/60 px-3 py-3"
        : "rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-3"}
    >
      <h4 className={`flex items-center gap-1.5 text-xs font-semibold ${isReview ? "text-amber-900" : "text-[var(--oh-text-secondary)]"}`}>
        {isReview
          ? <AlertTriangle size={14} className="shrink-0" aria-hidden="true" />
          : <Info size={14} className="shrink-0" aria-hidden="true" />}
        {title}
      </h4>
      <ul className="mt-2 grid gap-1.5">
        {warnings.map((warning) => (
          <li key={warning.code} className={`flex items-start gap-1.5 text-xs leading-5 ${isReview ? "text-amber-900" : "text-[var(--oh-text-secondary)]"}`}>
            <span className="mt-2 size-1 shrink-0 rounded-full bg-current opacity-60" aria-hidden="true" />
            <span>{warning.message}</span>
          </li>
        ))}
      </ul>
    </section>
  );
}
