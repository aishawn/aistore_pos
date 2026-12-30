"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { ReceiptBatchEditor, receiptBatchPayload, receiptDateTypeLabel, type ReceiptBatchDraft, type ReceiptDateType } from "@/components/ReceiptBatchEditor";
import { useRouter } from "next/navigation";
import { FileText, PackageCheck, X } from "lucide-react";
import { useApi } from "@/hooks/useApi";
import { api } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { AsyncState } from "@/components/admin/AsyncState";
import { AdminSearchInput } from "@/components/admin/AdminPageLayout";
import { OrderPdfPreviewModal } from "@/components/admin/OrderPdfPreviewModal";
import { ArrowLeftIcon, EditIcon } from "@/components/icons";
import { formatAuDate } from "@/lib/au";
import {
  formatOrderPurchaseQuantity,
  formatPurchaseQuantity,
  purchaseQuantityParts,
  type PurchaseQuantityParts,
} from "@/lib/purchase-quantity";
import { canReceivePurchaseOrder, canRecordPurchaseOrderSent, formatPurchaseOrderSentAt } from "@/lib/purchase-order-events";
import { filterOrderLines, hasOrderLineSearch, orderLineLabel as orderProductLabel } from "@/lib/order-line-search";

interface OrderProduct {
  id: string;
  productId: string | number;
  productName?: string | null;
  supplierCode?: string;
  caseQuantity?: number;
  orderedQuantity?: number;
  receivedQuantity?: number;
  baseCost?: number;
  orderedCost?: number;
  costTaxRate?: number | null;
  baseCostExTax?: number | null;
  orderedTotalExTax?: number | null;
  orderedTotalIncTax?: number | null;
  totalExTax?: number | null;
  totalIncTax?: number | null;
}

interface OrderDetail {
  id: string;
  type: string;
  status: string;
  enteredAs?: string | null;
  sentAt?: string | null;
  fromId?: string | number;
  toId?: string | number;
  fromName?: string;
  toName?: string;
  orderDate?: string;
  dueDate?: string;
  invoiceNumber?: string;
  reference?: string;
  notes?: string;
  internalNotes?: string;
  expectedTotal?: number;
  totalCost?: number;
  lineCount?: number;
  products?: OrderProduct[];
  receivedBatches?: {
    receiptId: number;
    orderProductId: number;
    batchCode: string;
    expiryDate: string;
    dateType?: ReceiptDateType | null;
    inventoryQuantity: number;
  }[];
}

const STATUS_STYLES: Record<string, string> = {
  OPEN: "border border-blue-200 bg-blue-50 text-blue-700",
  SENT: "border border-indigo-200 bg-indigo-50 text-indigo-700",
  RECEIVED: "border border-emerald-200 bg-emerald-50 text-emerald-700",
  CANCELLED: "border border-[var(--oh-border)] bg-[var(--oh-surface-muted)] text-[var(--oh-muted)]",
  OUTSTANDING: "border border-[var(--oh-tile-orange-border)] bg-[var(--oh-tile-orange-bg)] text-[var(--oh-tile-orange-text)]",
};

function money(x?: number | null) {
  if (x === null || x === undefined) return "—";
  return `$${Number(x).toFixed(2)}`;
}

function display(value?: string | number | null) {
  if (value === null || value === undefined) return "—";
  const str = String(value).trim();
  return str ? str : "—";
}

function QuantityCell({ parts }: { parts: PurchaseQuantityParts | null }) {
  if (!parts) return <>—</>;
  return (
    <span className="inline-flex min-w-9 flex-col items-center leading-[1.15]">
      <span className="tabular-nums text-[var(--oh-text)]">{parts.primary}</span>
      <span className="text-[10px] font-semibold uppercase tracking-[0.04em] text-[var(--oh-muted)]">{parts.primaryUnit}</span>
      {parts.secondary !== null && (
        <>
          <span className="mt-1.5 tabular-nums text-[var(--oh-text)]">{parts.secondary}</span>
          <span className="text-[10px] font-semibold uppercase tracking-[0.04em] text-[var(--oh-muted)]">{parts.secondaryUnit}</span>
        </>
      )}
    </span>
  );
}

const HEAD_CELL = "border-r border-[var(--oh-border)] px-3 py-3 align-middle text-xs font-semibold leading-4 last:border-r-0";
const BODY_CELL = "border-r border-[var(--oh-border)] px-3 py-2.5 text-center align-middle last:border-r-0";

