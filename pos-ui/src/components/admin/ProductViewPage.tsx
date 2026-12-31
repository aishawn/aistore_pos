"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { api } from "@/lib/api";
import { useApi, useApiList } from "@/hooks/useApi";
import { AsyncState } from "@/components/admin/AsyncState";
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
  userName?: string | null;
  beforeQuantity?: number | null;
  afterQuantity?: number | null;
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

/** One row of the Relevant Prices table, with quantity-total figures like Shopfront. */
interface PriceDisplayRow {
  key: string;
  source: string;
  quantity: number;
  price: number | null;
  cost: number | null;
  margin: string;
}

const EMPTY_YEAR = [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0];

const NAV: { id: NavId; label: string; Icon: typeof LineChartIcon }[] = [
  { id: "home", label: "Home", Icon: LineChartIcon },
  { id: "sales-summary", label: "Sales Summary", Icon: LineChartIcon },
  { id: "sales-history", label: "Sales History", Icon: ReceiptIcon },
  { id: "purchase-history", label: "Purchase History", Icon: TruckIcon },
  { id: "transfer-history", label: "Transfer History", Icon: TransferIcon },
  { id: "promotions", label: "Promotions", Icon: ClipboardIcon },
  { id: "revision-history", label: "Revision History", Icon: RefreshIcon },
  { id: "inventory-log", label: "Inventory Log", Icon: WarehouseIcon },
];

const NAV_IDS = new Set<string>(NAV.map((item) => item.id));

const MONTHS = ["Jul", "Aug", "Sep", "Oct", "Nov", "Dec", "Jan", "Feb", "Mar", "Apr", "May", "Jun"];

function money(x?: number | null) {
  if (x === null || x === undefined) return "—";
  return `$${Number(x).toFixed(2)}`;
}

