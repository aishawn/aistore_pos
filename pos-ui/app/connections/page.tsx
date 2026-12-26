"use client";

import { useState } from "react";
import { ConnectorSourcesPanel } from "@/components/ConnectorSourcesPanel";
import { ConnectionDataPanel } from "@/components/ConnectionDataPanel";
import { useAuth } from "@/lib/auth";

/**
 * Owner-facing home for connecting an existing POS. The connector control plane
 * is the single working path now that the legacy Shopfront AI route is retired.
 */
export default function ConnectionsPage() {
  const { ready, user, hasPermission } = useAuth();
  const [refreshToken, setRefreshToken] = useState(0);
  if (!ready) {
    return <p role="status" className="p-6 text-sm text-[var(--oh-muted)]">Loading connections…</p>;
  }
  const canManage = Boolean(user?.isAdmin) || hasPermission("settings.integrations");
  return (
    <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--oh-surface)] px-4 py-5 text-[var(--oh-text)] sm:px-6 sm:py-7">
      <div className="mx-auto w-full max-w-5xl">
        <header className="max-w-3xl">
          <p className="text-[13px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">Data connections</p>
          <h1 className="oh-type-title mt-2">Bring in your existing POS data</h1>
          <p className="mt-2 text-[15px] leading-6 text-[var(--oh-muted)]">
            Orithos reads the POS you already use. It does not replace its register in AI-only mode. Products, stock, sales
            and costs stay attributed to this connection so you can see where every number came from.
          </p>
        </header>

        <section className="mt-5 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
          <h2 className="text-base font-semibold">What Orithos can use right now</h2>
          <p className="mb-4 mt-1.5 text-sm leading-6 text-[var(--oh-text-secondary)]">
            This is based on real data that has reached the canonical AI facts, not merely on a source being marked
            connected. Unmapped products and incomplete sales are excluded and shown as limits.
          </p>
          <ConnectionDataPanel key={refreshToken} allowActions />
        </section>

        <details open className="mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
          <summary className="cursor-pointer list-none px-5 py-4 text-sm font-semibold">
            Connect a data source
            <span className="ml-2 text-xs font-normal text-[var(--oh-muted)]">Add a supported read-only POS connection</span>
          </summary>
          <div className="border-t border-[var(--oh-border)] px-3 pb-4 pt-3 sm:px-5">
            <ConnectorSourcesPanel canManage={canManage} onChanged={() => setRefreshToken((value) => value + 1)} />
          </div>
        </details>
      </div>
    </main>
  );
}
