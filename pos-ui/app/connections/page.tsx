"use client";

import { useState } from "react";
import { ConnectorSourcesPanel } from "@/components/ConnectorSourcesPanel";
import { ConnectionDataPanel } from "@/components/ConnectionDataPanel";
import { ShopfrontAiConnectionCard } from "@/components/ShopfrontAiConnectionCard";
import { useAuth } from "@/lib/auth";

type PosProvider = "shopfront" | "portal";

const PROVIDERS: { id: PosProvider; title: string; body: string }[] = [
  {
    id: "shopfront",
    title: "Shopfront SCA",
    body: "Guided read-only connection using your Shopfront store subdomain, username and password.",
  },
  {
    id: "portal",
    title: "Other POS portal",
    body: "Read-only web sign-in for another store portal. Square, Tyro, Hike, Kounta and Vend do not have a dedicated connector yet.",
  },
];

/**
 * Owner-facing home for connecting an existing POS. Shopfront SCA has a guided
 * flow; other portals use the existing generic connector.
 */
export default function ConnectionsPage() {
  const { ready, user, hasPermission } = useAuth();
  const [refreshToken, setRefreshToken] = useState(0);
  const [provider, setProvider] = useState<PosProvider>("shopfront");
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

        <fieldset className="mt-5">
          <legend className="text-sm font-semibold text-[var(--oh-text)]">Choose your POS</legend>
          <div className="mt-3 grid gap-3 sm:grid-cols-2">
            {PROVIDERS.map((item) => {
              const selected = provider === item.id;
              return (
                <label
                  key={item.id}
                  className={`cursor-pointer rounded-xl border p-4 ${selected
                    ? "border-[var(--oh-primary)] bg-[var(--oh-primary)]/5"
                    : "border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]"}`}
                >
                  <span className="flex items-start gap-3">
                    <input
                      type="radio"
                      name="pos-provider"
                      className="mt-1"
                      checked={selected}
                      onChange={() => setProvider(item.id)}
                    />
                    <span>
                      <span className="block text-sm font-semibold">{item.title}</span>
                      <span className="mt-1 block text-sm leading-6 text-[var(--oh-text-secondary)]">{item.body}</span>
                    </span>
                  </span>
                </label>
              );
            })}
          </div>
        </fieldset>

        <div className="mt-5">
          {provider === "shopfront" ? (
            <ShopfrontAiConnectionCard onChanged={() => setRefreshToken((value) => value + 1)} />
          ) : (
            <section className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
              <h2 className="text-base font-semibold">Connect another POS portal</h2>
              <p className="mt-1.5 text-sm leading-6 text-[var(--oh-text-secondary)]">
                Use a read-only username and password for the portal you already use. Credentials are stored encrypted by
                the connector and are never shown again or sent to the AI model.
              </p>
              <div className="mt-4">
                <ConnectorSourcesPanel canManage={canManage} />
              </div>
            </section>
          )}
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
          <h2 className="text-base font-semibold">How the connection works</h2>
          <ul className="mt-3 space-y-1.5 text-sm text-[var(--oh-text-secondary)]">
            <li>• Use read-only access and the smallest scope that provides products, stock and sales.</li>
            <li>• Credentials are used by the sync worker and never shown again or sent to the AI model.</li>
            <li>• Imported data is marked with its source and is read-only while your existing POS remains the system of record.</li>
          </ul>
        </section>
      </div>
    </main>
  );
}
