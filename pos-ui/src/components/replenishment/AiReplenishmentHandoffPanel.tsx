"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { AlertCircle, Check, LoaderCircle, RefreshCw } from "lucide-react";
import { useDialogFocus } from "@/hooks/useDialogFocus";
import { useAuth } from "@/lib/auth";
import { fetchRetailShadow } from "@/lib/ai-retail-shadow";
import {
  approveReplenishmentRecommendation,
  buildHandoffApprovalBody,
  createReplenishmentHandoffDraft,
  fetchReplenishmentHandoff,
  formatHandoffDate,
  formatHandoffMoney,
  handoffBlockedReason,
  handoffCanDraft,
  handoffDraftableLines,
  handoffStateLabel,
  handoffSupplierGroups,
  handoffUnmappedLineCount,
  handoffWarningLabel,
  newHandoffRequestId,
  type HandoffCreateResponse,
  type HandoffPreview,
  type HandoffSupplierGroup,
} from "@/lib/replenishment-handoff";

type Selection = {
  recommendationId: string;
  supplierId: number;
  productIds: number[];
};

function errorMessage(cause: unknown, fallback: string): string {
  return cause instanceof Error && cause.message ? cause.message : fallback;
}

function statusOf(cause: unknown): number | null {
  if (typeof cause === "object" && cause !== null && "status" in cause) {
    const status = (cause as { status: unknown }).status;
    return typeof status === "number" ? status : null;
  }
  return null;
}

function isQuietReadFailure(cause: unknown): boolean {
  const status = statusOf(cause);
  return status === 401 || status === 403 || status === 404;
}

function units(value: number): string {
  return new Intl.NumberFormat("en-AU").format(value);
}

function selectionFor(group: HandoffSupplierGroup): number[] {
  return group.lines.map((line) => line.posProductId as number);
}

/**
 * V2 AI replenishment action surface inside the existing replenishment page.
 * The panel is read-only until the operator explicitly approves the platform
 * recommendation and then creates a native OPEN draft RFQ from the fixed
 * handoff quantities. It never sends a purchase order.
 */
