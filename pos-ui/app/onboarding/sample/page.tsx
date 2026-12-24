"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { AlertCircle, LoaderCircle } from "lucide-react";
import { api, ApiError } from "@/lib/api";

type SampleState = "queued" | "running" | "active" | "failed" | "not_seeded" | "import_pending" | "empty" | string;

type SampleStatus = {
  state: SampleState;
  datasetVersion?: string | null;
  currentCounts?: { products: number; sales: number } | null;
};

/**
 * Signup with sample data returns here immediately while the snapshot is
 * bulk-loaded in the background. Poll until it is ready, then enter the store.
 */
export default function PreparingSampleDataPage() {
  const [status, setStatus] = useState<SampleStatus | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      const next = await api.get<SampleStatus>("/api/tenant/sample-data/status");
      setStatus(next);
      setError(null);
    } catch (cause) {
      setError(cause instanceof ApiError ? cause.message : "Could not check sample data progress.");
    }
  }, []);

  useEffect(() => {
    let cancelled = false;
    let timer: number | undefined;
    async function poll() {
      try {
        const next = await api.get<SampleStatus>("/api/tenant/sample-data/status");
        if (cancelled) return;
        setStatus(next);
        setError(null);
        if (next.state === "active" || next.state === "empty" || next.state === "import_pending") {
          window.location.replace("/dashboard");
          return;
        }
        if (next.state === "failed" || next.state === "not_seeded") return;
      } catch (cause) {
        if (!cancelled) setError(cause instanceof ApiError ? cause.message : "Could not check sample data progress.");
      }
      if (!cancelled) timer = window.setTimeout(() => void poll(), 1500);
    }
    void poll();
    return () => {
      cancelled = true;
      if (timer !== undefined) window.clearTimeout(timer);
    };
  }, []);

  const failed = status?.state === "failed" || status?.state === "not_seeded";

  return (
    <main className="flex min-h-[70dvh] items-center justify-center px-4 py-10">
      <section className="w-full max-w-lg rounded-xl border border-[var(--oh-border)] bg-white p-6 text-center shadow-[var(--oh-shadow-card)]">
        {failed ? (
          <>
            <AlertCircle className="mx-auto text-amber-600" size={28} />
            <h1 className="mt-4 text-xl font-semibold text-[var(--oh-text)]">We could not finish preparing your sample data</h1>
            <p className="mt-3 text-sm leading-6 text-[var(--oh-text-secondary)]">
              Your store and sign-in are ready. Nothing from another live store was linked to your trial. You can retry
              the sample baseline or continue with an empty store from Settings → Data.
            </p>
            <div className="mt-5 flex flex-wrap justify-center gap-3">
              <Link href="/settings/data" className="inline-flex min-h-11 items-center rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)]">
                Open Data settings
              </Link>
              <Link href="/dashboard" className="inline-flex min-h-11 items-center rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold">
                Continue to dashboard
              </Link>
            </div>
          </>
        ) : (
          <>
            <LoaderCircle className="mx-auto animate-spin text-[var(--oh-primary)]" size={30} />
            <h1 className="mt-4 text-xl font-semibold text-[var(--oh-text)]">Preparing your sample store…</h1>
            <p className="mt-3 text-sm leading-6 text-[var(--oh-text-secondary)]">
              We are loading an anonymous snapshot of products, stock, customers, suppliers and recent sales into your
              first outlet. This usually takes under a minute. Please keep this page open.
            </p>
            {status?.state ? (
              <p className="mt-3 text-xs text-[var(--oh-muted)]" role="status" aria-live="polite">
                {status.state === "queued" ? "Waiting to start…" : "Loading data…"}
                {status.datasetVersion ? ` · ${status.datasetVersion}` : ""}
              </p>
            ) : null}
            {error ? (
              <p role="alert" className="mt-3 text-sm text-amber-800">
                {error} We will keep trying automatically.
              </p>
            ) : null}
            <button type="button" onClick={() => void load()} className="mt-4 text-sm font-semibold text-[var(--oh-primary)] underline underline-offset-2">
              Check status now
            </button>
            <p className="mt-4 text-xs text-[var(--oh-muted)]">
              You can also <Link href="/dashboard" className="underline">open the dashboard</Link>; data will appear when ready.
            </p>
          </>
        )}
      </section>
    </main>
  );
}
