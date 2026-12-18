import type { ReactNode } from "react";
import Link from "next/link";
import {
  AlertTriangle,
  ChevronDown,
  Clock3,
  Info,
  KeyRound,
  LoaderCircle,
  PlugZap,
  RefreshCw,
  Store,
} from "lucide-react";
import type {
  ShopfrontConnectionState,
  ShopfrontOverview,
} from "@/lib/shopfront-overview";
import type { PosIntegrationCounts } from "./shopfront-display";
import {
  AUTH_MODE_LABELS,
  CONNECTION_LABELS,
  SYNC_STATE_LABELS,
  activeJobDetail,
  activeJobTitle,
  connectionTone,
  formatDateTime,
  formatRelative,
  scheduleSummary,
  syncTone,
} from "./shopfront-display";
import { ShopfrontDataAreas } from "./ShopfrontDataAreas";
import { ShopfrontStatusPill } from "./ShopfrontStatusPill";

const PRIMARY_BUTTON = "inline-flex min-h-11 items-center justify-center gap-2 rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white transition-colors hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50";
const SECONDARY_BUTTON = "inline-flex min-h-11 items-center justify-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50";

type Callout = {
  tone: "warning" | "danger" | "neutral";
  title: string;
  body: string;
};

function connectionCallout(state: ShopfrontConnectionState): Callout | null {
  switch (state) {
    case "not-mapped":
      return {
        tone: "warning",
        title: "This store isn't linked to Shopfront yet",
        body: "An Orithos administrator needs to map this store in the Shopfront crawler before data can sync.",
      };
    case "needs-credentials":
      return {
        tone: "warning",
        title: "Connect your Shopfront account",
        body: "Orithos uses this sign-in only to read your Shopfront store. The password is stored encrypted and never shown again.",
      };
    case "sign-in-failed":
      return {
        tone: "danger",
        title: "Shopfront didn't accept the saved sign-in",
        body: "Update the Shopfront sign-in details to resume syncing.",
      };
    case "authorization-needed":
      return {
        tone: "danger",
        title: "Shopfront authorisation needs renewal",
        body: "An Orithos administrator needs to reconnect this source with Shopfront.",
      };
    case "untested":
      return {
        tone: "warning",
        title: "Sign-in details are saved",
        body: "Test the connection to confirm Shopfront accepts them before starting a sync.",
      };
    case "unknown":
      return {
        tone: "neutral",
        title: "Connection details are unavailable",
        body: "The Shopfront crawler may be temporarily unreachable. Refresh the page to try again.",
      };
    default:
      return null;
  }
}

function actionIcon(icon: ReactNode, busy = false) {
  return busy
    ? <LoaderCircle size={16} className="animate-spin" aria-hidden="true" />
    : icon;
}

function InfoBlock({
  label,
  children,
  detail,
}: {
  label: string;
  children: ReactNode;
  detail?: ReactNode;
}) {
  return (
    <div className="min-w-0">
      <p className="text-[11px] font-medium uppercase tracking-wide text-[var(--oh-muted)]">{label}</p>
      <div className="mt-1 text-sm font-medium text-[var(--oh-text)]">{children}</div>
      {detail ? <p className="mt-1 text-xs leading-5 text-[var(--oh-muted)]">{detail}</p> : null}
    </div>
  );
}

function CalloutPanel({ callout }: { callout: Callout }) {
  const styles = callout.tone === "danger"
    ? "border-rose-200 bg-rose-50 text-rose-900"
    : callout.tone === "warning"
      ? "border-amber-200 bg-amber-50 text-amber-950"
      : "border-[var(--oh-border)] bg-[var(--oh-surface)] text-[var(--oh-text-secondary)]";
  const Icon = callout.tone === "neutral" ? Info : AlertTriangle;
  return (
    <div className={`flex items-start gap-2.5 rounded-lg border px-3 py-3 ${styles}`}>
      <Icon size={17} className="mt-0.5 shrink-0" aria-hidden="true" />
      <div>
        <p className="text-sm font-semibold">{callout.title}</p>
        <p className="mt-1 text-sm leading-6 opacity-90">{callout.body}</p>
      </div>
    </div>
  );
}

