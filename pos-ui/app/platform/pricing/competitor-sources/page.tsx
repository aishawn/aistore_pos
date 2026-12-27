"use client";

import { useCallback, useEffect, useState } from "react";
import { AlertCircle, Check, LoaderCircle, RefreshCw } from "lucide-react";
import { useAuth } from "@/lib/auth";
import {
  getPlatformCompetitorSources,
  publishPlatformCompetitorReview,
  type CompetitorSource,
} from "@/lib/competitor-prices";
import { PlatformEmpty, PlatformPageHeader, formatPlatformDate } from "@/components/platform/PlatformBits";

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

  function closeReview() {
    if (busyId !== null) return;
    setError(null);
    setDraft(null);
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

  if (!ready) {
    return (
      <div className="pf-stack" style={{ maxWidth: 1000 }}>
        <p className="pf-help" role="status">Loading…</p>
      </div>
    );
  }

  if (!user?.platformOperator) {
    return (
      <div className="pf-stack" style={{ maxWidth: 1000 }}>
        <PlatformPageHeader title="Competitor sources" description="Platform-only: shared terms reviews for public competitor price sources." />
        <section className="pf-panel">
          <PlatformEmpty title="Platform operators only" description="This page is only available to a platform operator." />
        </section>
      </div>
    );
  }

  const busy = busyId !== null;

  return (
    <div className="pf-stack" style={{ maxWidth: 1000 }}>
      <PlatformPageHeader
        title="Competitor sources"
        description="Review the terms of a public price source once. Each store accepts the published review for itself."
        actions={(
          <button type="button" onClick={() => void load()} disabled={loading || busy} className="pf-btn pf-btn-secondary">
            {loading ? <LoaderCircle size={15} className="animate-spin" aria-hidden="true" /> : <RefreshCw size={15} aria-hidden="true" />}
            {loading ? "Refreshing…" : "Refresh"}
          </button>
        )}
      />

      {error ? (
        <p role="alert" className="pf-callout is-danger" style={{ margin: 0 }}>
          <AlertCircle size={16} aria-hidden="true" style={{ flex: "none" }} />
          <span>{error}</span>
        </p>
      ) : null}

      {loading && sources.length === 0 ? (
        <div className="pf-stack" role="status" aria-label="Loading competitor sources">
          {[0, 1].map((index) => (
            <div key={index} className="pf-panel" aria-hidden="true">
              <div className="pf-panel-body" style={{ display: "grid", gap: 10 }}>
                <div className="pf-skeleton pf-skeleton-line" style={{ width: "28%" }} />
                <div className="pf-skeleton pf-skeleton-line" style={{ width: "58%" }} />
              </div>
            </div>
          ))}
        </div>
      ) : null}

      {!loading && sources.length === 0 && !error ? (
        <div className="pf-panel">
          <PlatformEmpty title="No competitor sources found" description="Refresh to check again." />
        </div>
      ) : null}

      {sources.map((source) => {
        const editing = draft?.sourceId === source.id;
        const formId = `competitor-review-${source.id}`;
        return (
          <section key={source.id} className="pf-panel">
            <div className="pf-panel-head" style={editing ? undefined : { paddingBottom: 18 }}>
              <div style={{ minWidth: 0, flex: "1 1 240px" }}>
                <a href={source.baseUrl} target="_blank" rel="noreferrer" className="pf-store-link" style={{ overflowWrap: "anywhere" }}>{source.name}</a>
                <p className="pf-section-desc">
                  {source.platformReviewId != null
                    ? `Review v${source.platformReviewVersion ?? 1} · ${MODE_COPY[source.platformAccessMode ?? ""] ?? source.platformAccessMode}`
                    : "No terms review published yet"}
                  {source.platformReviewedAt ? ` · reviewed ${formatPlatformDate(source.platformReviewedAt)}` : ""}
                </p>
              </div>
              <button
                type="button"
                onClick={() => { if (editing) closeReview(); else beginReview(source); }}
                disabled={busy}
                aria-expanded={editing}
                aria-controls={formId}
                className="pf-btn pf-btn-secondary pf-btn-sm"
              >
                {editing ? "Editing review" : source.platformReviewId != null ? "Publish new version" : "Review terms"}
              </button>
            </div>

            {editing && draft ? (
              <div id={formId} className="pf-panel-body">
                <div className="pf-divider" />
                <div className="pf-grid-2">
                  <label className="pf-field">
                    <span className="pf-label">Decision</span>
                    <select
                      value={draft.accessMode}
                      onChange={(event) => setDraft({ ...draft, accessMode: event.target.value as ReviewDraft["accessMode"] })}
                      className="pf-select"
                      style={{ width: "100%" }}
                    >
                      <option value="MANUAL_ONLY">Manual collection only</option>
                      <option value="AUTOMATION_ALLOWED">Daily automated collection</option>
                      <option value="BLOCKED">Block collection and display</option>
                    </select>
                  </label>
                  <label className="pf-field">
                    <span className="pf-label">Terms / license URL</span>
                    <input
                      type="url"
                      value={draft.termsUrl}
                      onChange={(event) => setDraft({ ...draft, termsUrl: event.target.value })}
                      placeholder="https://retailer.example/terms"
                      className="pf-input"
                    />
                  </label>
                  <label className="pf-field" style={{ gridColumn: "1 / -1" }}>
                    <span className="pf-label">Review summary</span>
                    <textarea
                      value={draft.reviewSummary}
                      onChange={(event) => setDraft({ ...draft, reviewSummary: event.target.value })}
                      maxLength={4000}
                      className="pf-textarea"
                    />
                  </label>
                  <label className="pf-field">
                    <span className="pf-label">Fields permitted to collect and retain</span>
                    <textarea
                      value={draft.permittedFields}
                      onChange={(event) => setDraft({ ...draft, permittedFields: event.target.value })}
                      maxLength={4000}
                      className="pf-textarea"
                    />
                  </label>
                  <label className="pf-field">
                    <span className="pf-label">Retention and reuse conditions</span>
                    <textarea
                      value={draft.retentionTerms}
                      onChange={(event) => setDraft({ ...draft, retentionTerms: event.target.value })}
                      maxLength={4000}
                      className="pf-textarea"
                    />
                  </label>
                  <label className="pf-field" style={{ gridColumn: "1 / -1" }}>
                    <span className="pf-label">Rate limits and access restrictions</span>
                    <textarea
                      value={draft.rateLimitTerms}
                      onChange={(event) => setDraft({ ...draft, rateLimitTerms: event.target.value })}
                      maxLength={512}
                      className="pf-textarea"
                    />
                  </label>
                </div>
                <div className="pf-inline" style={{ marginTop: 16 }}>
                  <button type="button" onClick={() => void publish()} disabled={busy} className="pf-btn pf-btn-primary">
                    {busyId === source.id ? <LoaderCircle size={15} className="animate-spin" aria-hidden="true" /> : <Check size={15} aria-hidden="true" />}
                    {busyId === source.id ? "Publishing…" : "Publish review"}
                  </button>
                  <button type="button" onClick={closeReview} disabled={busy} className="pf-btn pf-btn-secondary">Cancel</button>
                </div>
                <p className="pf-help" style={{ marginTop: 10 }}>Publishing a new version revokes any store acceptance of the previous one until the store accepts again.</p>
              </div>
            ) : null}
          </section>
        );
      })}
    </div>
  );
}