/** Shopfront-style inventory quantity, e.g. "3 Cases 20 Items" or "0 Cases -4 Items". */
function formatStockQuantity(value: number | null | undefined, caseQuantity: number | null | undefined) {
  if (value === null || value === undefined) return "—";
  const quantity = Number(value);
  if (!Number.isFinite(quantity)) return "—";
  if (!caseQuantity || caseQuantity <= 0) return `${quantity} Items`;
  const cases = Math.trunc(quantity / caseQuantity);
  const items = quantity - cases * caseQuantity;
  const caseWord = Math.abs(cases) === 1 ? "Case" : "Cases";
  const itemWord = Math.abs(items) === 1 ? "Item" : "Items";
  return `${cases} ${caseWord} ${items} ${itemWord}`;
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

/** Shopfront margin: (price − cost) / price, rounded to two decimal places. */
function marginPct(price?: number | null, cost?: number | null) {
  if (price == null || cost == null || price === 0) return "—";
  return `${(((price - cost) / price) * 100).toFixed(2)}%`;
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
    <section className="rounded-[var(--oh-radius)] border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-4 shadow-[var(--oh-shadow-card)]">
      <h3 className="mb-3 text-[13px] font-semibold text-[var(--oh-text)]">{title}</h3>
      {children}
    </section>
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
  rowSortValues,
}: {
  loading: boolean;
  error: string | null;
  empty: boolean;
  emptyText: string;
  onRetry: () => void;
  columns: { label: string; width?: string; align?: "left" | "right" | "center" }[];
  rows: React.ReactNode[][];
  rowSortValues?: (string | number | null | undefined)[][];
}) {
  return (
    <div className="overflow-hidden rounded-[var(--oh-radius)] border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)] [&_[role=rowgroup]>[role=row]:last-child]:border-b-0">
      <AsyncState loading={loading} error={error} empty={empty} emptyText={emptyText} onRetry={onRetry}>
        <ListTable columns={columns} rows={rows} rowSortValues={rowSortValues} defaultSort={{ column: 0, direction: "desc" }} />
      </AsyncState>
    </div>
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
  cost,
}: {
  product: ProductDetail;
  cost: ProductCostProvenance | null;
}) {
  const router = useRouter();
  // Relevant Prices uses the Shopfront-synced catalogue unit cost (product.cost),
  // the same figure Shopfront multiplies by quantity for its Cost column.
  const unitCost = product.cost ?? cost?.effectiveCost ?? null;
  const unitCostSource = product.cost != null ? "Shopfront catalogue" : cost?.effectiveCost != null ? "recorded purchase cost" : null;

  const tiers = (product.prices ?? [])
    .filter((tier) => tier != null && tier.price != null && Number.isFinite(Number(tier.price)))
    .map((tier, index) => {
      const rawQuantity = Number(tier.quantity ?? 1);
      const quantity = Number.isFinite(rawQuantity) && rawQuantity > 0 ? rawQuantity : 1;
      return {
        key: String(tier.id ?? `${index}-${quantity}`),
        source: tier.priceSetName?.trim() || "Default Price",
        quantity,
        unitPrice: Number(tier.price),
      };
    })
    .sort((a, b) => a.quantity - b.quantity);

  // Older saved products may not have price-tier rows yet; fall back to the shelf price.
  if (tiers.length === 0 && product.price != null) {
    tiers.push({ key: "default", source: "Default Price", quantity: 1, unitPrice: Number(product.price) });
  }

  const priceRows: PriceDisplayRow[] = tiers.map((tier) => {
    const totalPrice = tier.unitPrice * tier.quantity;
    const totalCost = unitCost != null ? unitCost * tier.quantity : null;
    return {
      key: tier.key,
      source: tier.source,
      quantity: tier.quantity,
      price: totalPrice,
      cost: totalCost,
      margin: marginPct(totalPrice, totalCost),
    };
  });
  if (priceRows.length === 0) {
    priceRows.push({ key: "none", source: "Default Price", quantity: 1, price: null, cost: null, margin: "—" });
  }

  const barcodes = product.barcodes ?? [];
  const { cases, items } = splitCasesItems(product.stockQuantity, product.caseQuantity);
  const coreSupplierId = product.coreSupplierId != null
    ? String(product.coreSupplierId)
    : product.supplierIds?.[0] != null
      ? String(product.supplierIds[0])
      : undefined;
  const coreSupplierName = product.coreSupplierName?.trim() || undefined;

  return (
    <div className="space-y-4">
      <InfoCard title="Relevant Prices">
        <div className="overflow-x-auto rounded-[var(--oh-radius)] border border-[var(--oh-border)]">
          <table className="w-full border-collapse text-sm">
            <caption className="sr-only">Relevant prices, costs and margins</caption>
            <thead>
              <tr className="border-b border-[var(--oh-border)] bg-[var(--oh-surface-muted)]">
                <th scope="col" className="px-3 py-2.5 text-left text-[13px] font-semibold text-[var(--oh-text)]">Source</th>
                <th scope="col" className="w-[96px] px-3 py-2.5 text-center text-[13px] font-semibold text-[var(--oh-text)]">Quantity</th>
                <th scope="col" className="w-[110px] px-3 py-2.5 text-right text-[13px] font-semibold text-[var(--oh-text)]">Price</th>
                <th scope="col" className="w-[110px] px-3 py-2.5 text-right text-[13px] font-semibold text-[var(--oh-text)]">Cost</th>
                <th scope="col" className="w-[84px] px-3 py-2.5 text-right text-[13px] font-semibold text-[var(--oh-text)]">%</th>
              </tr>
            </thead>
            <tbody>
              {priceRows.map((row) => (
                <tr key={row.key} className="border-b border-[var(--oh-border)] last:border-b-0">
                  <td className="px-3 py-3 text-left font-medium text-[var(--oh-text)]">{row.source}</td>
                  <td className="px-3 py-3 text-center tabular-nums text-[var(--oh-text-secondary)]">{row.quantity.toLocaleString("en-AU")}</td>
                  <td className="px-3 py-3 text-right font-semibold tabular-nums text-[var(--oh-text)]">{money(row.price)}</td>
                  <td className="bg-[var(--oh-surface-muted)] px-3 py-3 text-right tabular-nums text-[var(--oh-text-secondary)]">{money(row.cost)}</td>
                  <td className="px-3 py-3 text-right tabular-nums text-[var(--oh-text)]">{row.margin}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <div className="mt-3 flex flex-wrap items-center justify-between gap-x-4 gap-y-1 border-t border-[var(--oh-border)] pt-2 text-xs text-[var(--oh-muted)]">
          <span>
            {unitCost != null && unitCostSource
              ? `Cost = ${money(unitCost)} per unit (${Number(unitCost).toFixed(4)} unrounded, ${unitCostSource}) × quantity. % = (price − cost) ÷ price, 2 decimal places — same as Shopfront.`
              : "Unit cost unavailable — cost and margin cannot be calculated for this product."}
          </span>
          {cost && cost.landedCost != null ? (
            <span>
              Landed cost {money(cost.landedCost)} from {cost.observationCount} received purchase line{cost.observationCount === 1 ? "" : "s"}
              {cost.observedAt ? ` · last seen ${formatCostDate(cost.observedAt)}` : ""}
              {cost.sampleUnits != null ? ` · ${Math.round(cost.sampleUnits).toLocaleString("en-AU")} units observed` : ""}
            </span>
          ) : null}
        </div>
      </InfoCard>

      <div className="grid items-start gap-4 lg:grid-cols-2">
        <InfoCard title="Product Information">
          <MetaRow label="Case Quantity" value={product.caseQuantity ?? "—"} />
          <MetaRow label="Tax Rate" value={product.taxRateName?.trim() || "—"} />
          <MetaRow label="Category" value={product.categoryName?.trim() || "—"} />
          <MetaRow label="Brand" value={product.brandName?.trim() || "—"} />
          <MetaRow label="Family" value={product.familyName?.trim() || "—"} />
          <MetaRow label="ABV %" value={product.abv != null ? `${Number(product.abv).toFixed(1)}%` : "—"} />
          <MetaRow label="Volume" value={product.volumeMl != null ? `${product.volumeMl} ml` : "—"} />
          <MetaRow label="Region" value={product.region?.trim() || "—"} />
          <MetaRow label="Vintage" value={product.vintage?.trim() || "—"} />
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
            {product.caseQuantity != null && product.caseQuantity > 0 ? (
              <p className="mt-3 text-xs text-[var(--oh-muted)]">
                {Number(product.stockQuantity ?? 0).toLocaleString("en-AU")} units on hand · {product.caseQuantity} per case
              </p>
            ) : null}
          </InfoCard>

          <InfoCard title="Barcodes">
            {barcodes.length > 0 ? (
              <ListTable
                columns={[
                  { label: "Quantity", width: "w-[90px]", align: "center" },
                  { label: "Barcode" },
                ]}
                rows={barcodes.map((barcode) => ["1", barcode.code || "—"])}
                tableMinWidth={0}
              />
            ) : (
              <p className="text-sm text-[var(--oh-muted)]">No barcodes recorded for this product.</p>
            )}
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
  const [nav, setNavState] = useState<NavId>("home");
  const [showDeleteConfirm, setShowDeleteConfirm] = useState(false);
  const [deleteBusy, setDeleteBusy] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);

  // Keep the active section in the URL (?tab=...) so refresh, deep links and
  // returning from Edit land on the same report.
  useEffect(() => {
    const tab = new URLSearchParams(window.location.search).get("tab");
    if (tab && NAV_IDS.has(tab)) setNavState(tab as NavId);
  }, []);

  function selectNav(id: NavId) {
    setNavState(id);
    const url = new URL(window.location.href);
    if (id === "home") url.searchParams.delete("tab");
    else url.searchParams.set("tab", id);
    window.history.replaceState(window.history.state, "", `${url.pathname}${url.search}${url.hash}`);
  }

  const { data: product, loading, error, reload: reloadProduct } = useApi<ProductDetail>(
    productId ? `/api/products/${productId}` : null,
  );
  const revisions = useApiList<ProductRevision>(
    nav === "revision-history" ? `/api/products/${productId}/revisions` : null,
    { page: 1, size: 50 },
  );
  const chart = useApi<ActivityChart>(
    nav === "sales-summary" && productId ? `/api/products/${productId}/activity-chart` : null,
  );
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
              {nav === "home" && <ProductHomeReport product={product} cost={costProvenance.data} />}
              {nav === "sales-summary" && (
                <div className="space-y-4">
                  <InfoCard title="Sales & Purchases">
                    <AsyncState loading={chart.loading} error={chart.error} empty={false} onRetry={chart.reload}>
                      <SalesPurchasesChart
                        sales={chart.data?.sales?.length === 12 ? chart.data.sales : EMPTY_YEAR}
                        purchases={chart.data?.purchases?.length === 12 ? chart.data.purchases : EMPTY_YEAR}
                      />
                    </AsyncState>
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
                    rowSortValues={(sales.data ?? []).map((row) => [row.soldAt ?? ""])}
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
                  rowSortValues={(sales.data ?? []).map((row) => [row.soldAt ?? ""])}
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
                  rowSortValues={(purchases.data ?? []).map((row) => [row.occurredAt ?? ""])}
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
                  rowSortValues={(transfers.data ?? []).map((row) => [row.occurredAt ?? ""])}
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
                    { label: "Date", width: "w-[160px]" },
                    { label: "Event", width: "w-[76px]" },
                    { label: "Reference", width: "w-[110px]" },
                    { label: "Before" },
                    { label: "Changed" },
                    { label: "After" },
                    { label: "User" },
                    { label: "Case Qty", align: "right" },
                    { label: "Cost", align: "right" },
                  ]}
                  rows={(inventoryLog.data ?? []).map((row) => [
                    formatTimestamp(row.occurredAt),
                    display(row.type === "Purchase" ? "Order" : row.type),
                    display(row.reference),
                    formatStockQuantity(row.beforeQuantity, product.caseQuantity),
                    formatStockQuantity(row.quantity, product.caseQuantity),
                    formatStockQuantity(row.afterQuantity, product.caseQuantity),
                    display(row.userName),
                    product.caseQuantity != null ? String(product.caseQuantity) : "—",
                    money(product.cost),
                  ])}
                  rowSortValues={(inventoryLog.data ?? []).map((row) => [row.occurredAt ?? ""])}
                />
              )}
            </main>

            <aside className="order-first flex min-h-0 shrink-0 flex-col border-b border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] lg:order-last lg:w-[268px] lg:border-b-0 lg:border-l">
              <nav
                aria-label="Product sections"
                className="flex shrink-0 gap-1 overflow-x-auto px-2 py-2 lg:min-h-0 lg:flex-1 lg:flex-col lg:space-y-0.5 lg:overflow-x-hidden lg:overflow-y-auto lg:px-3 lg:py-3"
              >
                {NAV.map(({ id, label, Icon }) => {
                  const active = nav === id;
                  return (
                    <button
                      key={id}
                      type="button"
                      onClick={() => selectNav(id)}
                      aria-pressed={active}
                      aria-current={active ? "page" : undefined}
                      className={cn(
                        "relative flex min-h-11 w-auto shrink-0 items-center gap-2 rounded-md px-3 py-2 text-left outline-none transition-colors focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] lg:w-full lg:gap-2.5 lg:py-2.5",
                        active
                          ? "bg-[var(--oh-orange-light)] text-[var(--oh-primary)]"
                          : "text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface)]",
                      )}
                    >
                      {active && (
                        <span className="absolute bottom-0 left-2 right-2 h-[3px] rounded-t bg-[var(--oh-primary)] lg:bottom-2 lg:left-0 lg:right-auto lg:top-2 lg:h-auto lg:w-[3px] lg:rounded-r lg:rounded-t-none" />
                      )}
                      <Icon
                        size={16}
                        className={cn("shrink-0", active && "text-[var(--oh-primary)]")}
                        strokeWidth={1.75}
                      />
                      <div className={cn("min-w-0 whitespace-nowrap text-[13px] font-semibold", active && "text-[var(--oh-primary)]")}>
                        {label}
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
