"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { api } from "@/lib/api";
import { useAuth } from "@/lib/auth";

type SampleStatus = {
  initialDataMode?: string;
  autoRefresh?: boolean;
  autoRefreshLabel?: string | null;
};

/**
 * Shared-demo only notice. Ordinary user sample copies are saved, owned data
 * and are intentionally not nagged with a temporary-data banner on every page.
 */
export function SampleDataBanner() {
  const { ready, user } = useAuth();
  const userId = user?.id;
  const [status, setStatus] = useState<SampleStatus | null>(null);

  useEffect(() => {
    if (!ready || !userId) return;
    let cancelled = false;
    void api.get<SampleStatus>("/api/tenant/sample-data/status")
      .then((next) => { if (!cancelled) setStatus(next); })
      .catch(() => { /* Banner is informational; page behavior does not depend on it. */ });
    return () => { cancelled = true; };
  }, [ready, userId]);

  if (!ready || !user || status?.initialDataMode !== "sample" || status.autoRefresh !== true) return null;

  return (
    <div
      role="status"
      className="flex flex-wrap items-center justify-center gap-x-1 border-b border-[var(--oh-border)] bg-[var(--oh-orange-light)] px-4 py-1.5 text-center text-xs text-[var(--oh-text-secondary)] print:hidden"
    >
      <strong className="font-semibold text-[var(--oh-text)]">Demo sample data</strong>
      <span aria-hidden="true">·</span>
      <span>Refreshed automatically {status.autoRefreshLabel || "on a daily schedule"}.</span>
      <span>Changes are temporary and will be reset.</span>
      <Link href="/settings/data" className="font-semibold text-[var(--oh-primary)] underline underline-offset-2">
        Details
      </Link>
    </div>
  );
}
