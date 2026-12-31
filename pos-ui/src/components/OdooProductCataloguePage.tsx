"use client";
import { clearNativeReadCache } from "@/lib/native-read-cache";

import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { groupCategories } from "@/lib/category-groups";
import { createPortal } from "react-dom";
import { useRouter, useSearchParams } from "next/navigation";
import { AlertCircle, ArrowDown, ArrowUp, ArrowUpDown, Check, Download, Eye, FileUp, GitMerge, LoaderCircle, PackageSearch, Pencil, Plus, Printer, RefreshCw, Search, SlidersHorizontal, Trash2, X } from "lucide-react";
import {
  createRetailProduct,
  deleteRetailProduct,
  getRetailPosBootstrap,
  getProductFilterOptions,
  getOrithosSession,
  importRetailProducts,
  RetailApiError,
  searchRetailRecords,
  updateRetailProduct,
  type RetailPosCategoryRecord,
  type RetailPage,
  type RetailProductRecord,
  type ProductCatalogueFilters,
  type ProductFilterOptions,
} from "@/lib/retail-api";
import { formatStoreEpoch } from "@/lib/retail-date";
import { ReportColumnChooser } from "@/components/admin/ReportColumnChooser";
import { exportStoreProductsCsv } from "@/lib/product-export";
import { parseProductCsv, type ProductImportRow } from "@/lib/product-csv";
import { useAuth } from "@/lib/auth";
import { StockWorkspaceDialog } from "@/components/admin/StockWorkspaceDialog";
import { StockListPage } from "@/components/admin/StockListPage";
import { CostReconciliationPanel } from "@/components/CostReconciliationPanel";
import { ClassificationsPanel } from "@/components/admin/ClassificationsPanel";
import { FilterMultiSelect } from "@/components/admin/FilterMultiSelect";
import { OdooStocktakePanel } from "@/components/admin/OdooStocktakePanel";
import { useDialogFocus } from "@/hooks/useDialogFocus";
import { useShopfrontSyncRefresh } from "@/hooks/useShopfrontSyncRefresh";
import { ShopfrontInventorySummary } from "@/components/ShopfrontSourceSections";
import { ProductImage } from "@/components/ProductImage";
import { Sparkline } from "@/components/admin/Sparkline";
import { prepareProductImage } from "@/lib/product-image";
import { CATALOGUE_VIEWS, type CatalogueView } from "@/lib/product-catalogue";
import { CatalogueIssues, CataloguePrice } from "@/components/admin/CatalogueProductDetails";
import {
  friendlyProductName,
  truncateSku,
} from "@/lib/product-display-name";
import { type InventorySort, type InventoryDirection, type InventoryTotals } from "@/lib/inventory-report";
import { shopfrontCostDisplayState, shopfrontCostPresentation, shopfrontCostValue } from "@/lib/shopfront-cost";
import {
  clearProductsInventoryReturnState,
  readProductsInventoryReturnState,
  saveProductsInventoryReturnState,
} from "@/lib/products-inventory-return";

const PAGE_SIZE = 40;
const PRODUCT_STATUS_OPTIONS = [
  { value: "ACTIVE", label: "Active" },
  { value: "NOT_SELLING", label: "Not Selling" },
  { value: "NOT_PURCHASING", label: "Not Purchasing" },
  { value: "NOT_ACTIVE", label: "Inactive" },
] as const;
const ALL_PRODUCT_STATUSES = PRODUCT_STATUS_OPTIONS.map((option) => option.value);

// Shopfront hides lookup options that no product uses; mirror that so the
// dropdowns describe the catalogue instead of every leftover lookup row.
function facetSelectOptions(options: ProductFilterOptions[keyof ProductFilterOptions]): { value: string; label: string }[] {
  return (options ?? [])
    .filter((option) => option.productCount == null || option.productCount > 0)
    .map((option) => ({ value: option.id, label: option.name }));
}

// Shopfront's Products → More Filters "Type" and tax-rate dropdowns list the
// whole fixed lookup, not just the values that currently have products. Mirror
// those lists (labels and order) so both systems show the same choices.
const SHOPFRONT_TYPE_OPTIONS = [
  { value: "NORMAL", label: "Normal" },
  { value: "BASKET", label: "Basket" },
  { value: "PACKAGE", label: "Package" },
  { value: "COMPONENT", label: "Component" },
  { value: "VOUCHER", label: "EFTPOS Refund Item" },
] as const;
const SHOPFRONT_TAX_RATE_OPTIONS = [
  "0.0% GST",
  "1.9% GST",
  "10.0% GST",
  "10.1% GST",
  "132.4% GST",
  "132.5% GST",
  "132.7% GST",
  "132.8% GST",
  "132.9% GST",
  "133.0% GST",
  "2.5% GST",
  "239.9% GST",
  "240.7% GST",
  "9.9% GST",
  "Excluding GST",
  "GST",
] as const;

// The product query filters by outlet tax_rate id, so map each Shopfront label
// to the matching local lookup row. Labels without a local row get their own
// negative sentinel id (no tax_rate row has one): the option stays selectable and
// distinct in the dropdown, and the query returns an empty result set for it.
function shopfrontTaxRateOptions(options: ProductFilterOptions["taxRates"]): { value: string; label: string }[] {
  const idByName = new Map((options ?? []).map((option) => [option.name.trim().toLowerCase(), option.id]));
  let missing = 0;
  return SHOPFRONT_TAX_RATE_OPTIONS.map((name) => ({
    value: idByName.get(name.toLowerCase()) ?? String(-(++missing)),
    label: name,
  }));
}

function productStatusBadge(product: RetailProductRecord) {
  const raw = String(product.shopfront_source_status || (product.active ? "ACTIVE" : "NOT_ACTIVE")).toUpperCase();
  const status = raw === "INACTIVE" || raw === "ARCHIVED" ? "NOT_ACTIVE" : raw;
  const label = PRODUCT_STATUS_OPTIONS.find((option) => option.value === status)?.label ?? status;
  const activeTone = status === "ACTIVE";
  const inactiveTone = status === "NOT_ACTIVE";
  return (
    <span className={`rounded-full px-2.5 py-1 text-xs font-medium ${activeTone ? "bg-emerald-50 text-emerald-800" : inactiveTone ? "bg-slate-100 text-slate-600" : "bg-amber-50 text-amber-900"}`}>
      {label}
    </span>
  );
}

const INVENTORY_COLUMNS = [
  { key: "product", label: "Product" }, { key: "category", label: "Category" }, { key: "cost", label: "Cost" },
  { key: "barcode", label: "Barcode" }, { key: "sku", label: "SKU" },
  { key: "quantity", label: "Inventory" }, { key: "odoo_quantity", label: "Orithos inventory" }, { key: "unit", label: "Unit" },
  { key: "price", label: "Sale price" }, { key: "pos", label: "POS" },
] as const;
const money = (amount: number) => new Intl.NumberFormat("en-AU", { style: "currency", currency: "AUD" }).format(amount);
const quantity = (amount: number) => new Intl.NumberFormat("en-AU", { maximumFractionDigits: 2 }).format(amount);

function performanceSourceLabel(source?: string | null) {
  if (!source || source === "Shopfront" || source === "Odoo") return "Orithos";
  return source;
}

function ShopfrontCostDetails({ product, showOdooCost = true, compact = false }: { product: RetailProductRecord; showOdooCost?: boolean; compact?: boolean }) {
  const sourceCost = shopfrontCostValue(product.shopfront_cost);
  const caseQuantity = typeof product.shopfront_case_quantity === "number" && product.shopfront_case_quantity > 0 ? product.shopfront_case_quantity : null;
  const status = product.shopfront_cost_status ?? (product.shopfront_data_status !== "available" ? "unavailable" : sourceCost === null ? "missing" : "available");
  const displayState = shopfrontCostDisplayState(status, sourceCost);
  const percentageCost = product.shopfront_cost_percentage === true;
  const presentation = shopfrontCostPresentation(sourceCost, caseQuantity, percentageCost);
  const hasOrithosCost = typeof product.standard_price === "number" && Number.isFinite(product.standard_price);
  const tierCost = catalogueTierCostText(product);
  const mainCost = tierCost ?? (displayState === "restricted" ? "Cost access restricted" : displayState === "unavailable" ? "Cost unavailable" : displayState === "missing" ? "No cost recorded" : percentageCost ? `${quantity(sourceCost!)}% of sell price` : caseQuantity && caseQuantity > 1 ? `${money(sourceCost!)} / pack ${quantity(caseQuantity)}` : money(sourceCost!));
  return <>
    <span className="block font-medium text-[var(--oh-text)]" title={compact && sourceCost !== null ? percentageCost ? `${quantity(sourceCost)}% of sell price` : `${money(sourceCost)}${caseQuantity ? ` / pack ${quantity(caseQuantity)}` : " · pack size unavailable"}` : undefined}>{mainCost}</span>
    {!compact && sourceCost !== null && <span className="mt-0.5 block text-[11px] text-[var(--oh-text-secondary)]" title={percentageCost ? "Shopfront cost percentage of sell price" : "Shopfront current local case cost; tax basis from store records"}>{percentageCost ? "Shopfront percentage cost" : "Shopfront source cost"}</span>}
    {!compact && product.shopfront_source_updated_at && <span className="mt-0.5 block text-[11px] text-[var(--oh-muted)]">Shopfront updated {product.shopfront_source_updated_at}</span>}
    {!compact && product.shopfront_data_status === "available" && <span className="mt-0.5 block text-[11px] text-[var(--oh-text-secondary)]">Purchase tax (effective) {product.shopfront_purchase_tax_rate || "Unavailable"} · Retail tax {product.shopfront_retail_tax_rate || "Unavailable"}</span>}
    {!compact && presentation.unitEstimate !== null && <span className="block text-[11px] text-[var(--oh-muted)]">Derived estimate {money(presentation.unitEstimate)} / item</span>}
    {!compact && showOdooCost && status === "unavailable" && hasOrithosCost && <span className="mt-1 block text-[11px] text-[var(--oh-muted)]">Orithos cost is not verified against Shopfront</span>}
    {compact && status === "unavailable" && hasOrithosCost && <span className="mt-0.5 block text-[11px] text-[var(--oh-muted)]">Not verified to Shopfront</span>}
  </>;
}

/**
 * Shopfront shows one cost per price tier (e.g. "$9.17 / $18.33" for 1 and 2
 * units). Orithos stores unit cost × tier quantity; render the tier totals so
 * the Cost column reads the same on both systems.
 */
function catalogueTierCostText(product: RetailProductRecord): string | null {
  if (product.shopfront_cost_percentage === true) {
    const percentage = typeof product.standard_price === "number" && Number.isFinite(product.standard_price)
      ? product.standard_price
      : typeof product.shopfront_cost === "number" && Number.isFinite(product.shopfront_cost) ? product.shopfront_cost : null;
    return percentage === null ? null : `${quantity(percentage)}% of sell price`;
  }
  let unitCost = typeof product.standard_price === "number" && Number.isFinite(product.standard_price) ? product.standard_price : null;
  if (unitCost === null && typeof product.shopfront_cost === "number" && Number.isFinite(product.shopfront_cost)
    && typeof product.shopfront_case_quantity === "number" && product.shopfront_case_quantity > 0) {
    unitCost = product.shopfront_cost / product.shopfront_case_quantity;
  }
  if (unitCost === null) return null;
  const tierQuantities = (product.shopfront_price_tiers ?? [])
    .map((tier) => Number(tier.quantity))
    .filter((value) => Number.isFinite(value) && value > 0);
  const uniqueQuantities = Array.from(new Set(tierQuantities.length ? tierQuantities : [1])).sort((a, b) => a - b);
  return uniqueQuantities.slice(0, 3).map((tierQty) => money(Math.round(unitCost * tierQty * 100) / 100)).join(" / ");
}

/** Shopfront-style price ladder: tier totals ("$12.99 / $24.00"). */
function cataloguePriceText(product: RetailProductRecord): string | null {
  const tiers = product.shopfront_price_tiers ?? [];
  if (tiers.length) {
    return tiers.slice(0, 3).map((tier) => money(Number(tier.price) || 0)).join(" / ");
  }
  if (product.price_included != null && typeof product.shopfront_price === "number" && Number.isFinite(product.shopfront_price)) {
    return money(product.shopfront_price);
  }
  return null;
}

function cataloguePriceTitle(product: RetailProductRecord): string | undefined {
  const tiers = product.shopfront_price_tiers ?? [];
  if (!tiers.length) return undefined;
  return tiers.map((tier) => `${quantity(Number(tier.quantity) || 1)}+ ${money(Number(tier.price) || 0)} (total) · ex tax ${money(Number(tier.priceEx ?? tier.price_ex) || 0)}`).join(" · ");
}

function shopfrontInventoryHeadline(
  caseLevel: number | null | undefined,
  singleLevel: number | null | undefined,
  sourceQty: number | null,
) {
  const cases = typeof caseLevel === "number" && Number.isFinite(caseLevel) ? caseLevel : null;
  const items = typeof singleLevel === "number" && Number.isFinite(singleLevel) ? singleLevel : null;
  if (cases !== null && items !== null) {
    return `${quantity(cases)} Cases / ${quantity(items)} Items`;
  }
  if (sourceQty !== null) return `${quantity(sourceQty)} Units`;
  return null;
}

function ShopfrontInventoryDetails({ product, showTotal = true }: { product: RetailProductRecord; showTotal?: boolean }) {
  const sourceQty = typeof product.shopfront_quantity === "number" && Number.isFinite(product.shopfront_quantity) ? product.shopfront_quantity : null;
  const status = product.shopfront_inventory_status ?? (product.shopfront_data_status !== "available" ? "unavailable" : sourceQty === null ? "missing" : "available");
  const trackInventory = product.shopfront_track_inventory;
  if (trackInventory === false) return <>
    <span className="block text-[var(--oh-text-secondary)]">Not tracked</span>
    <span className="mt-0.5 block text-[11px] text-[var(--oh-muted)]">This product does not track stock</span>
  </>;
  if (sourceQty === null) return <>
    <span className="block text-amber-800">{status === "unavailable" ? "Inventory unavailable" : "No inventory record"}</span>
    <span className="mt-0.5 block text-[11px] text-[var(--oh-muted)]">Orithos · {quantity(product.qty_available)} {product.uom_id ? product.uom_id[1] : "units"}</span>
  </>;
  const headline = shopfrontInventoryHeadline(product.shopfront_case_level, product.shopfront_single_level, sourceQty);
  return <>
    <span className="block">{headline ?? `${quantity(sourceQty)} Units`}</span>
    {showTotal && <span className="mt-0.5 block text-[11px] text-[var(--oh-muted)]">Total · {quantity(sourceQty)} units</span>}
  </>;
}

