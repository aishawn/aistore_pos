"use client";

import Link from "next/link";
import { ReceiptBatchEditor, receiptBatchPayload, type ReceiptBatchDraft } from "@/components/ReceiptBatchEditor";
import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { AlertTriangle, Eye, FileText, PackageCheck, Plus, RefreshCw } from "lucide-react";
import { formatAuDate } from "@/lib/au";
import { useApi, useApiList, useDebouncedValue } from "@/hooks/useApi";
import { api } from "@/lib/api";
import { Modal } from "@/components/admin/Modal";
import { AdminSearchInput } from "@/components/admin/AdminPageLayout";
import { CreatePurchaseOrderModal } from "@/components/admin/CreatePurchaseOrderModal";
import { OrderPdfPreviewModal } from "@/components/admin/OrderPdfPreviewModal";
import { ListPagination } from "@/components/admin/Pagination";
import {
  DEFAULT_ORDER_FILTERS,
  formatOrderListReference,
  orderFiltersToQuery,
  OrdersFilterPanel,
  purchaseOrderFiltersActive,
  type OrderFilters,
} from "@/components/admin/OrdersFilterPanel";
import { useAuth } from "@/lib/auth";
import { formatOrderPurchaseQuantity } from "@/lib/purchase-quantity";
import { canReceivePurchaseOrder } from "@/lib/purchase-order-events";

const PURCHASE_ORDER_FILTERS_KEY = "orithos.purchases.filters.v1";

function readStoredPurchaseFilters(): {
  draft: OrderFilters;
  applied: OrderFilters;
  page: number;
} | null {
  if (typeof window === "undefined") return null;
  try {
    const parsed = JSON.parse(window.sessionStorage.getItem(PURCHASE_ORDER_FILTERS_KEY) ?? "null") as {
      draft?: Partial<OrderFilters>;
      applied?: Partial<OrderFilters>;
      page?: number;
    } | null;
    if (!parsed) return null;
    const page = Number(parsed.page);
    return {
      draft: { ...DEFAULT_ORDER_FILTERS, ...(parsed.draft ?? {}) },
      applied: { ...DEFAULT_ORDER_FILTERS, ...(parsed.applied ?? {}) },
      page: Number.isInteger(page) && page > 0 ? page : 1,
    };
  } catch {
    return null;
  }
}

type Order = {
  id: number | string;
  status?: string;
  invoiceNumber?: string;
  reference?: string;
  fromName?: string;
  toName?: string;
  orderDate?: string;
  dueDate?: string;
  totalCost?: number | null;
  linesTotalCost?: number | null;
  lineCount?: number;
  outstandingLineCount?: number;
  enteredAs?: string | null;
};

type ReceiptOrder = Order & {
  products?: Array<{
    id: number | string;
    productId: number | string;
    productName?: string;
    caseQuantity?: number;
    orderedQuantity?: number;
    receivedQuantity?: number;
  }>;
};

function statusClass(status?: string) {
  if (status === "RECEIVED") return "border-emerald-200 bg-emerald-50 text-emerald-800";
  if (status === "SENT" || status === "OPEN") return "border-orange-200 bg-orange-50 text-orange-900";
  if (status === "PARTIALLY_RECEIVED") return "border-sky-200 bg-sky-50 text-sky-800";
  if (status === "CANCELLED") return "border-slate-200 bg-slate-100 text-slate-600";
  return "border-sky-200 bg-sky-50 text-sky-800";
}

function headerMismatch(order: Order) {
  if ((order.enteredAs || "").toUpperCase() !== "SHOPFRONT") return false;
  if (order.totalCost == null || order.linesTotalCost == null) return false;
  return Math.abs(Number(order.totalCost) - Number(order.linesTotalCost)) > 0.05;
}

