"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { api } from "@/lib/api";
import { useApi, useApiList } from "@/hooks/useApi";
import { AsyncDependencyNotice, AsyncState } from "@/components/admin/AsyncState";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { AlertDialog } from "@/components/admin/AlertDialog";
import { ListTable } from "@/components/admin/ListTable";
import type { ProductDetail } from "@/components/admin/EditProductPage";
import {
  ArrowLeftIcon,
  ClipboardIcon,
  DeleteIcon,
  EditIcon,
  LineChartIcon,
  ReceiptIcon,
  RefreshIcon,
  TransferIcon,
  TruckIcon,
  WarehouseIcon,
} from "@/components/icons";
import { cn } from "@/lib/utils";
import { formatStoreDateTime } from "@/lib/retail-date";

type ShopfrontOffers = {
  timeZone: string;
  items: { name: string; requiredUnits: number; total: number; startsAt: string | null; endsAt: string | null; syncedAt: string }[];
};

const offerMoney = new Intl.NumberFormat("en-AU", { style: "currency", currency: "AUD" });

type NavId =
  | "home"
  | "sales-summary"
  | "sales-history"
  | "purchase-history"
  | "transfer-history"
  | "promotions"
  | "revision-history"
  | "inventory-log";

interface ProductRevision {
  id: string;
  action?: string;
  summary?: string;
  userName?: string;
  createdAt?: string;
}

interface ActivityChart {
  sales: number[];
  purchases: number[];
}

interface ProductSaleLine {
  saleId?: string;
  invoiceId?: string;
  soldAt?: string;
  quantity?: number | null;
  unitPrice?: number | null;
  totalPrice?: number | null;
  userName?: string;
}

interface ProductOrderLine {
  orderId?: string;
  invoiceNumber?: string;
  reference?: string;
  status?: string;
  type?: string;
  occurredAt?: string;
  quantity?: number | null;
  unitCost?: number | null;
}

interface InventoryEvent {
  occurredAt?: string;
  type?: string;
  reference?: string;
  quantity?: number | null;
}

/** Where the unit cost came from: received purchase lines, or the catalogue. */
interface ProductCostProvenance {
  productId: number;
  outletId: number;
  catalogueCost: number | null;
  caseCost: number | null;
  landedCost: number | null;
  effectiveCost: number | null;
  source: string | null;
  basis: string | null;
  observedAt: string | null;
  sampleUnits: number | null;
  observationCount: number;
}

const EMPTY_YEAR = [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0];

const NAV: { id: NavId; label: string; description: string; Icon: typeof LineChartIcon }[] = [
  {
    id: "home",
    label: "Home",
    description: "View product details and basic statistics",
    Icon: LineChartIcon,
  },
  {
    id: "sales-summary",
    label: "Sales Summary",
    description: "See a quick snapshot of this product's sales history",
    Icon: LineChartIcon,
  },
  {
    id: "sales-history",
    label: "Sales History",
    description: "View all sales for this product",
    Icon: ReceiptIcon,
  },
  {
    id: "purchase-history",
    label: "Purchase History",
    description: "View all purchases for this product",
    Icon: TruckIcon,
  },
  {
    id: "transfer-history",
    label: "Transfer History",
    description: "View all transfers for this product",
    Icon: TransferIcon,
  },
  {
    id: "promotions",
    label: "Promotions",
    description: "Check which promotions apply to the product",
    Icon: ClipboardIcon,
  },
  {
    id: "revision-history",
    label: "Revision History",
    description: "Check the recent changes made to this product",
    Icon: RefreshIcon,
  },
  {
    id: "inventory-log",
    label: "Inventory Log",
    description: "View the changes made to the inventory",
    Icon: WarehouseIcon,
  },
];

const MONTHS = ["Jul", "Aug", "Sep", "Oct", "Nov", "Dec", "Jan", "Feb", "Mar", "Apr", "May", "Jun"];

function money(x?: number | null) {
  if (x === null || x === undefined) return "—";
  return `$${Number(x).toFixed(2)}`;
}

function formatCostDate(value: string) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return new Intl.DateTimeFormat("en-AU", { dateStyle: "medium", timeZone: "Australia/Melbourne" }).format(date);
}

