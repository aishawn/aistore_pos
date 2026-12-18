"use client";

import { useCallback, useEffect, useState } from "react";
import { AlertTriangle, RefreshCw } from "lucide-react";
import { StoreSettingsPage as AdminPageLayout } from "@/components/admin/StoreSettingsPage";
import { ConnectorSourcesPanel } from "@/components/ConnectorSourcesPanel";
import {
  ShopfrontConnectionCard,
} from "@/components/integrations/ShopfrontConnectionCard";
import {
  ShopfrontConnectionDialog,
} from "@/components/integrations/ShopfrontConnectionDialog";
import type { PosIntegrationCounts } from "@/components/integrations/shopfront-display";
import { api, apiFailureMessage, fetchSyncHealth, type SyncHealth } from "@/lib/api";
import type { ShopfrontOverview } from "@/lib/shopfront-overview";
import { useAuth } from "@/lib/auth";

const EMPTY_POS_COUNTS: PosIntegrationCounts = {
  health: null,
  taxRates: null,
  paymentMethods: null,
  registers: null,
};

async function fetchPosCounts(canViewSyncHealth: boolean): Promise<PosIntegrationCounts> {
  const [health, taxRates, paymentMethods, registers] = await Promise.all([
    canViewSyncHealth ? fetchSyncHealth().catch(() => null) : Promise.resolve(null),
    api.get<unknown[]>("/api/tax-rates").catch(() => null),
    api.get<unknown[]>("/api/payment-methods").catch(() => null),
    api.get<unknown[]>("/api/registers").catch(() => null),
  ]);
  return {
    health: health as SyncHealth | null,
    taxRates: Array.isArray(taxRates) ? taxRates.length : null,
    paymentMethods: Array.isArray(paymentMethods) ? paymentMethods.length : null,
    registers: Array.isArray(registers) ? registers.length : null,
  };
}

async function loadShopfrontPage(canViewSyncHealth: boolean): Promise<{
  overview: ShopfrontOverview;
  posCounts: PosIntegrationCounts;
}> {
  const [overview, posCounts] = await Promise.all([
    api.get<ShopfrontOverview>("/api/settings/integrations/shopfront"),
    fetchPosCounts(canViewSyncHealth),
  ]);
  return { overview, posCounts };
}

function ShopfrontCardSkeleton() {
  return (
    <section
      aria-label="Loading Shopfront connection"
      role="status"
      className="overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]"
    >
      <span className="sr-only">Loading Shopfront connection…</span>
      <div aria-hidden="true" className="p-5 sm:p-6">
        <div className="flex items-start gap-3">
          <div className="size-11 shrink-0 rounded-xl bg-[var(--oh-border)] motion-safe:animate-pulse" />
          <div className="grid flex-1 gap-2">
            <div className="h-4 w-36 rounded bg-[var(--oh-border)] motion-safe:animate-pulse" />
            <div className="h-3 w-2/3 max-w-md rounded bg-[var(--oh-border)] motion-safe:animate-pulse" />
            <div className="h-3 w-40 rounded bg-[var(--oh-border)] motion-safe:animate-pulse" />
          </div>
        </div>
        <div className="mt-6 grid gap-4 sm:grid-cols-3">
          {[0, 1, 2].map((item) => (
            <div key={item} className="grid gap-2">
              <div className="h-3 w-20 rounded bg-[var(--oh-border)] motion-safe:animate-pulse" />
              <div className="h-4 w-32 rounded bg-[var(--oh-border)] motion-safe:animate-pulse" />
            </div>
          ))}
        </div>
        <div className="mt-6 flex gap-2">
          <div className="h-11 w-44 rounded-lg bg-[var(--oh-border)] motion-safe:animate-pulse" />
          <div className="h-11 w-36 rounded-lg bg-[var(--oh-border)] motion-safe:animate-pulse" />
        </div>
      </div>
      <div aria-hidden="true" className="grid gap-3 border-t border-[var(--oh-border)] bg-[var(--oh-surface)] p-5 sm:grid-cols-2 sm:p-6 xl:grid-cols-3">
        {[0, 1, 2].map((item) => (
          <div key={item} className="grid gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4">
            <div className="h-4 w-32 rounded bg-[var(--oh-border)] motion-safe:animate-pulse" />
            <div className="h-3 w-40 rounded bg-[var(--oh-border)] motion-safe:animate-pulse" />
            <div className="mt-2 h-5 w-24 rounded bg-[var(--oh-border)] motion-safe:animate-pulse" />
          </div>
        ))}
      </div>
    </section>
  );
}

