"use client";

import { useCallback, useEffect, useState } from "react";
import { AlertCircle, Check, LoaderCircle, RefreshCw } from "lucide-react";
import { AdminPageLayout } from "@/components/admin/AdminPageLayout";
import { useAuth } from "@/lib/auth";
import {
  getPlatformCompetitorSources,
  publishPlatformCompetitorReview,
  type CompetitorSource,
} from "@/lib/competitor-prices";

const MODE_COPY: Record<string, string> = {
  MANUAL_ONLY: "Manual collection",
  AUTOMATION_ALLOWED: "Daily automated collection",
  BLOCKED: "Blocked",
};

type ReviewDraft = {
  sourceId: number;
  accessMode: "MANUAL_ONLY" | "AUTOMATION_ALLOWED" | "BLOCKED";
  termsUrl: string;
  reviewSummary: string;
  permittedFields: string;
  retentionTerms: string;
  rateLimitTerms: string;
};

/**
 * The platform publishes the terms review for a public competitor source once. Every
 * store then accepts that review version for itself; this page holds no store data.
 */
export default function PlatformCompetitorSourcesPage() {
  const { ready, user } = useAuth();
  const [sources, setSources] = useState<CompetitorSource[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<number | null>(null);
  const [draft, setDraft] = useState<ReviewDraft | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setSources(await getPlatformCompetitorSources());
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not load competitor sources.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (ready && user?.platformOperator) void load();
    else if (ready) setLoading(false);
  }, [ready, user, load]);

  function beginReview(source: CompetitorSource) {
    setError(null);
    setDraft({
      sourceId: source.id,
      accessMode: source.platformAccessMode === "BLOCKED" ? "BLOCKED"
        : source.platformAccessMode === "AUTOMATION_ALLOWED" ? "AUTOMATION_ALLOWED"
          : "MANUAL_ONLY",
      termsUrl: source.platformTermsUrl ?? "",
      reviewSummary: source.platformReviewSummary ?? "",
      permittedFields: source.platformPermittedFields ?? "",
      retentionTerms: source.platformRetentionTerms ?? "",
      rateLimitTerms: source.platformRateLimitTerms ?? "",
    });
  }

  async function publish() {
    if (!draft) return;
    setBusyId(draft.sourceId);
    setError(null);
    try {
      setSources(await publishPlatformCompetitorReview(draft.sourceId, {
        accessMode: draft.accessMode,
        termsUrl: draft.accessMode === "BLOCKED" ? null : draft.termsUrl.trim(),
        reviewSummary: draft.reviewSummary,
        permittedFields: draft.permittedFields,
        retentionTerms: draft.retentionTerms,
        rateLimitTerms: draft.rateLimitTerms,
      }));
      setDraft(null);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not publish the terms review.");
    } finally {
      setBusyId(null);
    }
  }

  if (!ready) return <p className="p-6 text-sm text-[var(--oh-muted)]">Loading…</p>;
  if (!user?.platformOperator) {
    return (
      <AdminPageLayout title="Competitor sources" subtitle="Platform-only: shared terms reviews for public competitor price sources.">
        <p role="alert" className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3 text-sm text-[var(--oh-text-secondary)]">
          This page is only available to a platform operator.
        </p>
      </AdminPageLayout>
    );
  }

  return (
    <AdminPageLayout
      title="Competitor sources"
      subtitle="Review the terms of a public price source once. Each store accepts the published review for itself."
      actions={(
        <button type="button" onClick={() => void load()} disabled={loading} className="inline-flex min-h-10 items-center gap-2 rounded-lg border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-text-secondary)] disabled:opacity-50">
          {loading ? <LoaderCircle size={15} className="animate-spin" /> : <RefreshCw size={15} />}
          Refresh
        </button>
      )}
    >
      {error && (
        <p role="alert" className="mb-3 flex items-center gap-2 rounded-lg border border-[var(--oh-tile-red-border)] bg-[var(--oh-tile-red-bg)] px-3 py-2 text-sm text-[var(--oh-tile-red-text)]">
          <AlertCircle size={16} aria-hidden="true" /> {error}
        </p>
      )}
      <div className="space-y-3">
        {sources.map((source) => (
          <section key={source.id} className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4">
            <div className="flex flex-wrap items-start justify-between gap-3">
              <div className="min-w-0">
                <a href={source.baseUrl} target="_blank" rel="noreferrer" className="font-semibold text-[var(--oh-primary)] underline underline-offset-2">{source.name}</a>
                <p className="mt-0.5 text-xs text-[var(--oh-text-secondary)]">
                  {source.platformReviewId != null
                    ? `Review v${source.platformReviewVersion ?? 1} · ${MODE_COPY[source.platformAccessMode ?? ""] ?? source.platformAccessMode}`
                    : "No terms review published yet"}
                  {source.platformReviewedAt ? ` · reviewed ${new Date(source.platformReviewedAt).toLocaleDateString("en-AU")}` : ""}
                </p>
              </div>
              <button type="button" onClick={() => beginReview(source)} className="inline-flex min-h-10 items-center rounded-lg border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-primary)]">
                {draft?.sourceId === source.id ? "Editing review" : source.platformReviewId != null ? "Publish new version" : "Review terms"}
              </button>
            </div>
            {draft?.sourceId === source.id && (
              <div className="mt-3 grid gap-3 border-t border-[var(--oh-border)] pt-3 sm:grid-cols-2">
                <label className="grid gap-1 text-xs font-medium text-[var(--oh-text-secondary)]">Decision
                  <select value={draft.accessMode} onChange={(event) => setDraft({ ...draft, accessMode: event.target.value as ReviewDraft["accessMode"] })} className="h-10 rounded-md border border-[var(--oh-border)] bg-white px-2 text-sm text-[var(--oh-text)]">
                    <option value="MANUAL_ONLY">Manual collection only</option>
                    <option value="AUTOMATION_ALLOWED">Daily automated collection</option>
                    <option value="BLOCKED">Block collection and display</option>
                  </select>
                </label>
                <label className="grid gap-1 text-xs font-medium text-[var(--oh-text-secondary)]">Terms / license URL
                  <input type="url" value={draft.termsUrl} onChange={(event) => setDraft({ ...draft, termsUrl: event.target.value })} placeholder="https://retailer.example/terms" className="h-10 rounded-md border border-[var(--oh-border)] px-2 text-sm text-[var(--oh-text)]" />
                </label>
                <label className="grid gap-1 text-xs font-medium text-[var(--oh-text-secondary)] sm:col-span-2">Review summary
                  <textarea value={draft.reviewSummary} onChange={(event) => setDraft({ ...draft, reviewSummary: event.target.value })} maxLength={4000} className="min-h-16 rounded-md border border-[var(--oh-border)] p-2 text-sm text-[var(--oh-text)]" />
                </label>
                <label className="grid gap-1 text-xs font-medium text-[var(--oh-text-secondary)]">Fields permitted to collect and retain
                  <textarea value={draft.permittedFields} onChange={(event) => setDraft({ ...draft, permittedFields: event.target.value })} maxLength={4000} className="min-h-16 rounded-md border border-[var(--oh-border)] p-2 text-sm text-[var(--oh-text)]" />
                </label>
                <label className="grid gap-1 text-xs font-medium text-[var(--oh-text-secondary)]">Retention and reuse conditions
                  <textarea value={draft.retentionTerms} onChange={(event) => setDraft({ ...draft, retentionTerms: event.target.value })} maxLength={4000} className="min-h-16 rounded-md border border-[var(--oh-border)] p-2 text-sm text-[var(--oh-text)]" />
                </label>
                <label className="grid gap-1 text-xs font-medium text-[var(--oh-text-secondary)]">Rate limits and access restrictions
                  <textarea value={draft.rateLimitTerms} onChange={(event) => setDraft({ ...draft, rateLimitTerms: event.target.value })} maxLength={512} className="min-h-16 rounded-md border border-[var(--oh-border)] p-2 text-sm text-[var(--oh-text)]" />
                </label>
                <div className="flex flex-wrap items-center gap-2 sm:col-span-2">
                  <button type="button" onClick={() => void publish()} disabled={busyId === source.id} className="inline-flex min-h-10 items-center gap-2 rounded-lg bg-[var(--oh-primary)] px-3 text-sm font-semibold text-white disabled:opacity-50">
                    {busyId === source.id ? <LoaderCircle size={15} className="animate-spin" /> : <Check size={15} />}
                    Publish review
                  </button>
                  <button type="button" onClick={() => setDraft(null)} className="inline-flex min-h-10 items-center rounded-lg border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-text-secondary)]">
                    Cancel
                  </button>
                  <span className="text-xs text-[var(--oh-muted)]">Publishing a new version revokes any store acceptance of the previous one until the store accepts again.</span>
                </div>
              </div>
            )}
          </section>
        ))}
      </div>
    </AdminPageLayout>
  );
}