function display(value?: string | null) {
  const trimmed = value?.trim();
  return trimmed ? trimmed : "—";
}

function formatTimestamp(ts?: string) {
  if (!ts) return "—";
  const [datePart = "", timePartRaw = ""] = ts.split("T");
  const time = timePartRaw.slice(0, 8);
  const [y, m, d] = datePart.split("-");
  const date = y && m && d ? `${d}/${m}/${y}` : datePart;
  return time ? `${date} ${time}` : date;
}

function marginPct(price?: number | null, cost?: number | null) {
  if (price == null || cost == null || price === 0) return "—";
  return `${(((price - cost) / price) * 100).toFixed(1)}%`;
}

function splitCasesItems(total?: number | null, caseQuantity?: number | null) {
  const value = Number(total ?? 0);
  const caseQty = Number(caseQuantity ?? 0);
  if (Number.isFinite(caseQty) && caseQty > 0 && Number.isFinite(value)) {
    const cases = Math.floor(value / caseQty);
    return { cases, items: value - cases * caseQty };
  }
  return { cases: 0, items: Number.isFinite(value) ? value : 0 };
}

/** Months elapsed in the Australian financial year (July–June) for the store timezone. */
function financialYearMonthCount() {
  const month = Number(
    new Intl.DateTimeFormat("en-AU", { timeZone: "Australia/Melbourne", month: "numeric" }).format(new Date()),
  );
  if (!Number.isFinite(month) || month < 1 || month > 12) return MONTHS.length;
  return ((month - 7 + 12) % 12) + 1;
}

/** Dual-line area chart for sales (brand orange) and purchases (module blue). July–June. */
function SalesPurchasesChart({
  sales,
  purchases,
}: {
  sales: number[];
  purchases: number[];
}) {
  const w = 640;
  const h = 200;
  const pad = { top: 16, right: 16, bottom: 28, left: 48 };
  const innerW = w - pad.left - pad.right;
  const innerH = h - pad.top - pad.bottom;

  // Plot the elapsed financial-year months (and any later month that still holds
  // data) so future months do not read as a collapse to zero.
  let lastWithData = -1;
  for (let i = 0; i < MONTHS.length; i += 1) {
    if ((sales[i] ?? 0) > 0 || (purchases[i] ?? 0) > 0) lastWithData = i;
  }
  const count = Math.max(2, Math.min(MONTHS.length, Math.max(financialYearMonthCount(), lastWithData + 1)));
  const months = MONTHS.slice(0, count);
  const partialMonth = count === financialYearMonthCount() && count < MONTHS.length ? months[months.length - 1] : null;
  const salesValues = months.map((_, index) => sales[index] ?? 0);
  const purchaseValues = months.map((_, index) => purchases[index] ?? 0);

  const peak = Math.max(1, ...salesValues, ...purchaseValues);
  const maxVal = Math.max(220, Math.ceil(peak / 50) * 50);
  const step = innerW / (months.length - 1);

  function path(values: number[], stroke: string) {
    const coords = values.map((v, i) => [
      pad.left + i * step,
      pad.top + innerH - (v / maxVal) * innerH,
    ]);
    const line = coords.map(([x, y], i) => `${i === 0 ? "M" : "L"}${x.toFixed(1)},${y.toFixed(1)}`).join(" ");
    const area = `${line} L${pad.left + innerW},${pad.top + innerH} L${pad.left},${pad.top + innerH} Z`;
    return (
      <g>
        <path d={area} fill={stroke} opacity={0.1} />
        <path d={line} fill="none" stroke={stroke} strokeWidth={2} strokeLinejoin="round" />
      </g>
    );
  }

  const yTicks = [0, 1, 2, 3, 4].map((i) => Math.round((maxVal * i) / 4));

  return (
    <div className="overflow-x-auto">
      <svg
        viewBox={`0 0 ${w} ${h}`}
        className="w-full min-w-[480px]"
        role="img"
        aria-label={`Sales and purchases, ${months[0]} to ${months[months.length - 1]}`}
      >
        {yTicks.map((tick) => {
          const y = pad.top + innerH - (tick / maxVal) * innerH;
          return (
            <g key={tick}>
              <line
                x1={pad.left}
                y1={y}
                x2={pad.left + innerW}
                y2={y}
                stroke="var(--oh-border)"
                strokeDasharray="4 4"
              />
              <text x={pad.left - 8} y={y + 4} textAnchor="end" className="fill-[var(--oh-muted)] text-[12px]">
                ${tick.toLocaleString("en-AU")}
              </text>
            </g>
          );
        })}
        {path(purchaseValues, "#244a9d")}
        {path(salesValues, "#c2410c")}
        {months.map((month, i) => (
          <text
            key={month}
            x={pad.left + i * step}
            y={h - 6}
            textAnchor="middle"
            className="fill-[var(--oh-muted)] text-[12px]"
          >
            {month}
          </text>
        ))}
      </svg>
      <div className="mt-2 flex flex-wrap items-center justify-center gap-x-6 gap-y-1 text-xs text-[var(--oh-text-secondary)]">
        <span className="flex items-center gap-1.5">
          <span className="inline-block h-0.5 w-4 rounded-full bg-[#c2410c]" /> Sales
        </span>
        <span className="flex items-center gap-1.5">
          <span className="inline-block h-0.5 w-4 rounded-full bg-[#244a9d]" /> Purchases
        </span>
        <span className="text-[var(--oh-muted)]">
          Financial year {months[0]}–{months[months.length - 1]}
          {partialMonth ? ` · ${partialMonth} to date` : ""}
        </span>
      </div>
    </div>
  );
}