export function OrithosPurchaseOrdersPage({ embedded = false }: { embedded?: boolean }) {
  const router = useRouter();
  const { hasPermission } = useAuth();
  const canReceive = hasPermission("stock.purchases") && hasPermission("stock.receive");
  const [draftFilters, setDraftFilters] = useState<OrderFilters>(() => ({ ...DEFAULT_ORDER_FILTERS }));
  const [appliedFilters, setAppliedFilters] = useState<OrderFilters>(() => ({ ...DEFAULT_ORDER_FILTERS }));
  const [page, setPage] = useState(1);
  const persistFiltersRef = useRef(false);

  // Returning from an order detail used to reset the list to its defaults.
  // Keep the applied filters and page in sessionStorage for this browser tab.
  useEffect(() => {
    const stored = readStoredPurchaseFilters();
    if (!stored) return;
    // eslint-disable-next-line react-hooks/set-state-in-effect -- browser-only restore after mount
    setDraftFilters(stored.draft);
    setAppliedFilters(stored.applied);
    setPage(stored.page);
  }, []);
  useEffect(() => {
    // The first persistence pass runs before restored values have rendered.
    if (!persistFiltersRef.current) {
      persistFiltersRef.current = true;
      return;
    }
    try {
      window.sessionStorage.setItem(PURCHASE_ORDER_FILTERS_KEY, JSON.stringify({
        draft: draftFilters,
        applied: appliedFilters,
        page,
      }));
    } catch {
      // Filter persistence is a convenience; the list still works without storage.
    }
  }, [draftFilters, appliedFilters, page]);
  // The search box is the only filter that applies without pressing Filter. Typing keeps
  // updating the draft so the input never lags; the trimmed value reaches the applied
  // filters after a short pause, so one keystroke burst issues one request.
  const debouncedKeyword = useDebouncedValue(draftFilters.keyword.trim(), 300);
  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- debounced search commits into applied filters; the input keeps its own draft value
    setAppliedFilters((current) =>
      current.keyword === debouncedKeyword ? current : { ...current, keyword: debouncedKeyword },
    );
  }, [debouncedKeyword]);
  const [createOpen, setCreateOpen] = useState(false);
  const [receivingOrderId, setReceivingOrderId] = useState<string | number | null>(null);
  const [pdfOrderId, setPdfOrderId] = useState<string | number | null>(null);
  const [pdfTitle, setPdfTitle] = useState("");
  const [quantities, setQuantities] = useState<Record<string, string>>({});
  const [batchesByLine, setBatchesByLine] = useState<Record<string, ReceiptBatchDraft[]>>({});
  const [receiveBusy, setReceiveBusy] = useState(false);
  const [receiveError, setReceiveError] = useState<string | null>(null);
  const receiptKey = useRef<string | null>(null);
  const receivingOrder = useApi<ReceiptOrder>(receivingOrderId == null ? null : `/api/orders/${receivingOrderId}`);
  // Match Shopfront: every line on a receivable order is shown, even when the
  // imported source quantities already show ordered == received.
  const receivingLines = receivingOrder.data?.products ?? [];
  const result = useApiList<Order>("/api/orders", {
    page,
    size: 40,
    type: "ORDER",
    ...orderFiltersToQuery(appliedFilters),
  });
  const filtered = purchaseOrderFiltersActive(appliedFilters);
  const keywordOutstandingOnly =
    appliedFilters.keyword.trim() !== "" && appliedFilters.status === "OUTSTANDING";

  function applyFilters() {
    setAppliedFilters({ ...draftFilters });
    setPage(1);
  }

  function applyStatusFilter(status: string) {
    // Status is a single-choice control, so apply it immediately without
    // also submitting other draft fields the operator has not confirmed yet.
    setAppliedFilters((current) => ({ ...current, status }));
    setPage(1);
  }

  function showAllStatuses() {
    const next = { ...appliedFilters, status: "" };
    setDraftFilters((current) => ({ ...current, status: "" }));
    setAppliedFilters(next);
    setPage(1);
  }

  function clearAppliedFilters(next: OrderFilters) {
    setDraftFilters(next);
    setAppliedFilters(next);
    setPage(1);
  }

  async function receiveOrder() {
    let lines;
    try {
      lines = (receivingOrder.data?.products ?? []).map((line) => {
        const quantity = Number(quantities[line.id] ?? 0);
        return { orderProductId: Number(line.id), quantity, batches: receiptBatchPayload(batchesByLine[line.id] ?? [], quantity) };
      }).filter((line) => Number.isFinite(line.quantity) && line.quantity > 0);
    } catch (cause) {
      setReceiveError(cause instanceof Error ? cause.message : "Invalid batch quantities.");
      return;
    }
    if (!lines.length) {
      setReceiveError("Enter a quantity for at least one line.");
      return;
    }
    receiptKey.current ??= crypto.randomUUID();
    setReceiveBusy(true);
    setReceiveError(null);
    try {
      await api.post(`/api/orders/${receivingOrderId}/receipts`, { lines }, { headers: { "Idempotency-Key": receiptKey.current } });
      receiptKey.current = null;
      setReceivingOrderId(null);
      setQuantities({});
      setBatchesByLine({});
      result.reload();
    } catch (cause) {
      setReceiveError(cause instanceof Error ? cause.message : "Receipt failed.");
    } finally {
      setReceiveBusy(false);
    }
  }
  const body = (
    <div className="flex min-h-0 flex-1 flex-col gap-4 overflow-y-auto p-4 md:p-6">
      <section
        aria-label="Purchase order filters"
        className="shrink-0 rounded-xl border border-[var(--oh-border)] bg-white p-4 shadow-[var(--oh-shadow-card)] md:p-5"
      >
        <div className="mb-4 max-w-xl">
          <AdminSearchInput
            label="Search purchase orders"
            value={draftFilters.keyword}
            onChange={(value) => {
              setDraftFilters((current) => ({ ...current, keyword: value }));
              setPage(1);
            }}
            placeholder="Invoice, supplier, product, reference or notes"
          />
          <p className="mt-1 text-xs text-[var(--oh-muted)]">
            {keywordOutstandingOnly
              ? "Searching outstanding orders only — received and cancelled orders are hidden."
              : "Searches all matching purchase orders, not just this page. Results follow the status and filters below."}
            {keywordOutstandingOnly && result.items.length > 0 && (
              <>
                {" "}
                <button
                  type="button"
                  onClick={showAllStatuses}
                  className="font-semibold text-[var(--oh-primary)] underline-offset-2 hover:underline"
                >
                  Include all statuses
                </button>
              </>
            )}
          </p>
        </div>
        <OrdersFilterPanel
          filters={draftFilters}
          onChange={setDraftFilters}
          onFilter={applyFilters}
          hideType
          filtering={result.loading}
          appliedFilters={appliedFilters}
          onAppliedClear={clearAppliedFilters}
          onStatusChange={applyStatusFilter}
        />
      </section>
      {result.error && (
        <div role="alert" className="flex shrink-0 items-center justify-between rounded-lg border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-800">
          <span>{result.error}</span>
          <button type="button" onClick={result.reload} className="font-semibold">
            Retry
          </button>
        </div>
      )}
      {!result.loading && !result.error && result.items.length === 0 && (
        <div className="grid min-h-64 shrink-0 place-items-center rounded-xl border border-dashed border-[var(--oh-border-strong)] bg-white p-8 text-center">
          <div>
            <FileText className="mx-auto text-[var(--oh-primary)]" size={28} />
            <h2 className="mt-3 text-sm font-semibold">
              {filtered ? "No matching purchase orders" : "No Orithos purchase orders"}
            </h2>
            <p className="mt-1 text-sm text-[var(--oh-muted)]">
              {filtered
                ? appliedFilters.keyword.trim()
                  ? "No purchase orders match your search with the current filters. Try fewer or different words, All statuses, or clear the search."
                  : "Try All statuses or clear the search — Outstanding only shows open, sent, and partially received orders."
                : "Create a purchase order to begin receiving stock."}
            </p>
            <div className="mt-4 flex flex-wrap items-center justify-center gap-3">
              {appliedFilters.status === "OUTSTANDING" && (
                <button
                  type="button"
                  onClick={showAllStatuses}
                  className="text-sm font-semibold text-[var(--oh-primary)] hover:underline"
                >
                  Show all statuses
                </button>
              )}
              {filtered && (
                <button
                  type="button"
                  onClick={() => clearAppliedFilters({ ...DEFAULT_ORDER_FILTERS })}
                  className="text-sm font-semibold text-[var(--oh-primary)] hover:underline"
                >
                  Clear all filters
                </button>
              )}
            </div>
          </div>
        </div>
      )}
      {result.items.length > 0 && (
        <section className="shrink-0 overflow-hidden rounded-xl border border-[var(--oh-border)] bg-white shadow-[var(--oh-shadow-card)]">
          <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[var(--oh-border)] px-4 py-3">
            <p className="text-sm text-[var(--oh-muted)]">
              <span className="font-semibold tabular-nums text-[var(--oh-text)]">{result.total}</span>{" "}
              {result.total === 1 ? "purchase order" : "purchase orders"}
            </p>
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                onClick={result.reload}
                disabled={result.loading}
                className="inline-flex h-11 shrink-0 items-center gap-2 whitespace-nowrap rounded-lg border border-[var(--oh-border)] bg-white px-4 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] disabled:opacity-60"
              >
                <RefreshCw size={16} className={result.loading ? "animate-spin" : ""} aria-hidden />
                Refresh
              </button>
              <button
                type="button"
                onClick={() => setCreateOpen(true)}
                className="inline-flex h-11 shrink-0 items-center justify-center gap-2 whitespace-nowrap rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white transition-colors hover:bg-[var(--oh-primary-hover)]"
              >
                <Plus size={16} aria-hidden />
                New purchase order
              </button>
            </div>
          </div>
          <div className="overflow-x-auto">
          <table className="w-full min-w-[960px] text-left text-sm">
            <thead className="sticky top-0 z-10 bg-[var(--oh-surface)] text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)] shadow-[inset_0_-1px_0_var(--oh-border)]">
              <tr>
                <th className="px-4 py-3">From</th>
                <th className="px-4 py-3">To</th>
                <th className="px-4 py-3">Date</th>
                <th className="px-4 py-3">Invoice Number</th>
                <th className="px-4 py-3 text-right">Total</th>
                <th className="px-4 py-3">Status</th>
                <th className="px-4 py-3 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[var(--oh-border)]">
              {result.items.map((order) => {
                const mismatch = headerMismatch(order);
                const lineCount = order.lineCount ?? 0;
                const reference = formatOrderListReference(order.reference);
                const mismatchTitle = mismatch
                  ? `Order header total differs from the line items total ($${Number(order.linesTotalCost).toFixed(2)}) by $${Math.abs(Number(order.totalCost) - Number(order.linesTotalCost)).toFixed(2)}. Source totals may include freight, fees, or rounding.`
                  : undefined;
                return (
                  <tr key={order.id} className="hover:bg-[var(--oh-surface)]">
                    <td className="px-4 py-3">
                      <p className="font-semibold text-[var(--oh-text)]">{order.fromName || "—"}</p>
                      <p className="mt-0.5 text-[10px] font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Supplier</p>
                    </td>
                    <td className="px-4 py-3">
                      <p className="font-semibold text-[var(--oh-text)]">{order.toName || "—"}</p>
                      <p className="mt-0.5 text-[10px] font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Outlet</p>
                    </td>
                    <td className="px-4 py-3 tabular-nums">
                      <p className="font-medium text-[var(--oh-text)]">{order.orderDate ? formatAuDate(order.orderDate) : "—"}</p>
                      {order.dueDate && (
                        <p className="mt-1 text-xs text-[var(--oh-muted)]">
                          Due <span className="tabular-nums text-[var(--oh-text-secondary)]">{formatAuDate(order.dueDate)}</span>
                        </p>
                      )}
                    </td>
                    <td className="px-4 py-3">
                      <div className="flex min-w-0 items-center gap-1.5">
                        <Link
                          href={`/orders/${order.id}/view`}
                          className="font-semibold tabular-nums text-[var(--oh-primary)] hover:underline"
                        >
                          {order.invoiceNumber || `Order ${order.id}`}
                        </Link>
                        {mismatch && (
                          <span title={mismatchTitle} className="inline-flex shrink-0">
                            <AlertTriangle size={15} className="text-amber-700" aria-label={mismatchTitle} />
                          </span>
                        )}
                      </div>
                      {reference && (
                        <p className="mt-0.5 max-w-[14rem] truncate text-xs text-[var(--oh-muted)]" title={reference.full}>
                          {reference.short}
                        </p>
                      )}
                    </td>
                    <td className="px-4 py-3 text-right tabular-nums">
                      <p className="font-semibold text-[var(--oh-text)]">
                        {order.totalCost == null ? "—" : `$${Number(order.totalCost).toFixed(2)}`}
                      </p>
                      <p className="mt-0.5 text-[10px] font-semibold uppercase tracking-wide text-[var(--oh-muted)]">
                        {lineCount} {lineCount === 1 ? "line" : "lines"}
                      </p>
                    </td>
                    <td className="px-4 py-3">
                      <span className={`inline-flex rounded-full border px-2.5 py-1 text-xs font-semibold ${statusClass(order.status)}`}>
                        {order.status || "—"}
                      </span>
                    </td>
                    <td className="px-4 py-3">
                      <div className="flex items-center justify-end gap-3 whitespace-nowrap">
                        <Link href={`/orders/${order.id}/view`} className="inline-flex min-h-9 items-center gap-1.5 font-semibold text-[var(--oh-primary)] hover:underline">
                          <Eye size={15} aria-hidden />
                          View
                        </Link>
                        <button
                          type="button"
                          onClick={() => {
                            setPdfOrderId(order.id);
                            setPdfTitle(`Order ${order.invoiceNumber || order.id} · PDF preview`);
                          }}
                          className="inline-flex min-h-9 items-center gap-1.5 font-semibold text-[var(--oh-primary)] hover:underline"
                        >
                          <FileText size={15} aria-hidden />
                          PDF
                        </button>
                        {canReceive && canReceivePurchaseOrder(order.status) && (
                          <button
                            type="button"
                            onClick={() => {
                              receiptKey.current = null;
                              setReceivingOrderId(order.id);
                              setReceiveError(null);
                              setQuantities({});
                              setBatchesByLine({});
                            }}
                            className="inline-flex min-h-9 items-center gap-1.5 font-semibold text-emerald-700 hover:underline"
                          >
                            <PackageCheck size={15} aria-hidden />
                            Receive
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
          </div>
        </section>
      )}
      <ListPagination
        page={page}
        size={40}
        total={result.total}
        onPage={setPage}
        itemLabel="orders"
        disabled={result.loading}
        ariaLabel="Purchase orders pagination"
        className="shrink-0"
      />
      {createOpen && <CreatePurchaseOrderModal onClose={() => setCreateOpen(false)} onCreated={(order) => router.push(`/orders/${order.id}/view`)} />}
      {pdfOrderId != null && (
        <OrderPdfPreviewModal
          key={String(pdfOrderId)}
          orderId={pdfOrderId}
          title={pdfTitle}
          onClose={() => setPdfOrderId(null)}
        />
      )}
      {receivingOrderId != null && (
        <Modal
          title={`Receive ${receivingOrder.data?.invoiceNumber || "purchase order"}`}
          onClose={receiveBusy ? () => undefined : () => setReceivingOrderId(null)}
          footer={<><button type="button" disabled={receiveBusy} onClick={() => setReceivingOrderId(null)} className="min-h-11 rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold disabled:opacity-50">Cancel</button><button type="button" disabled={receiveBusy || receivingOrder.loading || receivingLines.length === 0} onClick={() => void receiveOrder()} className="inline-flex min-h-11 items-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white disabled:opacity-50"><PackageCheck size={16} />{receiveBusy ? "Recording…" : "Record receipt"}</button></>}
        >
          {receivingOrder.loading && <p role="status" className="text-sm text-[var(--oh-muted)]">Loading order lines…</p>}
          {receivingOrder.error && <p role="alert" className="text-sm text-rose-700">{receivingOrder.error}</p>}
          {receivingOrder.data && <div className="space-y-3">
            <p className="text-xs text-[var(--oh-muted)]">Enter the quantity received in cases. Receiving more than the ordered quantity records the extra stock.</p>
            {receivingLines.map((line) => {
              const ordered = Number(line.orderedQuantity ?? 0);
              const received = Number(line.receivedQuantity ?? 0);
              const quantityIsCases = (receivingOrder.data?.enteredAs || "").toUpperCase() !== "SHOPFRONT";
              const batches = batchesByLine[line.id] ?? [];
              return <div key={line.id} className="space-y-2 border-b border-[var(--oh-border)] pb-3">
                <label className="grid grid-cols-[minmax(0,1fr)_120px] items-center gap-3 text-sm">
                <span className="min-w-0"><span className="block truncate font-medium">{line.productName || `Product ${line.productId}`}</span><span className="text-xs text-[var(--oh-muted)]">Ordered {formatOrderPurchaseQuantity(ordered, line.caseQuantity, quantityIsCases)} · Received {formatOrderPurchaseQuantity(received, line.caseQuantity, quantityIsCases)}</span></span>
                <input type="number" min="0" step="0.0001" inputMode="decimal" aria-label={`Receive items for ${line.productName || line.productId}`} value={quantities[line.id] ?? ""} onChange={(event) => { receiptKey.current = null; setQuantities((current) => ({ ...current, [line.id]: event.target.value })); }} className="h-11 w-full rounded-md border border-[var(--oh-border)] px-3 text-right tabular-nums" />
                </label>
                <ReceiptBatchEditor batches={batches} disabled={receiveBusy} onChange={(next) => {
                  receiptKey.current = null;
                  setBatchesByLine((current) => ({ ...current, [line.id]: next }));
                }} />
              </div>;
            })}
          </div>}
          {receivingOrder.data && receivingLines.length === 0 && (
            <p role="status" className="rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-4 text-sm text-[var(--oh-muted)]">
              This order has no line items to receive.
            </p>
          )}
          {receiveError && <p role="alert" className="mt-4 rounded-md border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-800">{receiveError}</p>}
        </Modal>
      )}
    </div>
  );
  if (embedded) return body;
  return (
    <main className="flex h-full min-h-0 flex-col bg-[var(--oh-surface)]">
      <header className="shrink-0 border-b border-[var(--oh-border)] bg-white px-4 py-4 md:px-6">
        <p className="text-xs font-semibold uppercase tracking-[.12em] text-[var(--oh-muted)]">Stock management · Orithos</p>
        <h1 className="oh-type-title mt-1">Purchases</h1>
        <p className="mt-1 text-sm text-[var(--oh-muted)]">Create orders, receive stock, and track suppliers — not spend reporting.</p>
      </header>
      {body}
    </main>
  );
}