function DetailField({ label, value }: { label: string; value: React.ReactNode }) {
  return (
    <div className="min-w-0">
      <p className="text-xs font-semibold uppercase tracking-[0.08em] text-[var(--oh-muted)]">{label}</p>
      <p className="mt-1.5 break-words text-sm font-medium leading-5 text-[var(--oh-text)]">{value}</p>
    </div>
  );
}

function PurchaseReceiptPanel({ order, onReceived }: { order: OrderDetail; onReceived: (status: string) => void }) {
  const [quantities, setQuantities] = useState<Record<string, string>>({});
  const [batchesByLine, setBatchesByLine] = useState<Record<string, ReceiptBatchDraft[]>>({});
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const idempotencyKey = useRef<string | null>(null);
  const quantityIsCases = (order.enteredAs ?? "").toUpperCase() !== "SHOPFRONT";
  // Match Shopfront: show every line on a receivable order, not only the ones
  // with an outstanding balance. Source-imported lines may already show the
  // supplier's received quantities and still need to be received into stock.
  const lines = order.products ?? [];
  if (order.type !== "ORDER" || !canReceivePurchaseOrder(order.status) || !lines.length) return null;

  async function receive() {
    let requestedLines: { orderProductId: number; quantity: number; batches: ReturnType<typeof receiptBatchPayload> }[];
    try {
      requestedLines = lines.map((line) => {
        const quantity = Number(quantities[line.id] ?? 0);
        return { orderProductId: Number(line.id), quantity, batches: receiptBatchPayload(batchesByLine[line.id] ?? [], quantity) };
      }).filter((line) => Number.isFinite(line.quantity) && line.quantity > 0);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Invalid batch quantities.");
      return;
    }
    if (!requestedLines.length) {
      setError("Enter a quantity for at least one line.");
      return;
    }
    idempotencyKey.current ??= crypto.randomUUID();
    setBusy(true);
    setError(null);
    try {
      const result = await api.post<{ status: string }>(`/api/orders/${order.id}/receipts`, { lines: requestedLines }, {
        headers: { "Idempotency-Key": idempotencyKey.current },
      });
      idempotencyKey.current = null;
      setQuantities({});
      setBatchesByLine({});
      onReceived(result.status);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Receipt failed.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <section id="receive-stock" aria-labelledby="receive-stock-heading" className="scroll-mt-4 overflow-hidden rounded-lg border border-[var(--oh-border)] bg-white">
      <div className="flex items-center gap-2 border-b border-[var(--oh-border)] px-4 py-3">
        <PackageCheck size={17} className="text-[var(--oh-primary)]" />
        <h2 id="receive-stock-heading" tabIndex={-1} className="text-sm font-semibold focus:outline-none">Receive stock</h2>
      </div>
      <div className="space-y-3 p-4">
        <p className="text-xs leading-5 text-[var(--oh-muted)]">Enter received quantities in cases. Receiving more than the ordered quantity records the extra stock.</p>
        <div className="grid grid-cols-[1fr_120px] gap-3 text-xs font-semibold text-[var(--oh-muted)]"><span>Product · ordered / received</span><span className="text-right">Receive (cases)</span></div>
        {lines.map((line) => {
          const ordered = Number(line.orderedQuantity ?? 0);
          const received = Number(line.receivedQuantity ?? 0);
          const productLabel = orderProductLabel(line);
          return <div key={line.id} className="space-y-2">
            <label className="grid grid-cols-[1fr_120px] items-center gap-3 text-sm">
            <span className="min-w-0" title={productLabel}>
              <span className="block truncate font-medium">{productLabel}</span>
              <span className="block text-xs text-[var(--oh-muted)]">Ordered {formatOrderPurchaseQuantity(ordered, line.caseQuantity, quantityIsCases)} · Received {formatOrderPurchaseQuantity(received, line.caseQuantity, quantityIsCases)}</span>
            </span>
            <input type="number" min="0" step="0.0001" inputMode="decimal" aria-label={`Receive quantity for ${productLabel}`} value={quantities[line.id] ?? ""} onChange={(event) => {
              idempotencyKey.current = null;
              setQuantities((current) => ({ ...current, [line.id]: event.target.value }));
            }} className="h-10 w-full rounded-md border border-[var(--oh-border)] px-2 text-right tabular-nums" />
            </label>
            <ReceiptBatchEditor batches={batchesByLine[line.id] ?? []} disabled={busy} onChange={(next) => {
              idempotencyKey.current = null;
              setBatchesByLine((current) => ({ ...current, [line.id]: next }));
            }} />
          </div>;
        })}
        {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}
        <button type="button" onClick={() => void receive()} disabled={busy} className="inline-flex min-h-10 items-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white disabled:opacity-60">
          <PackageCheck size={16} /> {busy ? "Recording…" : "Record receipt"}
        </button>
      </div>
    </section>
  );
}

function OrderLineItemsSection({ products, quantityIsCases }: { products: OrderProduct[]; quantityIsCases: boolean }) {
  const [query, setQuery] = useState("");
  const searching = hasOrderLineSearch(query);
  const visibleProducts = filterOrderLines(products, query);
  const trimmedQuery = query.trim();
  const itemWord = products.length === 1 ? "item" : "items";

  return (
    <section aria-labelledby="line-items-heading" className="overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]">
      <div className="flex flex-col gap-3 border-b border-[var(--oh-border)] px-4 py-3.5 sm:px-5 lg:flex-row lg:items-center lg:justify-between">
        <div className="min-w-0">
          <h2 id="line-items-heading" className="text-sm font-semibold text-[var(--oh-text)]">Line items</h2>
          <p className="mt-0.5 text-xs text-[var(--oh-muted)]">Products included in this order</p>
        </div>
        <div className="flex flex-col gap-2 sm:flex-row sm:items-end">
          {products.length > 0 && (
            <div className="w-full min-w-0 sm:w-72">
              <AdminSearchInput
                label="Search line items"
                value={query}
                onChange={setQuery}
                placeholder="Product, supplier code or ID"
              />
            </div>
          )}
          <span
            role="status"
            className="inline-flex min-h-7 shrink-0 items-center self-start rounded-full bg-[var(--oh-surface)] px-2.5 py-1 text-xs font-semibold tabular-nums text-[var(--oh-text-secondary)] sm:self-end"
          >
            {searching ? `${visibleProducts.length} of ${products.length} ${itemWord}` : `${products.length} ${itemWord}`}
          </span>
        </div>
      </div>
      {products.length === 0 ? (
        <div className="px-4 py-10 text-center sm:py-12">
          <p className="text-sm font-medium text-[var(--oh-text-secondary)]">No line items on this order</p>
          <p className="mt-1 text-xs text-[var(--oh-muted)]">Product details will appear here when they are added.</p>
        </div>
      ) : visibleProducts.length === 0 ? (
        <div className="px-4 py-10 text-center sm:py-12">
          <p className="break-words text-sm font-medium text-[var(--oh-text-secondary)]">No matching line items</p>
          <p className="mx-auto mt-1 max-w-xl break-words text-xs leading-5 text-[var(--oh-muted)]">
            No line items match &ldquo;{trimmedQuery}&rdquo;. Try a different product name, supplier code or product ID.
          </p>
          <button
            type="button"
            onClick={() => setQuery("")}
            className="mt-3 inline-flex min-h-11 items-center justify-center rounded-lg border border-[var(--oh-primary)] px-4 text-sm font-semibold text-[var(--oh-primary)] transition-colors hover:bg-[var(--oh-primary)]/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            Clear search
          </button>
        </div>
      ) : (
        <>
          <div className="overflow-x-auto">
            <table aria-label="Order line items" className="w-full min-w-[1180px] table-fixed border-collapse text-sm">
              <colgroup>
                <col className="w-[23%]" />
                <col className="w-[8%]" />
                <col className="w-[7%]" />
                <col className="w-[7%]" />
                <col className="w-[9%]" />
                <col className="w-[9.5%]" />
                <col className="w-[9.5%]" />
                <col className="w-[9.5%]" />
                <col className="w-[8.5%]" />
                <col className="w-[9%]" />
              </colgroup>
              <thead className="bg-[var(--oh-surface)] text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)] shadow-[inset_0_-1px_0_var(--oh-border)]">
                <tr>
                  <th scope="col" className="border-r border-[var(--oh-border)] px-4 py-3 text-left align-middle text-xs font-semibold leading-4 sm:px-5">Product</th>
                  <th scope="col" className={HEAD_CELL}>Supplier <span className="block">Code</span></th>
                  <th scope="col" className={HEAD_CELL}>Case <span className="block">Quantity</span></th>
                  <th scope="col" className={HEAD_CELL}>Base <span className="block">Cost</span></th>
                  <th scope="col" className={HEAD_CELL}>Ordered</th>
                  <th scope="col" className={HEAD_CELL}>Ordered Total <span className="block">(ex)</span></th>
                  <th scope="col" className={HEAD_CELL}>Ordered Total <span className="block">(inc)</span></th>
                  <th scope="col" className={HEAD_CELL}>Received</th>
                  <th scope="col" className={HEAD_CELL}>Total <span className="block">(ex)</span></th>
                  <th scope="col" className="py-3 pr-4 text-center align-middle text-xs font-semibold leading-4 sm:pr-5">Total <span className="block">(inc)</span></th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--oh-border)]">
                {visibleProducts.map((product) => (
                  <tr key={product.id} className="align-middle transition-colors hover:bg-[var(--oh-surface)]/60">
                    <td className="border-r border-[var(--oh-border)] px-4 py-2.5 text-left align-middle font-medium text-[var(--oh-text)] sm:px-5">
                      <span className="block break-words leading-5" title={orderProductLabel(product)}>{orderProductLabel(product)}</span>
                    </td>
                    <td className={`${BODY_CELL} tabular-nums text-[var(--oh-text)]`}>{display(product.supplierCode)}</td>
                    <td className={`${BODY_CELL} tabular-nums text-[var(--oh-text)]`}>{display(product.caseQuantity)}</td>
                    <td className={`${BODY_CELL} tabular-nums text-[var(--oh-text)]`}>{money(product.baseCost ?? product.orderedCost)}</td>
                    <td className={BODY_CELL}>
                      <QuantityCell parts={purchaseQuantityParts(product.orderedQuantity, product.caseQuantity, quantityIsCases)} />
                    </td>
                    <td className={`${BODY_CELL} tabular-nums text-[var(--oh-text)]`}>{money(product.orderedTotalExTax)}</td>
                    <td className={`${BODY_CELL} tabular-nums text-[var(--oh-text)]`}>{money(product.orderedTotalIncTax)}</td>
                    <td className={BODY_CELL}>
                      <QuantityCell parts={purchaseQuantityParts(product.receivedQuantity, product.caseQuantity, quantityIsCases)} />
                    </td>
                    <td className={`${BODY_CELL} tabular-nums text-[var(--oh-text)]`}>{money(product.totalExTax)}</td>
                    <td className="py-2.5 pr-4 text-center align-middle tabular-nums text-[var(--oh-text)] sm:pr-5">{money(product.totalIncTax)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p className="border-t border-[var(--oh-border)] bg-[var(--oh-surface)] px-4 py-3 text-xs leading-5 text-[var(--oh-muted)] sm:px-5">
            Ex-tax amounts use each product&apos;s configured purchase tax rate; a dash means no rate is set. Shopfront totals follow received quantities and source line adjustments; Orithos orders use ordered cases × ordered cost.
          </p>
        </>
      )}
    </section>
  );
}

export function OrderViewPage({ orderId }: { orderId: string }) {
  const router = useRouter();
  const [receiptConfirmation, setReceiptConfirmation] = useState<string | null>(null);
  const [sendBusy, setSendBusy] = useState(false);
  const [sendConfirmation, setSendConfirmation] = useState<string | null>(null);
  const [sendError, setSendError] = useState<string | null>(null);
  const [cancelOpen, setCancelOpen] = useState(false);
  const [cancelBusy, setCancelBusy] = useState(false);
  const [cancelError, setCancelError] = useState<string | null>(null);
  const [cancelConfirmation, setCancelConfirmation] = useState<string | null>(null);
  const [pdfOpen, setPdfOpen] = useState(false);
  const { hasPermission } = useAuth();
  const { data: order, loading, error, reload } = useApi<OrderDetail>(
    orderId ? `/api/orders/${orderId}` : null,
  );

  const products = order?.products ?? [];
  const lineCount = order?.lineCount ?? products.length;
  const quantityIsCases = (order?.enteredAs ?? "").toUpperCase() !== "SHOPFRONT";
  const invoiceScanId = order?.reference?.match(/\bInvoice scan #(\d+)/i)?.[1];
  const canReceiveOrder = !!order && order.type === "ORDER" && canReceivePurchaseOrder(order.status) && products.length > 0;
  const canCancelOrder = !!order && order.type === "ORDER" && (order.status === "OPEN" || order.status === "SENT") && hasPermission("stock.purchases");

  function focusReceiveStock() {
    document.getElementById("receive-stock")?.scrollIntoView({ behavior: "smooth", block: "start" });
    const heading = document.getElementById("receive-stock-heading");
    if (heading instanceof HTMLElement) heading.focus({ preventScroll: true });
  }

  useEffect(() => {
    if (!order || !canReceiveOrder || window.location.hash !== "#receive-stock") return;
    const frame = window.requestAnimationFrame(() => {
      document.getElementById("receive-stock")?.scrollIntoView({ behavior: "smooth", block: "start" });
      const heading = document.getElementById("receive-stock-heading");
      if (heading instanceof HTMLElement) heading.focus({ preventScroll: true });
    });
    return () => window.cancelAnimationFrame(frame);
  }, [order, canReceiveOrder]);

  async function recordPurchaseOrderSent() {
    if (!order || !canRecordPurchaseOrderSent(order.type, order.status) || sendBusy) return;
    setSendBusy(true);
    setSendError(null);
    setSendConfirmation(null);
    try {
      await api.put<void>(`/api/orders/${order.id}/send`);
      setSendConfirmation("Sent status and timestamp recorded.");
      reload();
    } catch (cause) {
      setSendError(cause instanceof Error ? cause.message : "Could not record the sent time.");
    } finally {
      setSendBusy(false);
    }
  }

  async function cancelOrder() {
    if (!order || !canCancelOrder || cancelBusy) return;
    setCancelBusy(true);
    setCancelError(null);
    setCancelConfirmation(null);
    try {
      await api.put<void>(`/api/orders/${order.id}/cancel`);
      setCancelOpen(false);
      setCancelConfirmation("Order cancelled.");
      reload();
    } catch (cause) {
      setCancelError(cause instanceof Error ? cause.message : "Could not cancel the order.");
      setCancelOpen(false);
    } finally {
      setCancelBusy(false);
    }
  }

  return (
    <div className="flex h-full flex-col overflow-hidden bg-[var(--oh-surface)] font-sans">
      <header className="flex shrink-0 flex-wrap items-center justify-between gap-3 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3 sm:px-6">
        <div className="flex min-w-0 flex-1 items-center gap-3">
          <button
            type="button"
            onClick={() => router.push("/orders")}
            aria-label="Back to orders"
            className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-lg border border-[var(--oh-border)] text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            <ArrowLeftIcon size={18} />
          </button>
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-2">
              <h1 className="oh-type-title truncate text-[var(--oh-text)]">
                {order?.invoiceNumber ? `Order ${order.invoiceNumber}` : "View Order"}
              </h1>
              {order?.status && (
                <span
                  className={`inline-flex min-h-6 items-center rounded-full px-2.5 text-[11px] font-bold tracking-wide ${STATUS_STYLES[order.status] ?? "border border-[var(--oh-border)] bg-[var(--oh-surface-muted)] text-[var(--oh-text-secondary)]"}`}
                >
                  {order.status}
                </span>
              )}
            </div>
            <p className="oh-type-meta mt-0.5 text-[var(--oh-muted)]">Order details and line items</p>
          </div>
        </div>
        <div className="flex shrink-0 flex-wrap items-center justify-end gap-2">
          {order && canRecordPurchaseOrderSent(order.type, order.status) && (
            <div className="flex flex-col items-end gap-1">
              <button
                type="button"
                onClick={() => void recordPurchaseOrderSent()}
                disabled={sendBusy}
                aria-busy={sendBusy}
                className="inline-flex min-h-11 items-center justify-center gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-60"
              >
                {sendBusy ? "Recording…" : "Record sent"}
              </button>
              <span className="max-w-52 text-right text-[10px] leading-4 text-[var(--oh-muted)]">
                Use after sending to the supplier; this records time in Orithos only.
              </span>
            </div>
          )}
          {canReceiveOrder && (
            <button
              type="button"
              onClick={focusReceiveStock}
              className="inline-flex min-h-11 shrink-0 items-center justify-center gap-2 rounded-lg bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white transition-colors hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
            >
              <PackageCheck size={16} aria-hidden />
              Receive stock
            </button>
          )}
          {order && (
            <button
              type="button"
              onClick={() => setPdfOpen(true)}
              className="inline-flex min-h-11 shrink-0 items-center justify-center gap-2 rounded-lg border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
            >
              <FileText size={16} aria-hidden />
              Preview PDF
            </button>
          )}
          <button
            type="button"
            onClick={() => router.push(`/orders/${orderId}/edit`)}
            className="inline-flex min-h-11 shrink-0 items-center justify-center gap-2 rounded-lg border border-[var(--oh-primary)] px-4 text-sm font-semibold text-[var(--oh-primary)] transition-colors hover:bg-[var(--oh-primary)]/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            <EditIcon size={16} />
            Edit order
          </button>
          {canCancelOrder && (
            <button
              type="button"
              onClick={() => { setCancelError(null); setCancelOpen(true); }}
              disabled={cancelBusy}
              className="inline-flex min-h-11 shrink-0 items-center justify-center gap-2 rounded-lg border border-rose-200 px-4 text-sm font-semibold text-rose-700 transition-colors hover:bg-rose-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-rose-700 disabled:cursor-wait disabled:opacity-60"
            >
              <X size={16} aria-hidden />
              {cancelBusy ? "Cancelling…" : "Cancel order"}
            </button>
          )}
        </div>
      </header>
      {pdfOpen && order && (
        <OrderPdfPreviewModal
          key={order.id}
          orderId={order.id}
          title={`Order ${order.invoiceNumber || order.id} · PDF preview`}
          onClose={() => setPdfOpen(false)}
        />
      )}

      <main aria-busy={loading} className="min-h-0 flex-1 overflow-y-auto p-4 sm:p-6">
        <div className="mx-auto w-full max-w-[1440px] space-y-4 sm:space-y-5">
          <AsyncState loading={loading} error={error} empty={!order} onRetry={reload}>
            {order && (
              <>
                <section aria-labelledby="order-summary-heading" className="overflow-hidden rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]">
                  <div className="border-b border-[var(--oh-border)] px-4 py-3.5 sm:px-5">
                    <h2 id="order-summary-heading" className="text-sm font-semibold text-[var(--oh-text)]">Order summary</h2>
                  </div>
                  <div className="grid gap-x-6 gap-y-5 p-4 sm:grid-cols-2 sm:p-5 lg:grid-cols-3">
                    <DetailField label="Type" value={display(order.type)} />
                    <DetailField label="From" value={display(order.fromName || order.fromId)} />
                    <DetailField label="To" value={display(order.toName || order.toId)} />
                    <DetailField label="Order date" value={display(formatAuDate(order.orderDate))} />
                    <DetailField label="Due date" value={display(formatAuDate(order.dueDate))} />
                    <DetailField label="Sent at" value={order.sentAt ? formatPurchaseOrderSentAt(order.sentAt) : "Not recorded"} />
                    <DetailField label="Reference" value={<>{display(order.reference)}{invoiceScanId && <><span className="px-2 text-[var(--oh-muted)]">·</span><Link href={`/invoices/${invoiceScanId}`} className="font-semibold text-[var(--oh-primary)] hover:underline">Open invoice scan</Link></>}</>} />
                  </div>
                  <div className="grid grid-cols-2 gap-3 border-t border-[var(--oh-border)] bg-[var(--oh-surface)]/70 p-4 sm:grid-cols-3 sm:px-5">
                    <div className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-3">
                      <p className="text-xs font-medium text-[var(--oh-muted)]">Expected total</p>
                      <p className="mt-1 text-base font-semibold tabular-nums text-[var(--oh-text)]">{money(order.expectedTotal)}</p>
                    </div>
                    <div className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-3">
                      <p className="text-xs font-medium text-[var(--oh-muted)]">Total cost</p>
                      <p className="mt-1 text-base font-semibold tabular-nums text-[var(--oh-text)]">{money(order.totalCost)}</p>
                    </div>
                    <div className="col-span-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-3 sm:col-span-1">
                      <p className="text-xs font-medium text-[var(--oh-muted)]">Line items</p>
                      <p className="mt-1 text-base font-semibold tabular-nums text-[var(--oh-text)]">{lineCount}</p>
                    </div>
                  </div>
                  {(order.notes || order.internalNotes) && (
                    <div className="grid gap-4 border-t border-[var(--oh-border)] p-4 sm:grid-cols-2 sm:p-5">
                      {order.notes && <DetailField label="Public notes" value={order.notes} />}
                      {order.internalNotes && <DetailField label="Internal notes" value={order.internalNotes} />}
                    </div>
                  )}
                </section>
                {sendConfirmation && <p role="status" className="text-sm text-emerald-700">{sendConfirmation}</p>}
                {sendError && <p role="alert" className="text-sm text-rose-700">{sendError}</p>}
                {cancelConfirmation && <p role="status" className="text-sm text-emerald-700">{cancelConfirmation}</p>}
                {cancelError && <p role="alert" className="text-sm text-rose-700">{cancelError}</p>}

                <OrderLineItemsSection key={order.id} products={products} quantityIsCases={quantityIsCases} />
                {!!order.receivedBatches?.length && (
                  <section aria-labelledby="received-batches-heading" className="rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 sm:p-5">
                    <h2 id="received-batches-heading" className="text-sm font-semibold">Received batches</h2>
                    <ul className="mt-2 divide-y divide-[var(--oh-border)]">
                      {order.receivedBatches.map((batch) => {
                        const product = products.find((line) => String(line.id) === String(batch.orderProductId));
                        return (
                          <li key={JSON.stringify([batch.receiptId, batch.orderProductId, batch.batchCode])} className="flex flex-wrap justify-between gap-x-4 gap-y-1 py-2 text-sm">
                            <span className="break-all font-medium">{batch.batchCode}</span>
                            <span className="text-[var(--oh-text-secondary)]">
                              {product ? orderProductLabel(product) : "Product —"} · Receipt {batch.receiptId} · {receiptDateTypeLabel(batch.dateType)} · {formatAuDate(batch.expiryDate)} · {formatPurchaseQuantity(batch.inventoryQuantity)}
                            </span>
                          </li>
                        );
                      })}
                    </ul>
                  </section>
                )}
                {receiptConfirmation && <p role="status" className="text-sm text-emerald-700">{receiptConfirmation}</p>}
                <PurchaseReceiptPanel order={order} onReceived={(status) => {
                  setReceiptConfirmation(status === "RECEIVED" ? "Purchase order fully received." : "Partial receipt recorded.");
                  reload();
                }} />
              </>
            )}
          </AsyncState>
        </div>
      </main>

      {cancelOpen && order && (
        <div className="fixed inset-0 z-50 grid place-items-center overflow-y-auto bg-slate-950/40 p-4" onMouseDown={(event) => { if (event.target === event.currentTarget && !cancelBusy) setCancelOpen(false); }}>
          <section role="alertdialog" aria-modal="true" aria-labelledby="cancel-order-title" aria-describedby="cancel-order-description" className="w-full max-w-md rounded-xl border border-[var(--oh-border)] bg-white p-5 shadow-2xl">
            <div className="flex items-start gap-3">
              <span className="grid h-11 w-11 shrink-0 place-items-center rounded-full bg-rose-50 text-rose-700"><X size={19} aria-hidden="true" /></span>
              <div className="min-w-0">
                <h2 id="cancel-order-title" className="text-lg font-semibold text-[var(--oh-text)]">Cancel order {order.invoiceNumber || order.id}?</h2>
                <p id="cancel-order-description" className="mt-2 text-sm leading-6 text-[var(--oh-text-secondary)]">This marks the order as cancelled. It stays in order history but can no longer be received or sent.</p>
              </div>
            </div>
            <div className="mt-5 flex flex-col-reverse gap-2 border-t border-[var(--oh-border)] pt-4 sm:flex-row sm:justify-end">
              <button type="button" onClick={() => setCancelOpen(false)} disabled={cancelBusy} className="h-11 w-full rounded-lg border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50 sm:w-auto">Keep order</button>
              <button type="button" onClick={() => void cancelOrder()} disabled={cancelBusy} className="inline-flex h-11 w-full items-center justify-center rounded-lg bg-rose-700 px-4 text-sm font-semibold text-white hover:bg-rose-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-rose-700 disabled:cursor-wait disabled:opacity-60 sm:w-auto">{cancelBusy ? "Cancelling…" : "Cancel order"}</button>
            </div>
          </section>
        </div>
      )}
    </div>
  );
}