function InfoCard({ title, children }: { title: string; children: React.ReactNode }) {
  return (
<div className="rounded-[var(--oh-radius)] border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 shadow-[var(--oh-shadow-card)]">
      <h3 className="mb-3 text-[13px] font-semibold text-[var(--oh-text)]">{title}</h3>
      {children}
    </div>
  );
}

function MetaRow({ label, value }: { label: string; value: React.ReactNode }) {
  return (
    <div className="flex border-b border-[var(--oh-border)] py-2.5 last:border-b-0">
      <span className="w-[120px] shrink-0 text-[13px] text-[var(--oh-muted)]">{label}</span>
      <span className="text-[13px] font-medium text-[var(--oh-text)]">{value}</span>
    </div>
  );
}

function ActivityTable({
  loading,
  error,
  empty,
  emptyText,
  onRetry,
  columns,
  rows,
}: {
  loading: boolean;
  error: string | null;
  empty: boolean;
  emptyText: string;
  onRetry: () => void;
  columns: { label: string; width?: string; align?: "left" | "right" | "center" }[];
  rows: React.ReactNode[][];
}) {
  return (
    <AsyncState loading={loading} error={error} empty={empty} emptyText={emptyText} onRetry={onRetry}>
      <ListTable columns={columns} rows={rows} defaultSort={{ column: 0, direction: "desc" }} />
    </AsyncState>
  );
}

function ProductRevisionPanel({
  revisions,
  loading,
  error,
  onRetry,
}: {
  revisions: ProductRevision[];
  loading: boolean;
  error: string | null;
  onRetry: () => void;
}) {
  return (
    <AsyncState
      loading={loading}
      error={error}
      empty={revisions.length === 0}
      emptyText="No revision history recorded for this product yet."
      onRetry={onRetry}
    >
      <ListTable
        columns={[
          { label: "Date", width: "w-[180px]" },
          { label: "User", width: "w-[140px]" },
          { label: "Action", width: "w-[120px]" },
          { label: "Details" },
        ]}
        rows={revisions.map((r) => [
          formatTimestamp(r.createdAt),
          display(r.userName),
          display(r.action),
          display(r.summary),
        ])}
        defaultSort={{ column: 0, direction: "desc" }}
      />
    </AsyncState>
  );
}