export default function IntegrationsSettingsPage() {
  const { hasPermission, ready } = useAuth();
  const canManage = ready && hasPermission("settings.integrations");
  const canViewSyncHealth = ready && hasPermission("reports.dashboard");

  const [overview, setOverview] = useState<ShopfrontOverview | null>(null);
  const [posCounts, setPosCounts] = useState<PosIntegrationCounts>(EMPTY_POS_COUNTS);
  const [refreshing, setRefreshing] = useState(false);
  const [pageError, setPageError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busyAction, setBusyAction] = useState<string | null>(null);
  const [dialogOpen, setDialogOpen] = useState(false);

  const reload = useCallback(async (
    mode: "silent" | "refresh" = "refresh",
    includePosCounts = true,
  ) => {
    if (!canManage) return;
    if (mode === "refresh") setRefreshing(true);
    try {
      const [nextOverview, nextPosCounts] = await Promise.all([
        api.get<ShopfrontOverview>("/api/settings/integrations/shopfront"),
        includePosCounts ? fetchPosCounts(canViewSyncHealth) : Promise.resolve(null),
      ]);
      setOverview(nextOverview);
      if (nextPosCounts) setPosCounts(nextPosCounts);
      setPageError(null);
      // The poll only needs the cheap status view. Refresh the cumulative
      // POS read models once, on the poll that sees the job finish.
      if (!includePosCounts && nextOverview.sync.active === null) {
        setPosCounts(await fetchPosCounts(canViewSyncHealth));
      }
    } catch (cause) {
      setPageError(apiFailureMessage(
        cause,
        "Shopfront status is unavailable. Try again in a moment.",
        "Your session expired. Sign in again.",
      ));
    } finally {
      if (mode === "refresh") setRefreshing(false);
    }
  }, [canManage, canViewSyncHealth]);

  useEffect(() => {
    if (!ready || !canManage) return;
    let cancelled = false;
    void loadShopfrontPage(canViewSyncHealth).then((next) => {
      if (cancelled) return;
      setOverview(next.overview);
      setPosCounts(next.posCounts);
      setPageError(null);
    }).catch((cause) => {
      if (cancelled) return;
      setPageError(apiFailureMessage(
        cause,
        "Shopfront status is unavailable. Try again in a moment.",
        "Your session expired. Sign in again.",
      ));
    });
    return () => {
      cancelled = true;
    };
  }, [canManage, canViewSyncHealth, ready]);

  const hasActiveJob = overview ? overview.sync.active !== null : false;
  useEffect(() => {
    if (!canManage || !hasActiveJob) return;
    const timer = window.setInterval(() => {
      void reload("silent", false);
    }, 5000);
    return () => window.clearInterval(timer);
  }, [canManage, hasActiveJob, reload]);

  async function testConnection(): Promise<void> {
    if (!canManage || busyAction !== null) return;
    setBusyAction("test");
    setActionError(null);
    setNotice(null);
    try {
      const result = await api.post<{ outletCount: number | null }>(
        "/api/settings/integrations/shopfront/test",
        {},
      );
      setNotice(
        result.outletCount !== null
          ? `Connection verified · ${result.outletCount} ${result.outletCount === 1 ? "outlet" : "outlets"} available.`
          : "Connection verified.",
      );
      await reload("silent");
    } catch (cause) {
      setActionError(apiFailureMessage(
        cause,
        "The connection test failed. Try again in a moment.",
        "Your session expired. Sign in again.",
      ));
    } finally {
      setBusyAction(null);
    }
  }

  async function startSync(scope: "store" | "settings"): Promise<void> {
    if (!canManage || busyAction !== null) return;
    setBusyAction(scope === "store" ? "sync:store" : "sync:settings");
    setActionError(null);
    setNotice(null);
    try {
      await api.post("/api/settings/integrations/shopfront/sync", { scope });
      setNotice(scope === "store"
        ? "Shopfront store sync queued. This card will update automatically."
        : "Shopfront settings sync queued. This card will update when it finishes.");
      await reload("silent");
    } catch (cause) {
      setActionError(apiFailureMessage(
        cause,
        "The sync couldn't be started. Try again in a moment.",
        "Your session expired. Sign in again.",
      ));
    } finally {
      setBusyAction(null);
    }
  }

  async function dedupe(): Promise<void> {
    if (!canManage || busyAction !== null) return;
    if (!window.confirm(
      "Remove duplicate tax rates and payment methods created by earlier imports? This changes Orithos catalogue data; Shopfront source records are not deleted.",
    )) {
      return;
    }
    setBusyAction("dedupe");
    setActionError(null);
    setNotice(null);
    try {
      const result = await api.post<{ tax_rates_removed?: number; payment_methods_removed?: number }>(
        "/api/settings/import/dedupe",
        {},
      );
      const removed = (result.tax_rates_removed ?? 0) + (result.payment_methods_removed ?? 0);
      setNotice(removed > 0
        ? `Removed ${removed} duplicate ${removed === 1 ? "entry" : "entries"} from tax rates and payment methods.`
        : "No duplicate tax rates or payment methods needed removal.");
      await reload("silent");
    } catch (cause) {
      setActionError(apiFailureMessage(
        cause,
        "Duplicate cleanup failed. Try again in a moment.",
        "Your session expired. Sign in again.",
      ));
    } finally {
      setBusyAction(null);
    }
  }

  const initialLoading = ready && canManage && overview === null && pageError === null;
  const refreshButton = canManage ? (
    <button
      type="button"
      disabled={refreshing || initialLoading || busyAction !== null}
      onClick={() => void reload("refresh")}
      className="inline-flex min-h-11 items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-medium text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-60"
    >
      <RefreshCw size={15} className={refreshing ? "animate-spin" : ""} aria-hidden="true" />
      Refresh
    </button>
  ) : undefined;

  const showRefreshBanner = pageError && overview !== null;

  return (
    <AdminPageLayout
      title="Integrations"
      subtitle="See what Shopfront has sent to this store, and manage the connections that bring data in."
      actions={refreshButton}
      showRelatedAside={false}
    >
      {!ready ? <ShopfrontCardSkeleton /> : null}

      {ready && !canManage ? (
        <section className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5 text-sm text-[var(--oh-text-secondary)]">
          Settings integrations permission is required to view or change Shopfront connections.
        </section>
      ) : null}

      {ready && canManage ? (
        <>
          {showRefreshBanner ? (
            <div role="alert" className="flex items-start gap-2 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2.5 text-sm leading-6 text-amber-950">
              <AlertTriangle size={16} className="mt-0.5 shrink-0" aria-hidden="true" />
              <span>Couldn&apos;t refresh Shopfront status. Showing the last successful result. {pageError}</span>
            </div>
          ) : null}
          {actionError ? (
            <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2.5 text-sm leading-6 text-rose-900">
              {actionError}
            </div>
          ) : null}
          {notice ? (
            <div role="status" className="rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2.5 text-sm leading-6 text-emerald-800">
              {notice}
            </div>
          ) : null}

          {initialLoading ? (
            <ShopfrontCardSkeleton />
          ) : overview ? (
            <ShopfrontConnectionCard
              overview={overview}
              posCounts={posCounts}
              canManage={canManage}
              canViewSyncHealth={canViewSyncHealth}
              busyAction={busyAction}
              onConnect={() => setDialogOpen(true)}
              onTest={() => void testConnection()}
              onSync={(scope) => void startSync(scope)}
              onDedupe={() => void dedupe()}
            />
          ) : (
            <section className="rounded-xl border border-rose-200 bg-rose-50 p-5 text-rose-900">
              <div className="flex items-start gap-3">
                <AlertTriangle size={20} className="mt-0.5 shrink-0" aria-hidden="true" />
                <div>
                  <h2 className="text-base font-semibold">Shopfront status is unavailable</h2>
                  <p className="mt-1 text-sm leading-6">
                    {pageError ?? "Try again in a moment. If this continues, check the Shopfront crawler."}
                  </p>
                  <button
                    type="button"
                    disabled={refreshing || busyAction !== null}
                    onClick={() => void reload("refresh")}
                    className="mt-3 inline-flex min-h-11 items-center gap-2 rounded-lg border border-rose-300 bg-white px-4 text-sm font-semibold text-rose-900 disabled:cursor-wait disabled:opacity-60"
                  >
                    <RefreshCw size={15} className={refreshing ? "animate-spin" : ""} aria-hidden="true" />
                    Try again
                  </button>
                </div>
              </div>
            </section>
          )}

          <div id="other-data-sources">
            <ConnectorSourcesPanel canManage={canManage} />
          </div>
        </>
      ) : null}

      {dialogOpen && overview ? (
        <ShopfrontConnectionDialog
          overview={overview}
          onClose={() => setDialogOpen(false)}
          onChanged={() => {
            void reload("silent");
          }}
        />
      ) : null}
    </AdminPageLayout>
  );
}
