"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import { AlertCircle, LoaderCircle, RotateCcw, X } from "lucide-react";
import {
  api,
  ApiError,
  refundSale,
  type Page,
  type SaleForRefund,
  type SaleRefundResponse,
} from "@/lib/api";
import { getRetailSalePolicy } from "@/lib/retail-api";
import { useDialogFocus } from "@/hooks/useDialogFocus";
import { buildRegisterRefundPreview, fillRegisterRefundQuantities, type RefundQuantityMap } from "@/lib/register-refund";

type RefundPayload = { registerId: number; reason: string; lines: Array<{ saleItemId: number; quantity: number }> };
type RefundAttempt = { saleId: number; key: string; fingerprint: string; payload: RefundPayload };

const PENDING_REFUND_KEY = "orithos.native-refund.pending.v1";
const money = (amount: number) => new Intl.NumberFormat("en-AU", { style: "currency", currency: "AUD" }).format(amount);

type RegisterSellRefundDialogProps = {
  open: boolean;
  registerId: number | null;
  sessionOpen: boolean;
  canRefund: boolean;
  onClose: () => void;
};

/**
 * Sell-screen refund workspace. It reuses Orithos' native original-sale refund
 * API: quantities are limited to what is still refundable, a refund reason can
 * be required by store policy, and an unconfirmed response is retried with the
 * same idempotency key instead of creating another refund.
 */