function ProductHomeReport({
  product,
  taxRateName,
  familyName,
  coreSupplierName,
  coreSupplierId,
  chart,
  cost,
}: {
  product: ProductDetail;
  taxRateName?: string;
  familyName?: string;
  coreSupplierName?: string;
  coreSupplierId?: string;
  chart: ActivityChart | null;
  cost: ProductCostProvenance | null;
}) {
  const router = useRouter();
  // Prefer the cost observed on received purchase lines; fall back to the catalogue value.
  const unitCost = cost?.effectiveCost ?? product.cost;
  const priceRows: React.ReactNode[][] = [];
  if (product.price != null) {
    priceRows.push([
      "Default Price",
      "1",
      money(product.price),
      money(unitCost),
      marginPct(product.price, unitCost),
    ]);
  }
  if (priceRows.length === 0) {
    priceRows.push(["Default Price", "1", "—", money(unitCost), "—"]);
  }

  const barcodeRows: React.ReactNode[][] =
    product.barcodes && product.barcodes.length > 0
      ? product.barcodes.map((b) => ["1", b.code])
      : [["1", "—"]];

  const { cases, items } = splitCasesItems(product.stockQuantity, product.caseQuantity);

  return (
    <div className="space-y-4">
      <InfoCard title="Sales & Purchases">
        <SalesPurchasesChart
          sales={chart?.sales?.length === 12 ? chart.sales : EMPTY_YEAR}
          purchases={chart?.purchases?.length === 12 ? chart.purchases : EMPTY_YEAR}
        />
      </InfoCard>

      <InfoCard title="Relevant Prices">
        <ListTable
          columns={[
            { label: "Source" },
            { label: "Quantity", width: "w-[90px]", align: "center" },
            { label: "Price", width: "w-[90px]", align: "right" },
            { label: "Cost", width: "w-[90px]", align: "right" },
            { label: "%", width: "w-[60px]", align: "right" },
          ]}
          rows={priceRows}
        />
        <div className="mt-3 border-t border-[var(--oh-border)] pt-2 text-xs text-[var(--oh-muted)]">
          {cost && cost.landedCost != null ? (
            <span>
              Cost from <strong className="font-medium text-[var(--oh-text-secondary)]">{cost.observationCount}</strong>{" "}
              received purchase line{cost.observationCount === 1 ? "" : "s"}
              {cost.observedAt ? ` · last seen ${formatCostDate(cost.observedAt)}` : ""}
              {cost.sampleUnits != null ? ` · ${Math.round(cost.sampleUnits).toLocaleString("en-AU")} units observed` : ""}
              {cost.catalogueCost != null && Math.abs(cost.catalogueCost - cost.landedCost) > 0.0005
                ? ` · catalogue ${money(cost.catalogueCost)}`
                : ""}
            </span>
          ) : (
            <span>Catalogue cost only — no received purchase line in the last 12 months.</span>
          )}
        </div>
      </InfoCard>

      <div className="grid gap-4 lg:grid-cols-2">
        <InfoCard title="Product Information">
          <MetaRow label="Case Quantity" value={product.caseQuantity ?? "—"} />
          <MetaRow label="Tax Rate" value={taxRateName ?? "—"} />
          <MetaRow label="ABV %" value={product.abv != null ? `${Number(product.abv).toFixed(1)}%` : "—"} />
          <MetaRow label="Volume" value={product.volumeMl != null ? `${product.volumeMl} ml` : "—"} />
          <MetaRow label="Region" value={product.region?.trim() || "—"} />
          <MetaRow label="Vintage" value={product.vintage?.trim() || "—"} />
          <MetaRow label="Category" value={product.categoryName ?? "—"} />
          <MetaRow label="Brand" value={product.brandName ?? "—"} />
          <MetaRow label="Family" value={familyName ?? "—"} />
        </InfoCard>

        <div className="space-y-4">
          <InfoCard title="Inventory">
            <div className="flex gap-8">
              <div>
                <div className="text-[28px] font-bold leading-none text-[var(--oh-text)]">{cases}</div>
                <div className="mt-1 text-[13px] text-[var(--oh-muted)]">Cases</div>
              </div>
              <div>
                <div className="text-[28px] font-bold leading-none text-[var(--oh-text)]">{items}</div>
                <div className="mt-1 text-[13px] text-[var(--oh-muted)]">Items</div>
              </div>
            </div>
          </InfoCard>

          <InfoCard title="Barcodes">
            <ListTable
              columns={[
                { label: "Quantity", width: "w-[90px]", align: "center" },
                { label: "Barcode" },
              ]}
              rows={barcodeRows}
            />
          </InfoCard>

          <InfoCard title="Core Supplier">
            {coreSupplierName ? (
              coreSupplierId ? (
                <button
                  type="button"
                  onClick={() => router.push(`/suppliers/${coreSupplierId}/edit`)}
                  className="text-[14px] font-medium text-[var(--oh-primary)] hover:underline"
                >
                  {coreSupplierName}
                </button>
              ) : (
                <p className="text-[14px] font-medium text-[var(--oh-text)]">{coreSupplierName}</p>
              )
            ) : coreSupplierId ? (
              <p className="text-[14px] text-[var(--oh-muted)]">Loading…</p>
            ) : (
              <p className="text-[14px] text-[var(--oh-muted)]">No supplier assigned</p>
            )}
          </InfoCard>
        </div>
      </div>
    </div>
  );
}

