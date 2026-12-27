"use client";

import { useCallback, useEffect, useState } from "react";
import { LoaderCircle, RefreshCw } from "lucide-react";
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

type DemoAction = "preview" | "purge" | "queue" | "clone" | "rebaseline";

const ACTION_LABELS: Record<DemoAction, string> = {
  preview: "Preview plan",
  purge: "Purge local sales",
  queue: "Queue demo sync",
  clone: "Repair mappings",
  rebaseline: "Rebaseline demo",
};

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
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState("");
  const [lastRun, setLastRun] = useState<{ action: DemoAction; result: Record<string, unknown> } | null>(null);

  const refresh = useCallback(async () => {
    const data = await readApi<StatusPayload>("/api/platform/demo-sandbox/status");
    setStatus(data);
  }, []);

  useEffect(() => {
    if (ready && user?.platformOperator) {
      void refresh().catch((cause) => setError(cause instanceof Error ? cause.message : "Could not load status"));
    }
  }, [refresh, ready, user]);

  async function refreshStatus() {
    if (refreshing) return;
    setRefreshing(true);
    setError("");
    try {
      await refresh();
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not load status");
    } finally {
      setRefreshing(false);
    }
  }

  async function act(action: DemoAction) {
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
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Action failed");
    } finally {
      setBusy(false);
    }
  }

  const parity = status?.parity;
  const match = parity?.shopfront_revenue_match === true;
  const otherSales = parity?.demo_other_sales ?? status?.demo?.other_transactions;
  const controlsDisabled = busy || refreshing;

  return (
    <div className="pf-stack" style={{ maxWidth: 1000 }}>
      <PlatformPageHeader
        title="Demo sandbox"
        description="Test on demo.orithos.com.au, then rebaseline from Shopfront sync and SKR mappings. SKR stays read-only."
      />

      <p className="pf-callout is-warning">
        <span>
          Rebaseline removes non-Shopfront Demo sales, queues a crawler sync for <code className="pf-kbd">store_key=demo</code>,
          clones product mappings from SKR, and verifies yesterday&apos;s Shopfront revenue parity.
        </span>
      </p>

      {error ? <p role="alert" className="pf-callout is-danger"><span>{error}</span></p> : null}

      <section className="pf-panel" aria-labelledby="demo-drift-heading">
        <div className="pf-panel-head">
          <div>
            <h2 id="demo-drift-heading" className="pf-section-title">Drift snapshot</h2>
            <p className="pf-section-desc">
              Business day {status?.business_day ?? "—"}
              {status?.crawler_configured === false ? " · Crawler URL is not configured on the API" : ""}
            </p>
          </div>
        </div>
        <div className="pf-panel-body">
          <dl className="pf-dl pf-dl-3">
            <div>
              <dt>Yesterday Shopfront parity</dt>
              <dd style={{ color: status ? (match ? "var(--pf-success)" : "var(--pf-warning)") : undefined, fontWeight: 600 }}>
                {status ? (match ? "Matched" : "Check") : "—"}
              </dd>
            </div>
            <div>
              <dt>Demo other sales (all time)</dt>
              <dd className="pf-num" style={{ fontWeight: 600 }}>{otherSales == null ? "—" : Number(otherSales).toLocaleString("en-AU")}</dd>
            </div>
            <div>
              <dt>Product mappings</dt>
              <dd className="pf-num" style={{ fontWeight: 600 }}>
                Demo {status?.product_mappings?.demo_mapped?.toLocaleString("en-AU") ?? "—"} / SKR {status?.product_mappings?.skr_mapped?.toLocaleString("en-AU") ?? "—"}
              </dd>
            </div>
          </dl>
          <div className="pf-inline" style={{ marginTop: 18 }}>
            <button type="button" className="pf-btn pf-btn-secondary" disabled={controlsDisabled} onClick={() => void refreshStatus()}>
              <RefreshCw size={14} className={refreshing ? "animate-spin" : ""} aria-hidden="true" />
              {refreshing ? "Refreshing…" : "Refresh"}
            </button>
            <button type="button" className="pf-btn pf-btn-secondary" disabled={controlsDisabled} onClick={() => void act("preview")}>
              Preview plan
            </button>
            <button type="button" className="pf-btn pf-btn-secondary" disabled={controlsDisabled || !canBreakGlass} onClick={() => void act("purge")}>
              Purge local sales only
            </button>
            <button type="button" className="pf-btn pf-btn-secondary" disabled={controlsDisabled || !canOperate} onClick={() => void act("queue")}>
              Queue demo sync
            </button>
            <button type="button" className="pf-btn pf-btn-secondary" disabled={controlsDisabled || !canOperate} onClick={() => void act("clone")}>
              Repair mappings
            </button>
          </div>
        </div>
      </section>

      {preview ? (
        <section className="pf-panel" aria-labelledby="demo-preview-heading">
          <div className="pf-panel-head">
            <h2 id="demo-preview-heading" className="pf-section-title">Rebaseline scope</h2>
          </div>
          <div className="pf-panel-body">
            {preview.limitations.length === 0 ? (
              <p className="pf-help">No limitations were reported for this plan.</p>
            ) : (
              <ul style={{ margin: 0, paddingLeft: 20, display: "grid", gap: 6, color: "var(--pf-muted)", fontSize: 12.5, lineHeight: 1.5 }}>
                {preview.limitations.map((text) => <li key={text}>{text}</li>)}
              </ul>
            )}
          </div>
        </section>
      ) : null}

      <section className="pf-panel" aria-labelledby="demo-rebaseline-heading">
        <div className="pf-panel-head">
          <div>
            <h2 id="demo-rebaseline-heading" className="pf-section-title">Full rebaseline</h2>
            <p className="pf-section-desc">Runs purge → queue sync → mapping repair → verify. Type <strong>RESET DEMO</strong> to confirm.</p>
          </div>
        </div>
        <div className="pf-panel-body" style={{ maxWidth: 520 }}>
          <label className="pf-field" htmlFor="reset-confirm">
            <span className="pf-label">Confirmation</span>
            <input
              id="reset-confirm"
              className="pf-input"
              value={confirm}
              onChange={(event) => setConfirm(event.target.value)}
              autoComplete="off"
              aria-describedby="reset-confirm-help"
            />
          </label>
          <div className="pf-inline" style={{ marginTop: 12 }}>
            <button
              type="button"
              className="pf-btn pf-btn-primary"
              disabled={controlsDisabled || confirm !== "RESET DEMO" || !canBreakGlass}
              onClick={() => void act("rebaseline")}
            >
              {busy ? <LoaderCircle size={14} className="animate-spin" aria-hidden="true" /> : null}
              Rebaseline demo now
            </button>
            <span id="reset-confirm-help" className="pf-help">The button unlocks after you type the exact confirmation phrase.</span>
          </div>
        </div>
      </section>

      {lastRun ? (
        <section className="pf-panel" aria-labelledby="demo-result-heading">
          <div className="pf-panel-head">
            <div>
              <h2 id="demo-result-heading" className="pf-section-title">Last action: {ACTION_LABELS[lastRun.action]}</h2>
              <p className="pf-section-desc">Raw response returned by the platform API for this demo action.</p>
            </div>
          </div>
          <div className="pf-panel-body">
            <pre className="pf-code-block tabular-nums">{JSON.stringify(lastRun.result, null, 2)}</pre>
          </div>
        </section>
      ) : null}

      {!canOperate && canBreakGlass === false ? <p className="pf-help">Your platform role can inspect this page but cannot run demo actions.</p> : null}
    </div>
  );
}
