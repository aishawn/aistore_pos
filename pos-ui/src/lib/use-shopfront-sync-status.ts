"use client";

import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import type { ShopfrontSyncReadiness, ShopfrontSyncStatus } from "@/lib/shopfront-sync-status";

type ConnectorSource = {
  id: number;
  name?: string | null;
  adapterKey?: string | null;
};

export type ShopfrontSyncState = {
  loading: boolean;
  error: boolean;
  sourceId: number | null;
  sync: ShopfrontSyncStatus | null;
  lastBusinessDate: string | null;
};

const INITIAL: ShopfrontSyncState = { loading: true, error: false, sourceId: null, sync: null, lastBusinessDate: null };

function isShopfront(source: ConnectorSource): boolean {
  return /shopfront/i.test(`${source.adapterKey ?? ""} ${source.name ?? ""}`);
}

function isActive(sync: ShopfrontSyncStatus | null): boolean {
  if (!sync?.stages?.length) return false;
  return sync.stages.some((stage) => stage.state !== "ready");
}

/**
 * Reads the same owner-facing readiness the connection page uses. Polling is
 * slower once every capability is ready and stops when the caller disables it.
 */
export function useShopfrontSyncStatus(enabled = true): ShopfrontSyncState {
  const [state, setState] = useState<ShopfrontSyncState>(enabled ? INITIAL : { ...INITIAL, loading: false });
  useEffect(() => {
    if (!enabled) return;
    let alive = true;
    let timer: number | undefined;
    const load = async () => {
      try {
        const sources = await api.get<ConnectorSource[]>("/api/integrations/connectors/sources");
        if (!alive) return;
        const source = sources.find(isShopfront);
        if (!source) {
          setState({ ...INITIAL, loading: false });
          timer = window.setTimeout(() => void load(), 60_000);
          return;
        }
        const readiness = await api.get<ShopfrontSyncReadiness>(`/api/integrations/connectors/sources/${source.id}/readiness`);
        if (!alive) return;
        const nextSync = readiness.sync ?? null;
        setState({
          loading: false,
          error: false,
          sourceId: source.id,
          sync: nextSync,
          lastBusinessDate: readiness.sales?.lastBusinessDate ?? null,
        });
        timer = window.setTimeout(() => void load(), isActive(nextSync) ? 8_000 : 30_000);
      } catch {
        if (!alive) return;
        setState((previous) => ({ ...previous, loading: false, error: true }));
        timer = window.setTimeout(() => void load(), 20_000);
      }
    };
    void load();
    return () => {
      alive = false;
      if (timer) window.clearTimeout(timer);
    };
  }, [enabled]);
  return state;
}