export function RegisterSellRefundDialog({ open, registerId, sessionOpen, canRefund, onClose }: RegisterSellRefundDialogProps) {
  const [sales, setSales] = useState<SaleForRefund[]>([]);
  const [salesLoading, setSalesLoading] = useState(false);
  const [selectedSale, setSelectedSale] = useState<SaleForRefund | null>(null);
  const [quantities, setQuantities] = useState<RefundQuantityMap>({});
  const [reason, setReason] = useState("");
  const [reasonRequired, setReasonRequired] = useState<boolean | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<SaleRefundResponse | null>(null);
  const [busy, setBusy] = useState(false);
  const [recovery, setRecovery] = useState(false);
  const attempt = useRef<RefundAttempt | null>(null);

  useDialogFocus(open, () => {
    if (!busy) onClose();
  });

  useEffect(() => {
    try {
      const pending = JSON.parse(sessionStorage.getItem(PENDING_REFUND_KEY) ?? "null") as Partial<RefundAttempt> | null;
      if (!pending || typeof pending.saleId !== "number" || typeof pending.key !== "string"
        || typeof pending.fingerprint !== "string" || !pending.payload
        || typeof pending.payload.registerId !== "number" || typeof pending.payload.reason !== "string"
        || !Array.isArray(pending.payload.lines)) return;
      attempt.current = pending as RefundAttempt;
      setRecovery(true);
    } catch { /* An unavailable or invalid recovery marker must not block a new refund. */ }
  }, []);

  useEffect(() => {
    if (!open) return;
    let active = true;
    void getRetailSalePolicy()
      .then((policy) => { if (active) setReasonRequired(policy.refundsRequireReason); })
      .catch(() => { if (active) setReasonRequired(null); });
    return () => { active = false; };
  }, [open]);

  useEffect(() => {
    if (!open) return;
    setResult(null);
    setError(null);
    if (attempt.current) {
      void resumePendingRefund();
      return;
    }
    setSelectedSale(null);
    setQuantities({});
    setReason("");
    void loadCompletedSales();
    // The functions intentionally read the current recovery/sale refs when the
    // dialog opens; reopening must start a fresh request or resume the pending one.
  }, [open]);

  const preview = useMemo(() => buildRegisterRefundPreview(selectedSale, quantities), [selectedSale, quantities]);
  const hasRefundableLine = selectedSale?.items?.some((line) => line.refundableQuantity > 0 && line.quantity > 0) ?? false;
  const submitDisabled = busy || !selectedSale || (!recovery && (!preview || !sessionOpen || !registerId)) || !canRefund;

  async function loadCompletedSales() {
    setSalesLoading(true);
    setSales([]);
    try {
      const response = await api.get<Page<SaleForRefund>>("/api/sales", { status: "COMPLETED", page: 1, size: 30 });
      setSales(response.items ?? []);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not load completed sales.");
    } finally {
      setSalesLoading(false);
    }
  }

  async function selectRefundSale(id: number) {
    setError(null);
    setSelectedSale(null);
    setQuantities({});
    try {
      setSelectedSale(await api.get<SaleForRefund>(`/api/sales/${id}`));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not load the original sale.");
    }
  }

  async function resumePendingRefund() {
    const pending = attempt.current;
    if (!pending) return;
    setRecovery(true);
    setError(null);
    try {
      setSelectedSale(await api.get<SaleForRefund>(`/api/sales/${pending.saleId}`));
      setReason(pending.payload.reason);
      setQuantities(Object.fromEntries(pending.payload.lines.map((line) => [line.saleItemId, String(line.quantity)])));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not recover the pending refund.");
    }
  }

  async function submitRefund() {
    if (!selectedSale || busy || !canRefund) return;
    if (!recovery && (!registerId || !sessionOpen)) {
      setError("Open a register session before recording a refund.");
      return;
    }
    const pending = attempt.current;
    const lines = recovery && pending ? pending.payload.lines : preview?.lines ?? [];
    const refundReason = recovery && pending ? pending.payload.reason : reason.trim();
    if (!lines.length) {
      setError("Enter a refund quantity for at least one line.");
      return;
    }
    if (!recovery && reasonRequired === null && !refundReason) {
      setError("Refund policy is unavailable. Refresh the register before continuing.");
      return;
    }
    if (!refundReason && reasonRequired !== false) {
      setError("Enter a refund reason.");
      return;
    }
    const payload: RefundPayload = recovery && pending
      ? pending.payload
      : { registerId: registerId!, reason: refundReason, lines };
    const fingerprint = JSON.stringify([selectedSale.id, payload]);
    const retryingSameRequest = Boolean(recovery && pending && pending.fingerprint === fingerprint);
    if (recovery && !retryingSameRequest) {
      setError("Resolve the pending refund by retrying its original request before starting another refund.");
      return;
    }
    if (!retryingSameRequest && lines.some((line) => line.quantity > ((selectedSale.items ?? []).find((item) => item.id === line.saleItemId)?.refundableQuantity ?? 0))) {
      setError("A quantity exceeds the remaining refundable amount. Refresh the sale and review it.");
      return;
    }
    if (!pending || pending.fingerprint !== fingerprint) {
      attempt.current = { saleId: selectedSale.id, payload, fingerprint, key: crypto.randomUUID() };
    }
    const currentAttempt = attempt.current!;
    setBusy(true);
    setError(null);
    try {
      try { sessionStorage.setItem(PENDING_REFUND_KEY, JSON.stringify(currentAttempt)); }
      catch {
        attempt.current = null;
        setRecovery(false);
        setError("Browser storage is unavailable. The refund was not submitted; enable session storage and retry.");
        return;
      }
      const recorded = await refundSale(currentAttempt.saleId, currentAttempt.payload, currentAttempt.key);
      setResult(recorded);
      attempt.current = null;
      setRecovery(false);
      try { sessionStorage.removeItem(PENDING_REFUND_KEY); } catch { /* Keep the confirmed result visible. */ }
    } catch (cause) {
      if (cause instanceof ApiError && cause.status < 500) {
        attempt.current = null;
        setRecovery(false);
        try { sessionStorage.removeItem(PENDING_REFUND_KEY); } catch { /* Preserve the server error. */ }
      } else {
        setRecovery(true);
      }
      setError(cause instanceof Error ? cause.message : "Refund failed.");
    } finally {
      setBusy(false);
    }
  }

  if (!open) return null;

  return (
    <div className="fixed inset-0 z-[100] grid place-items-center overflow-y-auto bg-black/45 p-3" onMouseDown={(event) => { if (event.target === event.currentTarget && !busy) onClose(); }}>
      <section role="dialog" aria-modal="true" aria-labelledby="register-refund-title" aria-describedby="register-refund-description" className="my-auto flex max-h-[calc(100dvh-1.5rem)] w-full max-w-3xl flex-col overflow-hidden rounded-xl border border-[var(--oh-border)] bg-white shadow-2xl">
        <header className="flex items-start justify-between gap-4 border-b border-[var(--oh-border)] px-4 py-3 sm:px-5">
          <div className="flex min-w-0 items-start gap-3">
            <span className="grid h-11 w-11 shrink-0 place-items-center rounded-xl bg-amber-50 text-amber-800"><RotateCcw size={19} aria-hidden="true" /></span>
            <div className="min-w-0">
              <h2 id="register-refund-title" className="text-lg font-semibold text-[var(--oh-text)]">{result ? "Refund recorded" : "Refund sale"}</h2>
              <p id="register-refund-description" className="mt-0.5 text-sm leading-5 text-[var(--oh-muted)]">Find the original sale, choose all or part of each line, then record a cash refund. Stock returns to Orithos.</p>
            </div>
          </div>
          <button type="button" onClick={() => { if (!busy) onClose(); }} disabled={busy} title="Close refund" aria-label="Close refund" className="grid h-11 w-11 shrink-0 place-items-center rounded-lg text-[var(--oh-muted)] hover:bg-[var(--oh-surface)] disabled:opacity-50"><X size={18} /></button>
        </header>

        <div className="min-h-0 flex-1 space-y-4 overflow-y-auto px-4 py-4 sm:px-5">
          {error && <div role="alert" className="flex items-start gap-2 rounded-lg border border-red-200 bg-red-50 px-3 py-2.5 text-sm text-red-900"><AlertCircle size={17} className="mt-0.5 shrink-0" /><span>{error}</span></div>}

          {result ? (
            <div aria-live="polite" className="space-y-4">
              <div className="rounded-lg border border-emerald-200 bg-emerald-50 p-4 text-emerald-950">
                <p className="text-base font-semibold">Refund {result.invoiceId} saved</p>
                <dl className="mt-3 grid grid-cols-2 gap-x-4 gap-y-2 text-sm sm:grid-cols-3">
                  <div><dt className="text-emerald-800">Refund total</dt><dd className="mt-1 text-lg font-semibold tabular-nums">{money(result.amount)}</dd></div>
                  <div><dt className="text-emerald-800">GST reversed</dt><dd className="mt-1 font-semibold tabular-nums">{money(result.gst)}</dd></div>
                  <div><dt className="text-emerald-800">Cash paid</dt><dd className="mt-1 font-semibold tabular-nums">{money(result.cashPaid)}</dd></div>
                </dl>
                <p className="mt-3 text-xs text-emerald-900">Original sale #{result.originalSaleId} · Refund sale #{result.refundSaleId}</p>
              </div>
              <p className="text-sm text-[var(--oh-muted)]">The original sale and stock ledger are updated. The current cart was not changed.</p>
            </div>
          ) : <>
            {recovery && <div role="status" className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-amber-300 bg-amber-50 px-3 py-2.5 text-sm text-amber-950"><span>{selectedSale ? "A refund response is unconfirmed. Retry the exact same request to check its recorded result." : "Recovering the pending refund…"}</span><button type="button" onClick={() => void resumePendingRefund()} disabled={busy} className="min-h-10 rounded-md border border-amber-400 bg-white px-3 font-semibold disabled:opacity-50">Retry same refund</button></div>}

            <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]">Completed sale
              <select aria-label="Completed sale to refund" disabled={salesLoading || busy || recovery} value={selectedSale?.id ?? ""} onChange={(event) => { const id = Number(event.target.value); if (id) void selectRefundSale(id); else setSelectedSale(null); }} className="h-11 w-full rounded-lg border border-[var(--oh-border)] bg-white px-3 text-sm font-normal text-[var(--oh-text)] disabled:bg-[var(--oh-surface)] disabled:opacity-70">
                <option value="">{salesLoading ? "Loading completed sales…" : "Select a sale"}</option>
                {sales.map((sale) => <option key={sale.id} value={sale.id}>{sale.invoiceId || `Sale ${sale.id}`} · {money(sale.totalPrice)} · {new Date(sale.createdAt).toLocaleString("en-AU")}</option>)}
              </select>
            </label>
            {salesLoading && <p role="status" className="flex items-center gap-2 text-sm text-[var(--oh-muted)]"><LoaderCircle size={15} className="animate-spin" />Loading completed sales…</p>}
            {!salesLoading && !sales.length && !error && !recovery && <p className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-3 text-sm text-[var(--oh-muted)]">No completed sales are available to refund for this register.</p>}

            {selectedSale && <>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <p className="text-sm text-[var(--oh-text-secondary)]">Sale #{selectedSale.id}{selectedSale.invoiceId ? ` · ${selectedSale.invoiceId}` : ""} · {new Date(selectedSale.createdAt).toLocaleString("en-AU")}</p>
                {hasRefundableLine && <button type="button" onClick={() => setQuantities(fillRegisterRefundQuantities(selectedSale))} disabled={busy || recovery} className="min-h-10 rounded-md border border-[var(--oh-border)] bg-white px-3 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50">Refund all remaining</button>}
              </div>
              <div className="overflow-x-auto rounded-lg border border-[var(--oh-border)]">
                <table aria-label="Refundable sale lines" className="w-full min-w-[620px] text-left text-sm">
                  <thead className="bg-[var(--oh-surface)] text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]"><tr><th scope="col" className="px-3 py-2">Item</th><th scope="col" className="px-3 py-2 text-right">Sold</th><th scope="col" className="px-3 py-2 text-right">Refundable</th><th scope="col" className="px-3 py-2 text-right">Original line</th><th scope="col" className="px-3 py-2">Refund qty</th></tr></thead>
                  <tbody className="divide-y divide-[var(--oh-border)]">
                    {(selectedSale.items ?? []).map((line) => <tr key={line.id}>
                      <td className="px-3 py-2 text-[var(--oh-text)]">{line.note || `Product ${line.productId ?? ""}`}</td>
                      <td className="px-3 py-2 text-right tabular-nums text-[var(--oh-text-secondary)]">{line.quantity}</td>
                      <td className="px-3 py-2 text-right font-semibold tabular-nums text-[var(--oh-text)]">{line.refundableQuantity}</td>
                      <td className="px-3 py-2 text-right tabular-nums text-[var(--oh-text-secondary)]">{line.totalPrice == null ? "—" : money(Number(line.totalPrice))}</td>
                      <td className="px-3 py-2"><input aria-label={`Refund quantity for ${line.note || line.id}`} type="number" inputMode="decimal" min="0" max={line.refundableQuantity} step="0.0001" disabled={!line.refundableQuantity || busy || recovery} value={quantities[line.id] ?? ""} onChange={(event) => setQuantities((current) => ({ ...current, [line.id]: event.target.value }))} placeholder={line.refundableQuantity > 0 ? "0" : "None"} className="h-10 w-28 rounded-lg border border-[var(--oh-border)] bg-white px-2 text-right tabular-nums outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15 disabled:bg-[var(--oh-surface)] disabled:opacity-50" /></td>
                    </tr>)}
                  </tbody>
                </table>
              </div>
              {!hasRefundableLine && <p role="status" className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-2.5 text-sm text-[var(--oh-muted)]">This sale has no remaining refundable items.</p>}
              <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]">Reason{reasonRequired === false ? " (optional)" : ""}
                <input value={reason} maxLength={255} required={reasonRequired !== false} disabled={busy || recovery} onChange={(event) => setReason(event.target.value)} placeholder="Customer return" className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15 disabled:bg-[var(--oh-surface)]" />
              </label>
              {preview && <dl className="grid grid-cols-3 gap-3 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-2.5 text-sm"><div><dt className="text-[var(--oh-muted)]">Refund total</dt><dd className="mt-1 text-lg font-semibold tabular-nums text-[var(--oh-text)]">{money(preview.amount)}</dd></div><div><dt className="text-[var(--oh-muted)]">GST reversed</dt><dd className="mt-1 font-semibold tabular-nums text-[var(--oh-text)]">{money(preview.gst)}</dd></div><div><dt className="text-[var(--oh-muted)]">Cash to pay</dt><dd className="mt-1 font-semibold tabular-nums text-[var(--oh-text)]">{money(preview.cashPaid)}</dd></div></dl>}
              <p className="text-xs leading-5 text-[var(--oh-muted)]">Cash refunds are rounded to 5 cents. The server calculates and records the final refund, GST and stock movement; the preview is for confirmation.</p>
            </>}
          </>}
        </div>

        <footer className="flex flex-wrap justify-end gap-2 border-t border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3 sm:px-5">
          {result ? <button type="button" onClick={onClose} className="h-11 rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">Done</button> : <>
            <button type="button" onClick={() => { if (!busy) onClose(); }} disabled={busy} className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-4 text-sm font-semibold text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50">Cancel</button>
            <button type="button" onClick={() => void submitRefund()} disabled={submitDisabled} className="inline-flex h-11 items-center justify-center gap-2 rounded-lg bg-amber-700 px-4 text-sm font-semibold text-white hover:bg-amber-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-amber-800 disabled:cursor-not-allowed disabled:opacity-50">{busy ? <LoaderCircle size={15} className="animate-spin" /> : <RotateCcw size={15} />}{busy ? "Recording…" : recovery ? "Retry same refund" : "Record cash refund"}</button>
          </>}
        </footer>
      </section>
    </div>
  );
}
