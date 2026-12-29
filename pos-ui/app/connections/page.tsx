"use client";

import { useState } from "react";
import { ConnectorSourcesPanel } from "@/components/ConnectorSourcesPanel";
import { ConnectionDataPanel } from "@/components/ConnectionDataPanel";
import { InfoDisclosure } from "@/components/InfoDisclosure";
import { ShopfrontAiConnectionCard } from "@/components/ShopfrontAiConnectionCard";
import { useAuth } from "@/lib/auth";

type PosProvider = "shopfront" | "portal";

const PROVIDERS: { id: PosProvider; title: string; body: string }[] = [
  {
    id: "shopfront",
    title: "Shopfront SCA",
    body: "Read-only sync using your store subdomain and sign-in.",
  },
  {
    id: "portal",
    title: "Other POS portal",
    body: "Read-only web sign-in to another portal. No dedicated connector for Square, Tyro, Hike, Kounta or Vend yet.",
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
          <h1 className="oh-type-title mt-2">Connect your POS</h1>
          <p className="mt-2 text-[15px] leading-6 text-[var(--oh-muted)]">
            Bring products, stock and sales in from the POS you already use. Orithos is read-only in AI-only mode.
          </p>
        </header>

        <fieldset className="mt-5">
          <legend className="text-sm font-semibold text-[var(--oh-text)]">Choose your POS</legend>
          <div className="mt-2.5 grid gap-3 sm:grid-cols-2">
            {PROVIDERS.map((item) => {
              const selected = provider === item.id;
              return (
                <label
                  key={item.id}
                  className={`cursor-pointer rounded-xl border p-3.5 ${selected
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
                      <span className="mt-0.5 block text-[13px] leading-5 text-[var(--oh-text-secondary)]">{item.body}</span>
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
              <ConnectorSourcesPanel canManage={canManage} embedded />
            </section>
          )}
        </div>

        <section className="mt-5 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5">
          <h2 className="text-base font-semibold">Data ready for AI</h2>
          <p className="mb-4 mt-1 max-w-2xl text-sm leading-6 text-[var(--oh-text-secondary)]">
            What has actually been imported for this outlet. Unmapped products and incomplete sales are excluded.
          </p>
          <ConnectionDataPanel key={refreshToken} allowActions showSync={provider === "portal"} />
        </section>

        <InfoDisclosure summary="How the connection works" className="mt-5 bg-[var(--oh-surface-elevated)]">
          <ul className="list-disc space-y-1.5 pl-4 text-[13px] leading-5">
            <li>Use read-only access with the smallest scope that covers products, stock and sales.</li>
            <li>Credentials are used by the sync worker and never sent to the AI model.</li>
            <li>Imported data keeps its source label and stays read-only while your existing POS is the register.</li>
          </ul>
        </InfoDisclosure>
      </div>
    </main>
  );
}
