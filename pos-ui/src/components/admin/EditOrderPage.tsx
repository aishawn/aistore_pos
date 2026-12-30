"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { ArrowLeft, PackageCheck, Plus, Save, Trash2 } from "lucide-react";
import { api } from "@/lib/api";
import { useApi, useApiList } from "@/hooks/useApi";
import { AsyncState } from "@/components/admin/AsyncState";
import { FormDatePicker } from "@/components/admin/FormDatePicker";
import { SelectChevronIcon } from "@/components/icons";
import { AdminActionFooter } from "@/components/admin/AdminPageLayout";
import { formatOrderPurchaseQuantity } from "@/lib/purchase-quantity";
import { useUnsavedChanges } from "@/lib/unsaved-changes";

interface Named {
  id: string | number;
  name: string;
}

interface OrderProduct {
  id: string | number;
  productId: string | number;
  productName?: string | null;
  supplierCode?: string | null;
  caseQuantity?: number | null;
  orderedQuantity?: number | null;
  receivedQuantity?: number | null;
  baseCost?: number | null;
  orderedCost?: number | null;
}

interface OrderDetail {
  id: string;
  type: string;
  status: string;
  fromId?: string | number;
  toId?: string | number;
  orderDate?: string;
  dueDate?: string;
  invoiceNumber?: string;
  reference?: string;
  notes?: string;
  internalNotes?: string;
  enteredAs?: string;
  includeFreight?: boolean;
  totalCost?: number;
  expectedTotal?: number;
  feePercentage?: number;
  products?: OrderProduct[];
}

interface ProductHit {
  id: string | number;
  name: string;
  caseQuantity?: number | null;
}

interface ProductPage {
  items?: ProductHit[];
}

interface DraftLine {
  key: string;
  id?: string;
  productId: string;
  productName: string;
  query: string;
  supplierCode: string;
  caseQuantity: string;
  quantity: string;
  unitCost: string;
  receivedQuantity: number;
  hits: ProductHit[];
  searching: boolean;
}

type EditableHeader = {
  fromId: string;
  toId: string;
  orderDate: string;
  orderNumber: string;
  dueDate: string;
  reference: string;
  notes: string;
  internalNotes: string;
  expectedTotal: string;
};

function canEditLines(order: OrderDetail): boolean {
  return order.type === "ORDER" && ["OPEN", "SENT", "PARTIALLY_RECEIVED"].includes(order.status);
}

/** Orithos lines store cases; Shopfront lines store stocking units and price by the case. */
function billableCases(line: DraftLine, quantityIsCases: boolean): number {
  const quantity = Number(line.quantity);
  if (!Number.isFinite(quantity) || quantity <= 0) return 0;
  if (quantityIsCases) return quantity;
  const pack = Number(line.caseQuantity);
  return Number.isFinite(pack) && pack > 0 ? quantity / pack : 0;
}

function toDraftLine(line: OrderProduct): DraftLine {
  const pack = Number(line.caseQuantity ?? 0) > 0 ? Number(line.caseQuantity) : 1;
  const orderedQuantity = Number(line.orderedQuantity ?? 0);
  return {
    key: `line-${line.id}`,
    id: String(line.id),
    productId: String(line.productId),
    productName: line.productName?.trim() || `Product ${line.productId}`,
    query: "",
    supplierCode: line.supplierCode ?? "",
    caseQuantity: String(pack),
    quantity: String(Number(orderedQuantity.toFixed(4))),
    unitCost: String(line.baseCost ?? line.orderedCost ?? 0),
    receivedQuantity: Number(line.receivedQuantity ?? 0),
    hits: [],
    searching: false,
  };
}

