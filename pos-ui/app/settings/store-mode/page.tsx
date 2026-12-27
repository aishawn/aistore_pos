"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { ArrowRight, CheckCircle2, Info, Sparkles } from "lucide-react";
import { api, apiFailureMessage } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { useRequestedReturnPath } from "@/lib/use-auth-return-path";

type UndoStatus = { available: boolean; reason?: string | null };
type WorkspaceState = {
  mode: string;
  authorityKind?: string | null;
  aiOnlyPreview?: boolean;
};

const PRIMARY_ACTION =
  "inline-flex min-h-11 items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white no-underline hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50";
const SECONDARY_ACTION =
  "inline-flex min-h-11 items-center justify-center gap-2 rounded-md border border-[var(--oh-border-strong)] bg-[var(--oh-surface-elevated)] px-4 text-sm font-semibold text-[var(--oh-text)] no-underline hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50";

export default function WorkspaceSettingsPage() {
  const { user, ready } = useAuth();
  const requestedReturnPath = useRequestedReturnPath();
  const activatePosHref = requestedReturnPath
    ? `/activate-pos?next=${encodeURIComponent(requestedReturnPath)}`
    : "/activate-pos";
  const [undoStatus, setUndoStatus] = useState<UndoStatus | null>(null);
  const [undoError, setUndoError] = useState<string | null>(null);
  const [undoLoading, setUndoLoading] = useState(false);
  const [reloadKey, setReloadKey] = useState(0);
  const [workspaceState, setWorkspaceState] = useState<WorkspaceState | null>(null);
  const [workspaceError, setWorkspaceError] = useState<string | null>(null);
  const [previewBusy, setPreviewBusy] = useState(false);
  const [previewError, setPreviewError] = useState<string | null>(null);

  const aiOnly = user?.workspaceMode === "AI_ONLY";
  const isAdmin = Boolean(user?.isAdmin);
  const nativeAuthority = workspaceState?.authorityKind === "ORITHOS_NATIVE";
  const aiOnlyPreview = aiOnly && workspaceState?.aiOnlyPreview === true;
  const canStartPreview = !aiOnly && nativeAuthority;

  useEffect(() => {
    if (!ready || !user) return;
    let active = true;
    void api.get<WorkspaceState>("/api/workspace/state")
      .then((value) => {
        if (active) setWorkspaceState(value);
      })
      .catch((err) => {
        if (!active) return;
        setWorkspaceError(apiFailureMessage(err, "We couldn’t read this outlet’s store mode.", "Session expired"));
      });
    return () => {
      active = false;
    };
  }, [ready, user]);

  useEffect(() => {
    if (!ready || !user || user.workspaceMode !== "POS_ENABLED" || !user.isAdmin) return;
    let active = true;
    void api.get<UndoStatus>("/api/pos-activation/undo-status")
      .then((value) => {
        if (active) setUndoStatus(value);
      })
      .catch((err) => {
        if (!active) return;
        setUndoStatus(null);
        setUndoError(apiFailureMessage(err, "We couldn’t check whether this switch can still be undone.", "Session expired"));
      })
      .finally(() => {
        if (active) setUndoLoading(false);
      });
    return () => {
      active = false;
    };
  }, [ready, user, reloadKey]);

  async function switchAiOnlyPreview(enabled: boolean) {
    if (previewBusy) return;
    setPreviewBusy(true);
    setPreviewError(null);
    try {
      await api.post("/api/workspace/ai-only-preview", { enabled });
      if (enabled) {
        window.location.reload();
      } else {
        // Returning to POS mode makes the page that sent the user here usable
        // again. Without an explicit destination, reload Store mode as before.
        window.location.assign(requestedReturnPath ?? "/settings/store-mode");
      }
    } catch (err) {
      setPreviewError(apiFailureMessage(
        err,
        enabled ? "We couldn’t start the AI-only preview." : "We couldn’t switch back to Orithos POS.",
        "Session expired",
      ));
      setPreviewBusy(false);
    }
  }

  if (!ready) {
    return (
      <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--oh-surface)] p-6">
        <p role="status" className="mx-auto max-w-4xl text-sm text-[var(--oh-muted)]">Loading…</p>
      </main>
    );
  }
  if (!user) return null;

  return (
    <main className="h-full min-h-0 overflow-x-hidden overflow-y-auto bg-[var(--oh-surface)] px-4 py-5 text-[var(--oh-text)] sm:px-6 sm:py-7">
      <div className="mx-auto w-full max-w-4xl">
        <header className="max-w-3xl">
          <p className="text-[13px] font-semibold uppercase tracking-[.12em] text-[var(--oh-primary)]">Settings · Store mode</p>
          <h1 className="oh-type-title mt-2">Store mode</h1>
          <p className="mt-2 text-[15px] leading-6 text-[var(--oh-muted)]">
            Switch this outlet between AI-only advice and Orithos POS checkout. Only this outlet changes.
          </p>
        </header>

        <section
          aria-labelledby="workspace-mode-title"
          className="mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5"
        >
          <div className="flex flex-wrap items-center gap-2">
            <h2 id="workspace-mode-title" className="text-base font-semibold">Current mode</h2>
            <span className="rounded-full border border-[var(--oh-border)] bg-[var(--oh-surface)] px-2.5 py-0.5 text-xs font-semibold text-[var(--oh-text-secondary)]">
              {aiOnlyPreview ? "AI-only preview" : aiOnly ? "AI-only" : "Orithos POS"}
            </span>
          </div>

          {aiOnly ? (
            aiOnlyPreview ? (
              <>
                <h3 className="mt-3 text-sm font-semibold">Read-only AI-only mode using your Orithos data</h3>
                <p className="mt-1.5 max-w-3xl text-sm leading-6 text-[var(--oh-text-secondary)]">
                  Your Orithos ledger stays the system of record. While the AI-only preview is on, Orithos gives you
                  advice from that data but checkout, refunds, stock adjustments and price changes are disabled.
                  Your data and ledger are unchanged, and you can switch back to Orithos POS at any time.
                </p>
                <div className="mt-4 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
                  <h3 className="text-sm font-semibold">Change store mode</h3>
                  <p className="mt-1.5 max-w-3xl text-sm leading-6 text-[var(--oh-text-secondary)]">
                    This is a reversible preview, not an authority change. Switching back resumes Orithos POS on the
                    same native ledger.
                  </p>
                  {isAdmin ? (
                    <>
                      <button
                        type="button"
                        disabled={previewBusy}
                        onClick={() => void switchAiOnlyPreview(false)}
                        className={`${SECONDARY_ACTION} mt-3`}
                      >
                        {previewBusy ? "Switching back…" : "Switch back to Orithos POS"}
                        {!previewBusy ? <ArrowRight size={16} aria-hidden="true" /> : null}
                      </button>
                      {previewError ? (
                        <p role="alert" className="mt-2 text-sm text-rose-700">{previewError}</p>
                      ) : null}
                    </>
                  ) : (
                    <p className="mt-2 text-sm text-[var(--oh-muted)]">
                      Only a store administrator can switch back to Orithos POS.
                    </p>
                  )}
                </div>
              </>
            ) : (
              <>
                <h3 className="mt-3 text-sm font-semibold">Your existing POS is the system of record</h3>
                <p className="mt-1.5 max-w-3xl text-sm leading-6 text-[var(--oh-text-secondary)]">
                  Orithos reads the products, stock and sales you have connected and gives you advice for this outlet.
                  Checkout, refunds, stock adjustments and price changes stay in your existing POS.
                </p>
                <div className="mt-4 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
                  <h3 className="text-sm font-semibold">Moving checkout to Orithos is a separate step</h3>
                  <p className="mt-1.5 max-w-3xl text-sm leading-6 text-[var(--oh-text-secondary)]">
                    When you are ready, review a switch. A preview checks the current POS authority, the latest complete
                    stock snapshot and the mapped products. Nothing changes until you confirm — and you can still undo
                    before the first Orithos sale.
                  </p>
                  {isAdmin ? (
                    <Link href={activatePosHref} className={`${PRIMARY_ACTION} mt-3`}>
                      Review switch to Orithos POS
                      <ArrowRight size={16} aria-hidden="true" />
                    </Link>
                  ) : (
                    <p className="mt-2 text-sm text-[var(--oh-muted)]">
                      Only a store administrator can review or start the switch.
                    </p>
                  )}
                </div>
              </>
            )
          ) : (
            <>
              <h3 className="mt-3 text-sm font-semibold">Orithos is the system of record</h3>
              <p className="mt-1.5 max-w-3xl text-sm leading-6 text-[var(--oh-text-secondary)]">
                Checkout, refunds, stock, purchasing and reports for this outlet use the Orithos native ledger.
              </p>
              <div className="mt-4 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
                <h3 className="text-sm font-semibold">Change store mode</h3>
                <p className="mt-1.5 max-w-3xl text-sm leading-6 text-[var(--oh-text-secondary)]">
                  An activation cutover from an external POS can only be undone before the first Orithos sale and
                  while stock still equals the opening snapshot. A store already using the Orithos native ledger can
                  instead try a reversible AI-only preview.
                </p>

                {isAdmin ? (
                  undoError ? (
                    <div role="alert" className="mt-3 rounded-lg border border-amber-200 bg-amber-50 p-3 text-sm text-amber-900">
                      <p>{undoError}</p>
                      <button
                        type="button"
                        onClick={() => {
                          setUndoLoading(true);
                          setUndoError(null);
                          setReloadKey((value) => value + 1);
                        }}
                        className="mt-2 min-h-10 rounded-md border border-amber-300 bg-white px-3 text-sm font-semibold disabled:opacity-50"
                        disabled={undoLoading}
                      >
                        {undoLoading ? "Checking…" : "Check again"}
                      </button>
                    </div>
                  ) : undoStatus?.available ? (
                    <div className="mt-3 rounded-lg border border-amber-200 bg-amber-50 p-4 text-sm text-amber-900">
                      <p className="font-semibold">The undo window is still open</p>
                      <p className="mt-1 leading-6">
                        You can undo the last switch only while there are no Orithos sales and stock still equals the
                        opening snapshot. Undo returns this outlet to AI-only and makes the existing POS the authority
                        again.
                      </p>
                      <Link href={activatePosHref} className={`${SECONDARY_ACTION} mt-3`}>
                        Review undo before your first sale
                        <ArrowRight size={16} aria-hidden="true" />
                      </Link>
                    </div>
                  ) : undoStatus ? (
                    <div className="mt-3 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3 text-sm text-[var(--oh-text-secondary)]">
                      <p className="font-semibold text-[var(--oh-text)]">Automatic undo is not available</p>
                      <p className="mt-1 leading-6">
                        {undoStatus.reason || "This switch can no longer be undone automatically."}
                      </p>
                    </div>
                  ) : (
                    <p role="status" className="mt-3 text-sm text-[var(--oh-muted)]">
                      Checking whether the last switch can still be undone…
                    </p>
                  )
                ) : (
                  <p className="mt-2 text-sm text-[var(--oh-muted)]">
                    Only a store administrator can change the store mode.
                  </p>
                )}

                {canStartPreview ? (
                  <div className="mt-4 border-t border-[var(--oh-border)] pt-4">
                    <h4 className="text-sm font-semibold">Try the AI-only mode</h4>
                    <p className="mt-1.5 max-w-3xl text-sm leading-6 text-[var(--oh-text-secondary)]">
                      Switch this outlet to an AI-only preview. Checkout and other ledger writes are disabled while
                      the preview is on, but your Orithos data stays intact and you can switch back to Orithos POS at
                      any time.
                    </p>
                    {isAdmin ? (
                      <>
                        <button
                          type="button"
                          disabled={previewBusy}
                          onClick={() => void switchAiOnlyPreview(true)}
                          className={`${SECONDARY_ACTION} mt-3`}
                        >
                          {previewBusy ? "Switching…" : "Switch to AI-only preview"}
                          {!previewBusy ? <Sparkles size={16} aria-hidden="true" /> : null}
                        </button>
                        {previewError ? (
                          <p role="alert" className="mt-2 text-sm text-rose-700">{previewError}</p>
                        ) : null}
                      </>
                    ) : null}
                  </div>
                ) : null}
              </div>
            </>
          )}
        </section>

        {workspaceError ? (
          <p role="alert" className="mt-4 rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-900">
            {workspaceError}
          </p>
        ) : null}

        <section
          aria-labelledby="switch-basics-title"
          className="mt-6 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-5"
        >
          <h2 id="switch-basics-title" className="text-base font-semibold">Good to know</h2>
          {aiOnlyPreview ? (
            <ul className="mt-3 space-y-2 text-sm leading-6 text-[var(--oh-text-secondary)]">
              <li className="flex gap-2">
                <Info size={17} className="mt-1 shrink-0 text-[var(--oh-primary)]" aria-hidden="true" />
                <span>An AI-only preview is read-only. Checkout, refunds, stock adjustments and price changes are disabled while it is on.</span>
              </li>
              <li className="flex gap-2">
                <CheckCircle2 size={17} className="mt-1 shrink-0 text-[var(--oh-primary)]" aria-hidden="true" />
                <span>
                  The preview applies to this outlet only. Your Orithos data and ledger are not changed, and switching
                  back to Orithos POS takes effect immediately.
                </span>
              </li>
              <li className="flex gap-2">
                <CheckCircle2 size={17} className="mt-1 shrink-0 text-[var(--oh-primary)]" aria-hidden="true" />
                <span>AI advice in the preview uses this outlet&apos;s Orithos data, not an external POS.</span>
              </li>
            </ul>
          ) : (
            <ul className="mt-3 space-y-2 text-sm leading-6 text-[var(--oh-text-secondary)]">
              <li className="flex gap-2">
                <Info size={17} className="mt-1 shrink-0 text-[var(--oh-primary)]" aria-hidden="true" />
                <span>A preview is read-only. Nothing changes until a store administrator confirms the switch.</span>
              </li>
              <li className="flex gap-2">
                <CheckCircle2 size={17} className="mt-1 shrink-0 text-[var(--oh-primary)]" aria-hidden="true" />
                <span>
                  Switching from an external POS applies to this outlet only. Other outlets keep their own store
                  mode, and the existing POS stops being the authority for this outlet.
                </span>
              </li>
              <li className="flex gap-2">
                <CheckCircle2 size={17} className="mt-1 shrink-0 text-[var(--oh-primary)]" aria-hidden="true" />
                <span>
                  After the first Orithos sale following a POS activation, automatic undo is no longer possible. Both
                  ledgers would need manual reconciliation before any further change.
                </span>
              </li>
            </ul>
          )}
        </section>
      </div>
    </main>
  );
}