export function ShopfrontConnectionCard({
  overview,
  posCounts,
  canManage,
  canViewSyncHealth,
  busyAction,
  onConnect,
  onTest,
  onSync,
  onDedupe,
}: {
  overview: ShopfrontOverview;
  posCounts: PosIntegrationCounts;
  canManage: boolean;
  canViewSyncHealth: boolean;
  busyAction: string | null;
  onConnect: () => void;
  onTest: () => void;
  onSync: (scope: "store" | "settings") => void;
  onDedupe: () => void;
}) {
  const { connection, schedule, sync, timezone } = overview;
  const active = sync.active;
  const callout = connectionCallout(connection.state);
  const busy = busyAction !== null;
  const sourceName = overview.sourceLabel ? overview.sourceLabel.toUpperCase() : null;
  const targetName = overview.targetLabel.toUpperCase();
  const latestAttemptAt = sync.latestRunAt && sync.lastSuccessAt
    ? (Date.parse(sync.latestRunAt) === Date.parse(sync.lastSuccessAt) ? null : sync.latestRunAt)
    : sync.latestRunAt;

  const connectionNeedsAttention = connection.state === "not-mapped"
    || connection.state === "needs-credentials"
    || connection.state === "sign-in-failed"
    || connection.state === "authorization-needed"
    || connection.state === "untested";
  const overall = connectionNeedsAttention
    ? {
      label: CONNECTION_LABELS[connection.state],
      tone: connectionTone(connection.state),
    }
    : {
      label: SYNC_STATE_LABELS[sync.state],
      tone: syncTone(sync.state),
    };

  const primary = (() => {
    if (connection.state === "needs-credentials") {
      return {
        label: "Connect Shopfront",
        icon: <KeyRound size={16} aria-hidden="true" />,
        disabled: busy,
        onClick: onConnect,
      };
    }
    if (connection.state === "sign-in-failed") {
      return {
        label: "Update Shopfront sign-in",
        icon: <KeyRound size={16} aria-hidden="true" />,
        disabled: busy,
        onClick: onConnect,
      };
    }
    if (connection.state === "untested") {
      return {
        label: busyAction === "test" ? "Testing…" : "Test connection",
        icon: actionIcon(<PlugZap size={16} aria-hidden="true" />, busyAction === "test"),
        disabled: busy,
        onClick: onTest,
      };
    }
    if (connection.state === "authorization-needed") {
      return {
        label: "View connection",
        icon: <PlugZap size={16} aria-hidden="true" />,
        disabled: busy,
        onClick: onConnect,
      };
    }
    if (connection.state === "connected") {
      if (active) {
        return {
          label: active.status === "queued" ? "Waiting to sync" : "Syncing…",
          icon: active.status === "running"
            ? <LoaderCircle size={16} className="animate-spin" aria-hidden="true" />
            : <Clock3 size={16} aria-hidden="true" />,
          disabled: true,
          onClick: undefined,
        };
      }
      if (sync.state === "unavailable") return null;
      return {
        label: busyAction === "sync:store" ? "Starting sync…" : "Sync store data now",
        icon: actionIcon(<RefreshCw size={16} aria-hidden="true" />, busyAction === "sync:store"),
        disabled: busy,
        onClick: () => onSync("store"),
      };
    }
    return null;
  })();

  const secondary: Array<{
    label: string;
    icon?: ReactNode;
    disabled: boolean;
    onClick: () => void;
    title?: string;
  }> = [];
  if (connection.state === "connected") {
    if (connection.canTest) {
      secondary.push({
        label: busyAction === "test" ? "Testing…" : "Test connection",
        icon: actionIcon(<PlugZap size={16} aria-hidden="true" />, busyAction === "test"),
        disabled: busy,
        onClick: onTest,
      });
    }
    secondary.push({
      label: "Manage connection",
      icon: <KeyRound size={16} aria-hidden="true" />,
      disabled: busy || active !== null,
      onClick: onConnect,
      title: active ? "Wait for the current sync to finish before changing sign-in details." : undefined,
    });
  } else if (connection.state === "sign-in-failed" && connection.canTest) {
    secondary.push({
      label: busyAction === "test" ? "Testing…" : "Test connection",
      icon: actionIcon(<PlugZap size={16} aria-hidden="true" />, busyAction === "test"),
      disabled: busy,
      onClick: onTest,
    });
  } else if (connection.state === "untested") {
    secondary.push({
      label: "Manage connection",
      icon: <KeyRound size={16} aria-hidden="true" />,
      disabled: busy,
      onClick: onConnect,
    });
  }

  const canShowDetails = overview.sourceKey !== null;
  const settingsDisabledReason = active
    ? "Wait for the current sync to finish."
    : connection.state !== "connected"
      ? "Connect and test Shopfront before syncing settings."
      : null;
  const scheduleDetail = schedule?.nextRunAt
    ? `Next automatic sync ${formatDateTime(schedule.nextRunAt, timezone)} · managed by the Shopfront crawler.`
    : schedule && !schedule.schedulerEnabled
      ? "Automatic sync is off. Use “Sync store data now” or ask an administrator to enable it."
      : "Automatic timing is managed by the Shopfront crawler.";

  return (
    <section className="overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
      <p className="sr-only" role="status">
        {active ? activeJobTitle(active) : overall.label}
      </p>

      <div className="p-5 sm:p-6">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="flex min-w-0 items-start gap-3">
            <div className="grid size-11 shrink-0 place-items-center rounded-xl bg-[var(--oh-primary)]/10 text-[var(--oh-primary)]">
              <Store size={21} aria-hidden="true" />
            </div>
            <div className="min-w-0">
              <h2 className="text-lg font-semibold text-[var(--oh-text)]">Shopfront</h2>
              <p className="mt-1 max-w-2xl text-sm leading-6 text-[var(--oh-text-secondary)]">
                Sales, products, stock, customers and settings from Shopfront.
              </p>
              <p className="mt-1 text-xs text-[var(--oh-muted)]">
                {sourceName
                  ? `Source ${sourceName} → Orithos ${targetName}`
                  : `No Shopfront source is linked to Orithos ${targetName}`}
              </p>
            </div>
          </div>
          <ShopfrontStatusPill
            label={overall.label}
            tone={overall.tone}
            spinning={active?.status === "running"}
            size="md"
          />
        </div>

        {overview.sourceKey ? (
          <div className="mt-5 grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
            <InfoBlock
              label="Connection"
              detail={connection.lastVerifiedAt
                ? `Last sign-in ${formatDateTime(connection.lastVerifiedAt, timezone)}`
                : connection.state === "connected"
                  ? "Shopfront authorisation is active."
                  : undefined}
            >
              <span className="flex flex-wrap items-center gap-2">
                {AUTH_MODE_LABELS[connection.authMode] ?? "Shopfront connection"}
                <ShopfrontStatusPill
                  label={CONNECTION_LABELS[connection.state]}
                  tone={connectionTone(connection.state)}
                />
              </span>
            </InfoBlock>

            <InfoBlock
              label="Schedule"
              detail={scheduleDetail}
            >
              {scheduleSummary(schedule)}
            </InfoBlock>

            <InfoBlock
              label="Last successful sync"
              detail={latestAttemptAt
                ? `Latest attempt ${formatDateTime(latestAttemptAt, timezone)}`
                : undefined}
            >
              {formatDateTime(sync.lastSuccessAt, timezone)}
            </InfoBlock>
          </div>
        ) : null}

        {callout ? <div className="mt-5"><CalloutPanel callout={callout} /></div> : null}

        {overview.sourceKey && sync.state === "unavailable" ? (
          <div className="mt-4 flex items-start gap-2.5 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-2.5 text-sm text-[var(--oh-text-secondary)]">
            <Info size={16} className="mt-0.5 shrink-0" aria-hidden="true" />
            <p>Shopfront sync results are temporarily unavailable. The connection details above may still be current.</p>
          </div>
        ) : null}

        {active ? (
          <div className="mt-4 flex items-start gap-3 rounded-lg border border-sky-200 bg-sky-50 px-3 py-3 text-sky-900">
            {active.status === "running"
              ? <LoaderCircle size={18} className="mt-0.5 shrink-0 animate-spin" aria-hidden="true" />
              : <Clock3 size={18} className="mt-0.5 shrink-0" aria-hidden="true" />}
            <div className="min-w-0">
              <p className="text-sm font-semibold">{activeJobTitle(active)}</p>
              <p className="mt-0.5 text-sm leading-6">
                {activeJobDetail(active)}
                {active.startedAt ? ` · started ${formatRelative(active.startedAt)}` : ""}
              </p>
            </div>
          </div>
        ) : null}

        {(primary || secondary.length > 0) ? (
          <div className="mt-5 flex flex-wrap items-center gap-2">
            {primary ? (
              <button
                type="button"
                className={PRIMARY_BUTTON}
                disabled={primary.disabled}
                onClick={primary.onClick}
              >
                {primary.icon}
                {primary.label}
              </button>
            ) : null}
            {secondary.map((action) => (
              <button
                key={action.label}
                type="button"
                className={SECONDARY_BUTTON}
                disabled={action.disabled}
                onClick={action.onClick}
                title={action.title}
              >
                {action.icon}
                {action.label}
              </button>
            ))}
          </div>
        ) : null}
      </div>

      {canShowDetails ? (
        <div className="border-t border-[var(--oh-border)] bg-[var(--oh-surface)] p-5 sm:p-6">
          {sync.areas.length > 0 ? (
            <ShopfrontDataAreas
              areas={sync.areas}
              warnings={sync.warnings}
              timezone={timezone}
              posCounts={posCounts}
              canManage={canManage}
              busyAction={busyAction}
              syncDisabledReason={settingsDisabledReason}
              onSyncSettings={() => onSync("settings")}
            />
          ) : (
            <p className="text-sm text-[var(--oh-muted)]">
              {sync.state === "unavailable"
                ? "Sync results are temporarily unavailable. Refresh to try again."
                : "Sync results will appear here after the first completed run."}
            </p>
          )}

          <div className="mt-5 flex flex-wrap items-center justify-between gap-x-4 gap-y-2 border-t border-[var(--oh-border)] pt-4 text-sm">
            <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
              {canViewSyncHealth ? (
                <Link href="/sync-health" className="font-medium text-[var(--oh-primary)] underline underline-offset-2">
                  View full sync health
                </Link>
              ) : null}
              <Link href="/settings/account?tab=connection" className="font-medium text-[var(--oh-primary)] underline underline-offset-2">
                Orithos store connection
              </Link>
            </div>
            <p className="text-xs text-[var(--oh-muted)]">
              Checked {formatDateTime(overview.generatedAt, timezone)}
            </p>
          </div>

          <details className="group mt-4 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
            <summary className="flex cursor-pointer list-none items-center justify-between gap-3 px-3 py-2.5 text-sm font-medium text-[var(--oh-text-secondary)] outline-none focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] [&::-webkit-details-marker]:hidden">
              <span>Technical details</span>
              <ChevronDown size={16} className="shrink-0 transition-transform group-open:rotate-180" aria-hidden="true" />
            </summary>
            <div className="border-t border-[var(--oh-border)] px-3 py-3 text-xs leading-5 text-[var(--oh-text-secondary)]">
              <dl className="grid gap-x-3 gap-y-1 sm:grid-cols-[130px_1fr]">
                <dt className="text-[var(--oh-muted)]">Source</dt>
                <dd>Shopfront {sourceName ?? "—"} → Orithos {targetName}</dd>
                <dt className="text-[var(--oh-muted)]">Crawler build</dt>
                <dd className="break-all">{overview.runtimeSha ? overview.runtimeSha.slice(0, 12) : "Unavailable"}</dd>
                <dt className="text-[var(--oh-muted)]">Latest run</dt>
                <dd>{sync.latestRunAt ? formatDateTime(sync.latestRunAt, timezone) : "None recorded"}</dd>
              </dl>

              {sync.areas.filter((area) => area.technical).length > 0 ? (
                <div className="mt-3 border-t border-[var(--oh-border)] pt-3">
                  <p className="font-medium text-[var(--oh-text-secondary)]">Latest job per area</p>
                  <ul className="mt-1.5 grid gap-1">
                    {sync.areas.filter((area) => area.technical).map((area) => (
                      <li key={area.key} className="break-words">
                        {area.label}: {area.technical?.jobId !== null && area.technical?.jobId !== undefined
                          ? `job #${area.technical.jobId}`
                          : "no job id"}
                        {area.technical?.status ? ` · ${area.technical.status}` : ""}
                        {area.technical?.phase ? ` · ${area.technical.phase}` : ""}
                      </li>
                    ))}
                  </ul>
                </div>
              ) : null}

              {active ? (
                <p className="mt-3 break-words border-t border-[var(--oh-border)] pt-3">
                  Active job: {active.id !== null ? `#${active.id}` : "unknown id"} · {active.type} · {active.status}
                  {active.phase ? ` · ${active.phase}` : ""}
                </p>
              ) : null}

              {canManage ? (
                <div className="mt-4 border-t border-[var(--oh-border)] pt-3">
                  <p className="font-medium text-[var(--oh-text-secondary)]">Maintenance</p>
                  <p className="mt-1">
                    Remove duplicate tax rates and payment methods created by earlier imports. Source records are not deleted.
                  </p>
                  <button
                    type="button"
                    disabled={busy || active !== null}
                    title={active ? "Wait for the current sync to finish before cleaning up duplicates." : undefined}
                    onClick={onDedupe}
                    className={`${SECONDARY_BUTTON} mt-2 px-3 text-xs`}
                  >
                    {busyAction === "dedupe" ? <LoaderCircle size={14} className="animate-spin" aria-hidden="true" /> : null}
                    Deduplicate tax rates &amp; payment methods
                  </button>
                </div>
              ) : null}
            </div>
          </details>
        </div>
      ) : null}
    </section>
  );
}
