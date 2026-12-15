"use client";

import { SettingsPage } from "@/components/admin/SettingsPage";
import { CompetitorSourcesPanel } from "@/components/CompetitorSourcesPanel";
import { useAuth } from "@/lib/auth";

/**
 * Source setup lives here, not on the read-only comparison page. The comparison
 * page answers "how do our prices compare"; this page answers "what do we collect
 * and where", which is a settings task with a different owner and cadence.
 */
export default function CompetitorSourcesSettingsPage() {
  const { ready, user, hasPermission } = useAuth();
  const allowed = ready && user?.isAdmin === true && hasPermission("settings.view");

  return (
    <SettingsPage
      title="Competitor price sources"
      subtitle="Choose which competitors this store compares against, where each price is captured, and accept the platform's terms review for a source."
      activeHref="/settings/price-intelligence/sources"
    >
      {!ready ? (
        <p className="text-sm text-[var(--oh-muted)]">Loading store settings…</p>
      ) : !allowed ? (
        <p role="alert" className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3 text-sm text-[var(--oh-text-secondary)]">
          You need store admin access to manage competitor price sources.
        </p>
      ) : (
        <CompetitorSourcesPanel />
      )}
    </SettingsPage>
  );
}
