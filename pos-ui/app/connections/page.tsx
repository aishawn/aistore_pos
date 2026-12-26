"use client";

import { useState } from "react";
import { ConnectorSourcesPanel } from "@/components/ConnectorSourcesPanel";
import { ConnectionDataPanel } from "@/components/ConnectionDataPanel";
import { ShopfrontAiConnectionCard } from "@/components/ShopfrontAiConnectionCard";
import { useAuth } from "@/lib/auth";

/**
 * Owner-facing home for connecting an existing POS. M1 exposes the existing
 * connector control plane inside an "advanced" section; the guided per-provider
 * flow replaces that section above it in the next slice.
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
          <p className="mt-2 text-sm leading-6 text-[var(--oh-text-secondary)]">
            Shopfront SCA has a guided connection below. Other Australian web portals can use the read-only connector in
            &ldquo;Other POS portals&rdquo; — same encrypted credential storage, scheduled sync, no data sent to the AI model.
          </p>
        </header>

        <div className="mt-5">
          <ShopfrontAiConnectionCard onChanged={() => setRefreshToken((value) => value + 1)} />
        </div>

        <section className="mt-5 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
          <h2 className="text-base font-semibold">What Orithos can use right now</h2>
          <p className="mb-4 mt-1.5 text-sm leading-6 text-[var(--oh-text-secondary)]">
            This is based on real data that has reached the canonical AI facts, not merely on a source being marked
            connected. Unmapped products and incomplete sales are excluded and shown as limits.
          </p>
          <ConnectionDataPanel key={refreshToken} allowActions />
        </section>

        <section className="mt-5 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
          <h2 className="text-base font-semibold">Provider connection</h2>
          <p className="mt-1.5 text-sm leading-6 text-[var(--oh-text-secondary)]">
            Shopfront SCA uses the existing Shopfront crawler sign-in and scheduler. The crawler reads on a schedule and
            Orithos turns that data into AI facts. Other portal sources can still be configured in the advanced connector
            section below.
          </p>
          <ul className="mt-3 space-y-1.5 text-sm text-[var(--oh-text-secondary)]">
            <li>• Use read-only access and the smallest scope that provides products, stock and sales.</li>
            <li>• Credentials are used by the sync worker and never shown again or sent to the AI model.</li>
            <li>• Imported data is marked with its source and is read-only while your existing POS remains the system of record.</li>
          </ul>
        </section>

        <details className="mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]" open>
          <summary className="cursor-pointer list-none px-5 py-4 text-sm font-semibold">
            Other POS portals
            <span className="ml-2 text-xs font-normal text-[var(--oh-muted)]">Read-only web sign-in for non-Shopfront systems</span>
          </summary>
          <div className="border-t border-[var(--oh-border)] px-3 pb-4 pt-3 sm:px-5">
            <ConnectorSourcesPanel canManage={canManage} />
          </div>
        </details>
      </div>
    </main>
  );
}