export function OdooProductCataloguePage({ inventoryReport = false }: { inventoryReport?: boolean }) {
  const searchParams = useSearchParams();
  const router = useRouter();
  const { hasPermission, user } = useAuth();
  const canAuditCosts = user?.isAdmin === true || user?.roleCode === "ADMIN";
  const [stockBusy, setStockBusy] = useState(false);
  const [categoryBusy, setCategoryBusy] = useState(false);
  const dialog = searchParams.get("dialog");
  const dialogBusy = stockBusy || categoryBusy;
  const [inventoryReturn] = useState<ReturnType<typeof readProductsInventoryReturnState>>(() =>
    inventoryReport || typeof window === "undefined" ? null : readProductsInventoryReturnState(window.sessionStorage),
  );
  function setDialog(value: string | null) {
    if (dialogBusy) return;
    const next = new URLSearchParams(searchParams.toString());
    if (value) next.set("dialog", value); else next.delete("dialog");
    router.replace(`/products${next.size ? `?${next}` : ""}`, { scroll: false });
  }
  useEffect(() => {
    const guardBack = (event: PopStateEvent) => { if (dialogBusy) { event.stopImmediatePropagation(); window.history.go(1); } };
    window.addEventListener("popstate", guardBack, true);
    return () => window.removeEventListener("popstate", guardBack, true);
  }, [dialogBusy]);
  useEffect(() => {
    // Catalogue workspace dialog retired from Products → More.
    if (dialog === "catalogue") setDialog(null);
    if (dialog === "inventory") router.replace("/reports/inventory");
  }, [dialog, router]);
  const [connected, setConnected] = useState<boolean | null>(null);
  const [connectionRetryKey, setConnectionRetryKey] = useState(0);
  const [checkingConnection, setCheckingConnection] = useState(true);
  const [exportBusy, setExportBusy] = useState(false);
  const [items, setItems] = useState<RetailProductRecord[]>([]);
  const [printItems, setPrintItems] = useState<RetailProductRecord[] | null>(null);
  const [categories, setCategories] = useState<RetailPosCategoryRecord[]>([]);
  const [query, setQuery] = useState(() => inventoryReturn?.query ?? searchParams.get("q") ?? "");
  const [debouncedQuery, setDebouncedQuery] = useState(() => inventoryReturn?.query ?? searchParams.get("q") ?? "");
  const [categoryId, setCategoryId] = useState<number | null>(() => inventoryReturn?.categoryId ?? null);
  const [brandFilterIds, setBrandFilterIds] = useState<string[]>([]);
  const [categoryFilterIds, setCategoryFilterIds] = useState<string[]>([]);
  const [familyFilterIds, setFamilyFilterIds] = useState<string[]>([]);
  const [tagFilterIds, setTagFilterIds] = useState<string[]>([]);
  const [supplierFilterIds, setSupplierFilterIds] = useState<string[]>([]);
  const [typeFilters, setTypeFilters] = useState<string[]>([]);
  const [taxRateFilterIds, setTaxRateFilterIds] = useState<string[]>([]);
  const [costTaxRateFilterIds, setCostTaxRateFilterIds] = useState<string[]>([]);
  const [moreFiltersOpen, setMoreFiltersOpen] = useState(false);
  // Match Shopfront Products default: Status = Active.
  const [statusFilters, setStatusFilters] = useState<string[]>(() => {
    const restored = inventoryReturn?.statusFilters.filter((value) => (ALL_PRODUCT_STATUSES as readonly string[]).includes(value)) ?? [];
    return restored.length ? restored : ["ACTIVE"];
  });
  const [filterOptions, setFilterOptions] = useState<ProductFilterOptions | null>(null);
  const [filterOptionsError, setFilterOptionsError] = useState<string | null>(null);
  const [deletingProduct, setDeletingProduct] = useState(false);
  const requestedView = searchParams.get("view");
  const [catalogueView, setCatalogueView] = useState<CatalogueView>(() => {
    if (CATALOGUE_VIEWS.some((view) => view.value === inventoryReturn?.catalogueView)) return inventoryReturn?.catalogueView as CatalogueView;
    return CATALOGUE_VIEWS.some((view) => view.value === requestedView) ? requestedView as CatalogueView : "all";
  });
  const [sortBy, setSortBy] = useState<InventorySort>(() => {
    if (!inventoryReport) return "name";
    const value = searchParams.get("sort");
    return value === "category" || value === "qty_available" || value === "shopfront_quantity" || value === "price_included" ? value : "shopfront_quantity";
  });
  const [sortDirection, setSortDirection] = useState<InventoryDirection>(() => inventoryReport && searchParams.has("direction") ? (searchParams.get("direction") === "desc" ? "desc" : "asc") : inventoryReport ? "desc" : "asc");
  const [inventoryFilter, setInventoryFilter] = useState<"all" | "zero" | "negative">(() => {
    const value = searchParams.get("stock");
    return value === "zero" || value === "negative" ? value : "all";
  });
  const [inventoryColumns, setInventoryColumns] = useState<string[]>(() => {
    const saved = searchParams.get("columns");
    const selected = saved?.split(",").filter((key) => INVENTORY_COLUMNS.some((column) => column.key === key));
    return selected?.length ? selected : INVENTORY_COLUMNS.map((column) => column.key);
  });
  const [totals, setTotals] = useState<InventoryTotals | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const [expired, setExpired] = useState(false);
  const snapshotId = useRef<string | undefined>(undefined);
  const nextOffset = useRef(0);
  const requestBusy = useRef(false);
  const scrollRoot = useRef<HTMLDivElement>(null);
  const sentinel = useRef<HTMLDivElement>(null);
  const loadedQuery = useRef("");
  const [hasNext, setHasNext] = useState(false);
  const [loading, setLoading] = useState(true);
  const [hasLoaded, setHasLoaded] = useState(false);
  const [lastLoadedAt, setLastLoadedAt] = useState<number | null>(null);
  const [storeTimezone, setStoreTimezone] = useState("Australia/Adelaide");
  const [inventorySource, setInventorySource] = useState<{ company: string; timezone: string; source: string; generatedAt: string; shopfrontSync: { fromDay: string; toDay: string; status: "completed" | "partial" | "failed"; updatedAt: string } | null } | null>(null);
  const [categoryLoading, setCategoryLoading] = useState(false);
  const [categoryRetryKey, setCategoryRetryKey] = useState(0);
  const [error, setError] = useState<string | null>(null);
  const [categoryError, setCategoryError] = useState<string | null>(null);
  const [refreshKey, setRefreshKey] = useState(0);
  useEffect(() => {
    if (!inventoryReport) return;
    const stock = searchParams.get("stock");
    setInventoryFilter(stock === "zero" || stock === "negative" ? stock : "all");
    const sort = searchParams.get("sort");
    setSortBy(sort === "category" || sort === "qty_available" || sort === "shopfront_quantity" || sort === "price_included" ? sort : "shopfront_quantity");
    setSortDirection(searchParams.has("direction") ? (searchParams.get("direction") === "desc" ? "desc" : "asc") : "desc");
  }, [inventoryReport, searchParams]);
  const categoriesChanged = useCallback(() => { setCategoryRetryKey((value) => value + 1); setRefreshKey((value) => value + 1); }, []);
  const stockApplied = useCallback(() => setRefreshKey((value) => value + 1), []);
  const [editingProduct, setEditingProduct] = useState<RetailProductRecord | null>(null);
  const [categoriesTouched, setCategoriesTouched] = useState(false);
  const [savingProduct, setSavingProduct] = useState(false);
  const [editError, setEditError] = useState<string | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<RetailProductRecord | null>(null);
  const [deleteError, setDeleteError] = useState<string | null>(null);
  const [newProductOpen, setNewProductOpen] = useState(false);
  const [creatingProduct, setCreatingProduct] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);
  const [importOpen, setImportOpen] = useState(false);
  const [importFileName, setImportFileName] = useState("");
  const [importRows, setImportRows] = useState<ProductImportRow[]>([]);
  const [importErrors, setImportErrors] = useState<string[]>([]);
  const [importResult, setImportResult] = useState<{ created: number; skipped: Array<{ line: number; reason: string }> } | null>(null);
  const [importBusy, setImportBusy] = useState(false);
  const queryPending = query.trim() !== debouncedQuery;
  const resultsPending = loading || queryPending;
  const initialLoading = resultsPending && !hasLoaded;
  const renderedProductCount = printItems?.length ?? items.length;
  const deleteProductLabel = deleteTarget ? friendlyProductName(deleteTarget.display_name || deleteTarget.name) : "";
  const requestRevision = useRef(0);
  const newProductNameInputRef = useRef<HTMLInputElement>(null);
  const productEditPriceInputRef = useRef<HTMLInputElement>(null);
  const importFileInputRef = useRef<HTMLInputElement>(null);
  const deleteCancelRef = useRef<HTMLButtonElement>(null);
  useDialogFocus(editingProduct !== null, () => {
    if (!savingProduct) setEditingProduct(null);
  }, undefined, productEditPriceInputRef);
  useDialogFocus(deleteTarget !== null, () => {
    if (!deletingProduct) setDeleteTarget(null);
  }, undefined, deleteCancelRef);
  useDialogFocus(importOpen, () => {
    if (!importBusy) setImportOpen(false);
  }, undefined, importFileInputRef);
  useDialogFocus(newProductOpen, () => {
    if (!creatingProduct) setNewProductOpen(false);
  }, undefined, newProductNameInputRef);
  useEffect(() => {
    if (requestedView && CATALOGUE_VIEWS.some((view) => view.value === requestedView)) {
      setCatalogueView(requestedView as CatalogueView);
    }
  }, [requestedView]);
  useEffect(() => {
    if (!inventoryReport) return;
    const saved = searchParams.get("columns");
    if (!saved) { setInventoryColumns(INVENTORY_COLUMNS.map((column) => column.key)); return; }
    const selected = saved.split(",").filter((key) => INVENTORY_COLUMNS.some((column) => column.key === key));
    setInventoryColumns(selected.length ? Array.from(new Set(["product", ...selected])) : INVENTORY_COLUMNS.map((column) => column.key));
  }, [inventoryReport, searchParams]);
  useEffect(() => {
    if (!inventoryReport) return;
    const params = new URLSearchParams(searchParams.toString());
    const value = debouncedQuery.trim();
    if (value) params.set("q", value); else params.delete("q");
    if (params.toString() !== searchParams.toString()) {
      router.replace(`/reports/inventory${params.size ? `?${params}` : ""}`, { scroll: false });
    }
  }, [debouncedQuery, inventoryReport, router, searchParams]);
  useEffect(() => {
    if (!inventoryReport) return;
    setInventorySource({
      company: "Orithos store",
      timezone: "Australia/Adelaide",
      source: "orithos_product_inventory",
      generatedAt: new Date().toISOString(),
      shopfrontSync: null,
    });
    setStoreTimezone("Australia/Adelaide");
  }, [inventoryReport, refreshKey]);
  useShopfrontSyncRefresh(() => {
    setRefreshKey((value) => value + 1);
  });
  useLayoutEffect(() => {
    if (!importOpen || categoryLoading || importBusy) return;
    let attempts = 0;
    let frame = 0;
    const focusWhenReady = () => {
      const input = importFileInputRef.current;
      if (input && !input.disabled) {
        input.focus();
        return;
      }
      if (attempts < 8) {
        attempts += 1;
        frame = window.requestAnimationFrame(focusWhenReady);
      }
    };
    focusWhenReady();
    return () => window.cancelAnimationFrame(frame);
  }, [categoryLoading, importBusy, importOpen]);
  const tab = searchParams.get("tab") === "stocktake" ? "stocktake" : "catalogue";
  const categoryNames = useMemo(() => new Map(categories.map((category) => [category.id, category.name])), [categories]);
  const categoryGroups = useMemo(() => groupCategories(categories), [categories]);
  const categoryOptions = useMemo(() => categoryGroups.map((group) => group[0]), [categoryGroups]);

  const catalogueProductFilters = useMemo((): ProductCatalogueFilters => ({
    statuses: statusFilters.length === ALL_PRODUCT_STATUSES.length ? null : statusFilters.join(","),
    brandIds: brandFilterIds.length ? brandFilterIds.join(",") : null,
    categoryIds: categoryFilterIds.length ? categoryFilterIds.join(",") : null,
    familyIds: familyFilterIds.length ? familyFilterIds.join(",") : null,
    tagIds: tagFilterIds.length ? tagFilterIds.join(",") : null,
    supplierIds: supplierFilterIds.length ? supplierFilterIds.join(",") : null,
    types: typeFilters.length ? typeFilters.join(",") : null,
    taxRateIds: taxRateFilterIds.length ? taxRateFilterIds.join(",") : null,
    costTaxRateIds: costTaxRateFilterIds.length ? costTaxRateFilterIds.join(",") : null,
  }), [brandFilterIds, categoryFilterIds, costTaxRateFilterIds, familyFilterIds, statusFilters, supplierFilterIds, tagFilterIds, taxRateFilterIds, typeFilters]);

  const secondaryFilterCount = (statusFilters.length === 1 && statusFilters[0] === "ACTIVE" ? 0 : 1)
    + (typeFilters.length ? 1 : 0)
    + (taxRateFilterIds.length ? 1 : 0)
    + (costTaxRateFilterIds.length ? 1 : 0);
  const hasSecondaryFiltersActive = secondaryFilterCount > 0;
  useEffect(() => {
    if (!inventoryReport && hasSecondaryFiltersActive) setMoreFiltersOpen(true);
  }, [hasSecondaryFiltersActive, inventoryReport]);

  const catalogueFiltersActive = useCallback(() => Boolean(
    debouncedQuery
    || categoryId
    || brandFilterIds.length > 0
    || categoryFilterIds.length > 0
    || familyFilterIds.length > 0
    || tagFilterIds.length > 0
    || supplierFilterIds.length > 0
    || typeFilters.length > 0
    || taxRateFilterIds.length > 0
    || costTaxRateFilterIds.length > 0
    || !(statusFilters.length === 1 && statusFilters[0] === "ACTIVE")
    || catalogueView !== "all",
  ), [brandFilterIds, catalogueView, categoryFilterIds, categoryId, costTaxRateFilterIds, debouncedQuery, familyFilterIds, statusFilters, supplierFilterIds, tagFilterIds, taxRateFilterIds, typeFilters]);

  const requestedQuery = searchParams.get("q");
  useEffect(() => {
    if (requestedQuery !== null) setQuery(requestedQuery);
    else if (inventoryReport) setQuery("");
  }, [requestedQuery, inventoryReport]);
  const requestedCategoryId = searchParams.get("categoryId");
  useEffect(() => {
    if (requestedCategoryId === null) {
      if (!inventoryReturn) setCategoryId(null);
      return;
    }
    const parsed = Number(requestedCategoryId);
    setCategoryId(Number.isSafeInteger(parsed) && parsed > 0 ? parsed : null);
  }, [inventoryReturn, requestedCategoryId]);
  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedQuery(query.trim().replace(/\s+/g, " "));
      setRefreshKey((value) => value + 1);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [query]);

  useEffect(() => {
    if (dialog === "cost-reconciliation") { setCheckingConnection(false); return; }
    // Shell auth already proves staff access; do not blank the catalogue when
    // /api/auth/me flakes under API load (previously showed a false "Connect Orithos").
    if (user) {
      setConnected(true);
      setCheckingConnection(false);
      setError(null);
      return;
    }
    let cancelled = false;
    setCheckingConnection(true);
    void getOrithosSession().then((sessionUser) => {
      if (!cancelled) setConnected(Boolean(sessionUser));
    }).catch((cause) => {
      if (!cancelled) {
        setConnected(false);
        setError(cause instanceof Error ? cause.message : "Could not check the Orithos connection.");
      }
    }).finally(() => {
      if (!cancelled) setCheckingConnection(false);
    });
    return () => { cancelled = true; };
  }, [connectionRetryKey, dialog, user]);

  useEffect(() => {
    if (searchParams.get("import") === "1" && connected === true) {
      setImportRows([]);
      setImportErrors([]);
      setImportResult(null);
      setImportFileName("");
      setImportOpen(true);
    }
  }, [searchParams, connected]);

  useEffect(() => {
    if (connected !== true) return;
    if (dialog === "cost-reconciliation") return;
    let cancelled = false;
    void getRetailPosBootstrap().then((bootstrap) => {
      if (cancelled) return;
      const activeConfig = bootstrap.configs.find((config) => config.session) ?? bootstrap.configs[0];
      if (activeConfig?.timezone) setStoreTimezone(activeConfig.timezone);
    }).catch(() => {
      // Keep Adelaide as the display fallback when bootstrap is unavailable.
    });
    return () => { cancelled = true; };
  }, [categoryRetryKey, connected, dialog]);

  async function loadAllInventoryMatches() {
    if (!snapshotId.current) throw new Error("Inventory snapshot is not ready. Refresh and try again.");
    const categoryIds = categoryId ? (categoryGroups.find((group) => group.some((item) => item.id === categoryId))?.map((item) => item.id) ?? [categoryId]) : undefined;
    const matches: RetailProductRecord[] = [];
    let offset = 0;
    for (;;) {
      const page = await searchRetailRecords<RetailProductRecord>("products", {
        query: debouncedQuery, limit: 100, offset, categoryIds, catalogueView,
        inventoryReport: true, inventoryFilter, sortBy, sortDirection, snapshotId: snapshotId.current,
      });
      if (!page.snapshotId || (page.hasNext && page.items.length === 0)) throw new Error("Inventory snapshot is incomplete. Refresh and try again.");
      matches.push(...page.items);
      offset = page.offset + page.items.length;
      if (!page.hasNext) break;
    }
    return matches;
  }

  function downloadInventoryCsv(products: RetailProductRecord[]) {
    const labels: Record<string, string> = { product: "Product", category: "Category", cost: "Pack cost", barcode: "Barcode", sku: "SKU", quantity: "On hand", odoo_quantity: "Orithos inventory", unit: "Unit", price: "Orithos sale price (AUD)", pos: "POS" };
    const cell = (value: string | number) => {
      const text = String(value);
      const safe = /^[=+\-@\t\r]/.test(text) ? `'${text}` : text;
      return `"${safe.replaceAll('"', '""')}"`;
    };
    const values = (product: RetailProductRecord): Record<string, string | number> => ({
      product: friendlyProductName(product.display_name || product.name),
      category: typeof product.shopfront_source_category === "string" ? product.shopfront_source_category : product.pos_categ_ids.map((id) => categoryNames.get(id) ?? `Category #${id}`).join(", ") || "Uncategorised",
      barcode: product.barcode || "", sku: product.default_code || "", quantity: product.shopfront_quantity ?? "", odoo_quantity: product.qty_available,
      cost: typeof product.shopfront_cost === "number" ? product.shopfront_cost : "",
      unit: product.uom_id ? product.uom_id[1] : "", price: product.price_included ?? product.list_price ?? "", pos: product.available_in_pos ? "Available" : "Hidden",
    });
    const columns = INVENTORY_COLUMNS.filter((column) => inventoryColumns.includes(column.key));
    const rows = products.map((product) => { const row = values(product); return columns.map((column) => row[column.key]); });
    const csv = `\uFEFF${[columns.map((column) => labels[column.key]), ...rows].map((row) => row.map(cell).join(",")).join("\r\n")}`;
    const url = URL.createObjectURL(new Blob([csv], { type: "text/csv;charset=utf-8" }));
    const anchor = document.createElement("a"); anchor.href = url; anchor.download = `inventory-${inventoryFilter}-${new Date().toISOString().slice(0, 10)}.csv`; anchor.click(); URL.revokeObjectURL(url);
  }

  async function exportProductsCsv() {
    if (exportBusy || connected !== true) return;
    setExportBusy(true);
    setError(null);
    try {
      if (inventoryReport) {
        downloadInventoryCsv(await loadAllInventoryMatches());
        return;
      }
      await exportStoreProductsCsv({
        query: debouncedQuery,
        catalogueOnly: true,
        productFilters: catalogueProductFilters,
        sortDirection: sortBy === "name" ? sortDirection : "asc",
      });
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not export products.");
    } finally {
      setExportBusy(false);
    }
  }

  async function printInventoryReport() {
    if (!inventoryReport || connected !== true) return;
    try {
      const matches = await loadAllInventoryMatches();
      window.addEventListener("afterprint", () => setPrintItems(null), { once: true });
      setPrintItems(matches);
      window.setTimeout(() => window.print(), 0);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Could not prepare inventory for printing.");
    }
  }

  const refreshVersion = useRef(refreshKey);
  const loadProducts = useCallback(async (append = false) => {
    const forceRefresh = refreshVersion.current !== refreshKey;
    refreshVersion.current = refreshKey;
    if (connected !== true || dialog === "cost-reconciliation") return;
    if (append && (requestBusy.current || (inventoryReport && !snapshotId.current))) return;
    const revision = ++requestRevision.current;
    requestBusy.current = true;
    if (append) setLoadingMore(true);
    else {
      setLoading(true);
      setLoadingMore(false);
      snapshotId.current = undefined;
      nextOffset.current = 0;
    }
    setExpired(false);
    setError(null);
    try {
      const page = await searchRetailRecords<RetailProductRecord>("products", {
        query: debouncedQuery,
        limit: PAGE_SIZE,
        offset: append ? nextOffset.current : 0,
        ...(inventoryReport ? {
          categoryIds: categoryId ? (categoryGroups.find((group) => group.some((item) => item.id === categoryId))?.map((item) => item.id) ?? [categoryId]) : undefined,
        } : {}),
        catalogueView,
        ...(!inventoryReport ? {
          catalogueOnly: true,
          productFilters: catalogueProductFilters,
          // Catalogue defaults to Shopfront name order; Product column toggles asc/desc.
          sortBy: "name",
          sortDirection: sortBy === "name" ? sortDirection : "asc",
        } : {}),
        ...(inventoryReport ? {
          inventoryReport: true,
          sortBy,
          sortDirection,
          inventoryFilter,
          snapshotId: append ? snapshotId.current : undefined,
        } : {}),
        refresh: forceRefresh,
      });
      if (revision !== requestRevision.current) return;
      if (inventoryReport && (!page.snapshotId || !page.generatedAt || typeof page.totalItems !== "number" || page.totalQty === undefined || page.totalStockValue === undefined || (page.hasNext && page.items.length === 0))) {
        throw new Error("Inventory results are incomplete. Refresh to try again.");
      }
      setItems((previous) => append ? [...previous, ...page.items.filter((item) => !previous.some((row) => row.id === item.id))] : page.items);
      snapshotId.current = page.snapshotId;
      nextOffset.current = page.offset + page.items.length;
      setTotals({ totalItems: page.totalItems ?? page.total ?? 0, totalQty: page.totalQty ?? null, negativeStockItems: page.negativeStockItems ?? 0, totalStockValue: page.totalStockValue ?? null, missingCostItems: page.missingCostItems ?? 0, mixedUnits: page.mixedUnits ?? false });
      setHasNext(page.hasNext === true);
      if (!append) setLastLoadedAt(page.generatedAt ? Date.parse(page.generatedAt) : Date.now());
    } catch (cause) {
      if (revision === requestRevision.current) {
        setError(cause instanceof Error ? cause.message : "Could not load Orithos products.");
        setExpired(cause instanceof RetailApiError && cause.status === 409);
      }
    } finally {
      if (revision === requestRevision.current) {
        requestBusy.current = false;
        setLoading(false);
        setLoadingMore(false);
        if (!append) setHasLoaded(true);
      }
    }
  }, [catalogueProductFilters, categoryId, categoryGroups, catalogueView, connected, debouncedQuery, dialog, inventoryFilter, inventoryReport, sortBy, sortDirection, refreshKey]);

  useEffect(() => {
    if (dialog === "cost-reconciliation") { setLoading(false); return; }
    const key = JSON.stringify([
      categoryId, categoryGroups, catalogueView, debouncedQuery, sortBy, sortDirection, inventoryFilter,
      statusFilters, brandFilterIds, categoryFilterIds, familyFilterIds, tagFilterIds, supplierFilterIds, typeFilters, taxRateFilterIds, costTaxRateFilterIds,
    ]);
    if (loadedQuery.current !== key) {
      loadedQuery.current = key;
      scrollRoot.current?.scrollTo({ top: 0 });
    }
    void loadProducts();
    return () => { requestRevision.current += 1; requestBusy.current = false; };
  }, [loadProducts, refreshKey, categoryId, categoryGroups, catalogueView, debouncedQuery, sortBy, sortDirection, inventoryFilter, dialog, statusFilters, brandFilterIds, categoryFilterIds, familyFilterIds, tagFilterIds, supplierFilterIds, typeFilters, taxRateFilterIds, costTaxRateFilterIds]);

  const restoredInventoryReturn = useRef(false);
  useEffect(() => {
    if (inventoryReport || !inventoryReturn || restoredInventoryReturn.current || loading || categoryLoading) return;
    // The grouped-category refresh can trigger a second catalogue request. Wait
    // for the view to settle before restoring the scroll position, otherwise
    // the normal filter-change cleanup would immediately jump back to the top.
    const timer = window.setTimeout(() => {
      scrollRoot.current?.scrollTo({ top: inventoryReturn.scrollTop });
      restoredInventoryReturn.current = true;
      clearProductsInventoryReturnState(window.sessionStorage);
    }, 500);
    return () => window.clearTimeout(timer);
  }, [categoryGroups.length, categoryLoading, inventoryReport, inventoryReturn, items.length, loading]);

  useEffect(() => {
    if (!hasNext || resultsPending || loadingMore || error || !sentinel.current) return;
    const observer = new IntersectionObserver((entries) => {
      if (entries.some((entry) => entry.isIntersecting)) void loadProducts(true);
    }, { root: scrollRoot.current, rootMargin: "0px 0px 240px 0px" });
    observer.observe(sentinel.current);
    return () => observer.disconnect();
  }, [hasNext, resultsPending, loadingMore, error, loadProducts, tab]);

  function changeSort(field: InventorySort, direction?: InventoryDirection) {
    requestRevision.current += 1;
    setLoading(true);
    const nextDirection = direction ?? (field === sortBy && sortDirection === "asc" ? "desc" : "asc");
    setSortDirection(nextDirection);
    setSortBy(field);
    if (inventoryReport) {
      const params = new URLSearchParams(searchParams.toString());
      params.set("sort", field); params.set("direction", nextDirection);
      router.replace(`/reports/inventory?${params}`, { scroll: false });
    }
  }

  function toggleInventoryColumn(key: string) {
    setInventoryColumns((current) => {
      const next = current.includes(key) ? current.filter((column) => column !== key) : INVENTORY_COLUMNS.map((column) => column.key).filter((column) => current.includes(column) || column === key);
      const params = new URLSearchParams(searchParams.toString());
      params.set("columns", next.join(","));
      router.replace(`/reports/inventory?${params}`, { scroll: false });
      return next;
    });
  }

  function sortHeader(field: InventorySort, label: string) {
    const active = sortBy === field;
    const Icon = active ? (sortDirection === "asc" ? ArrowUp : ArrowDown) : ArrowUpDown;
    return <th scope="col" aria-sort={active ? (sortDirection === "asc" ? "ascending" : "descending") : "none"} className={`px-4 py-2 ${field === "qty_available" || field === "shopfront_quantity" || field === "price_included" ? "text-right" : ""}`}>
      <button type="button" onClick={() => changeSort(field)} className="inline-flex min-h-11 items-center gap-1.5 rounded px-1 text-xs font-semibold uppercase focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)]">{label}<Icon aria-hidden="true" size={14} /></button>
    </th>;
  }

  useEffect(() => {
    if (connected !== true || dialog === "cost-reconciliation") return;
    let cancelled = false;
    setCategoryLoading(true);
    setCategoryError(null);
    setFilterOptionsError(null);
    void (async () => {
      const [categoryPages, options] = await Promise.all([
        (async () => {
          const all: RetailPosCategoryRecord[] = [];
          for (let offset = 0; ; offset += 100) {
            const page = await searchRetailRecords<RetailPosCategoryRecord>("posCategories", {
              limit: 100,
              offset,
              catalogueOnly: !inventoryReport,
            });
            all.push(...page.items);
            if (!page.hasNext) return all;
            if (!page.items.length) throw new Error("Category pagination is unavailable.");
          }
        })(),
        getProductFilterOptions(!inventoryReport),
      ]);
      return { items: categoryPages, options };
    })()
      .then((result) => {
        if (cancelled) return;
        setCategories(result.items);
        setCategoryError(null);
        setFilterOptions(result.options);
        setFilterOptionsError(null);
      })
      .catch((cause) => {
        if (cancelled) return;
        const message = cause instanceof Error ? cause.message : "Product categories are unavailable.";
        setCategoryError(message);
        setFilterOptionsError(message);
      })
      .finally(() => { if (!cancelled) setCategoryLoading(false); });
    return () => { cancelled = true; };
  }, [categoryRetryKey, connected, dialog, inventoryReport]);

  function rememberProductsViewForInventory() {
    saveProductsInventoryReturnState({
      query,
      categoryId,
      statusFilters,
      catalogueView,
      scrollTop: scrollRoot.current?.scrollTop ?? 0,
    }, window.sessionStorage);
  }

  function selectCategory(value: string) {
    requestRevision.current += 1;
    setLoading(true);
    const selected = value ? Number(value) : null;
    setCategoryId(selected);
    if (inventoryReport) {
      const params = new URLSearchParams(searchParams.toString());
      if (selected) params.set("categoryId", String(selected)); else params.delete("categoryId");
      router.replace(`/reports/inventory${params.size ? `?${params}` : ""}`, { scroll: false });
    }
  }

  function selectView(value: CatalogueView) {
    requestRevision.current += 1;
    setLoading(true);
    setCatalogueView(value);
    const params = new URLSearchParams(searchParams.toString());
    if (value === "all") params.delete("view"); else params.set("view", value);
    const path = inventoryReport ? "/reports/inventory" : "/products";
    router.replace(`${path}${params.size ? `?${params}` : ""}`, { scroll: false });
  }

  function clearFilters() {
    requestRevision.current += 1;
    setLoading(true);
    setQuery("");
    setDebouncedQuery("");
    setCategoryId(null);
    setBrandFilterIds([]);
    setCategoryFilterIds([]);
    setFamilyFilterIds([]);
    setTagFilterIds([]);
    setSupplierFilterIds([]);
    setTypeFilters([]);
    setTaxRateFilterIds([]);
    setCostTaxRateFilterIds([]);
    setMoreFiltersOpen(false);
    setStatusFilters(["ACTIVE"]);
    setCatalogueView("all");
    if (inventoryReport) setInventoryFilter("all");
    const params = new URLSearchParams(searchParams.toString());
    params.delete("q");
    params.delete("categoryId");
    params.delete("view");
    if (inventoryReport) params.delete("stock");
    const path = inventoryReport ? "/reports/inventory" : "/products";
    router.replace(`${path}${params.size ? `?${params}` : ""}`, { scroll: false });
    setRefreshKey((value) => value + 1);
  }

  function requestDeleteProduct(product: RetailProductRecord) {
    if (deletingProduct || savingProduct) return;
    setDeleteError(null);
    setDeleteTarget(product);
  }

  function requestDeleteEditingProduct() {
    if (!editingProduct || deletingProduct || savingProduct) return;
    const product = editingProduct;
    setDeleteError(null);
    setEditingProduct(null);
    setDeleteTarget(product);
  }

  async function confirmDeleteProduct() {
    if (!deleteTarget || deletingProduct) return;
    setDeletingProduct(true);
    setDeleteError(null);
    try {
      await deleteRetailProduct(deleteTarget.id);
      setDeleteTarget(null);
      setRefreshKey((value) => value + 1);
    } catch (cause) {
      setDeleteError(cause instanceof Error ? cause.message : "Could not delete this product.");
    } finally {
      setDeletingProduct(false);
    }
  }

  async function saveProduct(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!editingProduct || savingProduct) return;
    const form = new FormData(event.currentTarget);
    const price = Number(form.get("list_price"));
    if (!Number.isFinite(price) || price < 0 || price > 1_000_000) {
      setEditError("Enter a sale price between 0 and 1,000,000.");
      return;
    }
    const formElement = event.currentTarget;
    const categoryIds = Array.from(formElement.querySelectorAll<HTMLInputElement>("input[name='pos_categ_ids']:checked"))
      .map((input) => Number(input.value));
    setSavingProduct(true);
    setEditError(null);
    try {
      const imageFile = form.get("product_image");
      const values = {
        barcode: String(form.get("barcode") ?? ""),
        default_code: String(form.get("default_code") ?? ""),
        list_price: price,
        available_in_pos: form.get("available_in_pos") === "on",
        ...(categoriesTouched ? { pos_categ_ids: categoryIds } : {}),
        ...(imageFile instanceof File && imageFile.size ? { image_1920: await prepareProductImage(imageFile) } : {}),
      };
      await updateRetailProduct(editingProduct.id, values);
      setEditingProduct(null);
      setRefreshKey((value) => value + 1);
    } catch (cause) {
      setEditError(cause instanceof Error ? cause.message : "Could not update this Orithos product.");
    } finally {
      setSavingProduct(false);
    }
  }

  async function createProduct(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (creatingProduct) return;
    const form = new FormData(event.currentTarget);
    const name = String(form.get("name") ?? "").trim();
    const price = Number(form.get("list_price"));
    const caseQuantity = Number(form.get("case_quantity"));
    if (!name) {
      setCreateError("Enter a product name.");
      return;
    }
    if (!Number.isFinite(price) || price < 0 || price > 1_000_000) {
      setCreateError("Enter a sale price between 0 and 1,000,000.");
      return;
    }
    if (!Number.isInteger(caseQuantity) || caseQuantity < 1) {
      setCreateError("Enter a case quantity of 1 or more.");
      return;
    }
    setCreatingProduct(true);
    setCreateError(null);
    try {
      const imageFile = form.get("product_image");
      await createRetailProduct({
        name,
        list_price: price,
        caseQuantity,
        default_code: String(form.get("default_code") ?? "").trim(),
        barcode: String(form.get("barcode") ?? "").trim(),
        pos_categ_ids: form.getAll("pos_categ_ids").map(Number),
        available_in_pos: form.get("available_in_pos") === "on",
        ...(imageFile instanceof File && imageFile.size ? { image_1920: await prepareProductImage(imageFile) } : {}),
      });
      setNewProductOpen(false);
      setQuery(name);
      setCatalogueView("all");
      setCategoryId(null);
      setRefreshKey((value) => value + 1);
    } catch (cause) {
      setCreateError(cause instanceof Error ? cause.message : "Could not create this Orithos product.");
    } finally {
      setCreatingProduct(false);
    }
  }

  async function selectImportFile(event: React.ChangeEvent<HTMLInputElement>) {
    const file = event.currentTarget.files?.[0];
    setImportResult(null);
    setImportFileName(file?.name ?? "");
    if (!file) {
      setImportRows([]);
      setImportErrors([]);
      return;
    }
    if (!file.name.toLocaleLowerCase().endsWith(".csv") || file.size > 2_000_000) {
      setImportRows([]);
      setImportErrors(["Choose a CSV file smaller than 2 MB."]);
      return;
    }
    if (categoryLoading) {
      setImportRows([]);
      setImportErrors(["Wait for POS categories to finish loading, then select the file again."]);
      return;
    }
    try {
      const parsed = parseProductCsv(await file.text(), categories);
      setImportRows(parsed.rows);
      setImportErrors(parsed.errors);
    } catch {
      setImportRows([]);
      setImportErrors(["This CSV file could not be read. Save it as UTF-8 CSV and try again."]);
    }
  }

  async function runProductImport() {
    if (!importRows.length || importBusy) return;
    setImportBusy(true);
    setImportErrors([]);
    setImportResult(null);
    try {
      const result = await importRetailProducts(importRows);
      setImportResult(result);
      if (result.created > 0) setRefreshKey((value) => value + 1);
    } catch (cause) {
      setImportErrors([cause instanceof Error ? cause.message : "Could not import these products into Orithos."]);
    } finally {
      setImportBusy(false);
    }
  }

  return (
    <main className="flex h-full min-h-0 flex-col overflow-hidden bg-[var(--oh-surface)] print:overflow-visible print:h-auto">
      <div ref={scrollRoot} data-testid="product-results-scroll" className="flex min-h-0 flex-1 flex-col gap-4 overflow-auto overscroll-y-contain px-4 pb-4 md:px-6 print:overflow-visible print:h-auto">
      <header inert={stockBusy || categoryBusy} className="mt-4 flex shrink-0 flex-col items-stretch gap-3 md:mt-6 lg:flex-row lg:items-end lg:justify-between">
        <div className="min-w-0">
          <h1 className="oh-type-title flex flex-wrap items-baseline gap-2 text-[var(--oh-text)]">
            {inventoryReport ? "Inventory report" : "Products"}
            {!inventoryReport && totals && (
              <span className="text-base font-semibold text-[var(--oh-muted)]">{quantity(totals.totalItems)} Results</span>
            )}
          </h1>
          {(tab === "stocktake" || inventoryReport) && (
            <p className="oh-type-label mt-1 text-[var(--oh-muted)]">
              {tab === "stocktake" ? "Count physical stock and apply Orithos adjustments when write is enabled." : "Active, saleable Orithos products and on-hand inventory for this company and warehouse."}
            </p>
          )}

        </div>
        {tab === "catalogue" && (
        <div className="print:hidden flex w-full items-center justify-end gap-2 sm:w-auto">
          {inventoryReport && <Link href="/products" className="inline-flex h-11 shrink-0 items-center justify-center gap-2 rounded-lg border border-[var(--oh-border)] bg-white px-3 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"><PackageSearch size={16} /><span>Products</span></Link>}
          {!inventoryReport && <button type="button" onClick={() => { setCreateError(null); setNewProductOpen(true); }} disabled={connected !== true} className="inline-flex h-11 min-w-0 items-center justify-center gap-2 rounded-lg bg-[var(--oh-primary)] px-3 text-sm font-semibold text-white transition-colors hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50"><Plus size={16} /> Add Product</button>}
          {!inventoryReport && hasPermission("stock.products.edit") && <Link href="/products/merge" className="inline-flex h-11 shrink-0 items-center justify-center gap-2 rounded-lg border border-[var(--oh-border)] bg-white px-3 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"><GitMerge size={16} /> Merge Products</Link>}
          <button type="button" onClick={() => { clearNativeReadCache(); setRefreshKey((value) => value + 1); }} disabled={loading} aria-label="Refresh products" title="Refresh products" className="inline-flex h-11 w-11 shrink-0 items-center justify-center gap-2 rounded-lg border border-[var(--oh-border)] bg-white text-sm font-medium text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60 sm:w-auto sm:px-3">
            {loading ? <LoaderCircle size={16} className="animate-spin" /> : <RefreshCw size={16} />}<span className="hidden sm:inline">Refresh</span>
          </button>
          {inventoryReport && hasPermission("stock.products.view") && <button type="button" onClick={() => void exportProductsCsv()} disabled={connected !== true || exportBusy || loading} aria-label="Export all matching inventory rows to CSV" title="Export all matching inventory rows" className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-lg border border-[var(--oh-border)] bg-white disabled:opacity-50">{exportBusy ? <LoaderCircle size={16} className="animate-spin" /> : <Download size={16} />}</button>}
          {inventoryReport && hasPermission("stock.products.view") && <button type="button" onClick={() => void printInventoryReport()} disabled={connected !== true || loading} aria-label="Print all matching inventory rows" title="Print all matching inventory rows" className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-lg border border-[var(--oh-border)] bg-white disabled:opacity-50"><Printer size={16} /></button>}
          {inventoryReport && <ReportColumnChooser columns={[...INVENTORY_COLUMNS]} selected={inventoryColumns} required={["product"]} onChange={toggleInventoryColumn} />}
          {!inventoryReport && hasPermission("stock.products.import_export") && <details className="relative"><summary className="cursor-pointer rounded-lg border border-[var(--oh-border)] bg-white px-3 py-3 text-sm font-medium text-[var(--oh-text)] hover:bg-[var(--oh-surface)]">More</summary><div className="absolute right-0 z-20 mt-2 flex w-52 flex-col gap-2 rounded-lg border border-[var(--oh-border)] bg-white p-2 shadow-[var(--oh-shadow-card)]">
          {hasPermission("stock.products.import_export") && <><button type="button" onClick={() => void exportProductsCsv()} disabled={connected !== true || exportBusy} className="inline-flex h-11 shrink-0 items-center justify-center gap-2 rounded-lg border border-[var(--oh-border)] bg-white px-2.5 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50 sm:px-3">{exportBusy ? <LoaderCircle size={16} className="animate-spin" /> : <Download size={16} />}<span className="sm:hidden">Export</span><span className="hidden sm:inline">Export CSV</span></button>
          <button type="button" onClick={() => { setImportRows([]); setImportErrors([]); setImportResult(null); setImportFileName(""); setImportOpen(true); }} disabled={connected !== true} className="inline-flex h-11 shrink-0 items-center justify-center gap-2 rounded-lg border border-[var(--oh-border)] bg-white px-2.5 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50 sm:px-3"><FileUp size={16} /><span className="sm:hidden">Import</span><span className="hidden sm:inline">Import CSV</span></button></>}
          </div></details>}
        </div>
        )}
      </header>

      {dialog === "stock-list" && hasPermission("stock.products.view") && <StockWorkspaceDialog title="Stock list" variant="records" busy={false} onClose={() => setDialog(null)}><StockListPage /></StockWorkspaceDialog>}
      {dialog === "cost-reconciliation" && canAuditCosts && <StockWorkspaceDialog title="Cost Reconciliation" busy={false} onClose={() => setDialog(null)} actions={<Link href="/products/cost-reconciliation" className="inline-flex min-h-11 items-center rounded-lg border px-3 text-sm">Expand to full page</Link>}><CostReconciliationPanel /></StockWorkspaceDialog>}
      {dialog === "categories" && hasPermission("stock.products.edit") && <StockWorkspaceDialog title="Classifications" variant="records" busy={categoryBusy} onClose={() => setDialog(null)}><ClassificationsPanel onBusyChange={setCategoryBusy} onChanged={categoriesChanged} /></StockWorkspaceDialog>}
      {dialog === "stocktake" && hasPermission("stock.stocktake") && <StockWorkspaceDialog title="Stocktake" busy={stockBusy} onClose={() => setDialog(null)} actions={<button type="button" disabled={stockBusy} onClick={() => { const next = new URLSearchParams(searchParams.toString()); next.delete("dialog"); next.set("tab", "stocktake"); router.replace(`/products?${next}`, { scroll: false }); }} className="min-h-11 rounded-lg border px-3 text-sm disabled:opacity-50">Expand to full page</button>}><OdooStocktakePanel onBusyChange={setStockBusy} onApplied={stockApplied} /></StockWorkspaceDialog>}
      {connected === false ? (
        <section className="grid flex-1 place-items-center rounded-lg border border-[var(--oh-border)] bg-white p-8 text-center">
          <div className="max-w-md">
            <AlertCircle className="mx-auto text-amber-600" size={28} />
            <h2 className="mt-3 text-lg font-semibold text-[var(--oh-text)]">Sign in to view products</h2>
            <p className="mt-2 text-sm leading-6 text-[var(--oh-muted)]">
              {error || "Your staff session is required to load the Orithos catalogue and inventory for this store."}
            </p>
            <div className="mt-4 flex flex-wrap justify-center gap-2">
              <button type="button" onClick={() => setConnectionRetryKey((value) => value + 1)} disabled={checkingConnection} className="inline-flex h-11 items-center gap-2 rounded-md border border-[var(--oh-border)] bg-white px-4 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-60">{checkingConnection ? <LoaderCircle size={15} className="animate-spin" /> : <RefreshCw size={15} />} {checkingConnection ? "Retrying…" : "Retry"}</button>
              <Link href="/login" className="inline-flex h-11 items-center rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">Sign in</Link>
            </div>
          </div>
        </section>
      ) : tab === "stocktake" ? (
        <div className="min-h-0 flex-1 overflow-y-auto rounded-lg border border-[var(--oh-border)] bg-white p-4 shadow-[var(--oh-shadow-card)] md:p-5">
          {hasPermission("stock.stocktake") ? <><button type="button" disabled={stockBusy} onClick={() => router.replace("/products")} className="mb-4 inline-block text-sm underline disabled:opacity-50">Back to products · keep draft</button><OdooStocktakePanel onBusyChange={setStockBusy} onApplied={stockApplied} /></> : <p role="alert">You do not have access to stocktake.</p>}
        </div>
      ) : (
        <>
          {!inventoryReport ? (
            <div className="print:hidden flex shrink-0 flex-col gap-3">
              <label className="flex h-11 w-full items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-white px-3 transition-colors focus-within:border-[var(--oh-primary)] focus-within:ring-2 focus-within:ring-[var(--oh-primary)]/15">
                <Search size={17} className="text-[var(--oh-muted)]" />
                <input aria-label="Search products by name, barcode or SKU" value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Search product, barcode or SKU" className="min-w-0 flex-1 bg-transparent text-sm outline-none placeholder:text-[var(--oh-placeholder)]" />
              </label>
              {/* Match the Shopfront Products filter set so the same lookups and
                  counts can be compared on both systems. */}
              <div className="grid items-end gap-3 sm:grid-cols-2 lg:grid-cols-5">
                <FilterMultiSelect
                  label="Brand"
                  placeholder="Select..."
                  options={facetSelectOptions(filterOptions?.brands)}
                  values={brandFilterIds}
                  onChange={(values) => { requestRevision.current += 1; setLoading(true); setBrandFilterIds(values); }}
                />
                <FilterMultiSelect
                  label="Category"
                  placeholder="Select..."
                  options={facetSelectOptions(filterOptions?.categories)}
                  values={categoryFilterIds}
                  onChange={(values) => { requestRevision.current += 1; setLoading(true); setCategoryFilterIds(values); }}
                />
                <FilterMultiSelect
                  label="Family"
                  placeholder="Select..."
                  options={facetSelectOptions(filterOptions?.families)}
                  values={familyFilterIds}
                  onChange={(values) => { requestRevision.current += 1; setLoading(true); setFamilyFilterIds(values); }}
                />
                <FilterMultiSelect
                  label="Tag"
                  placeholder="Select..."
                  options={facetSelectOptions(filterOptions?.tags)}
                  values={tagFilterIds}
                  onChange={(values) => { requestRevision.current += 1; setLoading(true); setTagFilterIds(values); }}
                />
                <FilterMultiSelect
                  label="Supplier"
                  placeholder="Select..."
                  options={facetSelectOptions(filterOptions?.suppliers)}
                  values={supplierFilterIds}
                  onChange={(values) => { requestRevision.current += 1; setLoading(true); setSupplierFilterIds(values); }}
                />
              </div>
              {moreFiltersOpen && (
                <div className="grid items-end gap-3 sm:grid-cols-2 lg:grid-cols-4 lg:max-w-4xl">
                  <FilterMultiSelect
                    label="Status"
                    placeholder="Select..."
                    options={PRODUCT_STATUS_OPTIONS.map((option) => ({ value: option.value, label: option.label }))}
                    values={statusFilters}
                    onChange={(values) => { requestRevision.current += 1; setLoading(true); setStatusFilters(values); }}
                  />
                  <FilterMultiSelect
                    label="Type"
                    placeholder="Select..."
                    options={SHOPFRONT_TYPE_OPTIONS.map((option) => ({ value: option.value, label: option.label }))}
                    values={typeFilters}
                    onChange={(values) => { requestRevision.current += 1; setLoading(true); setTypeFilters(values); }}
                  />
                  <FilterMultiSelect
                    label="Retail Tax Rate"
                    placeholder="Select..."
                    options={shopfrontTaxRateOptions(filterOptions?.taxRates)}
                    values={taxRateFilterIds}
                    onChange={(values) => { requestRevision.current += 1; setLoading(true); setTaxRateFilterIds(values); }}
                  />
                  <FilterMultiSelect
                    label="Purchase Tax Rate"
                    placeholder="Select..."
                    options={shopfrontTaxRateOptions(filterOptions?.costTaxRates)}
                    values={costTaxRateFilterIds}
                    onChange={(values) => { requestRevision.current += 1; setLoading(true); setCostTaxRateFilterIds(values); }}
                  />
                </div>
              )}
              <div className="flex flex-wrap items-center gap-2">
                <button type="button" aria-expanded={moreFiltersOpen} onClick={() => setMoreFiltersOpen((value) => !value)} className="inline-flex min-h-11 items-center gap-1.5 rounded-lg border border-[var(--oh-border)] bg-white px-3 text-sm font-semibold text-[var(--oh-text)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
                  <SlidersHorizontal size={15} /> {moreFiltersOpen ? "Fewer filters" : "More filters"}
                  {!moreFiltersOpen && secondaryFilterCount > 0 && <span className="rounded-full bg-[var(--oh-primary)] px-1.5 text-[11px] font-bold leading-5 text-white">{secondaryFilterCount}</span>}
                </button>
                {catalogueFiltersActive() && (
                  <button type="button" onClick={clearFilters} className="inline-flex min-h-11 items-center gap-1 rounded-lg px-3 text-xs font-semibold text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)]"><X size={14} /> Clear filters</button>
                )}
              </div>
            </div>
          ) : (
            <div className="print:hidden flex shrink-0 flex-wrap items-center gap-3">
              <label className="flex h-11 w-full min-w-0 flex-1 items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-white px-3 transition-colors focus-within:border-[var(--oh-primary)] focus-within:ring-2 focus-within:ring-[var(--oh-primary)]/15">
                <Search size={17} className="text-[var(--oh-muted)]" />
                <input aria-label="Search products by name, barcode or SKU" value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Search product, barcode or SKU" className="min-w-0 flex-1 bg-transparent text-sm outline-none placeholder:text-[var(--oh-placeholder)]" />
              </label>
              <select aria-label="Filter by POS category" aria-busy={categoryLoading} value={categoryGroups.find((group) => group.some((item) => item.id === categoryId))?.[0].id ?? ""} onChange={(event) => selectCategory(event.target.value)} disabled={categoryLoading} className="h-11 w-full min-w-0 rounded-lg border border-[var(--oh-border)] bg-white px-3 text-sm text-[var(--oh-text)] outline-none transition-colors focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15 disabled:cursor-not-allowed disabled:opacity-60 sm:w-[220px] sm:flex-none">
                <option value="">All categories</option>
                {categoryOptions.map((category) => <option key={category.id} value={category.id}>{category.parent_id ? `${category.parent_id[1]} / ` : ""}{category.name}</option>)}
              </select>
              <label className="grid shrink-0 gap-1 text-xs font-medium text-[var(--oh-muted)]">Orithos stock status
                <select aria-label="Filter inventory by Orithos stock status" value={inventoryFilter} onChange={(event) => {
                  const value = event.target.value as "all" | "zero" | "negative";
                  setInventoryFilter(value);
                  const params = new URLSearchParams(searchParams.toString());
                  if (value === "all") params.delete("stock"); else params.set("stock", value);
                  router.replace(`/reports/inventory${params.size ? `?${params}` : ""}`, { scroll: false });
                }} className="min-h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 text-sm text-[var(--oh-text)]">
                  <option value="all">All Orithos stock</option><option value="zero">Zero Orithos stock</option><option value="negative">Negative Orithos stock</option>
                </select>
              </label>
            </div>
          )}

          {inventoryReport && <label className="print:hidden grid shrink-0 gap-1 text-xs font-medium text-[var(--oh-muted)] xl:hidden">Sort by
            <select aria-label="Sort inventory" value={`${sortBy}:${sortDirection}`} onChange={(event) => { const [field, direction] = event.target.value.split(":"); changeSort(field as InventorySort, direction as InventoryDirection); }} className="min-h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 text-sm">
              {([ ["name", "Product"], ["category", "Category"], ["shopfront_quantity", "On hand"], ["qty_available", "Orithos inventory"], ["price_included", "Orithos sale price"] ] as const).flatMap(([field, label]) => (["asc", "desc"] as const).map((direction) => <option key={`${field}:${direction}`} value={`${field}:${direction}`}>{label} · {direction === "asc" ? "Ascending" : "Descending"}</option>))}
            </select>
          </label>}

          {inventoryReport && <label className="print:hidden grid shrink-0 gap-1 text-xs font-medium text-[var(--oh-muted)] md:hidden">Quick view
            <select aria-label="Catalogue quick view" value={catalogueView} onChange={(event) => selectView(event.target.value as CatalogueView)} className="h-11 min-w-0 rounded-lg border border-[var(--oh-border)] bg-white px-3 text-sm text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)]">
              {CATALOGUE_VIEWS.map((view) => <option key={view.value} value={view.value}>{view.label}</option>)}
            </select>
          </label>}
          {inventoryReport && <div className="print:hidden hidden shrink-0 flex-wrap gap-2 md:flex" role="group" aria-label="Catalogue quick filters">
            {CATALOGUE_VIEWS.map((view) => <button key={view.value} type="button" aria-pressed={catalogueView === view.value} onClick={() => selectView(view.value)} disabled={catalogueView === view.value} className={`min-h-11 rounded-lg border px-3 text-xs font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] ${catalogueView === view.value ? "border-[var(--oh-primary)] bg-[var(--oh-primary)] text-white" : "border-[var(--oh-border)] bg-white text-[var(--oh-text-secondary)] hover:border-[var(--oh-primary)]"}`}>{view.label}</button>)}
            {(query || categoryId || catalogueView !== "all" || inventoryFilter !== "all") && <button type="button" onClick={clearFilters} className="inline-flex min-h-11 items-center gap-1 rounded-lg px-3 text-xs font-semibold text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)]"><X size={14} /> Clear filters</button>}
          </div>}
          {inventoryReport && (query || categoryId || catalogueView !== "all" || inventoryFilter !== "all") && <button type="button" onClick={clearFilters} className="min-h-11 shrink-0 self-start rounded-lg px-3 text-xs font-semibold text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)] md:hidden">Clear filters</button>}
          {filterOptionsError && !inventoryReport && <div role="alert" className="shrink-0 rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-950">{filterOptionsError} Filter dropdowns may be incomplete until they reload.</div>}

          {inventoryReport && (
            <p className="oh-type-meta -mt-2 shrink-0 leading-5 text-[var(--oh-muted)]">
              {`Store scope: Orithos on-hand · ${inventorySource?.source ?? "product inventory"}.`}
              <span className="ml-1">· Prepared {lastLoadedAt !== null ? formatStoreEpoch(lastLoadedAt, storeTimezone) : "—"}</span>
            </p>
          )}
          {categoryError && <div role="alert" className="flex shrink-0 flex-wrap items-center justify-between gap-2 rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-950"><span>{categoryError} Category filtering and CSV import may be unavailable until it reloads.</span><button type="button" onClick={() => setCategoryRetryKey((value) => value + 1)} disabled={categoryLoading} className="inline-flex min-h-11 items-center gap-2 rounded-md border border-amber-300 bg-white px-3 font-semibold text-amber-950 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-amber-700 disabled:opacity-60"><RefreshCw size={14} /> Retry categories</button></div>}
          {error && <div role="alert" className="flex shrink-0 flex-wrap items-center justify-between gap-2 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-900"><span>{error}{items.length > 0 && " The list below is the last successful result and may be out of date."}</span><button type="button" onClick={() => void loadProducts(!expired && items.length > 0 && (!inventoryReport || Boolean(snapshotId.current)))} disabled={loading} className="inline-flex min-h-11 items-center gap-2 rounded-md border border-red-300 bg-white px-3 font-semibold text-red-900 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-red-700 disabled:opacity-60">{loading ? <LoaderCircle size={14} className="animate-spin" /> : <RefreshCw size={14} />} {expired ? "Refresh results" : "Retry"}</button></div>}

          <section aria-busy={resultsPending} className="shrink-0 overflow-visible rounded-lg border border-[var(--oh-border)] bg-white shadow-[var(--oh-shadow-card)]">
            <div className="hidden overflow-x-auto xl:block">
            <table aria-label="Orithos product catalogue" className="w-full min-w-[1080px] border-collapse text-left text-sm">
              <thead className="sticky top-0 z-10 bg-[var(--oh-surface)] text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)] shadow-[0_1px_0_var(--oh-border)]">
                <tr>
                  {!inventoryReport && <th scope="col" className="px-4 py-3">Status</th>}
                  {inventoryColumns.includes("product") && sortHeader("name", "Product")}
                  {inventoryColumns.includes("category") && sortHeader("category", "Category")}
                  {inventoryReport && inventoryColumns.includes("barcode") && <th scope="col" className="px-4 py-3">Barcode</th>}
                  {inventoryReport && inventoryColumns.includes("sku") && <th scope="col" className="px-4 py-3">SKU</th>}
                  {(!inventoryReport || inventoryColumns.includes("cost")) && <th scope="col" className="px-4 py-3">Cost</th>}
                  {inventoryColumns.includes("quantity") && sortHeader(inventoryReport ? "shopfront_quantity" : "qty_available", inventoryReport ? "On hand" : "Inventory")}
                  {inventoryReport && inventoryColumns.includes("odoo_quantity") && sortHeader("qty_available", "Orithos inventory")}
                  {inventoryReport && inventoryColumns.includes("unit") && <th scope="col" className="px-4 py-3">Unit</th>}
                  {inventoryColumns.includes("price") && sortHeader("price_included", inventoryReport ? "Orithos sale price · AUD" : "Price")}
                  {inventoryReport && inventoryColumns.includes("pos") && <th scope="col" className="px-4 py-3">POS</th>}
                  {!inventoryReport && <><th scope="col" className="px-4 py-3">Performance</th><th scope="col" className="sticky right-0 z-20 border-l border-[var(--oh-border)] bg-[var(--oh-surface)] px-4 py-3 text-center">Actions</th></>}
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--oh-border)]">
                {initialLoading ? Array.from({ length: 6 }, (_, index) => <tr key={`product-skeleton-${index}`} aria-hidden="true">
                  <td colSpan={inventoryReport ? inventoryColumns.length : 8} className="px-4 py-3"><div className="grid grid-cols-[1.3fr_1fr_1fr_.7fr_.7fr_.65fr_.55fr] items-center gap-4">
                    <span className="h-4 animate-pulse rounded bg-[var(--oh-border)]" /><span className="h-4 animate-pulse rounded bg-[var(--oh-border)]" /><span className="h-4 animate-pulse rounded bg-[var(--oh-border)]" /><span className="h-4 animate-pulse rounded bg-[var(--oh-border)]" /><span className="h-4 animate-pulse rounded bg-[var(--oh-border)]" /><span className="h-6 animate-pulse rounded-full bg-[var(--oh-border)]" /><span className="ml-auto h-11 w-16 animate-pulse rounded-lg bg-[var(--oh-border)]" />
                  </div></td>
                </tr>) : items.length === 0 ? (
                  <tr><td colSpan={inventoryColumns.length + (inventoryReport ? 0 : 1)} className="px-4 py-16 text-center"><div className="mx-auto max-w-md"><p className="text-sm font-semibold text-[var(--oh-text)]">{(inventoryReport ? (debouncedQuery || categoryId || catalogueView !== "all") : catalogueFiltersActive()) ? "No matching products" : "No products yet"}</p><p className="mt-1 text-sm text-[var(--oh-muted)]">{(inventoryReport ? (debouncedQuery || categoryId || catalogueView !== "all") : catalogueFiltersActive()) ? "Try another search, category or quick filter." : "Add a product or import your catalogue to get started."}</p>{(inventoryReport ? (debouncedQuery || categoryId || catalogueView !== "all") : catalogueFiltersActive()) ? <button type="button" onClick={clearFilters} className="mt-4 inline-flex min-h-11 items-center justify-center rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">Clear filters</button> : <Link href="/settings/integrations" className="mt-4 inline-flex min-h-11 items-center justify-center rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">Open Integrations</Link>}</div></td></tr>
                ) : (printItems ?? items).map((product) => {
                  const productCategories = product.pos_categ_ids.map((id) => categoryNames.get(id) || `Category #${id}`);
                  const displayCategory = typeof product.shopfront_source_category === "string" && product.shopfront_source_category.trim()
                    ? product.shopfront_source_category.trim()
                    : productCategories.length ? productCategories.join(", ") : "Uncategorised";
                  const fullName = product.shopfront_source_name || (typeof product.display_name === "string" ? product.display_name : product.name);
                  const label = friendlyProductName(fullName);
                  const skuShort = truncateSku(typeof product.default_code === "string" ? product.default_code : undefined);
                  const sourceQty = typeof product.shopfront_quantity === "number" ? product.shopfront_quantity : null;
                  const sourceStockMismatch = sourceQty !== null && Math.abs(sourceQty - product.qty_available) > 0.0001;
                  return (
                    <tr key={product.id} className="group hover:bg-[var(--oh-tile-blue-bg)]/60">
                      {!inventoryReport && <td className="px-4 py-3">{productStatusBadge(product)}</td>}
                      {inventoryColumns.includes("product") && <td className="px-4 py-3"><span className="flex items-center gap-2.5"><ProductImage productId={product.id} name={label} refreshToken={refreshKey} className="h-10 w-10 border border-[var(--oh-border)] bg-white" /><span className="min-w-0"><Link href={`/products/${product.id}/view`} onClick={() => rememberProductsViewForInventory()} title={fullName} className="min-h-11 text-left font-semibold text-[var(--oh-text)] hover:text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)]">{label}</Link><CatalogueIssues product={product} /></span></span></td>}
                      {inventoryColumns.includes("category") && <td className="px-4 py-3 text-[var(--oh-text-secondary)]">{displayCategory}</td>}
                      {inventoryReport && inventoryColumns.includes("barcode") && <td className="px-4 py-3 text-[var(--oh-text-secondary)]">{product.barcode || "—"}</td>}
                      {inventoryReport && inventoryColumns.includes("sku") && <td className="px-4 py-3 text-[var(--oh-text-secondary)]">{skuShort || "—"}</td>}
                      {(!inventoryReport || inventoryColumns.includes("cost")) && <td className="px-4 py-3 tabular-nums"><ShopfrontCostDetails product={product} showOdooCost={!inventoryReport} compact />{product.shopfront_source_duplicate_count && product.shopfront_source_duplicate_count > 1 && <span className="mt-1 block text-[11px] text-amber-800">Source link needs review · {product.shopfront_source_duplicate_count} matches</span>}</td>}
                      {inventoryColumns.includes("quantity") && <td className={`px-4 py-3 text-right tabular-nums ${sourceQty === null ? "font-medium text-amber-700" : sourceQty > 0 ? "text-[var(--oh-text)]" : "font-medium text-amber-700"}`}><ShopfrontInventoryDetails product={product} showTotal={false} />{sourceStockMismatch && <span className="mt-0.5 block text-[11px] font-medium text-amber-800">Orithos {quantity(product.qty_available)} · mismatch</span>}</td>}
                      {inventoryReport && inventoryColumns.includes("odoo_quantity") && <td className="px-4 py-3 text-right tabular-nums text-[var(--oh-text-secondary)]">{quantity(product.qty_available)} {product.uom_id ? product.uom_id[1] : ""}</td>}
                      {inventoryReport && inventoryColumns.includes("unit") && <td className="px-4 py-3 text-[var(--oh-text-secondary)]">{product.uom_id ? product.uom_id[1] : "—"}</td>}
                      {inventoryColumns.includes("price") && <td className="px-4 py-3 text-right font-semibold tabular-nums text-[var(--oh-text)]">{inventoryReport ? <CataloguePrice product={product} /> : (() => { const priceText = cataloguePriceText(product); return priceText ? <span title={cataloguePriceTitle(product)}>{priceText}</span> : <span className="font-normal text-[var(--oh-muted)]">No shelf price</span>; })()}</td>}
                      {inventoryReport && inventoryColumns.includes("pos") && <td className="px-4 py-3">{product.available_in_pos ? <span className="rounded-full bg-emerald-50 px-2.5 py-1 text-xs font-medium text-emerald-800">Available</span> : <span className="rounded-full bg-slate-100 px-2.5 py-1 text-xs font-medium text-slate-600">Hidden</span>}</td>}
                      {!inventoryReport && <td className="px-4 py-3"><div className="flex min-w-[140px] flex-col items-center gap-1" title={`${performanceSourceLabel(product.performance_source)} · weekly revenue over the past 6 months`}><Sparkline points={product.weeklyRevenue6m ?? []} width={132} height={36} /><span className="text-[11px] tabular-nums text-[var(--oh-muted)]">{product.weeklyRevenue6m ? `${money(product.weeklyRevenue6m.reduce((sum, point) => sum + point, 0))} · 6m revenue` : "Performance unavailable"}</span></div></td>}
                      {!inventoryReport && <td className="sticky right-0 z-10 border-l border-[var(--oh-border)] bg-white px-4 py-3 text-center group-hover:bg-[var(--oh-tile-blue-bg)]"><div className="flex items-center justify-center gap-2"><Link href={`/products/${product.id}/view`} onClick={() => rememberProductsViewForInventory()} aria-label={`View ${label}`} className="inline-flex min-h-11 cursor-pointer items-center gap-1.5 font-semibold text-sky-700 hover:underline focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)]"><Eye size={15} /> View</Link>{(product.shopfront_source_duplicate_count ?? 0) > 1 ? <span className="text-xs text-amber-800">Review mapping</span> : <><button type="button" onClick={() => { setEditingProduct(product); setCategoriesTouched(false); setEditError(null); }} aria-label={`Edit ${label}`} className="inline-flex min-h-11 cursor-pointer items-center gap-1.5 font-semibold text-emerald-700 hover:underline focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)]"><Pencil size={14} /> Edit</button><button type="button" onClick={() => requestDeleteProduct(product)} aria-label={`Delete ${label}`} className="inline-flex min-h-11 cursor-pointer items-center gap-1.5 font-semibold text-red-700 hover:underline focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)]"><Trash2 size={14} /> Delete</button></>}</div></td>}
                    </tr>
                  );
                })}
              </tbody>
            </table>
            </div>
            <div className="divide-y divide-[var(--oh-border)] xl:hidden">
              {initialLoading ? (
                <div aria-hidden="true" className="divide-y divide-[var(--oh-border)]">
                  {Array.from({ length: 6 }, (_, index) => <div key={`product-mobile-skeleton-${index}`} aria-hidden="true" className="px-4 py-4">
                    <div className="flex items-center justify-between gap-3"><span className="h-4 w-44 animate-pulse rounded bg-[var(--oh-border)]" /><span className="h-4 w-20 animate-pulse rounded bg-[var(--oh-border)]" /></div>
                    <div className="mt-3 grid grid-cols-2 gap-3"><span className="h-3 w-28 animate-pulse rounded bg-[var(--oh-border)]" /><span className="h-3 w-24 animate-pulse rounded bg-[var(--oh-border)]" /><span className="h-3 w-20 animate-pulse rounded bg-[var(--oh-border)]" /></div>
                    <div className="mt-3 flex justify-end border-t border-[var(--oh-border)] pt-3"><span className="h-11 w-20 animate-pulse rounded-lg bg-[var(--oh-border)]" /></div>
                  </div>)}
                </div>
              ) : items.length === 0 ? (
                <div className="px-4 py-12 text-center">
                  <p className="text-sm font-semibold text-[var(--oh-text)]">{(inventoryReport ? (debouncedQuery || categoryId || catalogueView !== "all") : catalogueFiltersActive()) ? "No matching products" : "No products yet"}</p>
                  <p className="mt-1 text-sm text-[var(--oh-muted)]">{(inventoryReport ? (debouncedQuery || categoryId || catalogueView !== "all") : catalogueFiltersActive()) ? "Try another search, category or quick filter." : "Add a product or import your catalogue to get started."}</p>
                  {(inventoryReport ? (debouncedQuery || categoryId || catalogueView !== "all") : catalogueFiltersActive()) ? <button type="button" onClick={clearFilters} className="mt-4 inline-flex min-h-11 items-center justify-center rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">Clear filters</button> : <Link href="/settings/integrations" className="mt-4 inline-flex min-h-11 items-center justify-center rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">Open Integrations</Link>}
                </div>
              ) : (printItems ?? items).map((product) => {
                const productCategories = product.pos_categ_ids.map((id) => categoryNames.get(id) || `Category #${id}`);
                const displayCategory = typeof product.shopfront_source_category === "string" && product.shopfront_source_category.trim()
                  ? product.shopfront_source_category.trim()
                  : productCategories.length ? productCategories.join(", ") : "Uncategorised";
                const fullName = product.shopfront_source_name || (typeof product.display_name === "string" ? product.display_name : product.name);
                const label = friendlyProductName(fullName);
                const skuShort = truncateSku(typeof product.default_code === "string" ? product.default_code : undefined);
                const sourceQty = typeof product.shopfront_quantity === "number" ? product.shopfront_quantity : null;
                const sourceStockMismatch = sourceQty !== null && Math.abs(sourceQty - product.qty_available) > 0.0001;
                return (
                  <article key={product.id} className="px-4 py-3.5">
                    <header className="flex items-start justify-between gap-3">
                    <div className="flex min-w-0 items-center gap-3">{(!inventoryReport || inventoryColumns.includes("product")) && <ProductImage productId={product.id} name={label} refreshToken={refreshKey} className="h-14 w-14 border border-[var(--oh-border)] bg-white" />}<div className="min-w-0"><Link href={`/products/${product.id}/view`} onClick={() => rememberProductsViewForInventory()} title={fullName} className="min-h-11 break-words text-left text-sm font-semibold text-[var(--oh-text)] hover:text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)]">{label}</Link>{(!inventoryReport || inventoryColumns.includes("sku")) && skuShort && <p className="mt-0.5 text-xs text-[var(--oh-muted)]" title={product.default_code || undefined}>SKU {skuShort}</p>}</div></div>
                      {(!inventoryReport || inventoryColumns.includes("price")) && <p className="shrink-0 text-right text-sm font-semibold tabular-nums text-[var(--oh-text)]">{inventoryReport ? <CataloguePrice product={product} /> : (() => { const priceText = cataloguePriceText(product); return priceText ? <span title={cataloguePriceTitle(product)}>{priceText}</span> : <span className="font-normal text-[var(--oh-muted)]">No shelf price</span>; })()}</p>}
                    </header>
                    <dl className="mt-2 grid grid-cols-1 gap-x-3 gap-y-1.5 text-xs min-[360px]:grid-cols-2">
                      {(!inventoryReport || inventoryColumns.includes("category")) && <div className="flex min-w-0 items-baseline gap-1.5"><dt className="shrink-0 text-xs text-[var(--oh-muted)]">Category</dt><dd className="min-w-0 truncate text-[var(--oh-text-secondary)]">{displayCategory}</dd></div>}
                      {(!inventoryReport || inventoryColumns.includes("cost")) && <div className="flex min-w-0 items-baseline gap-1.5"><dt className="shrink-0 text-xs text-[var(--oh-muted)]">Cost</dt><dd className="min-w-0 text-[var(--oh-text-secondary)]"><ShopfrontCostDetails product={product} showOdooCost={!inventoryReport} compact /></dd></div>}
                      {(!inventoryReport || inventoryColumns.includes("barcode")) && <div className="flex min-w-0 items-baseline gap-1.5"><dt className="shrink-0 text-xs text-[var(--oh-muted)]">Barcode</dt><dd className="min-w-0 truncate text-[var(--oh-text-secondary)]" title={product.barcode || undefined}>{product.barcode || "—"}</dd></div>}
                      {(!inventoryReport || inventoryColumns.includes("quantity")) && <div className="flex min-w-0 items-baseline gap-1.5"><dt className="shrink-0 text-xs text-[var(--oh-muted)]">Inventory</dt><dd className={`min-w-0 tabular-nums ${sourceQty === null ? "font-medium text-amber-700" : sourceQty > 0 ? "text-[var(--oh-text-secondary)]" : "font-medium text-amber-700"}`}><ShopfrontInventoryDetails product={product} showTotal={false} />{sourceStockMismatch && <span className="block text-[11px] font-medium text-amber-800">Orithos {quantity(product.qty_available)} · mismatch</span>}</dd></div>}
                      {inventoryReport && inventoryColumns.includes("unit") && <div className="flex items-baseline gap-1.5"><dt className="shrink-0 text-xs text-[var(--oh-muted)]">Unit</dt><dd className="text-[var(--oh-text-secondary)]">{product.uom_id ? product.uom_id[1] : "—"}</dd></div>}
                      {!inventoryReport && <div className="flex min-w-0 items-center gap-2"><dt className="shrink-0 text-xs text-[var(--oh-muted)]">Performance</dt><dd className="flex min-w-0 items-center gap-2"><Sparkline points={product.weeklyRevenue6m ?? []} width={82} height={26} /><span className="text-[11px] tabular-nums text-[var(--oh-muted)]">{product.weeklyRevenue6m ? `${money(product.weeklyRevenue6m.reduce((sum, point) => sum + point, 0))} · 6m revenue` : "Unavailable"}</span></dd></div>}
                    </dl>
                    <CatalogueIssues product={product} /><footer className="mt-2 flex items-center justify-between gap-3 border-t border-[var(--oh-border)] pt-2">
                      {(!inventoryReport || inventoryColumns.includes("pos")) && (product.available_in_pos ? <span className="rounded-full bg-emerald-50 px-2.5 py-1 text-xs font-medium text-emerald-800">Available in POS</span> : <span className="rounded-full bg-slate-100 px-2.5 py-1 text-xs font-medium text-slate-600">Hidden from POS</span>)}
                      {!inventoryReport && ((product.shopfront_source_duplicate_count ?? 0) > 1 ? <span className="text-xs text-amber-800">Review source mapping</span> : <button type="button" onClick={() => { setEditingProduct(product); setCategoriesTouched(false); setEditError(null); }} aria-label={`Edit ${label}`} className="inline-flex h-11 shrink-0 cursor-pointer items-center gap-1.5 rounded-lg border border-[var(--oh-border)] px-3 text-xs font-semibold text-[var(--oh-text)] transition-colors hover:border-[var(--oh-primary)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"><Pencil size={14} /> Edit</button>)}
                    </footer>
                  </article>
                );
              })}
            </div>
          </section>

          <div ref={sentinel} aria-hidden="true" className="print:hidden h-px shrink-0" />

        </>
      )}
      {connected === true && tab !== "stocktake" && inventoryReport && <ShopfrontInventorySummary productCount={totals?.totalItems} />}
      </div>
      {connected === true && tab !== "stocktake" && (
          <footer className="flex shrink-0 flex-wrap items-center justify-between gap-x-6 gap-y-2 border-t border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-3 pr-24 md:px-6 md:pr-24 text-sm shadow-[0_-2px_8px_#0000000a]" aria-label={inventoryReport ? "Totals for matching Orithos inventory products" : "Orithos catalogue totals"}>
            <div className="flex min-w-0 flex-wrap items-center gap-x-4 gap-y-2">
              <span role="status" aria-live="polite" className="inline-flex items-center gap-2 text-[var(--oh-muted)]">
                {(loading || loadingMore || queryPending) && <LoaderCircle aria-hidden="true" size={14} className="animate-spin" />}
                {!hasLoaded ? "Loading products…" : loadingMore ? "Loading more products…" : resultsPending ? "Updating products…" : totals ? (totals.totalItems === 0 ? "0 products shown" : hasNext ? `Showing ${quantity(renderedProductCount)} of ${quantity(totals.totalItems)} products` : `All ${quantity(totals.totalItems)} products shown`) : error ? "Results unavailable" : "Totals unavailable"}
              </span>
              {hasNext && hasLoaded && !error && <button type="button" onClick={() => void loadProducts(true)} disabled={loading || loadingMore || queryPending} className="print:hidden inline-flex min-h-11 min-w-[7.5rem] items-center justify-center gap-2 rounded-md border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-primary)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-60">{loadingMore && <LoaderCircle aria-hidden="true" size={14} className="animate-spin" />}{loadingMore ? "Loading more…" : "Load more"}</button>}
            </div>
            {inventoryReport && totals && <div className="flex flex-wrap items-center gap-x-6 gap-y-2">
              <span>Positive on-hand units <strong className="ml-2 tabular-nums">{totals.totalQty === null ? "Mixed units" : quantity(totals.totalQty)}</strong></span>
              <details className="relative">
                <summary className="flex min-h-11 cursor-pointer list-none items-center text-xs font-medium text-[var(--oh-muted)] underline decoration-dotted underline-offset-2 focus-visible:outline-2 focus-visible:outline-[var(--oh-primary)]">How stock totals work</summary>
                <div className="absolute bottom-full right-0 z-20 mb-2 w-72 rounded-xl border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] p-3 text-xs leading-5 text-[var(--oh-text-secondary)] shadow-lg">
                  <p>Positive on-hand units sum Orithos stock balances for these products.</p>
                  {totals.negativeStockItems > 0 && <p className="mt-1 text-amber-800">{quantity(totals.negativeStockItems)} products have negative stock. Negative balances are excluded from the total.</p>}
                  {totals.mixedUnits && <p className="mt-1">Different stock units cannot be added together.</p>}
                </div>
              </details>
            </div>}
          </footer>
      )}


      {editingProduct && createPortal(<div className="fixed inset-0 z-[90] grid place-items-center overflow-y-auto bg-slate-950/40 p-4" onMouseDown={(event) => { if (event.target === event.currentTarget && !savingProduct && !deletingProduct) setEditingProduct(null); }}>
        <section role="dialog" aria-modal="true" aria-labelledby="product-edit-title" className="my-auto max-h-[calc(100dvh-2rem)] w-full max-w-xl overflow-y-auto rounded-xl border border-[var(--oh-border)] bg-white p-4 shadow-2xl sm:p-5 md:p-6">
          <header className="flex items-start justify-between gap-4">
            <div><h2 id="product-edit-title" className="text-lg font-semibold text-[var(--oh-text)]">Edit product</h2><p className="mt-1 text-sm text-[var(--oh-muted)]">{editingProduct.display_name || editingProduct.name} · Orithos #{editingProduct.id}</p></div>
            <button type="button" onClick={() => setEditingProduct(null)} disabled={savingProduct || deletingProduct} aria-label="Close" className="grid h-11 w-11 shrink-0 place-items-center rounded-lg text-[var(--oh-muted)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50"><X size={18} /></button>
          </header>
          <form onSubmit={(event) => void saveProduct(event)} className="mt-5 grid gap-4">
            <div className="grid gap-4 sm:grid-cols-2">
              <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]"><span>Base sale price (AUD) <span className="text-red-700">*</span></span>
                <input ref={productEditPriceInputRef} name="list_price" type="number" min="0" max="1000000" step="0.01" required defaultValue={Number(editingProduct.list_price).toFixed(2)} className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15" />
              </label>
              <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]">SKU
                <input name="default_code" maxLength={64} defaultValue={editingProduct.default_code || ""} className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15" />
              </label>
            </div>
            <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]">Barcode
              <input name="barcode" maxLength={64} defaultValue={editingProduct.barcode || ""} className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15" />
            </label>
            <label className="grid gap-2 text-sm font-medium text-[var(--oh-text)]">Product image <span className="text-xs font-normal text-[var(--oh-muted)]">Optional · saved to Orithos and compressed before upload</span>
              <div className="flex items-center gap-3"><ProductImage productId={editingProduct.id} name={editingProduct.name} refreshToken={refreshKey} className="h-16 w-16 border border-[var(--oh-border)] bg-white" /><input name="product_image" type="file" accept="image/jpeg,image/png,image/webp" disabled={savingProduct} className="min-w-0 flex-1 text-xs file:mr-2 file:min-h-10 file:rounded-md file:border-0 file:bg-[var(--oh-surface)] file:px-3 file:font-semibold file:text-[var(--oh-text)]" /></div>
            </label>
            <fieldset className="grid gap-2">
              <legend className="text-sm font-medium text-[var(--oh-text)]">POS categories</legend>
                <div className="grid max-h-48 gap-1 overflow-y-auto rounded-lg border border-[var(--oh-border)] p-2 sm:grid-cols-2">
                {categories.map((category) => <label key={category.id} className="flex min-h-11 items-center gap-2 rounded-lg px-2 text-sm text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface)]">
                  <input type="checkbox" name="pos_categ_ids" value={category.id} defaultChecked={editingProduct.pos_categ_ids.includes(category.id)} onChange={() => setCategoriesTouched(true)} className="accent-[var(--oh-primary)]" />
                  <span className="truncate">{category.parent_id ? `${category.parent_id[1]} / ` : ""}{category.name}</span>
                </label>)}
                {!categories.length && <p className="px-2 py-3 text-sm text-[var(--oh-muted)]">No POS categories are available.</p>}
              </div>
            </fieldset>
            <label className="flex min-h-11 cursor-pointer items-start gap-2 text-sm text-[var(--oh-text)]"><input type="checkbox" name="available_in_pos" defaultChecked={editingProduct.available_in_pos} className="mt-0.5 accent-[var(--oh-primary)]" /><span><span className="block font-medium">Available in POS</span><span className="mt-0.5 block text-xs text-[var(--oh-muted)]">Hide this product from register searches without deleting it.</span></span></label>
            <p className="rounded-md bg-[var(--oh-surface)] px-3 py-2 text-xs leading-5 text-[var(--oh-muted)]">The base price follows the product’s Orithos tax configuration. Stock is managed through receipts and inventory adjustments.</p>
            {editError && <p role="alert" className="rounded-md border border-red-200 bg-red-50 px-3 py-2.5 text-sm text-red-900">{editError}</p>}
            <footer className="flex flex-col gap-2 border-t border-[var(--oh-border)] pt-4 sm:flex-row sm:items-center sm:justify-between">
              <button type="button" onClick={requestDeleteEditingProduct} disabled={savingProduct || deletingProduct} className="inline-flex h-11 w-full items-center justify-center gap-2 rounded-md border border-red-200 bg-white px-4 text-sm font-semibold text-red-800 hover:bg-red-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-red-700 disabled:opacity-50 sm:w-auto"><Trash2 size={15} /> Delete…</button>
              <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
                <button type="button" onClick={() => setEditingProduct(null)} disabled={savingProduct || deletingProduct} className="h-11 w-full rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50 sm:w-auto">Cancel</button>
                <button type="submit" disabled={savingProduct || deletingProduct} className="inline-flex h-11 w-full items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-60 sm:w-auto">{savingProduct ? <LoaderCircle size={15} className="animate-spin" /> : <Check size={15} />} Save changes</button>
              </div>
            </footer>
          </form>
        </section>
      </div>, document.body)}

      {deleteTarget && createPortal(<div className="fixed inset-0 z-[100] grid place-items-center overflow-y-auto bg-slate-950/40 p-4" onMouseDown={(event) => { if (event.target === event.currentTarget && !deletingProduct) setDeleteTarget(null); }}>
        <section role="alertdialog" aria-modal="true" aria-labelledby="product-delete-title" aria-describedby="product-delete-description" className="my-auto max-h-[calc(100dvh-2rem)] w-full max-w-md overflow-y-auto rounded-xl border border-[var(--oh-border)] bg-white p-4 shadow-2xl sm:p-5">
          <div className="flex items-start gap-3">
            <span className="grid h-11 w-11 shrink-0 place-items-center rounded-full bg-red-50 text-red-700"><Trash2 size={19} aria-hidden="true" /></span>
            <div className="min-w-0">
              <h2 id="product-delete-title" className="text-lg font-semibold text-[var(--oh-text)]">Delete “{deleteProductLabel}”?</h2>
              <p id="product-delete-description" className="mt-2 text-sm leading-6 text-[var(--oh-text-secondary)]">This permanently removes the product from Orithos. This cannot be undone.</p>
              <p className="mt-1 text-xs text-[var(--oh-muted)]">Orithos #{deleteTarget.id}</p>
            </div>
          </div>
          {deleteError && <p role="alert" className="mt-4 rounded-md border border-red-200 bg-red-50 px-3 py-2.5 text-sm text-red-900">{deleteError}</p>}
          <footer className="mt-5 flex flex-col-reverse gap-2 border-t border-[var(--oh-border)] pt-4 sm:flex-row sm:justify-end">
            <button ref={deleteCancelRef} type="button" onClick={() => setDeleteTarget(null)} disabled={deletingProduct} className="h-11 w-full rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50 sm:w-auto">Cancel</button>
            <button type="button" onClick={() => void confirmDeleteProduct()} disabled={deletingProduct} className="inline-flex h-11 w-full items-center justify-center gap-2 rounded-md bg-red-700 px-4 text-sm font-semibold text-white hover:bg-red-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-red-700 disabled:cursor-wait disabled:opacity-60 sm:w-auto">{deletingProduct ? <LoaderCircle size={15} className="animate-spin" /> : <Trash2 size={15} />}{deletingProduct ? "Deleting…" : "Delete product"}</button>
          </footer>
        </section>
      </div>, document.body)}

      {importOpen && createPortal(<div className="fixed inset-0 z-[90] grid place-items-center overflow-y-auto bg-slate-950/40 p-4" onMouseDown={(event) => { if (event.target === event.currentTarget && !importBusy) setImportOpen(false); }}>
        <section role="dialog" aria-modal="true" aria-labelledby="product-import-title" className="my-auto max-h-[calc(100dvh-2rem)] w-full max-w-3xl overflow-y-auto rounded-xl border border-[var(--oh-border)] bg-white p-4 shadow-2xl sm:p-5 md:p-6">
          <header className="flex items-start justify-between gap-4">
            <div><h2 id="product-import-title" className="text-lg font-semibold text-[var(--oh-text)]">Import products from CSV</h2><p className="mt-1 text-sm text-[var(--oh-muted)]">Preview and validate your catalogue before adding products to Orithos.</p></div>
            <button type="button" onClick={() => setImportOpen(false)} disabled={importBusy} aria-label="Close" className="grid h-11 w-11 shrink-0 place-items-center rounded-lg text-[var(--oh-muted)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50"><X size={18} /></button>
          </header>
          <div className="mt-5 grid gap-4">
            <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
              <div><p className="text-sm font-semibold text-[var(--oh-text)]">CSV columns</p><p className="mt-1 text-xs leading-5 text-[var(--oh-muted)]">Required: Product Name, Sale Price. Optional: SKU, Barcode, Cost, POS Category. English and common Chinese headers are supported.</p></div>
              <a href="/product-import-template.csv" download className="inline-flex min-h-11 shrink-0 items-center gap-2 rounded-lg border border-[var(--oh-border)] bg-white px-3 text-xs font-semibold text-[var(--oh-text)] transition-colors hover:border-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"><Download size={14} /> Download template</a>
            </div>
            <label className="grid gap-2 text-sm font-medium text-[var(--oh-text)]">Choose a CSV file
              <input ref={importFileInputRef} type="file" accept=".csv,text/csv" onChange={(event) => void selectImportFile(event)} disabled={importBusy || categoryLoading} className="block w-full rounded-md border border-[var(--oh-border)] bg-white px-3 py-2 text-sm file:mr-3 file:rounded file:border-0 file:bg-[var(--oh-surface)] file:px-3 file:py-1.5 file:text-xs file:font-semibold file:text-[var(--oh-text)] disabled:opacity-60" />
            </label>
            {importFileName && <p className="-mt-2 text-xs text-[var(--oh-muted)]">Selected: {importFileName}</p>}
            {importErrors.length > 0 && <div role="alert" className="max-h-32 overflow-auto rounded-md border border-amber-200 bg-amber-50 px-3 py-2.5 text-sm text-amber-950"><p className="font-semibold">Some rows need attention</p><ul className="mt-1 list-disc space-y-1 pl-5">{importErrors.slice(0, 30).map((message) => <li key={message}>{message}</li>)}</ul>{importErrors.length > 30 && <p className="mt-1">And {importErrors.length - 30} more row errors.</p>}</div>}
            {importRows.length > 0 && <>
              <div className="flex items-center justify-between rounded-md border border-emerald-200 bg-emerald-50 px-3 py-2 text-sm text-emerald-950"><span>{importRows.length} valid product{importRows.length === 1 ? "" : "s"} ready to import</span><span>Up to 500 per file</span></div>
              <div className="max-h-64 overflow-auto rounded-md border border-[var(--oh-border)]">
                <table aria-label="Product import preview" className="w-full min-w-[620px] text-left text-xs">
                  <thead className="sticky top-0 bg-[#f7f8f8] font-semibold uppercase tracking-wide text-[var(--oh-muted)]"><tr><th scope="col" className="px-3 py-2">Line</th><th scope="col" className="px-3 py-2">Product</th><th scope="col" className="px-3 py-2">SKU / Barcode</th><th scope="col" className="px-3 py-2 text-right">Sale price</th><th scope="col" className="px-3 py-2 text-right">Cost</th></tr></thead>
                  <tbody className="divide-y divide-[var(--oh-border)]">{importRows.slice(0, 30).map((row) => <tr key={row.line}><td className="px-3 py-2 text-[var(--oh-muted)]">{row.line}</td><td className="px-3 py-2 font-medium text-[var(--oh-text)]">{row.name}</td><td className="px-3 py-2 text-[var(--oh-muted)]">{row.default_code || "—"} / {row.barcode || "—"}</td><td className="px-3 py-2 text-right">{money(row.list_price)}</td><td className="px-3 py-2 text-right">{row.standard_price === undefined ? "—" : money(row.standard_price)}</td></tr>)}</tbody>
                </table>
                {importRows.length > 30 && <p className="border-t border-[var(--oh-border)] px-3 py-2 text-xs text-[var(--oh-muted)]">Showing the first 30 rows; {importRows.length - 30} more will be imported.</p>}
              </div>
            </>}
            {importResult && <div role="status" className="rounded-md border border-emerald-200 bg-emerald-50 px-3 py-2.5 text-sm text-emerald-950"><p className="font-semibold">Added {importResult.created} product{importResult.created === 1 ? "" : "s"} to Orithos; skipped {importResult.skipped.length} duplicate{importResult.skipped.length === 1 ? "" : "s"}.</p>{importResult.skipped.length > 0 && <ul className="mt-1 max-h-24 list-disc space-y-1 overflow-auto pl-5">{importResult.skipped.slice(0, 30).map((item) => <li key={`${item.line}-${item.reason}`}>Line {item.line}: {item.reason}.</li>)}</ul>}</div>}
            <p className="rounded-md bg-[var(--oh-surface)] px-3 py-2 text-xs leading-5 text-[var(--oh-muted)]">This imports product details, sale prices and optional costs. It does not change on-hand stock; use an Orithos receipt or stock adjustment to load opening quantities. Products already matching an SKU or barcode are skipped.</p>
            <footer className="flex flex-col-reverse gap-2 border-t border-[var(--oh-border)] pt-4 sm:flex-row sm:flex-wrap sm:justify-end">
              <button type="button" onClick={() => setImportOpen(false)} disabled={importBusy} className="h-11 w-full rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50 sm:w-auto">{importResult ? "Done" : "Cancel"}</button>
              <button type="button" onClick={() => void runProductImport()} disabled={importBusy || importRows.length === 0 || Boolean(importResult)} className="inline-flex h-11 w-full items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-60 sm:w-auto">{importBusy ? <LoaderCircle size={15} className="animate-spin" /> : <FileUp size={15} />} Import {importRows.length} product{importRows.length === 1 ? "" : "s"}</button>
            </footer>
          </div>
        </section>
      </div>, document.body)}

      {newProductOpen && createPortal(<div className="fixed inset-0 z-[90] grid place-items-center overflow-y-auto bg-slate-950/40 p-4" onMouseDown={(event) => { if (event.target === event.currentTarget && !creatingProduct) setNewProductOpen(false); }}>
        <section role="dialog" aria-modal="true" aria-labelledby="product-create-title" className="my-auto max-h-[calc(100dvh-2rem)] w-full max-w-xl overflow-y-auto rounded-xl border border-[var(--oh-border)] bg-white p-4 shadow-2xl sm:p-5 md:p-6">
          <header className="flex items-start justify-between gap-4">
            <div><h2 id="product-create-title" className="text-lg font-semibold text-[var(--oh-text)]">New product</h2><p className="mt-1 text-sm text-[var(--oh-muted)]">Add a stock-tracked product to the Orithos POS catalogue.</p></div>
            <button type="button" onClick={() => setNewProductOpen(false)} disabled={creatingProduct} aria-label="Close" className="grid h-11 w-11 shrink-0 place-items-center rounded-lg text-[var(--oh-muted)] transition-colors hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50"><X size={18} /></button>
          </header>
          <form key="new-product" onSubmit={(event) => void createProduct(event)} className="mt-4 grid gap-3 sm:mt-5 sm:gap-4">
            <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]"><span>Product name <span className="text-red-700">*</span></span>
              <input ref={newProductNameInputRef} name="name" maxLength={120} required className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15" />
            </label>
            <div className="grid gap-4 sm:grid-cols-2">
              <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]"><span>Base sale price (AUD) <span className="text-red-700">*</span></span>
                <input name="list_price" type="number" min="0" max="1000000" step="0.01" required defaultValue="0.00" className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15" />
              </label>
              <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]">SKU
                <input name="default_code" maxLength={64} className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15" />
              </label>
            </div>
            <div className="grid gap-4 sm:grid-cols-2">
              <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]">Barcode
                <input name="barcode" maxLength={64} className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15" />
              </label>
              <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]"><span>Case quantity <span className="text-red-700">*</span></span>
                <input name="case_quantity" type="number" min="1" step="1" required defaultValue="1" className="h-11 rounded-lg border border-[var(--oh-border)] bg-white px-3 font-normal text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15" />
              </label>
            </div>
            <label className="grid gap-2 text-sm font-medium text-[var(--oh-text)]">Product image <span className="text-xs font-normal text-[var(--oh-muted)]">Optional · use a real product or package photo</span>
              <input name="product_image" type="file" accept="image/jpeg,image/png,image/webp" className="min-w-0 text-xs file:mr-2 file:min-h-10 file:rounded-md file:border-0 file:bg-[var(--oh-surface)] file:px-3 file:font-semibold file:text-[var(--oh-text)]" />
            </label>
            <fieldset className="grid gap-2">
              <legend className="text-sm font-medium text-[var(--oh-text)]">POS categories <span className="font-normal text-[var(--oh-muted)]">(optional)</span></legend>
              <div className="grid max-h-48 gap-1 overflow-y-auto rounded-lg border border-[var(--oh-border)] p-2 sm:grid-cols-2">
                {categories.map((category) => <label key={category.id} className="flex min-h-11 items-center gap-2 rounded-lg px-2 text-sm text-[var(--oh-text-secondary)] hover:bg-[var(--oh-surface)]">
                  <input type="checkbox" name="pos_categ_ids" value={category.id} className="accent-[var(--oh-primary)]" />
                  <span className="truncate">{category.parent_id ? `${category.parent_id[1]} / ` : ""}{category.name}</span>
                </label>)}
                {!categories.length && <p className="px-2 py-3 text-sm text-[var(--oh-muted)]">No POS categories are available. You can create the product without one.</p>}
              </div>
            </fieldset>
            <label className="flex min-h-11 cursor-pointer items-start gap-2 text-sm text-[var(--oh-text)]"><input type="checkbox" name="available_in_pos" defaultChecked className="mt-0.5 accent-[var(--oh-primary)]" /><span><span className="block font-medium">Available in POS</span><span className="mt-0.5 block text-xs text-[var(--oh-muted)]">Make the product searchable at the register.</span></span></label>
            <p className="rounded-md bg-[var(--oh-surface)] px-3 py-2 text-xs leading-5 text-[var(--oh-muted)]">Orithos tracks stock quantities. Load opening stock through an Orithos receipt or adjustment.</p>
            {createError && <p role="alert" className="rounded-md border border-red-200 bg-red-50 px-3 py-2.5 text-sm text-red-900">{createError}</p>}
            <footer className="flex flex-col-reverse gap-2 border-t border-[var(--oh-border)] pt-4 sm:flex-row sm:justify-end">
              <button type="button" onClick={() => setNewProductOpen(false)} disabled={creatingProduct} className="h-11 w-full rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50 sm:w-auto">Cancel</button>
              <button type="submit" disabled={creatingProduct} className="inline-flex h-11 w-full items-center justify-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-60 sm:w-auto">{creatingProduct ? <LoaderCircle size={15} className="animate-spin" /> : <Check size={15} />} Create product</button>
            </footer>
          </form>
        </section>
      </div>, document.body)}
    </main>
  );
}