function initialHeader(order: OrderDetail | null): EditableHeader {
  return {
    fromId: order?.fromId != null ? String(order.fromId) : "",
    toId: order?.toId != null ? String(order.toId) : "",
    orderDate: order?.orderDate ?? "",
    orderNumber: order?.invoiceNumber ?? "",
    dueDate: order?.dueDate ?? "",
    reference: order?.reference ?? "",
    notes: order?.notes ?? "",
    internalNotes: order?.internalNotes ?? "",
    expectedTotal: order?.expectedTotal != null ? String(order.expectedTotal) : "",
  };
}

function buildSnapshot(header: EditableHeader, lines: DraftLine[]): string {
  return JSON.stringify({
    header,
    lines: lines.map((line) => [
      line.id ?? null,
      line.productId,
      line.supplierCode,
      line.caseQuantity,
      line.quantity,
      line.unitCost,
    ]),
  });
}

const fieldClass =
  "h-11 w-full rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm text-[var(--oh-text)] outline-none placeholder:text-[var(--oh-muted)] focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15 disabled:cursor-not-allowed disabled:bg-[var(--oh-surface)] disabled:opacity-70";
const lineInputClass =
  "mt-1.5 h-11 w-full rounded-md border border-[var(--oh-border)] bg-white px-2.5 text-right text-sm text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15 disabled:cursor-not-allowed disabled:bg-[var(--oh-surface)] disabled:opacity-70";
const labelClass = "mb-1.5 block text-sm font-semibold text-[var(--oh-text-secondary)]";
const lineLabelClass = "min-w-0 text-xs font-medium text-[var(--oh-text-secondary)]";
const textareaClass =
  "min-h-[140px] w-full flex-1 resize-y rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 py-2.5 text-sm text-[var(--oh-text)] outline-none placeholder:text-[var(--oh-muted)] focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15";

function FormField({
  label,
  children,
  className,
}: {
  label: string;
  children: React.ReactNode;
  className?: string;
}) {
  return (
    <label className={`flex flex-col ${className ?? ""}`}>
      <span className={labelClass}>{label}</span>
      {children}
    </label>
  );
}

function FormSelect({
  label,
  value,
  onChange,
  options,
  placeholder,
  disabled = false,
}: {
  label: string;
  value: string;
  onChange: (value: string) => void;
  options: Array<{ label: string; value: string }>;
  placeholder?: string;
  disabled?: boolean;
}) {
  return (
    <FormField label={label}>
      <div className="relative">
        <select
          value={value}
          onChange={(e) => onChange(e.target.value)}
          disabled={disabled}
          className={`${fieldClass} appearance-none pr-10`}
        >
          {placeholder && <option value="">{placeholder}</option>}
          {options.map((o) => (
            <option key={o.value || "__empty"} value={o.value}>
              {o.label}
            </option>
          ))}
        </select>
        <SelectChevronIcon
          size={16}
          className="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 text-neutral-500"
        />
      </div>
    </FormField>
  );
}

interface EditOrderFormProps {
  orderId: string;
  order: OrderDetail | null;
  loading: boolean;
  error: string | null;
  reload: () => void;
  suppliers: ReturnType<typeof useApiList<Named>>;
  outlets: ReturnType<typeof useApi<Named[]>>;
  supplierOptions: Array<{ label: string; value: string }>;
  outletOptions: Array<{ label: string; value: string }>;
}

export function EditOrderPage({ orderId }: { orderId: string }) {
  const { data: order, loading, error, reload } = useApi<OrderDetail>(
    orderId ? `/api/orders/${orderId}` : null,
  );
  const suppliers = useApiList<Named>("/api/suppliers", { page: 1, size: 500 });
  const outlets = useApi<Named[]>("/api/outlets");
  const supplierOptions = useMemo(
    () => (suppliers.items ?? []).map((s) => ({ label: s.name, value: String(s.id) })),
    [suppliers.items],
  );
  const outletOptions = useMemo(
    () => (outlets.data ?? []).map((o) => ({ label: o.name, value: String(o.id) })),
    [outlets.data],
  );

  return (
    <EditOrderForm
      key={order?.id ?? "loading"}
      orderId={orderId}
      order={order}
      loading={loading}
      error={error}
      reload={reload}
      suppliers={suppliers}
      outlets={outlets}
      supplierOptions={supplierOptions}
      outletOptions={outletOptions}
    />
  );
}