export function ProductViewPage({ productId }: { productId: string }) {
  const router = useRouter();
  const [nav, setNav] = useState<NavId>("home");
  const [showDeleteConfirm, setShowDeleteConfirm] = useState(false);
  const [deleteBusy, setDeleteBusy] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);

  const { data: product, loading, error, reload: reloadProduct } = useApi<ProductDetail>(
    productId ? `/api/products/${productId}` : null,
  );
  const taxRates = useApi<{ id: string; name: string }[]>("/api/tax-rates");
  const families = useApi<{ id: string; name: string }[]>("/api/classifications/family");
  const suppliers = useApi<{ items: { id: string; name: string }[] }>("/api/suppliers", {
    size: 200,
  });
  const revisions = useApiList<ProductRevision>(
    nav === "revision-history" ? `/api/products/${productId}/revisions` : null,
    { page: 1, size: 50 },
  );
  const chart = useApi<ActivityChart>(productId ? `/api/products/${productId}/activity-chart` : null);
  const costProvenance = useApi<ProductCostProvenance>(
    productId ? `/api/products/${productId}/cost` : null,
  );
  const sales = useApi<ProductSaleLine[]>(
    nav === "sales-history" || nav === "sales-summary" ? `/api/products/${productId}/sales` : null,
  );
  const purchases = useApi<ProductOrderLine[]>(
    nav === "purchase-history" ? `/api/products/${productId}/purchases` : null,
  );
  const transfers = useApi<ProductOrderLine[]>(
    nav === "transfer-history" ? `/api/products/${productId}/transfers` : null,
  );
  const inventoryLog = useApi<InventoryEvent[]>(
    nav === "inventory-log" ? `/api/products/${productId}/inventory-log` : null,
  );
  const offers = useApi<ShopfrontOffers>(
    nav === "promotions" ? `/api/products/${productId}/shopfront-offers` : null,
  );

  const coreSupplierIdRaw = product?.supplierIds?.[0];
  const coreSupplierId =
    coreSupplierIdRaw !== undefined && coreSupplierIdRaw !== null
      ? String(coreSupplierIdRaw)
      : undefined;
  const coreSupplierName = coreSupplierId
    ? suppliers.data?.items?.find((s) => String(s.id) === coreSupplierId)?.name
    : undefined;

  const taxRateName = taxRates.data?.find((t) => String(t.id) === String(product?.taxRateId))?.name;
  const familyName = families.data?.find((f) => String(f.id) === String(product?.familyId))?.name;

  async function confirmDelete() {
    setDeleteBusy(true);
    setActionError(null);
    try {
      await api.del(`/api/products/${productId}`);
      router.push("/products");
    } catch (e) {
      setShowDeleteConfirm(false);
      setActionError(e instanceof Error ? e.message : "Failed to delete product");
      setDeleteBusy(false);
    }
  }

  const meta = [
    product?.barcodes?.[0]?.code ? `SKU ${product.barcodes[0].code}` : null,
    product?.categoryName?.trim() || null,
    product?.status ? product.status.charAt(0) + product.status.slice(1).toLowerCase() : null,
  ].filter(Boolean).join(" · ");

  return (
    <div className="flex h-full min-h-0 flex-col overflow-hidden bg-[var(--oh-surface)] font-sans">
      <header className="shrink-0 border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
        <div className="px-4 pt-1.5 md:px-6">
          <button
            type="button"
            onClick={() => router.push("/products")}
            className="-ml-1.5 inline-flex min-h-9 items-center gap-1.5 rounded-md px-1.5 text-xs font-medium text-[var(--oh-muted)] transition-colors hover:text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
          >
            <ArrowLeftIcon size={14} />
            Products
          </button>
        </div>
        <div className="flex flex-wrap items-start justify-between gap-3 px-4 pb-3 md:px-6">
          <div className="min-w-0">
            <h1 className="truncate text-xl font-semibold tracking-tight text-[var(--oh-text)]">
              {loading ? "Loading…" : product?.name ?? "Product report"}
            </h1>
            {meta ? <p className="mt-0.5 truncate text-[13px] text-[var(--oh-muted)]">{meta}</p> : null}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() => router.push(`/products/${productId}/edit`)}
              className="inline-flex min-h-10 items-center gap-1.5 rounded-lg bg-[var(--oh-primary)] px-3.5 text-sm font-semibold text-white transition-colors hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
            >
              <EditIcon size={15} />
              Edit product
            </button>
            <button
              type="button"
              onClick={() => setShowDeleteConfirm(true)}
              disabled={deleteBusy}
              className="inline-flex min-h-10 items-center gap-1.5 rounded-lg border border-[var(--oh-danger)] bg-[var(--oh-surface-elevated)] px-3.5 text-sm font-semibold text-[var(--oh-danger)] transition-colors hover:bg-[var(--oh-tile-red-bg)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-danger)] disabled:opacity-60"
            >
              <DeleteIcon size={15} />
              Delete
            </button>
          </div>
        </div>
      </header>

      <AsyncState loading={loading} error={error} empty={false} onRetry={reloadProduct}>
        {product && (
          <div className="flex min-h-0 flex-1 flex-col lg:flex-row">
            <main className="order-last min-h-0 min-w-0 flex-1 overflow-auto p-4 sm:p-6 lg:order-first">
              <AsyncDependencyNotice
                dependencies={[
                  { label: "Tax rates", error: taxRates.error, loading: taxRates.loading, onRetry: taxRates.reload },
                  { label: "Families", error: families.error, loading: families.loading, onRetry: families.reload },
                  { label: "Suppliers", error: suppliers.error, loading: suppliers.loading, onRetry: suppliers.reload },
                ]}
              />
              {nav === "home" && chart.error && (
                <div role="alert" aria-live="assertive" className="mb-4 rounded-lg border border-[var(--oh-tile-red-border)] bg-[var(--oh-tile-red-bg)] px-4 py-3 text-sm text-[var(--oh-tile-red-text)]">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span>Sales and purchases chart: {chart.error}</span>
                    <button
                      type="button"
                      onClick={chart.reload}
className="min-h-9 rounded-md border border-[var(--oh-tile-red-border)] bg-[var(--oh-surface-elevated)] px-3 py-1.5 text-xs font-semibold text-[var(--oh-danger-text)] hover:bg-[var(--oh-tile-red-bg)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-danger)]"
                    >
                      Retry chart
                    </button>
                  </div>
                </div>
              )}
              {nav === "home" && (
                <ProductHomeReport
                  product={product}
                  taxRateName={taxRateName}
                  familyName={familyName}
                  coreSupplierName={coreSupplierName}
                  coreSupplierId={coreSupplierId}
                  chart={chart.data}
                  cost={costProvenance.data}
                />
              )}
              {nav === "sales-summary" && (
                <div className="space-y-4">
                  <InfoCard title="Sales & Purchases">
                    <SalesPurchasesChart
                      sales={chart.data?.sales?.length === 12 ? chart.data.sales : EMPTY_YEAR}
                      purchases={chart.data?.purchases?.length === 12 ? chart.data.purchases : EMPTY_YEAR}
                    />
                  </InfoCard>
                  <ActivityTable
                    loading={sales.loading}
                    error={sales.error}
                    empty={(sales.data ?? []).length === 0}
                    emptyText="No sales recorded for this product yet."
                    onRetry={sales.reload}
                    columns={[
                      { label: "Date", width: "w-[180px]" },
                      { label: "Invoice" },
                      { label: "Qty", align: "right" },
                      { label: "Amount", align: "right" },
                    ]}
                    rows={(sales.data ?? []).map((row) => [
                      formatTimestamp(row.soldAt),
                      display(row.invoiceId),
                      String(row.quantity ?? 0),
                      money(row.totalPrice),
                    ])}
                  />
                </div>
              )}
              {nav === "sales-history" && (
                <ActivityTable
                  loading={sales.loading}
                  error={sales.error}
                  empty={(sales.data ?? []).length === 0}
                  emptyText="No sales recorded for this product yet."
                  onRetry={sales.reload}
                  columns={[
                    { label: "Date", width: "w-[180px]" },
                    { label: "Invoice" },
                    { label: "User" },
                    { label: "Qty", align: "right" },
                    { label: "Unit Price", align: "right" },
                    { label: "Amount", align: "right" },
                  ]}
                  rows={(sales.data ?? []).map((row) => [
                    formatTimestamp(row.soldAt),
                    display(row.invoiceId),
                    display(row.userName),
                    String(row.quantity ?? 0),
                    money(row.unitPrice),
                    money(row.totalPrice),
                  ])}
                />
              )}
              {nav === "purchase-history" && (
                <ActivityTable
                  loading={purchases.loading}
                  error={purchases.error}
                  empty={(purchases.data ?? []).length === 0}
                  emptyText="No purchases recorded for this product yet."
                  onRetry={purchases.reload}
                  columns={[
                    { label: "Date", width: "w-[180px]" },
                    { label: "Invoice" },
                    { label: "Status" },
                    { label: "Qty", align: "right" },
                    { label: "Unit Cost", align: "right" },
                  ]}
                  rows={(purchases.data ?? []).map((row) => [
                    formatTimestamp(row.occurredAt),
                    display(row.invoiceNumber || row.reference),
                    display(row.status),
                    String(row.quantity ?? 0),
                    money(row.unitCost),
                  ])}
                />
              )}
              {nav === "transfer-history" && (
                <ActivityTable
                  loading={transfers.loading}
                  error={transfers.error}
                  empty={(transfers.data ?? []).length === 0}
                  emptyText="No transfers recorded for this product yet."
                  onRetry={transfers.reload}
                  columns={[
                    { label: "Date", width: "w-[180px]" },
                    { label: "Reference" },
                    { label: "Status" },
                    { label: "Qty", align: "right" },
                  ]}
                  rows={(transfers.data ?? []).map((row) => [
                    formatTimestamp(row.occurredAt),
                    display(row.reference || row.invoiceNumber),
                    display(row.status),
                    String(row.quantity ?? 0),
                  ])}
                />
              )}
              {nav === "promotions" && (
                <InfoCard title="Shopfront offers">
                  <p className="mb-3 text-sm text-[var(--oh-muted)]">
                    Reference prices from Shopfront. Confirm the price in Orithos before quoting a customer.
                  </p>
                  <AsyncState loading={offers.loading} error={offers.error} empty={false} onRetry={offers.reload}>
                    {offers.data?.items.length === 0 && <p className="text-sm">No current single-product fixed-total offers were found in Shopfront.</p>}
                    {offers.data && offers.data.items.length > 0 && (
                      <ul className="divide-y divide-[var(--oh-border)]">
                        {offers.data.items.map((offer) => (
                          <li key={JSON.stringify(offer)} className="py-3 text-sm">
                            <p className="font-semibold">{offer.name}</p>
                            <p>{offer.requiredUnits} units for {offerMoney.format(offer.total)}</p>
                            <p className="text-[var(--oh-muted)]">
                              {offer.startsAt && <>Starts {formatStoreDateTime(offer.startsAt, offers.data?.timeZone)} · </>}
                              {offer.endsAt ? `Ends ${formatStoreDateTime(offer.endsAt, offers.data?.timeZone)}` : "No end date supplied"}
                            </p>
                            <p className="text-[var(--oh-muted)]">Synced {formatStoreDateTime(offer.syncedAt, offers.data?.timeZone)}</p>
                          </li>
                        ))}
                      </ul>
                    )}
                  </AsyncState>
                </InfoCard>
              )}
              {nav === "revision-history" && (
                <ProductRevisionPanel
                  revisions={revisions.items}
                  loading={revisions.loading}
                  error={revisions.error}
                  onRetry={revisions.reload}
                />
              )}
              {nav === "inventory-log" && (
                <ActivityTable
                  loading={inventoryLog.loading}
                  error={inventoryLog.error}
                  empty={(inventoryLog.data ?? []).length === 0}
                  emptyText="No inventory movements recorded for this product yet."
                  onRetry={inventoryLog.reload}
                  columns={[
                    { label: "Date", width: "w-[180px]" },
                    { label: "Type" },
                    { label: "Reference" },
                    { label: "Qty Change", align: "right" },
                  ]}
                  rows={(inventoryLog.data ?? []).map((row) => [
                    formatTimestamp(row.occurredAt),
                    display(row.type),
                    display(row.reference),
                    String(row.quantity ?? 0),
                  ])}
                />
              )}
            </main>

            <aside className="order-first shrink-0 border-b border-[var(--oh-border)] bg-[var(--oh-surface)] lg:order-last lg:w-[268px] lg:border-b-0 lg:border-l">
              <nav
                aria-label="Product sections"
                className="flex shrink-0 gap-1 overflow-x-auto px-2 pb-2 pt-2 lg:flex-1 lg:flex-col lg:space-y-0.5 lg:px-3 lg:py-3"
              >
                {NAV.map(({ id, label, description, Icon }) => {
                  const active = nav === id;
                  return (
                    <button
                      key={id}
                      type="button"
                      onClick={() => setNav(id)}
                      aria-pressed={active}
                      className={cn(
                        "relative flex min-h-11 w-auto shrink-0 items-center gap-2 rounded-md px-3 py-2 text-left outline-none transition-colors focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] lg:w-full lg:items-start lg:gap-2.5 lg:py-3",
                        active
                          ? "bg-[var(--oh-surface-elevated)] text-[var(--oh-primary)] shadow-sm"
                          : "text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface-muted)]",
                      )}
                    >
                      {active && (
                        <span className="absolute bottom-0 left-2 right-2 h-[3px] rounded-t bg-[var(--oh-primary)] lg:bottom-2 lg:left-0 lg:right-auto lg:top-2 lg:h-auto lg:w-[3px] lg:rounded-r lg:rounded-t-none" />
                      )}
                      <Icon
                        size={16}
                        className={cn("shrink-0 lg:mt-0.5", active && "text-[var(--oh-primary)]")}
                        strokeWidth={1.75}
                      />
                      <div className="min-w-0">
                        <div className={cn("whitespace-nowrap text-[13px] font-semibold lg:whitespace-normal", active && "text-[var(--oh-primary)]")}>
                          {label}
                        </div>
                        <div className="mt-0.5 hidden text-[13px] leading-snug text-[var(--oh-muted)] lg:block">
                          {description}
                        </div>
                      </div>
                    </button>
                  );
                })}
              </nav>
            </aside>
          </div>
        )}
      </AsyncState>

      <ConfirmDialog
        open={showDeleteConfirm}
        title="Delete Product"
        message={
          product
            ? `Are you sure you want to delete "${product.name}"? This action cannot be undone.`
            : "Are you sure you want to delete this product?"
        }
        confirmLabel="Delete"
        cancelLabel="Cancel"
        busy={deleteBusy}
        onConfirm={() => void confirmDelete()}
        onCancel={() => {
          if (!deleteBusy) setShowDeleteConfirm(false);
        }}
      />
      <AlertDialog
        open={actionError !== null}
        title="Delete failed"
        message={actionError ?? ""}
        variant="danger"
        onClose={() => setActionError(null)}
      />
    </div>
  );
}