export function AiReplenishmentHandoffPanel() {
  const { ready, user } = useAuth();
  const scope = `${user?.vendorId ?? "unknown"}:${user?.outletId ?? "unknown"}`;
  const [preview, setPreview] = useState<HandoffPreview | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState<"approve" | "draft" | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [selection, setSelection] = useState<Selection | null>(null);
  const [reviewOpen, setReviewOpen] = useState(false);
  const [created, setCreated] = useState<HandoffCreateResponse | null>(null);
  const requestRef = useRef<{ key: string; id: string } | null>(null);
  const closeButtonRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!ready) return;
    let active = true;
    fetchRetailShadow()
      .then((snapshot) => {
        if (!active) return undefined;
        const recommendationId = snapshot.replenishment?.recommendationId;
        if (!recommendationId) {
          setPreview(null);
          setCreated(null);
          setSelection(null);
          return undefined;
        }
        return fetchReplenishmentHandoff(recommendationId).then((next) => {
          if (!active) return;
          setPreview(next);
          setSelection(null);
          setCreated((current) => (current && current.recommendationId !== next.recommendationId ? null : current));
        });
      })
      .catch((cause: unknown) => {
        if (!active) return;
        if (!isQuietReadFailure(cause)) setError(errorMessage(cause, "Could not load the AI replenishment preview."));
        setPreview(null);
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [ready, scope]);

  const reload = async () => {
    if (loading || busy) return;
    setLoading(true);
    setError(null);
    try {
      const snapshot = await fetchRetailShadow();
      const recommendationId = snapshot.replenishment?.recommendationId;
      if (!recommendationId) {
        setPreview(null);
        setCreated(null);
        setSelection(null);
        return;
      }
      const next = await fetchReplenishmentHandoff(recommendationId);
      setPreview(next);
      setSelection(null);
      setCreated((current) => (current && current.recommendationId !== next.recommendationId ? null : current));
    } catch (cause) {
      if (!isQuietReadFailure(cause)) setError(errorMessage(cause, "Could not refresh the AI replenishment preview."));
    } finally {
      setLoading(false);
    }
  };

  const groups = preview && handoffCanDraft(preview) ? handoffSupplierGroups(preview) : [];
  const activeGroup = groups.find((group) => group.supplierId === selection?.supplierId) ?? groups[0] ?? null;
  const activeSupplierId = activeGroup?.supplierId ?? null;
  const selectionApplies = Boolean(preview && selection && activeGroup
    && selection.recommendationId === preview.recommendationId
    && selection.supplierId === activeGroup.supplierId);
  const selectedIds = activeGroup
    ? (selectionApplies ? selectionFor(activeGroup).filter((id) => selection?.productIds.includes(id)) : selectionFor(activeGroup))
    : [];
  const selectedSet = new Set(selectedIds);
  const selectedLines = activeGroup ? activeGroup.lines.filter((line) => selectedSet.has(line.posProductId as number)) : [];
  const selectedUnits = selectedLines.reduce((sum, line) => sum + (line.suggestedUnits ?? 0), 0);
  const selectedValue = selectedLines.reduce((sum, line) => {
    const value = line.orderValueExGst == null ? null : Number(line.orderValueExGst);
    if (value != null && Number.isFinite(value)) return sum + value;
    const cost = line.unitCostExGst == null ? null : Number(line.unitCostExGst);
    return cost != null && Number.isFinite(cost) ? sum + cost * (line.suggestedUnits ?? 0) : sum;
  }, 0);

  useDialogFocus(Boolean(reviewOpen), () => setReviewOpen(false), reviewOpen ? activeSupplierId : null, closeButtonRef);

  const selectSupplier = (supplierId: number) => {
    if (!preview?.recommendationId) return;
    const group = groups.find((candidate) => candidate.supplierId === supplierId);
    if (!group) return;
    setSelection({ recommendationId: preview.recommendationId, supplierId, productIds: selectionFor(group) });
    setError(null);
  };

  const toggleLine = (productId: number) => {
    if (!preview?.recommendationId || !activeGroup) return;
    const next = selectedSet.has(productId)
      ? selectedIds.filter((id) => id !== productId)
      : [...selectedIds, productId];
    setSelection({ recommendationId: preview.recommendationId, supplierId: activeGroup.supplierId, productIds: next });
  };

  const handleApprove = async () => {
    const recommendationId = preview?.recommendationId;
    if (!recommendationId || busy) return;
    setBusy("approve");
    setError(null);
    try {
      const next = await approveReplenishmentRecommendation(recommendationId);
      setPreview(next);
      setSelection(null);
      setCreated((current) => (current && current.recommendationId !== next.recommendationId ? null : current));
    } catch (cause) {
      setError(errorMessage(cause, "Could not approve the AI recommendation."));
      try {
        const latest = await fetchReplenishmentHandoff(recommendationId);
        setPreview(latest);
        setSelection(null);
      } catch {
        /* Keep the last preview visible with the error. */
      }
    } finally {
      setBusy(null);
    }
  };

  const handleCreateDraft = async () => {
    if (!preview || activeSupplierId == null || selectedIds.length === 0 || busy) return;
    const key = `${preview.recommendationId}|${preview.previewSha256}|${activeSupplierId}|${[...selectedIds].sort((a, b) => a - b).join(",")}`;
    if (!requestRef.current || requestRef.current.key !== key) {
      requestRef.current = { key, id: newHandoffRequestId() };
    }
    const requestId = requestRef.current.id;
    setBusy("draft");
    setError(null);
    try {
      const body = buildHandoffApprovalBody(preview, activeSupplierId, selectedIds, requestId);
      const result = await createReplenishmentHandoffDraft({ body, requestId });
      setCreated(result);
      setReviewOpen(false);
      setError(null);
    } catch (cause) {
      setError(errorMessage(cause, "Could not create the draft RFQ."));
      setReviewOpen(false);
      const recommendationId = preview.recommendationId;
      if (recommendationId) {
        try {
          const latest = await fetchReplenishmentHandoff(recommendationId);
          setPreview(latest);
          setSelection(null);
        } catch {
          /* Keep the last preview visible with the error. */
        }
      }
    } finally {
      setBusy(null);
    }
  };

  if (!preview && !error) return null;

  const state = preview?.state ?? null;
  const actionable = preview ? handoffCanDraft(preview) : false;
  const draftableCount = preview ? handoffDraftableLines(preview).length : 0;
  const unmappedCount = preview ? handoffUnmappedLineCount(preview) : 0;
  const warnings = (preview?.warnings ?? []).filter(Boolean);
  const createdOk = created != null && created.auditSaved && created.readbackVerified !== false && !created.warning;

  return (
    <section id="ai-replenishment-handoff" aria-labelledby="ai-handoff-title" aria-busy={loading || busy !== null} className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]">
      <header className="flex flex-wrap items-start justify-between gap-3 px-4 py-3">
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-2">
            <h2 id="ai-handoff-title" className="text-sm font-semibold text-[var(--oh-text)]">AI replenishment · V2 preview</h2>
            {preview && <span className="rounded-full bg-[var(--oh-tile-blue-bg)] px-2 py-0.5 text-xs font-semibold text-[var(--oh-tile-blue-text)]">{handoffStateLabel(state)}</span>}
          </div>
          {preview && (
            <p className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-0.5 text-xs text-[var(--oh-muted)]">
              <span>Recommendation {preview.recommendationId ?? "—"}</span>
              {preview.asOf && <span>· As of {formatHandoffDate(preview.asOf)}</span>}
              {preview.readinessMode && <span>· Readiness {preview.readinessMode}</span>}
              <span>· Read-only AI preview; no purchase order is sent</span>
            </p>
          )}
        </div>
        <button type="button" onClick={() => void reload()} disabled={loading || busy !== null} className="inline-flex h-9 items-center gap-1.5 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-2.5 text-xs font-medium text-[var(--oh-text)] hover:bg-[var(--oh-surface)] disabled:opacity-60">
          {loading ? <LoaderCircle size={14} className="animate-spin" aria-hidden="true" /> : <RefreshCw size={14} aria-hidden="true" />}
          Refresh AI preview
        </button>
      </header>

      {error && (
        <p role="alert" className="mx-4 mb-3 flex items-start gap-2 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-900">
          <AlertCircle size={16} className="mt-0.5 shrink-0" aria-hidden="true" />
          <span>{error}</span>
        </p>
      )}

      {created && (
        <div role={createdOk ? "status" : "alert"} className={`mx-4 mb-3 flex flex-wrap items-center justify-between gap-2 rounded-md border px-3 py-2 text-sm ${createdOk ? "border-emerald-200 bg-emerald-50 text-emerald-950" : "border-amber-300 bg-amber-50 text-amber-950"}`}>
          <p className="flex items-start gap-2">
            {createdOk ? <Check size={16} className="mt-0.5 shrink-0" aria-hidden="true" /> : <AlertCircle size={16} className="mt-0.5 shrink-0" aria-hidden="true" />}
            <span>
              <strong>{created.name ?? created.invoiceNumber ?? "Draft RFQ"}</strong>{" "}
              {created.replayed ? "already exists as an Orithos draft RFQ" : "was created as an Orithos draft RFQ"} for {created.supplier ?? "the selected supplier"}. It has not been sent or confirmed.
              {created.warning ? ` ${created.warning}` : ""}
            </span>
          </p>
          <Link href={created.url || "/purchases"} className="shrink-0 font-semibold underline underline-offset-2">Open purchase orders</Link>
        </div>
      )}

      {preview && !actionable && state === "APPROVAL_REQUIRED" && (
        <div className="space-y-3 border-t border-[var(--oh-border)] px-4 py-3">
          <p className="text-sm leading-6 text-[var(--oh-text-secondary)]">{handoffBlockedReason(preview)}</p>
          <button type="button" onClick={() => void handleApprove()} disabled={busy !== null} className="inline-flex min-h-10 items-center gap-2 rounded-md bg-[var(--oh-primary)] px-3.5 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] disabled:opacity-60">
            {busy === "approve" && <LoaderCircle size={15} className="animate-spin" aria-hidden="true" />}
            {busy === "approve" ? "Approving recommendation…" : "Approve recommendation"}
          </button>
          <p className="text-xs leading-5 text-[var(--oh-muted)]">After approval, POS reloads the preview. Drafts can only be created once replenishment is executable for this store; otherwise the reason is shown and nothing is written.</p>
        </div>
      )}

      {preview && !actionable && state !== "APPROVAL_REQUIRED" && (
        <div className="space-y-2 border-t border-[var(--oh-border)] px-4 py-3 text-sm text-[var(--oh-text-secondary)]">
          <p className="leading-6">{handoffBlockedReason(preview)}</p>
          {warnings.length > 0 && (
            <ul className="list-disc space-y-1 pl-5 text-xs text-amber-900">
              {warnings.map((code) => <li key={code}>{handoffWarningLabel(code)}</li>)}
            </ul>
          )}
          {state === "READY" && (
            <p className="text-xs text-amber-900">
              {preview.previewSha256 ? "" : "The preview checksum is missing; refresh the AI preview. "}
              {unmappedCount > 0 ? `${unmappedCount} recommended line${unmappedCount === 1 ? " is" : "s are"} not mapped to this store. ` : ""}
              {draftableCount === 0 ? "There are no whole-unit draftable lines for this store." : ""}
            </p>
          )}
        </div>
      )}

      {preview && actionable && activeGroup && (
        <div className="space-y-3 border-t border-[var(--oh-border)] px-4 py-3">
          {warnings.length > 0 && (
            <ul className="list-disc space-y-1 pl-5 text-xs text-amber-900">
              {warnings.map((code) => <li key={code}>{handoffWarningLabel(code)}</li>)}
            </ul>
          )}
          <p className="text-sm leading-6 text-[var(--oh-text-secondary)]">
            {draftableCount} draftable line{draftableCount === 1 ? "" : "s"} across {groups.length} supplier{groups.length === 1 ? "" : "s"} · {units(groups.reduce((sum, group) => sum + group.totalUnits, 0))} units.
            {" "}Quantities are fixed to the AI recommendation; you can only include or exclude whole lines. Creating a draft never sends or confirms it.
          </p>
          {groups.length > 1 ? (
            <label className="flex flex-wrap items-center gap-2 text-sm font-medium text-[var(--oh-text)]">
              Supplier for this draft RFQ
              <select value={activeGroup.supplierId} onChange={(event) => selectSupplier(Number(event.target.value))} className="h-10 rounded-md border border-[var(--oh-border)] bg-white px-2.5 text-sm font-normal text-[var(--oh-text)] outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]">
                {groups.map((group) => <option key={group.supplierId} value={group.supplierId}>{group.supplierName} ({group.lines.length} lines)</option>)}
              </select>
            </label>
          ) : (
            <p className="text-sm font-medium text-[var(--oh-text)]">Supplier: {activeGroup.supplierName}</p>
          )}

          <div className="overflow-x-auto rounded-md border border-[var(--oh-border)]">
            <table className="w-full min-w-[760px] border-collapse text-left text-sm">
              <thead className="bg-[var(--oh-surface)] text-xs uppercase tracking-wide text-[var(--oh-muted)]">
                <tr>
                  <th scope="col" className="px-3 py-2 font-semibold">Include</th>
                  <th scope="col" className="px-3 py-2 font-semibold">Product</th>
                  <th scope="col" className="px-3 py-2 text-right font-semibold">Suggested units</th>
                  <th scope="col" className="px-3 py-2 text-right font-semibold">Unit cost ex GST</th>
                  <th scope="col" className="px-3 py-2 text-right font-semibold">Order value ex GST</th>
                  <th scope="col" className="px-3 py-2 font-semibold">Lead time</th>
                  <th scope="col" className="px-3 py-2 font-semibold">Flags</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--oh-border)] bg-white">
                {activeGroup.lines.map((line) => {
                  const productId = line.posProductId as number;
                  const checked = selectedSet.has(productId);
                  return (
                    <tr key={productId}>
                      <td className="px-3 py-2 align-top">
                        <input type="checkbox" checked={checked} onChange={() => toggleLine(productId)} aria-label={`Include ${line.name ?? line.skuId} in the draft RFQ`} className="h-4 w-4 accent-[var(--oh-primary)]" />
                      </td>
                      <td className="px-3 py-2 align-top">
                        <span className="block font-medium text-[var(--oh-text)]">{line.name ?? "Unnamed product"}</span>
                        <span className="block text-xs text-[var(--oh-muted)]">SKU {line.skuId}{line.purchaseUnit ? ` · ${line.purchaseUnit}` : ""}</span>
                      </td>
                      <td className="px-3 py-2 text-right align-top font-medium tabular-nums text-[var(--oh-text)]">{line.suggestedUnits == null ? "—" : units(line.suggestedUnits)}</td>
                      <td className="px-3 py-2 text-right align-top tabular-nums text-[var(--oh-text-secondary)]">{formatHandoffMoney(line.unitCostExGst)}</td>
                      <td className="px-3 py-2 text-right align-top tabular-nums text-[var(--oh-text-secondary)]">{formatHandoffMoney(line.orderValueExGst)}</td>
                      <td className="px-3 py-2 align-top text-xs text-[var(--oh-text-secondary)]">
                        {line.leadTimeDays == null ? "Not set" : `${line.leadTimeDays} day${line.leadTimeDays === 1 ? "" : "s"}`}
                        <span className="block text-[var(--oh-muted)]">{line.leadTimeConfirmed ? "Confirmed" : "Unconfirmed"}{line.leadTimeSource ? ` · ${line.leadTimeSource}` : ""}</span>
                      </td>
                      <td className="px-3 py-2 align-top text-xs text-[var(--oh-text-secondary)]" title={(line.issues ?? []).join("; ")}>
                        {line.risk ? `Risk ${line.risk}` : "—"}
                        {line.dataQuality ? <span className="block text-[var(--oh-muted)]">Data {line.dataQuality}</span> : null}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>

          <div className="flex flex-wrap items-center justify-between gap-2">
            <p role="status" className="text-xs text-[var(--oh-muted)]">
              Selected {selectedIds.length} of {activeGroup.lines.length} lines · {units(selectedUnits)} units · {formatHandoffMoney(selectedValue)} ex GST{draftableCount > activeGroup.lines.length ? "" : ""}
            </p>
            <button type="button" onClick={() => setReviewOpen(true)} disabled={selectedIds.length === 0 || busy !== null} className="inline-flex min-h-10 items-center gap-2 rounded-md bg-[var(--oh-primary)] px-3.5 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] disabled:cursor-not-allowed disabled:opacity-60">
              Review draft RFQ
            </button>
          </div>
        </div>
      )}

      {reviewOpen && preview && activeGroup && activeSupplierId != null && (
        <div className="fixed inset-0 z-[10000] flex items-center justify-center bg-slate-950/45 p-3 backdrop-blur-sm sm:p-6" onMouseDown={(event) => { if (event.target === event.currentTarget && busy === null) setReviewOpen(false); }}>
          <section role="dialog" aria-modal="true" aria-labelledby="ai-rfq-title" className="flex max-h-[min(88vh,760px)] w-full max-w-2xl flex-col overflow-hidden rounded-2xl border border-white/80 bg-[var(--oh-surface-elevated)] shadow-[0_24px_80px_rgba(20,34,57,.28)]">
            <header className="flex shrink-0 items-start justify-between gap-4 border-b border-[var(--oh-border)] px-5 py-4">
              <div>
                <h2 id="ai-rfq-title" className="text-lg font-semibold text-[var(--oh-text)]">Review AI draft RFQ</h2>
                <p className="mt-1 text-sm text-[var(--oh-muted)]">{activeGroup.supplierName} · quantities fixed to the AI recommendation</p>
              </div>
              <button ref={closeButtonRef} type="button" disabled={busy !== null} onClick={() => setReviewOpen(false)} aria-label="Close review" className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full text-[var(--oh-muted)] hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] disabled:opacity-50">×</button>
            </header>
            <div className="min-h-0 flex-1 overflow-y-auto px-5 py-4">
              <p className="text-sm leading-6 text-[var(--oh-text-secondary)]">
                Creating this draft writes a native <strong>OPEN draft RFQ</strong> in Orithos. It is not sent to the supplier and no stock moves. The AI recommendation is <strong>{handoffStateLabel(preview.state)}</strong> and will be recorded against this draft in the approval audit.
              </p>
              <ul className="mt-3 divide-y divide-[var(--oh-border)] rounded-md border border-[var(--oh-border)]">
                {selectedLines.map((line) => (
                  <li key={line.posProductId as number} className="flex flex-wrap items-center justify-between gap-2 px-3 py-2 text-sm">
                    <span className="min-w-0">
                      <span className="block truncate font-medium text-[var(--oh-text)]">{line.name ?? line.skuId}</span>
                      <span className="block text-xs text-[var(--oh-muted)]">SKU {line.skuId} · {formatHandoffMoney(line.unitCostExGst)} each</span>
                    </span>
                    <span className="shrink-0 tabular-nums text-[var(--oh-text)]">{units(line.suggestedUnits ?? 0)} units · {formatHandoffMoney(line.orderValueExGst)}</span>
                  </li>
                ))}
              </ul>
              <p className="mt-3 text-sm font-semibold text-[var(--oh-text)]">Total: {units(selectedUnits)} units · {formatHandoffMoney(selectedValue)} ex GST</p>
              {error && <p role="alert" className="mt-3 text-sm text-red-800">{error}</p>}
            </div>
            <footer className="flex shrink-0 flex-wrap justify-end gap-2 border-t border-[var(--oh-border)] px-5 py-3">
              <button type="button" onClick={() => setReviewOpen(false)} disabled={busy !== null} className="inline-flex min-h-10 items-center rounded-md border border-[var(--oh-border)] px-3.5 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] disabled:opacity-60">Cancel</button>
              <button type="button" onClick={() => void handleCreateDraft()} disabled={busy !== null} className="inline-flex min-h-10 items-center gap-2 rounded-md bg-[var(--oh-primary)] px-3.5 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] disabled:opacity-60">
                {busy === "draft" && <LoaderCircle size={15} className="animate-spin" aria-hidden="true" />}
                {busy === "draft" ? "Creating draft…" : "Create draft RFQ"}
              </button>
            </footer>
          </section>
        </div>
      )}
    </section>
  );
}
