"use client";

import { useCallback, useEffect, useState } from "react";
import { useAuth } from "@/lib/auth";
import { PlatformPageHeader } from "@/components/platform/PlatformBits";

type StatusPayload = {
  business_day?: string;
  parity?: {
    shopfront_revenue_match?: boolean;
    demo_shopfront_revenue?: number;
    skr_shopfront_revenue?: number;
    demo_other_sales?: number;
  };
  product_mappings?: { demo_mapped?: number; skr_mapped?: number };
  demo?: { other_transactions?: number; shopfront_revenue?: number };
  crawler_configured?: boolean;
};

const button = "pf-btn pf-btn-secondary pf-btn-sm";

async function readApi<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, { cache: "no-store", ...init });
  const payload = await response.json().catch(() => ({}));
  if (!response.ok) {
    throw new Error(payload.message || payload.data?.message || "Request failed");
  }
  if (payload.code !== undefined && payload.code !== 0) {
    throw new Error(payload.message || "Request failed");
  }
  return (payload.data ?? payload) as T;
}

export default function DemoResetPage() {
  const { user, ready } = useAuth();
  const permissions = new Set(user?.platformPermissions ?? []);
  const canOperate = permissions.has("platform.operations.write");
  const canBreakGlass = permissions.has("platform.store.break-glass");
  const [status, setStatus] = useState<StatusPayload | null>(null);
  const [preview, setPreview] = useState<{ limitations: string[] } | null>(null);
  const [confirm, setConfirm] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [lastRun, setLastRun] = useState<Record<string, unknown> | null>(null);

  const refresh = useCallback(async () => {
    const data = await readApi<StatusPayload>("/api/platform/demo-sandbox/status");
    setStatus(data);
  }, []);

  useEffect(() => {
    if (ready && user?.platformOperator) void refresh().catch((e) => setError(e instanceof Error ? e.message : "Could not load status"));
  }, [refresh, ready, user]);

  async function act(action: "preview" | "purge" | "queue" | "clone" | "rebaseline") {
    setBusy(true);
    setError("");
    try {
      if (action === "preview") {
        const data = await readApi<{ limitations: string[] }>("/api/platform/demo-sandbox/preview");
        setPreview(data);
        return;
      }
      if (action === "purge") {
        const data = await readApi<Record<string, unknown>>("/api/platform/demo-sandbox/purge", { method: "POST" });
        setLastRun({ action, result: data });
        await refresh();
        return;
      }
      if (action === "queue") {
        const data = await readApi<Record<string, unknown>>("/api/platform/demo-sandbox/queue-sync", { method: "POST" });
        setLastRun({ action, result: data });
        return;
      }
      if (action === "clone") {
        const data = await readApi<Record<string, unknown>>("/api/platform/demo-sandbox/clone-mappings?limit=1500", {
          method: "POST",
        });
        setLastRun({ action, result: data });
        await refresh();
        return;
      }
      const data = await readApi<Record<string, unknown>>("/api/platform/demo-sandbox/rebaseline", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ confirm, limit: 1500 }),
      });
      setLastRun({ action, result: data });
      setConfirm("");
      await refresh();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Action failed");
    } finally {
      setBusy(false);
    }
  }

  const parity = status?.parity;
  const match = parity?.shopfront_revenue_match === true;
  const otherSales = parity?.demo_other_sales ?? status?.demo?.other_transactions ?? 0;

  return (
    <div className="pf-stack" style={{ maxWidth: 1000 }}>
      <PlatformPageHeader
        title="Demo sandbox"
        description="Test on demo.orithos.com.au, then rebaseline from Shopfront sync and SKR mappings. SKR stays read-only."
      />

      <p className="pf-callout is-warning">
        Rebaseline removes non-Shopfront Demo sales, queues crawler sync for <code>store_key=demo</code>, clones product
        mappings from SKR, and verifies yesterday&apos;s Shopfront revenue parity.
      </p>

      {error && (
        <p role="alert" className="pf-callout is-danger">
          {error}
        </p>
      )}

      <section className="pf-panel"><div className="pf-panel-head"><h2 className="pf-section-title">Drift snapshot</h2></div><div className="pf-panel-body">
        <p className="mt-2 text-sm text-[var(--oh-text-secondary)]">
          Business day {status?.business_day ?? "—"}
          {status?.crawler_configured === false ? " · Crawler URL not configured on API" : ""}
        </p>
        <dl className="mt-3 grid grid-cols-2 gap-3 sm:grid-cols-3">
          <div>
            <dt className="text-sm">Yesterday Shopfront parity</dt>
            <dd className={`text-lg font-semibold ${match ? "text-emerald-700" : "text-amber-700"}`}>
              {match ? "Matched" : "Check"}
            </dd>
          </div>
          <div>
            <dt className="text-sm">Demo other sales (all time)</dt>
            <dd className="text-lg font-semibold">{Number(otherSales).toLocaleString()}</dd>
          </div>
          <div>
            <dt className="text-sm">Product mappings</dt>
            <dd className="text-lg font-semibold">
              Demo {status?.product_mappings?.demo_mapped?.toLocaleString() ?? "—"} / SKR{" "}
              {status?.product_mappings?.skr_mapped?.toLocaleString() ?? "—"}
            </dd>
          </div>
        </dl>
        <div className="mt-4 flex flex-wrap gap-3">
          <button type="button" className={button} disabled={busy} onClick={() => void refresh().catch((e) => setError(e.message))}>
            Refresh
          </button>
          <button type="button" className={button} disabled={busy} onClick={() => void act("preview")}>
            Preview plan
          </button>
          <button type="button" className={button} disabled={busy || !canBreakGlass} onClick={() => void act("purge")}>
            Purge local sales only
          </button>
          <button type="button" className={button} disabled={busy || !canOperate} onClick={() => void act("queue")}>
            Queue demo sync
          </button>
          <button type="button" className={button} disabled={busy || !canOperate} onClick={() => void act("clone")}>
            Repair mappings
          </button>
        </div>
      </div></section>

      {preview && (
        <section className="pf-panel"><div className="pf-panel-head"><h2 className="pf-section-title">Rebaseline scope</h2></div><div className="pf-panel-body">
          <ul className="mt-3 list-disc space-y-1 pl-5 text-sm">
            {preview.limitations.map((text) => (
              <li key={text}>{text}</li>
            ))}
          </ul>
        </div></section>
      )}

      <section className="pf-panel"><div className="pf-panel-head"><h2 className="pf-section-title">Full rebaseline</h2></div><div className="pf-panel-body">
        <p className="mt-2 text-sm text-[var(--oh-text-secondary)]">
          Runs purge → queue sync → mapping repair → verify. Type <strong>RESET DEMO</strong> to confirm.
        </p>
        <label className="mt-4 block text-sm" htmlFor="reset-confirm">
          Confirmation
        </label>
        <input
          id="reset-confirm"
          className="pf-input mt-2"
          value={confirm}
          onChange={(e) => setConfirm(e.target.value)}
          autoComplete="off"
        />
        <button
          type="button"
          className={`${button} mt-3`}
          disabled={busy || confirm !== "RESET DEMO" || !canBreakGlass}
          onClick={() => void act("rebaseline")}
        >
          Rebaseline demo now
        </button>
      </div></section>

      {lastRun && (
        <section className="pf-panel"><div className="pf-panel-head"><h2 className="pf-section-title">Last action: {String(lastRun.action)}</h2></div><div className="pf-panel-body">
          <pre className="mt-2 max-h-64 overflow-auto rounded bg-[var(--oh-bg-muted)] p-3 text-xs">
            {JSON.stringify(lastRun.result, null, 2)}
          </pre>
        </div></section>
      )}
      {!canOperate && canBreakGlass === false ? <p className="pf-help">Your platform role can inspect this page but cannot run demo actions.</p> : null}
    </div>
  );
}