function EditOrderForm({
  orderId,
  order,
  loading,
  error,
  reload,
  suppliers,
  outlets,
  supplierOptions,
  outletOptions,
}: EditOrderFormProps) {
  const router = useRouter();
  const { setDirty, confirmNavigation, registerDirtyChecker } = useUnsavedChanges();
  const quantityIsCases = (order?.enteredAs ?? "").toUpperCase() !== "SHOPFRONT";
  const linesEditable = !!order && canEditLines(order);
  const [fromId, setFromId] = useState(() => initialHeader(order).fromId);
  const [toId, setToId] = useState(() => initialHeader(order).toId);
  const [orderDate, setOrderDate] = useState(() => initialHeader(order).orderDate);
  const [orderNumber, setOrderNumber] = useState(() => initialHeader(order).orderNumber);
  const [dueDate, setDueDate] = useState(() => initialHeader(order).dueDate);
  const [reference, setReference] = useState(() => initialHeader(order).reference);
  const [notes, setNotes] = useState(() => initialHeader(order).notes);
  const [internalNotes, setInternalNotes] = useState(() => initialHeader(order).internalNotes);
  const [expectedTotal, setExpectedTotal] = useState(() => initialHeader(order).expectedTotal);
  const [lines, setLines] = useState<DraftLine[]>(() =>
    (order?.products ?? []).map((line) => toDraftLine(line)),
  );
  const [lineErrors, setLineErrors] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);
  const searchTimers = useRef<Record<string, ReturnType<typeof setTimeout>>>({});
  const searchSequence = useRef<Record<string, number>>({});
  const [initialSnapshot] = useState(() =>
    buildSnapshot(initialHeader(order), (order?.products ?? []).map((line) => toDraftLine(line))),
  );

  const header: EditableHeader = {
    fromId,
    toId,
    orderDate,
    orderNumber,
    dueDate,
    reference,
    notes,
    internalNotes,
    expectedTotal,
  };
  const currentSnapshot = buildSnapshot(header, lines);
  const checkDirty = useCallback(() => currentSnapshot !== initialSnapshot, [currentSnapshot, initialSnapshot]);

  useEffect(() => {
    registerDirtyChecker(checkDirty);
    setDirty(checkDirty());
    return () => {
      registerDirtyChecker(null);
      setDirty(false);
    };
  }, [checkDirty, registerDirtyChecker, setDirty]);

  useEffect(() => {
    const timers = searchTimers.current;
    return () => {
      Object.values(timers).forEach((timer) => clearTimeout(timer));
    };
  }, []);

  function updateLine(key: string, update: Partial<DraftLine>) {
    setLines((current) => current.map((line) => (line.key === key ? { ...line, ...update } : line)));
    setLineErrors((current) => {
      if (!current[key]) return current;
      const next = { ...current };
      delete next[key];
      return next;
    });
  }

  function searchProducts(key: string, query: string) {
    clearTimeout(searchTimers.current[key]);
    const sequence = (searchSequence.current[key] ?? 0) + 1;
    searchSequence.current[key] = sequence;
    if (query.trim().length < 2) {
      updateLine(key, { hits: [], searching: false });
      return;
    }
    updateLine(key, { searching: true });
    searchTimers.current[key] = setTimeout(() => {
      void api.get<ProductPage>("/api/products", { name: query.trim(), page: 1, size: 8, status: "ACTIVE" })
        .then((page) => {
          if (searchSequence.current[key] === sequence) updateLine(key, { hits: page.items ?? [], searching: false });
        })
        .catch(() => {
          if (searchSequence.current[key] === sequence) updateLine(key, { hits: [], searching: false });
        });
    }, 250);
  }

  function addLine() {
    setLines((current) => [
      ...current,
      {
        key: crypto.randomUUID(),
        productId: "",
        productName: "",
        query: "",
        supplierCode: "",
        caseQuantity: "1",
        quantity: "1",
        unitCost: "",
        receivedQuantity: 0,
        hits: [],
        searching: false,
      },
    ]);
  }

  function removeLine(line: DraftLine) {
    if (line.id && line.receivedQuantity > 0) return;
    clearTimeout(searchTimers.current[line.key]);
    setLines((current) => current.filter((item) => item.key !== line.key));
    setLineErrors((current) => {
      if (!current[line.key]) return current;
      const next = { ...current };
      delete next[line.key];
      return next;
    });
  }

  const calculatedTotal = useMemo(
    () => lines.reduce((sum, line) => {
      const cases = billableCases(line, quantityIsCases);
      const cost = Number(line.unitCost);
      return sum + (cases > 0 && Number.isFinite(cost) && cost >= 0 ? cases * cost : 0);
    }, 0),
    [lines, quantityIsCases],
  );

  async function submit(intent: "save" | "receive" = "save") {
    if (busy || !order) return;

    const errors: string[] = [];
    const nextLineErrors: Record<string, string> = {};
    if (!toId) errors.push("Destination outlet is required.");
    if (!orderDate.trim()) errors.push("Order date is required.");
    if (!orderNumber.trim()) errors.push("Order number is required.");
    const expectedText = expectedTotal.trim();
    if (expectedText !== "" && (!Number.isFinite(Number(expectedText)) || Number(expectedText) < 0)) {
      errors.push("Expected total must be zero or more.");
    }
    if (linesEditable) {
      if (lines.length === 0) errors.push("Add at least one product line.");
      lines.forEach((line, index) => {
        const cases = Number(line.quantity);
        const pack = Number(line.caseQuantity);
        const cost = Number(line.unitCost);
        let message = "";
        if (!line.productId) message = "Select a product for this line.";
        else if (!Number.isFinite(cases) || cases <= 0) message = `Quantity must be greater than 0 ${quantityIsCases ? "cases" : "units"}.`;
        else if (!Number.isFinite(pack) || pack <= 0) message = "Pack size must be greater than 0.";
        else if (!Number.isFinite(cost) || cost < 0) message = "Cost per case must be zero or more.";
        if (message) nextLineErrors[line.key] = `Line ${index + 1}: ${message}`;
      });
      if (Object.keys(nextLineErrors).length) errors.push("Review the highlighted order lines.");
    }

    setLineErrors(nextLineErrors);
    if (errors.length) {
      setSaveError(errors.join(" "));
      return;
    }

    setBusy(true);
    setSaveError(null);
    try {
      await api.put(`/api/orders/${orderId}`, {
        type: order.type,
        status: order.status,
        fromId: fromId ? Number(fromId) : null,
        toId: Number(toId),
        orderDate: orderDate.trim(),
        dueDate: dueDate.trim() || null,
        enteredAs: order.enteredAs ?? null,
        invoiceNumber: orderNumber.trim(),
        reference: reference.trim() || null,
        notes: notes.trim() || null,
        internalNotes: internalNotes.trim() || null,
        includeFreight: order.includeFreight ?? false,
        totalCost: order.totalCost ?? null,
        expectedTotal: expectedText === "" ? null : Number(expectedText),
        feePercentage: order.feePercentage ?? null,
        ...(linesEditable ? {
          products: lines.map((line) => ({
            id: line.id ? Number(line.id) : null,
            productId: Number(line.productId),
            supplierCode: line.supplierCode.trim() || null,
            caseQuantity: Number(line.caseQuantity),
            orderedQuantity: Number(line.quantity),
            baseCost: Number(line.unitCost),
            receivedQuantity: line.receivedQuantity,
          })),
        } : {}),
      });

      setDirty(false);
      router.push(intent === "receive" ? `/orders/${orderId}/view#receive-stock` : `/orders/${orderId}/view`);
    } catch (e) {
      setSaveError(e instanceof Error ? e.message : "Failed to update order");
      setBusy(false);
    }
  }

  function goBack() {
    confirmNavigation(() => router.push(`/orders/${orderId}/view`), checkDirty());
  }

  return (
    <div className="flex h-full flex-col overflow-hidden bg-[var(--oh-surface)] font-sans">
      <header className="flex shrink-0 items-center gap-3 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3 sm:px-6">
        <button
          type="button"
          onClick={goBack}
          aria-label="Back to order details"
          className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-lg border border-[var(--oh-border)] text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
        >
          <ArrowLeft size={18} aria-hidden="true" />
        </button>
        <div className="min-w-0">
          <h1 className="oh-type-title text-[var(--oh-text)]">Edit order</h1>
          <p className="oh-type-meta mt-0.5 truncate text-[var(--oh-muted)]">
            {order?.invoiceNumber ? `Update order ${order.invoiceNumber}` : "Update order details"}
          </p>
        </div>
      </header>

      <main aria-busy={loading || busy} className="min-h-0 flex-1 overflow-y-auto px-4 py-4 sm:px-6 sm:py-5">
        <AsyncState loading={loading} error={error} empty={!order} onRetry={reload}>
          {order && (
            <div className="mx-auto w-full max-w-5xl rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 shadow-[var(--oh-shadow-card)] sm:p-6">
              <div className="space-y-6">
                <section aria-labelledby="edit-order-locations" className="space-y-3">
                  <div>
                    <h2 id="edit-order-locations" className="text-sm font-semibold text-[var(--oh-text)]">Order locations</h2>
                    <p className="mt-0.5 text-xs text-[var(--oh-muted)]">Choose the supplier and destination outlet.</p>
                  </div>
                  <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                    <FormSelect
                      label="From supplier"
                      value={fromId}
                      onChange={setFromId}
                      placeholder={suppliers.loading ? "Loading suppliers…" : suppliers.error ? "Suppliers unavailable" : "Select supplier"}
                      disabled={suppliers.loading || Boolean(suppliers.error)}
                      options={supplierOptions}
                    />
                    <FormSelect
                      label="To outlet"
                      value={toId}
                      onChange={setToId}
                      placeholder={outlets.loading ? "Loading outlets…" : outlets.error ? "Outlets unavailable" : "Select outlet"}
                      disabled={outlets.loading || Boolean(outlets.error)}
                      options={outletOptions}
                    />
                  </div>
                </section>

                {(suppliers.error || outlets.error || (!outlets.loading && !outlets.error && outletOptions.length === 0)) && (
                  <p role="status" className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2.5 text-sm leading-5 text-amber-950">
                    {outlets.error ? "Outlets could not be loaded. Refresh and try again before saving." : !outlets.loading && outletOptions.length === 0 ? "No destination outlets are available for this account." : "Suppliers could not be loaded. Refresh to verify the supplier selection before saving."}
                  </p>
                )}

                <section aria-labelledby="edit-order-dates" className="space-y-3 border-t border-[var(--oh-border)] pt-5">
                  <div>
                    <h2 id="edit-order-dates" className="text-sm font-semibold text-[var(--oh-text)]">Dates and reference</h2>
                    <p className="mt-0.5 text-xs text-[var(--oh-muted)]">Keep the order number and dates aligned with your supplier paperwork.</p>
                  </div>
                  <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
                    <FormField label="Order date">
                      <FormDatePicker value={orderDate} onChange={setOrderDate} placeholder="DD/MM/YYYY" currentMonthOnly />
                    </FormField>
                    <FormField label="Order number">
                      <input value={orderNumber} onChange={(e) => setOrderNumber(e.target.value)} autoComplete="off" className={fieldClass} />
                    </FormField>
                    <FormField label="Due date">
                      <FormDatePicker value={dueDate} onChange={setDueDate} placeholder="DD/MM/YYYY" currentMonthOnly />
                    </FormField>
                  </div>
                  <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                    <FormField label="Internal reference">
                      <input value={reference} onChange={(e) => setReference(e.target.value)} className={fieldClass} />
                    </FormField>
                    <FormField label="Expected total">
                      <input
                        type="number"
                        min="0"
                        step="0.01"
                        inputMode="decimal"
                        value={expectedTotal}
                        onChange={(e) => setExpectedTotal(e.target.value)}
                        placeholder="Calculated from order lines"
                        className={fieldClass}
                      />
                    </FormField>
                  </div>
                </section>

                {linesEditable ? (
                  <section aria-labelledby="edit-order-lines" className="space-y-3 border-t border-[var(--oh-border)] pt-5">
                    <div className="flex flex-wrap items-start justify-between gap-3">
                      <div>
                        <h2 id="edit-order-lines" className="text-sm font-semibold text-[var(--oh-text)]">Order lines</h2>
                        <p className="mt-0.5 text-xs text-[var(--oh-muted)]">
                          Edit {quantityIsCases ? "case quantities" : "quantities in stocking units"}, pack sizes and cost per case. Lines with received stock keep their product and pack.
                        </p>
                      </div>
                      <button
                        type="button"
                        onClick={addLine}
                        disabled={busy}
                        className="inline-flex min-h-10 shrink-0 items-center gap-1.5 rounded-lg border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60"
                      >
                        <Plus size={16} aria-hidden />
                        Add product
                      </button>
                    </div>
                    {lines.length === 0 && (
                      <p className="rounded-lg border border-dashed border-[var(--oh-border)] px-3 py-6 text-center text-sm text-[var(--oh-muted)]">
                        No line items yet. Add a product to this order.
                      </p>
                    )}
                    <div className="space-y-3">
                      {lines.map((line, index) => {
                        const received = line.receivedQuantity > 0;
                        const lockedLine = !!line.id && received;
                        const pack = Number(line.caseQuantity);
                        const cost = Number(line.unitCost);
                        const lineCases = billableCases(line, quantityIsCases);
                        const lineTotal = lineCases > 0 && Number.isFinite(cost) && cost >= 0 ? lineCases * cost : 0;
                        return (
                          <div key={line.key} className="space-y-3 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-3">
                            <div className="flex items-start justify-between gap-3">
                              <div className="min-w-0 flex-1">
                                {line.id ? (
                                  <p className="text-sm font-semibold text-[var(--oh-text)]">{line.productName}</p>
                                ) : (
                                  <div className="relative">
                                    <label className="block text-xs font-medium text-[var(--oh-text-secondary)]" htmlFor={`edit-po-product-${line.key}`}>
                                      Product {index + 1}
                                    </label>
                                    <input
                                      id={`edit-po-product-${line.key}`}
                                      value={line.query}
                                      autoComplete="off"
                                      disabled={busy}
                                      onChange={(event) => {
                                        const query = event.target.value;
                                        updateLine(line.key, { query, productId: "", productName: "", hits: [] });
                                        searchProducts(line.key, query);
                                      }}
                                      placeholder="Search active products"
                                      className="mt-1.5 h-11 w-full rounded-md border border-[var(--oh-border)] bg-white px-3 text-sm text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15"
                                    />
                                    {line.searching && <p role="status" className="mt-1 text-xs text-[var(--oh-muted)]">Searching products…</p>}
                                    {line.hits.length > 0 && !line.productId && (
                                      <ul className="absolute z-20 mt-1 max-h-48 w-full overflow-y-auto rounded-md border border-[var(--oh-border)] bg-white shadow-lg">
                                        {line.hits.map((product) => (
                                          <li key={product.id}>
                                            <button
                                              type="button"
                                              onClick={() => updateLine(line.key, {
                                                query: product.name,
                                                productId: String(product.id),
                                                productName: product.name,
                                                caseQuantity: String(product.caseQuantity && product.caseQuantity > 0 ? product.caseQuantity : 1),
                                                hits: [],
                                              })}
                                              className="min-h-10 w-full px-3 py-2 text-left text-sm text-[var(--oh-text)] hover:bg-[var(--oh-surface)]"
                                            >
                                              {product.name}
                                            </button>
                                          </li>
                                        ))}
                                      </ul>
                                    )}
                                    {line.query.length >= 2 && !line.searching && !line.productId && line.hits.length === 0 && (
                                      <p className="mt-1 text-xs text-[var(--oh-muted)]">No matching active products.</p>
                                    )}
                                  </div>
                                )}
                                <p className="mt-1 text-xs text-[var(--oh-muted)]">
                                  {line.id ? "Existing line" : "New line"}
                                  {line.id && ` · received ${formatOrderPurchaseQuantity(line.receivedQuantity, pack > 0 ? pack : null, quantityIsCases)}`}
                                  {lockedLine && " · Product and pack are locked because stock has been received."}
                                </p>
                              </div>
                              <button
                                type="button"
                                aria-label={`Remove product line ${index + 1}`}
                                disabled={busy || lockedLine}
                                onClick={() => removeLine(line)}
                                title={lockedLine ? "Lines with received stock cannot be removed." : undefined}
                                className="inline-flex min-h-10 shrink-0 items-center gap-1.5 rounded-lg border border-[var(--oh-border)] px-2.5 text-xs font-semibold text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface-elevated)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-40 sm:text-sm"
                              >
                                <Trash2 size={15} aria-hidden />
                                Remove
                              </button>
                            </div>
                            <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                              <label className={lineLabelClass}>
                                Supplier code
                                <input
                                  value={line.supplierCode}
                                  disabled={busy}
                                  onChange={(event) => updateLine(line.key, { supplierCode: event.target.value })}
                                  className={lineInputClass}
                                />
                              </label>
                              <label className={lineLabelClass}>
                                Quantity ({quantityIsCases ? "cases" : "units"})
                                <input
                                  type="number"
                                  min="0.0001"
                                  step="0.0001"
                                  inputMode="decimal"
                                  value={line.quantity}
                                  disabled={busy}
                                  onChange={(event) => updateLine(line.key, { quantity: event.target.value })}
                                  className={lineInputClass}
                                />
                              </label>
                              <label className={lineLabelClass}>
                                Pack size
                                <input
                                  type="number"
                                  min="0.0001"
                                  step="0.0001"
                                  inputMode="decimal"
                                  value={line.caseQuantity}
                                  disabled={busy || lockedLine}
                                  onChange={(event) => updateLine(line.key, { caseQuantity: event.target.value })}
                                  className={lineInputClass}
                                />
                              </label>
                              <label className={lineLabelClass}>
                                Cost / case
                                <input
                                  type="number"
                                  min="0"
                                  step="0.01"
                                  inputMode="decimal"
                                  value={line.unitCost}
                                  disabled={busy}
                                  onChange={(event) => updateLine(line.key, { unitCost: event.target.value })}
                                  className={lineInputClass}
                                />
                              </label>
                            </div>
                            <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-[var(--oh-muted)]">
                              <span className="tabular-nums">Line total (ex tax): ${lineTotal.toFixed(2)}</span>
                              {lockedLine && <span>Received quantities stay unchanged.</span>}
                            </div>
                            {lineErrors[line.key] && (
                              <p role="alert" className="text-xs font-medium text-rose-700">{lineErrors[line.key]}</p>
                            )}
                          </div>
                        );
                      })}
                    </div>
                    <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-2.5 text-sm">
                      <span className="text-[var(--oh-muted)]">Calculated order total (ex tax)</span>
                      <span className="font-semibold tabular-nums text-[var(--oh-text)]">${calculatedTotal.toFixed(2)}</span>
                    </div>
                  </section>
                ) : (
                  <section aria-labelledby="edit-order-lines-readonly" className="space-y-3 border-t border-[var(--oh-border)] pt-5">
                    <div>
                      <h2 id="edit-order-lines-readonly" className="text-sm font-semibold text-[var(--oh-text)]">Order lines</h2>
                      <p className="mt-0.5 text-xs text-[var(--oh-muted)]">
                        {order.type !== "ORDER"
                          ? "Line items are only editable on purchase orders."
                          : `Line items are locked for ${order.status.toLowerCase()} orders. Reference, dates and notes can still be updated.`}
                      </p>
                    </div>
                    {(order.products ?? []).length === 0 ? (
                      <p className="rounded-lg border border-dashed border-[var(--oh-border)] px-3 py-6 text-center text-sm text-[var(--oh-muted)]">
                        No line items on this order.
                      </p>
                    ) : (
                      <ul className="divide-y divide-[var(--oh-border)] rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)]">
                        {(order.products ?? []).map((line) => (
                          <li key={line.id} className="flex flex-wrap items-center justify-between gap-2 px-3 py-2.5 text-sm">
                            <span className="min-w-0 break-words font-medium text-[var(--oh-text)]">
                              {line.productName?.trim() || `Product ${line.productId}`}
                            </span>
                            <span className="text-xs tabular-nums text-[var(--oh-muted)]">
                              Ordered {formatOrderPurchaseQuantity(line.orderedQuantity, line.caseQuantity, quantityIsCases)}
                              {" · "}Received {formatOrderPurchaseQuantity(line.receivedQuantity, line.caseQuantity, quantityIsCases)}
                              {" · "}${Number(line.baseCost ?? line.orderedCost ?? 0).toFixed(2)} / case
                            </span>
                          </li>
                        ))}
                      </ul>
                    )}
                  </section>
                )}

                <section aria-labelledby="edit-order-notes" className="space-y-3 border-t border-[var(--oh-border)] pt-5">
                  <div>
                    <h2 id="edit-order-notes" className="text-sm font-semibold text-[var(--oh-text)]">Notes</h2>
                    <p className="mt-0.5 text-xs text-[var(--oh-muted)]">Separate notes shared externally from internal team notes.</p>
                  </div>
                  <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                    <FormField label="Public notes">
                      <textarea value={notes} onChange={(e) => setNotes(e.target.value)} placeholder="Visible on supplier-facing documents" className={textareaClass} />
                    </FormField>
                    <FormField label="Internal notes">
                      <textarea value={internalNotes} onChange={(e) => setInternalNotes(e.target.value)} placeholder="For your team only" className={textareaClass} />
                    </FormField>
                  </div>
                </section>

                {saveError && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2.5 text-sm leading-5 text-rose-800">{saveError}</p>}
              </div>
            </div>
          )}
        </AsyncState>
      </main>

      {order && (
        <AdminActionFooter>
          <button
            type="button"
            onClick={goBack}
            disabled={busy}
            className="inline-flex min-h-11 items-center justify-center rounded-lg border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text-secondary)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-60"
          >
            Cancel
          </button>
          {linesEditable && (
            <button
              type="button"
              onClick={() => void submit("receive")}
              disabled={busy}
              className="inline-flex min-h-11 items-center justify-center gap-2 rounded-lg border border-[var(--oh-primary)] px-4 text-sm font-semibold text-[var(--oh-primary)] transition-colors hover:bg-[var(--oh-primary)]/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-60"
            >
              <PackageCheck size={16} aria-hidden="true" />
              {busy ? "Saving…" : "Save & receive"}
            </button>
          )}
          <button
            type="button"
            onClick={() => void submit("save")}
            disabled={busy}
            className="inline-flex min-h-11 min-w-28 items-center justify-center gap-2 rounded-lg bg-[var(--oh-primary)] px-5 text-sm font-semibold text-white transition-colors hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-60"
          >
            {!busy && <Save size={16} aria-hidden="true" />}
            {busy ? "Saving…" : "Save"}
          </button>
        </AdminActionFooter>
      )}
    </div>
  );
}
