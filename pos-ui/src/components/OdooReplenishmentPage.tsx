"use client";

import { estimatePurchaseValue, formatSuggestedPurchaseQuantity, positivePurchaseLines } from "@/lib/purchase-quantity";
import { draftSupplierId } from "@/lib/purchase-draft-policy";
import { Fragment, useCallback, useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { negativeStockReviewQueue } from "@/lib/replenishment-safety";
import { deriveReplenishmentHeadline } from "@/lib/replenishment-headline";
import { inventoryHistoryFieldLabel, inventoryHistoryHasDailySamples, inventoryHistoryHasQualityGaps } from "@/lib/inventory-history-quality";
import {
  AlertCircle,
  Bookmark,
  CalendarRange,
  Check,
  ChevronRight,
  CircleHelp,
  Columns3,
  ExternalLink,
  LoaderCircle,
  RefreshCw,
  Search,
  ShoppingCart,
  Store,
  X,
} from "lucide-react";
import { createRetailDraftRfq, getRetailSupplier, type RetailDraftRfq, type RetailSupplierOption } from "@/lib/retail-api";
import { readReplenishmentAudit, type ReplenishmentAuditEntry } from "@/lib/replenishment-audit";
import { fetchReplenishmentApprovals } from "@/lib/replenishment-approvals";
import { formatStoreDateTime, formatStoreEpoch } from "@/lib/retail-date";
import {
  friendlyProductName,
  truncateSku,
} from "@/lib/product-display-name";
import { useDialogFocus } from "@/hooks/useDialogFocus";
import { useAuth } from "@/lib/auth";
import type { InventoryHistoryStatus } from "@/types/inventory-history";
import type { ForecastBusinessCost } from "@/lib/forecast-business-cost";
import { forecastReadiness } from "@/lib/forecast-readiness";
import { StockoutLossSummary } from "@/components/StockoutLossSummary";
import { ForecastDetailDrawer } from "@/components/replenishment/ForecastDetailDrawer";
import { CoverageScenarioPanel } from "@/components/replenishment/CoverageScenarioPanel";
import { forecastWarningLabel, type ForecastDetail } from "@/lib/replenishment-forecast";
import { compareReplenishmentScenarios, needsLeadTimeReview, summarizeMissingLeadTime } from "@/lib/replenishment-scenario";
import { AiReplenishmentHandoffPanel } from "@/components/replenishment/AiReplenishmentHandoffPanel";
import { LeadTimeBacklogPanel } from "@/components/replenishment/LeadTimeBacklogPanel";

type ReplenishmentProduct = {
  id: number;
  name: string;
  sku: string;
  unit: string;
  soldUnits: number;
  recentUnits: number;
  previousUnits: number;
  unitsPerDay: number;
  trendPercent: number | null;
  trend: "new" | "up" | "down" | "steady" | null;
  onHand: number;
  onOrder?: number;
  caseQuantity?: number | null;
  supplierId?: number | null;
  supplierName?: string | null;
  forecastStock: number;
  daysOfStock: number | null;
  daysOfStockAfterReplenishment?: number | null;
  leadTimeDays?: number | null;
  leadTimeSource?: string | null;
  risk?: "LOW" | "MEDIUM" | "HIGH" | "UNKNOWN";
  attentionLevel?: "REVIEW" | "HIGH" | "MEDIUM" | "LOW";
  attentionScore?: number;
  attentionReasons?: string[];
  confidence?: "HIGH" | "MEDIUM" | "LOW";
  dataQuality?: string;
  recommendationStatus?: "REVIEW_DATA" | "NO_DEMAND" | "READY";
  dataIssues?: string[];
  suggestedQuantity: number;
  demandShortfallQuantity?: number;
  candidateOrderQuantity?: number;
  coverageOnlyTarget?: boolean;
  reason?: string;
  reasonParts?: string[];
  shortReason?: string;
  warnings?: string[];
  method?: string;
  modelVersion?: string | null;
  forecastQuality?: string;
  forecastConfidence?: string;
  selectionStatus?: string | null;
  selectionMetric?: string | null;
  candidateScores?: Record<string, number>;
  candidateBusinessCosts?: Record<string, ForecastBusinessCost>;
  selectionValidation?: Record<string, string | number>;
  analogCount?: number;
  p50?: number | null;
  p80?: number | null;
  p90?: number | null;
  expectedStockoutDaysAfterReplenishment?: number | null;
  stockoutDemandUnitsAfterReplenishment?: number | null;
  unitCost?: number | null;
  unitPrice?: number | null;
  inventoryValue?: number | null;
  suggestedOrderValue?: number | null;
  stockoutRevenueAtRisk?: number | null;
};

type ReplenishmentData = {
  company: string;
  historyDays: number;
  periodDays: number;
  coverageDays: number;
  products: ReplenishmentProduct[];
  exceptionMode?: boolean;
  exceptionCount?: number;
  truncated: boolean;
  catalogueCoverage?: { status: string; loadedProducts: number; eligibleProducts: number; forecastedProducts: number };
  salesHistory?: {
    timezone: string;
    timezoneVerified: boolean;
    source?: string;
    startDate?: string;
    endDateExclusive?: string;
    completeDaysOnly?: boolean;
    refunds?: string;
  };
  reviewRequiredCount?: number;
  reviewIssueCounts?: Record<string, number>;
  snapshot?: {
    coverageDays: number;
    itemsNeedingOrder: number;
    toOrderUnits: number;
    demandShortfallUnits?: number;
    candidateOrderUnits?: number;
    urgentStockoutCount: number;
    dataGapCount: number;
    dataQualityStatus: string;
    reviewIssueCounts?: Record<string, number>;
    inventoryGapCount: number;
    supplierGapCount: number;
    costGapCount: number;
    recentDemandGapCount: number;
    inventoryStatus?: string;
  };
  excludedProductCount?: number;
  productEligibility?: string;
  generatedAt: string;
  cache?: { status?: "HIT" | "MISS"; expiresAt?: string };
  inventoryHistory?: InventoryHistoryStatus;
  dataQuality?: string;
  forecast?: {
    enabled: boolean;
    modelSelection: string;
    modelVersion?: string | null;
    sourceVersion?: string | null;
    status: string;
    costPolicy?: { annualHoldingRate: number; annualObsolescenceRate: number; serviceLevel: number } | null;
  };
  forecastDetail?: ForecastDetail | null;
  businessMetrics?: {
    inventoryValue: number | null;
    suggestedOrderValue: number | null;
    stockoutRevenueAtRisk: number | null;
    productsWithExpectedStockout: number;
    expectedStockoutDaysAfterReplenishment: number | null;
    dataQuality: string;
  };
  purchaseWorkflow?: {
    draftEnabled: boolean;
    mode: "DRAFT_RFQ" | "READ_ONLY_PREVIEW";
    disabledReason?: string | null;
  };
};

type ListFilter = "suggestions" | "urgent" | "out_of_stock" | "negative_stock" | "review" | "missing_data" | "slow_stock" | "all";

const coverageOptions = [7, 14, 21, 28, 42];
const SCENARIO_BASELINE_DAYS = 21;
const number = new Intl.NumberFormat("en-AU", { maximumFractionDigits: 1 });
const currency = new Intl.NumberFormat("en-AU", { style: "currency", currency: "AUD" });
const MAX_RFQ_LINES = 100;
const MAX_RFQ_QUANTITY = 100_000;
const LOAD_BATCH_SIZE = 50;
const REPLENISHMENT_CACHE_PREFIX = "orithos-replenishment-cache-v4:";
const REPLENISHMENT_CACHE_MAX_AGE_MS = 48 * 60 * 60 * 1000;
const EXTRA_COLUMNS = ["forecast", "trend", "onOrder", "cover"] as const;
type ExtraColumn = (typeof EXTRA_COLUMNS)[number];
const COLUMN_LABELS: Record<ExtraColumn, string> = {
  forecast: "Forecast / day",
  trend: "Trend",
  onOrder: "On order",
  cover: "Stock cover",
};
const DEFAULT_COLUMNS: Record<ExtraColumn, boolean> = {
  forecast: false,
  trend: false,
  onOrder: false,
  cover: false,
};
const REPLENISHMENT_COLUMNS_KEY = "orithos.replenishment.columns";
type ReplenishmentView = {
  id: string;
  name: string;
  columns: Record<ExtraColumn, boolean>;
  listFilter: ListFilter;
  supplierFilter: string;
  coverageDays: number;
  exceptionOnly: boolean;
};
const REPLENISHMENT_VIEWS_KEY = "orithos.replenishment.views";

function compareRfqPriority(a: ReplenishmentProduct, b: ReplenishmentProduct) {
  const riskOrder: Record<string, number> = { HIGH: 0, MEDIUM: 1, LOW: 2, UNKNOWN: 3 };
  const ar = riskOrder[a.risk ?? "UNKNOWN"] ?? 4;
  const br = riskOrder[b.risk ?? "UNKNOWN"] ?? 4;
  if (ar !== br) return ar - br;
  if (b.suggestedQuantity !== a.suggestedQuantity) return b.suggestedQuantity - a.suggestedQuantity;
  return a.id - b.id;
}

function isRfqReady(product: ReplenishmentProduct) {
  return product.supplierId != null && product.suggestedQuantity > 0 && product.recommendationStatus === "READY";
}

function productWarningLabel(code: string): string | null {
  switch (code) {
    case "LEAD_TIME_MISSING": return "Lead time not recorded";
    case "LEAD_TIME_UNCONFIRMED": return "Lead time unconfirmed";
    case "FORECAST_UNAVAILABLE": return "Rules estimate";
    case "RULES_FALLBACK": return "Rules estimate";
    case "STOCKOUT_ADJUSTED": return "Stockout-adjusted";
    case "LOW_CONFIDENCE": return "Low confidence";
    default: return null;
  }
}

function riskLabel(risk: ReplenishmentProduct["risk"]) {
  const labels = { LOW: "Low risk", MEDIUM: "Review", HIGH: "High risk", UNKNOWN: "Unknown risk" };
  return risk ? labels[risk] : "Risk unavailable";
}

function riskClass(risk: ReplenishmentProduct["risk"]) {
  return risk === "HIGH" ? "bg-red-50 text-red-800" : risk === "MEDIUM" ? "bg-amber-50 text-amber-800" : risk === "LOW" ? "bg-emerald-50 text-emerald-800" : "bg-slate-100 text-slate-700";
}

function attentionClass(level: ReplenishmentProduct["attentionLevel"]) {
  return level === "REVIEW" ? "bg-amber-100 text-amber-900" : level === "HIGH" ? "bg-red-100 text-red-900" : level === "MEDIUM" ? "bg-sky-50 text-sky-800" : "bg-slate-100 text-slate-700";
}

function attentionLabel(level: ReplenishmentProduct["attentionLevel"]) {
  return level === "REVIEW" ? "Data review" : level === "HIGH" ? "Act now" : level === "MEDIUM" ? "Watch" : "Monitor";
}

type DraftRfqLine = { productId: number; name: string; unit: string; suggestedQuantity: number; quantity: number; unitCost?: number | null; reason: string; adjustmentReason: string };

function approvalReason(line: DraftRfqLine) {
  return line.adjustmentReason.trim() ? `Reviewer quantity adjustment: ${line.adjustmentReason.trim()}. Forecast rationale: ${line.reason}` : line.reason;
}

function trendLabel(product: ReplenishmentProduct, periodDays: number) {
  if (product.trend === "new") return <span className="rounded-full bg-sky-50 px-2 py-1 text-xs font-semibold text-sky-800">New demand</span>;
  if (product.trend === "up") return <span className="rounded-full bg-emerald-50 px-2 py-1 text-xs font-semibold text-emerald-800">↑ {number.format(product.trendPercent ?? 0)}%</span>;
  if (product.trend === "down") return <span className="rounded-full bg-amber-50 px-2 py-1 text-xs font-semibold text-amber-800">↓ {number.format(Math.abs(product.trendPercent ?? 0))}%</span>;
  if (product.trend === "steady") return <span className="text-sm text-[var(--oh-text-secondary)]">Steady</span>;
  return <span className="text-sm text-[var(--oh-muted)]" title={`Trend · ${periodDays}d`}>—</span>;
}

export function OdooReplenishmentPage({ embedded = false }: { embedded?: boolean }) {
  const Container = embedded ? "section" : "main";
  const { user, ready: authReady } = useAuth();
  const [data, setData] = useState<ReplenishmentData | null>(null);
  const searchParams = useSearchParams();
  const requestedCoverage = Number(searchParams.get("coverageDays"));
  const alcoholOnly = searchParams.get("scope") === "alcohol";
  const [coverageDays, setCoverageDays] = useState(() => coverageOptions.includes(requestedCoverage) ? requestedCoverage : 21);
  const [exceptionOnly, setExceptionOnly] = useState(false);
  const [supplierFilter, setSupplierFilter] = useState("");
  const requestedReview = searchParams.get("review");
  const [listFilter, setListFilter] = useState<ListFilter>(() => requestedReview === "negative-stock" ? "negative_stock" : "suggestions");
  const [query, setQuery] = useState("");
  const [columns, setColumns] = useState<Record<ExtraColumn, boolean>>(DEFAULT_COLUMNS);
  const [columnsOpen, setColumnsOpen] = useState(false);
  const [views, setViews] = useState<ReplenishmentView[]>([]);
  const [viewsOpen, setViewsOpen] = useState(false);
  const [viewName, setViewName] = useState("");
  useEffect(() => {
    try {
      const raw = window.localStorage.getItem(REPLENISHMENT_COLUMNS_KEY);
      if (raw) setColumns({ ...DEFAULT_COLUMNS, ...(JSON.parse(raw) as Partial<Record<ExtraColumn, boolean>>) });
    } catch {
      /* ignore malformed or unavailable storage */
    }
    try {
      const raw = window.localStorage.getItem(REPLENISHMENT_VIEWS_KEY);
      if (raw) setViews(JSON.parse(raw) as ReplenishmentView[]);
    } catch {
      /* ignore malformed or unavailable storage */
    }
  }, []);
  const toggleColumn = (key: ExtraColumn) => {
    setColumns((current) => {
      const next = { ...current, [key]: !current[key] };
      try {
        window.localStorage.setItem(REPLENISHMENT_COLUMNS_KEY, JSON.stringify(next));
      } catch {
        /* ignore unavailable storage */
      }
      return next;
    });
  };
  const persistViews = (next: ReplenishmentView[]) => {
    setViews(next);
    try {
      window.localStorage.setItem(REPLENISHMENT_VIEWS_KEY, JSON.stringify(next));
    } catch {
      /* ignore unavailable storage */
    }
  };
  const saveView = () => {
    const name = viewName.trim();
    if (!name) return;
    persistViews([
      ...views.filter((view) => view.name !== name),
      { id: `${Date.now()}`, name, columns, listFilter, supplierFilter, coverageDays, exceptionOnly },
    ]);
    setViewName("");
  };
  const applyView = (view: ReplenishmentView) => {
    setColumns({ ...DEFAULT_COLUMNS, ...view.columns });
    setListFilter(view.listFilter);
    setSupplierFilter(view.supplierFilter);
    setCoverageDays(view.coverageDays);
    setExceptionOnly(view.exceptionOnly);
    setViewsOpen(false);
  };
  const deleteView = (id: string) => persistViews(views.filter((view) => view.id !== id));
  const [selectedIds, setSelectedIds] = useState<Set<number>>(() => new Set());
  const [loading, setLoading] = useState(true);
  const [visiblePage, setVisiblePage] = useState({ key: "", count: LOAD_BATCH_SIZE });
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [needsConnection, setNeedsConnection] = useState(false);
  const [methodOpen, setMethodOpen] = useState(false);
  const [rfqOpen, setRfqOpen] = useState(false);
  const [rfqLoadingSuppliers, setRfqLoadingSuppliers] = useState(false);
  const [rfqSubmitting, setRfqSubmitting] = useState(false);
  const [rfqSuppliers, setRfqSuppliers] = useState<RetailSupplierOption[]>([]);
  const [rfqSupplierId, setRfqSupplierId] = useState("");
  const [rfqSupplierError, setRfqSupplierError] = useState<string | null>(null);
  const [rfqLines, setRfqLines] = useState<DraftRfqLine[]>([]);
  const [rfqLeadTimeAcknowledged, setRfqLeadTimeAcknowledged] = useState(false);
  const [rfqError, setRfqError] = useState<string | null>(null);
  const [createdRfq, setCreatedRfq] = useState<RetailDraftRfq | null>(null);
  const [auditEntries, setAuditEntries] = useState<ReplenishmentAuditEntry[]>([]);
  const requestedProductParam = Number(searchParams.get("product"));
  const [forecastProductId, setForecastProductId] = useState<number | null>(() =>
    Number.isSafeInteger(requestedProductParam) && requestedProductParam > 0 ? requestedProductParam : null);
  const [forecastDetail, setForecastDetail] = useState<ForecastDetail | null>(null);
  const [forecastLoading, setForecastLoading] = useState(false);
  const [forecastError, setForecastError] = useState<string | null>(null);
  const [forecastRetryNonce, setForecastRetryNonce] = useState(0);
  const forecastRequestRevision = useRef(0);
  const [scenarioResult, setScenarioResult] = useState<{ key: string; data: ReplenishmentData } | null>(null);
  const [scenarioLoading, setScenarioLoading] = useState(false);
  const [scenarioError, setScenarioError] = useState<string | null>(null);
  const [scenarioRetryNonce, setScenarioRetryNonce] = useState(0);
  const scenarioRequestRevision = useRef(0);
  const [storeTimezone, setStoreTimezone] = useState("Australia/Adelaide");
  const [stockDataOpen, setStockDataOpen] = useState(false);
  const requestRevision = useRef(0);
  const autoRefreshGeneration = useRef<string | null>(null);
  const rfqSupplierRevision = useRef(0);
  const rfqInFlight = useRef(false);
  const rfqRequestId = useRef("");
  const rfqSupplierRef = useRef<HTMLSelectElement>(null);
  const methodCloseRef = useRef<HTMLButtonElement>(null);
  const helpButtonRef = useRef<HTMLButtonElement>(null);
  const loadMoreRef = useRef<HTMLDivElement>(null);

  useDialogFocus(rfqOpen, () => {
    if (!rfqSubmitting) setRfqOpen(false);
  }, rfqLoadingSuppliers ? "rfq-loading" : "rfq-ready", rfqSupplierRef);

  useDialogFocus(methodOpen, () => setMethodOpen(false), "method-help", methodCloseRef, helpButtonRef);

  const browserIdentity = user ? [user.id, user.vendorId ?? "", user.outletId ?? "", user.roleCode ?? "", user.isAdmin ? "admin" : "staff", [...(user.permissions ?? [])].sort().join(",")].join(":") : "anonymous";
  const cacheKey = `${REPLENISHMENT_CACHE_PREFIX}${typeof window === "undefined" ? "server" : window.location.host}:${browserIdentity}:${coverageDays}:${alcoholOnly ? "alcohol" : "all-products"}:${exceptionOnly ? "exceptions" : "all"}`;
  const previousBrowserIdentity = useRef(browserIdentity);

  useEffect(() => {
    if (previousBrowserIdentity.current === browserIdentity) return;
    previousBrowserIdentity.current = browserIdentity;
    autoRefreshGeneration.current = null;
    setData(null);
    setSupplierFilter("");
    setSelectedIds(new Set());
    setLoading(true);
  }, [browserIdentity]);

  useEffect(() => {
    if (!authReady || !user) return;
    let active = true;
    fetchReplenishmentApprovals()
      .then((entries) => { if (active) setAuditEntries(entries); })
      .catch(() => { if (active) setAuditEntries(readReplenishmentAudit()); });
    return () => { active = false; };
  }, [authReady, user]);

  // Hydrate the last successful plan immediately. Orithos can then refresh in the
  // background without ever replacing a usable screen with an error state.
  useEffect(() => {
    if (!authReady || !user) return;
    try {
      const raw = window.localStorage.getItem(cacheKey);
      if (!raw) return;
      const cached = JSON.parse(raw) as { savedAt?: number; data?: ReplenishmentData };
      if (!cached.data || !Array.isArray(cached.data.products)) return;
      const generatedAt = Date.parse(cached.data.generatedAt);
      if (!Number.isFinite(generatedAt) || Date.now() - generatedAt > REPLENISHMENT_CACHE_MAX_AGE_MS) return;
      setData(cached.data);
      setSelectedIds(new Set());
      setLoading(false);
    } catch { /* Ignore malformed browser cache and fetch a fresh plan. */ }
  }, [authReady, cacheKey, user]);

  const load = useCallback(async (refresh = false) => {
    const revision = ++requestRevision.current;
    const controller = new AbortController();
    const timeout = window.setTimeout(() => controller.abort(), 120_000);
    if (refresh) setRefreshing(true);
    else setLoading(true);
    setError(null);
    try {
      const params = new URLSearchParams({ coverageDays: String(coverageDays) });
      if (alcoholOnly) params.set("scope", "alcohol");
      if (exceptionOnly) params.set("mode", "exceptions");
      if (refresh) params.set("refresh", "true");
      const response = await fetch(`/api/replenishment/plan?${params}`, { credentials: "same-origin", cache: "no-store", signal: controller.signal });
      const body = await response.json().catch(() => null) as { code?: number; data?: ReplenishmentData; message?: string } | null;
      if (revision !== requestRevision.current) return;
      if (!response.ok || body?.code !== 0 || !body?.data) {
        setNeedsConnection(response.status === 401);
        throw new Error(body?.message || `Could not load the replenishment plan (${response.status}).`);
      }
      const payload = body.data;
      setNeedsConnection(false);
      setData(payload);
      setStoreTimezone(payload.salesHistory?.timezone ?? "Australia/Adelaide");
      try { window.localStorage.setItem(cacheKey, JSON.stringify({ savedAt: Date.now(), data: payload })); } catch { /* Storage is optional. */ }
      setSelectedIds(new Set());
    } catch (cause) {
      if (revision === requestRevision.current) {
      setError(cause instanceof DOMException && cause.name === "AbortError"
        ? "The replenishment plan is taking too long to calculate. Retry in a moment."
        : cause instanceof Error ? cause.message : "Could not load the replenishment plan.");
      }
    } finally {
      if (revision === requestRevision.current) {
        setLoading(false);
        setRefreshing(false);
      }
      window.clearTimeout(timeout);
    }
  }, [cacheKey, coverageDays, exceptionOnly, alcoholOnly]);

  useEffect(() => {
    if (!authReady) return;
    if (!user) {
      setData(null);
      setLoading(false);
      return;
    }
    void load();
  }, [authReady, load, user]);

  useEffect(() => {
    if (!data || loading || refreshing || error || data.cache?.status !== "HIT") return;
    const generatedAt = Date.parse(data.generatedAt);
    if (!Number.isFinite(generatedAt) || Date.now() - generatedAt < 20 * 60 * 60 * 1000) return;
    if (autoRefreshGeneration.current === data.generatedAt) return;
    autoRefreshGeneration.current = data.generatedAt;
    void load(true);
  }, [data, error, load, loading, refreshing]);

  const scenarioKey = `${coverageDays}:${alcoholOnly ? "alcohol" : "all-products"}:${exceptionOnly ? "exceptions" : "all"}`;

  // Compare the selected coverage target with the 21-day default using the
  // same store and filters. The comparison is supplementary: a failure must
  // never replace or block the primary plan.
  useEffect(() => {
    if (!authReady || !user || !data || coverageDays === SCENARIO_BASELINE_DAYS || loading || refreshing || error
      || data.coverageDays !== coverageDays
      || Boolean(data.exceptionMode) !== exceptionOnly) {
      scenarioRequestRevision.current += 1;
      setScenarioResult(null);
      setScenarioLoading(false);
      setScenarioError(null);
      return;
    }
    const revision = ++scenarioRequestRevision.current;
    const controller = new AbortController();
    setScenarioResult(null);
    setScenarioLoading(true);
    setScenarioError(null);
    const params = new URLSearchParams({ coverageDays: String(SCENARIO_BASELINE_DAYS) });
    if (alcoholOnly) params.set("scope", "alcohol");
    if (exceptionOnly) params.set("mode", "exceptions");
    fetch(`/api/replenishment/plan?${params}`, { credentials: "same-origin", cache: "no-store", signal: controller.signal })
      .then(async (response) => {
        const body = await response.json().catch(() => null) as { code?: number; data?: ReplenishmentData; message?: string } | null;
        if (revision !== scenarioRequestRevision.current) return;
        if (!response.ok || body?.code !== 0 || !body?.data) {
          throw new Error(body?.message || `Could not load the ${SCENARIO_BASELINE_DAYS}-day comparison (${response.status}).`);
        }
        if (body.data.coverageDays !== SCENARIO_BASELINE_DAYS) {
          throw new Error(`The comparison did not return a ${SCENARIO_BASELINE_DAYS}-day plan.`);
        }
        setScenarioResult({ key: scenarioKey, data: body.data });
      })
      .catch((cause) => {
        if (revision !== scenarioRequestRevision.current) return;
        if (cause instanceof DOMException && cause.name === "AbortError") return;
        setScenarioError(cause instanceof Error ? cause.message : "Could not load the coverage comparison.");
      })
      .finally(() => {
        if (revision === scenarioRequestRevision.current) setScenarioLoading(false);
      });
    return () => controller.abort();
  }, [alcoholOnly, authReady, coverageDays, data, error, exceptionOnly, loading, refreshing, scenarioKey, scenarioRetryNonce, user]);

  useEffect(() => {
    if (!authReady || !user || forecastProductId == null) {
      setForecastLoading(false);
      if (forecastProductId == null) { setForecastDetail(null); setForecastError(null); }
      return;
    }
    const revision = ++forecastRequestRevision.current;
    const controller = new AbortController();
    setForecastDetail(null);
    setForecastError(null);
    setForecastLoading(true);
    const params = new URLSearchParams({ coverageDays: String(coverageDays), detailProductId: String(forecastProductId) });
    if (alcoholOnly) params.set("scope", "alcohol");
    if (exceptionOnly) params.set("mode", "exceptions");
    fetch(`/api/replenishment/plan?${params}`, { credentials: "same-origin", cache: "no-store", signal: controller.signal })
      .then(async (response) => {
        const body = await response.json().catch(() => null) as { code?: number; data?: ReplenishmentData; message?: string } | null;
        if (revision !== forecastRequestRevision.current) return;
        if (!response.ok || body?.code !== 0 || !body?.data) {
          throw new Error(body?.message || `Could not load the forecast detail (${response.status}).`);
        }
        setForecastDetail(body.data.forecastDetail ?? null);
        if (!body.data.forecastDetail) setForecastError("Forecast detail is unavailable for this product.");
      })
      .catch((cause) => {
        if (revision !== forecastRequestRevision.current) return;
        if (cause instanceof DOMException && cause.name === "AbortError") return;
        setForecastError(cause instanceof Error ? cause.message : "Could not load the forecast detail.");
      })
      .finally(() => { if (revision === forecastRequestRevision.current) setForecastLoading(false); });
    return () => controller.abort();
  }, [alcoholOnly, authReady, coverageDays, exceptionOnly, forecastProductId, forecastRetryNonce, user]);

  const forecastProduct = useMemo(
    () => forecastProductId == null ? null : (data?.products ?? []).find((product) => product.id === forecastProductId) ?? null,
    [data, forecastProductId],
  );

  const openForecastDetail = useCallback((productId: number) => {
    setForecastProductId(productId);
    try {
      const url = new URL(window.location.href);
      url.searchParams.set("product", String(productId));
      window.history.replaceState(null, "", url.toString());
    } catch { /* URL sync is optional. */ }
  }, []);

  const closeForecastDetail = useCallback(() => {
    setForecastProductId(null);
    setForecastDetail(null);
    setForecastError(null);
    try {
      const url = new URL(window.location.href);
      url.searchParams.delete("product");
      window.history.replaceState(null, "", url.toString());
    } catch { /* URL sync is optional. */ }
  }, []);

  const retryForecastDetail = useCallback(() => {
    setForecastRetryNonce((value) => value + 1);
    setForecastDetail(null);
    setForecastError(null);
  }, []);

  const orderReadyItems = useMemo(
    () => (data?.products ?? []).filter((product) => product.suggestedQuantity > 0 && product.recommendationStatus === "READY"),
    [data],
  );
  const productHeadline = useMemo(
    () => deriveReplenishmentHeadline(data?.products ?? []),
    [data?.products],
  );
  // The backend snapshot is the single definition shared with the AI assistant,
  // chat brief, stores brief, command preview and decision preview. The local
  // derivation is only a fallback for older payloads that predate `snapshot`.
  const snapshot = data?.snapshot;
  const toOrderSkuCount = snapshot ? snapshot.itemsNeedingOrder : productHeadline.toOrderSkuCount;
  const toOrderUnits = snapshot ? snapshot.toOrderUnits : productHeadline.toOrderUnits;
  const demandShortfallUnits = snapshot ? (snapshot.demandShortfallUnits ?? 0) : null;
  const candidateOrderUnits = snapshot ? (snapshot.candidateOrderUnits ?? 0) : null;
  const negativeStockCount = snapshot?.reviewIssueCounts?.NEGATIVE_STOCK
    ?? data?.reviewIssueCounts?.NEGATIVE_STOCK
    ?? productHeadline.negativeStockCount;
  const hasDailyInventorySamples = inventoryHistoryHasDailySamples(data?.inventoryHistory);
  const inventoryQualityGaps = inventoryHistoryHasQualityGaps(data?.inventoryHistory);
  const urgentRiskCount = snapshot ? snapshot.urgentStockoutCount : productHeadline.urgentStockoutCount;
  const reviewRequiredCount = snapshot ? snapshot.dataGapCount : data?.reviewRequiredCount ?? productHeadline.reviewRequiredCount;
  const forecastReadinessSummary = useMemo(() => forecastReadiness(data?.products ?? []), [data?.products]);
  const scenarioComparison = useMemo(() => {
    if (!data || !scenarioResult || scenarioResult.key !== scenarioKey || coverageDays === SCENARIO_BASELINE_DAYS) return null;
    if (data.coverageDays !== coverageDays || Boolean(data.exceptionMode) !== exceptionOnly) return null;
    if (scenarioResult.data.coverageDays !== SCENARIO_BASELINE_DAYS
      || Boolean(scenarioResult.data.exceptionMode) !== exceptionOnly) return null;
    return compareReplenishmentScenarios(data.products, scenarioResult.data.products, coverageDays, SCENARIO_BASELINE_DAYS);
  }, [coverageDays, data, exceptionOnly, scenarioKey, scenarioResult]);
  const leadTimeGap = useMemo(() => {
    const summary = summarizeMissingLeadTime(data?.products ?? []);
    return {
      count: summary.count,
      units: summary.units,
      singleSupplierId: summary.supplierIds.length === 1 ? summary.supplierIds[0] : null,
      products: (data?.products ?? [])
        .filter(needsLeadTimeReview)
        .slice()
        .sort((left, right) => {
          const supplier = (left.supplierName ?? "").localeCompare(right.supplierName ?? "");
          return supplier !== 0 ? supplier : friendlyProductName(left.name).localeCompare(friendlyProductName(right.name));
        }),
    };
  }, [data?.products]);
  const missingDataCount = (data?.products ?? []).filter((product) =>
    !(typeof product.unitCost === "number" && Number.isFinite(product.unitCost) && product.unitCost > 0)
    || !(typeof product.leadTimeDays === "number" && Number.isFinite(product.leadTimeDays) && product.leadTimeDays >= 0),
  ).length;
  const knownLeadTimeCount = (data?.products ?? []).filter((product) =>
    typeof product.leadTimeDays === "number" && Number.isFinite(product.leadTimeDays) && product.leadTimeDays >= 0,
  ).length;
  const unknownLeadTimeCount = (data?.products.length ?? 0) - knownLeadTimeCount;
  const hasRecentSales = data?.products.some((product) => product.soldUnits > 0) ?? false;

  const supplierGroups = useMemo(() => {
    const groups = new Map<number, string>();
    for (const product of data?.products ?? []) {
      if (product.supplierId != null && product.supplierName) groups.set(product.supplierId, product.supplierName);
    }
    return [...groups.entries()].sort((left, right) => left[1].localeCompare(right[1], "en-AU"));
  }, [data]);

  const filteredItems = useMemo(() => {
    const products = data?.products ?? [];
    const base = supplierFilter
      ? products.filter((product) => String(product.supplierId) === supplierFilter)
      : products;
    const byFilter = listFilter === "suggestions"
      ? base.filter((product) => product.suggestedQuantity > 0 && product.recommendationStatus === "READY")
      : listFilter === "urgent"
        ? base.filter((product) => product.risk === "HIGH" || (product.onHand <= 0 && product.soldUnits > 0))
      : listFilter === "negative_stock" ? negativeStockReviewQueue(base)
      : listFilter === "review" ? base.filter((product) => product.recommendationStatus === "REVIEW_DATA")
      : listFilter === "missing_data" ? base.filter((product) =>
        !(typeof product.unitCost === "number" && Number.isFinite(product.unitCost) && product.unitCost > 0)
        || !(typeof product.leadTimeDays === "number" && Number.isFinite(product.leadTimeDays) && product.leadTimeDays >= 0),
      )
      : listFilter === "out_of_stock"
        ? base.filter((product) => product.onHand <= 0 && product.soldUnits > 0)
        : listFilter === "slow_stock"
          ? base.filter((product) => product.onHand > 0 && (product.soldUnits <= 0 || (typeof product.daysOfStock === "number" && product.daysOfStock >= coverageDays * 2)))
        : base;
    const normalized = query.trim().toLowerCase();
    if (!normalized) return byFilter;
    return byFilter.filter((product) => {
      const label = friendlyProductName(product.name).toLowerCase();
      return label.includes(normalized)
        || product.name.toLowerCase().includes(normalized)
        || product.sku.toLowerCase().includes(normalized);
    });
  }, [data, listFilter, query, supplierFilter, coverageDays]);

  const pageKey = `${data?.generatedAt ?? ""}|${listFilter}|${supplierFilter}|${query}`;
  const visibleCount = visiblePage.key === pageKey
    ? Math.min(visiblePage.count, filteredItems.length)
    : Math.min(LOAD_BATCH_SIZE, filteredItems.length);
  const visibleItems = useMemo(() => filteredItems.slice(0, visibleCount), [filteredItems, visibleCount]);
  const hasMoreItems = visibleCount < filteredItems.length;
  const loadMoreItems = useCallback(() => {
    setVisiblePage((current) => {
      const count = current.key === pageKey ? current.count : LOAD_BATCH_SIZE;
      if (count >= filteredItems.length) return current;
      return { key: pageKey, count: Math.min(count + LOAD_BATCH_SIZE, filteredItems.length) };
    });
  }, [filteredItems.length, pageKey]);

  useEffect(() => {
    const node = loadMoreRef.current;
    if (!node || !hasMoreItems || typeof IntersectionObserver === "undefined") return;
    const observer = new IntersectionObserver((entries) => {
      if (entries.some((entry) => entry.isIntersecting)) loadMoreItems();
    }, { rootMargin: "400px 0px" });
    observer.observe(node);
    return () => observer.disconnect();
  }, [hasMoreItems, loadMoreItems]);

  const selectedSuggested = useMemo(
    () => orderReadyItems.filter((product) => selectedIds.has(product.id)),
    [orderReadyItems, selectedIds],
  );
  const rfqLineCount = Math.min(selectedSuggested.length, MAX_RFQ_LINES);
  const rfqSelectionTrimmed = selectedSuggested.length > MAX_RFQ_LINES;
  const selectedRfqLines = positivePurchaseLines(rfqLines);
  const draftEstimate = estimatePurchaseValue(selectedRfqLines);
  const rfqLeadReview = { count: 0, units: 0 };
  const rfqProductsById = new Map((data?.products ?? []).map((product) => [product.id, product]));
  for (const line of selectedRfqLines) {
    const product = rfqProductsById.get(line.productId);
    if (!product || !needsLeadTimeReview(product)) continue;
    rfqLeadReview.count += 1;
    rfqLeadReview.units += line.quantity;
  }
  const rfqLeadTimeAcknowledgementRequired = rfqLeadReview.count > 0;
  const planCoverageDays = data?.coverageDays ?? coverageDays;
  const planReady = Boolean(data) && !loading && !refreshing && !error && data?.coverageDays === coverageDays;
  const draftRfqEnabled = data?.purchaseWorkflow?.draftEnabled === true;
  const selectedSupplierId = draftSupplierId(selectedSuggested);
  const canCreateRfq = draftRfqEnabled && planReady && selectedSupplierId != null;

  const visibleSelectableIds = useMemo(
    () => visibleItems.filter(isRfqReady).map((product) => product.id),
    [visibleItems],
  );
  const allVisibleSelected = visibleSelectableIds.length > 0 && visibleSelectableIds.every((id) => selectedIds.has(id));
  const someVisibleSelected = visibleSelectableIds.some((id) => selectedIds.has(id));

  function orderReadySelectedCount(ids: Set<number>) {
    return orderReadyItems.filter((product) => ids.has(product.id)).length;
  }

  function toggleSelectAllVisible() {
    setSelectedIds((current) => {
      const next = new Set(current);
      if (allVisibleSelected) {
        for (const id of visibleSelectableIds) next.delete(id);
        return next;
      }
      let slots = MAX_RFQ_LINES - orderReadySelectedCount(current);
      for (const id of visibleSelectableIds) {
        if (slots <= 0) break;
        if (!next.has(id)) {
          next.add(id);
          slots -= 1;
        }
      }
      return next;
    });
  }

  function toggleSelectProduct(productId: number) {
    setSelectedIds((current) => {
      const next = new Set(current);
      if (next.has(productId)) {
        next.delete(productId);
        return next;
      }
      const product = data?.products.find((item) => item.id === productId);
      if (product && isRfqReady(product) && orderReadySelectedCount(current) >= MAX_RFQ_LINES) return current;
      next.add(productId);
      return next;
    });
  }

  function openRfqDialog() {
    if (!canCreateRfq || selectedSupplierId == null) return;
    rfqRequestId.current = crypto.randomUUID();
    const lines = [...selectedSuggested].sort(compareRfqPriority).slice(0, MAX_RFQ_LINES).map((product) => ({
      productId: product.id,
      name: friendlyProductName(product.name),
      unit: product.unit,
      suggestedQuantity: product.suggestedQuantity,
      quantity: product.suggestedQuantity,
      unitCost: product.unitCost,
      reason: product.reason || product.reasonParts?.join(" ") || "",
      adjustmentReason: "",
    }));
    setRfqLines(lines);
    setRfqLeadTimeAcknowledged(false);
    setRfqSupplierId("");
    setRfqError(null);
    setCreatedRfq(null);
    setRfqOpen(true);
    void loadRfqSuppliers(selectedSupplierId);
  }

  async function loadRfqSuppliers(supplierId: number) {
    const revision = ++rfqSupplierRevision.current;
    setRfqLoadingSuppliers(true);
    setRfqSupplierError(null);
    setRfqSuppliers([]);
    setRfqSupplierId("");
    try {
      const supplier = await getRetailSupplier(supplierId);
      if (revision !== rfqSupplierRevision.current) return;
      if (!supplier || supplier.id !== supplierId) {
        setRfqSupplierError("The mapped supplier is unavailable in the current store.");
        return;
      }
      setRfqSuppliers([supplier]);
      setRfqSupplierId(String(supplier.id));
    } catch (cause) {
      if (revision === rfqSupplierRevision.current) {
        setRfqSupplierError(cause instanceof Error ? cause.message : "Could not load Orithos suppliers.");
      }
    } finally {
      if (revision === rfqSupplierRevision.current) setRfqLoadingSuppliers(false);
    }
  }

  async function submitRfq(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (rfqInFlight.current) return;
    const supplierId = Number(rfqSupplierId);
    if (!Number.isSafeInteger(supplierId) || supplierId < 1 || supplierId !== selectedSupplierId) {
      setRfqError("Choose a supplier for this draft RFQ.");
      return;
    }
    if (!selectedRfqLines.length) {
      setRfqError("Keep at least one product with a quantity above zero.");
      return;
    }
    if (rfqLines.some((line) => !Number.isFinite(line.quantity) || line.quantity < 0 || line.quantity > MAX_RFQ_QUANTITY)) {
      setRfqError(`Enter quantities from 0 to ${MAX_RFQ_QUANTITY.toLocaleString("en-AU")} for every product.`);
      return;
    }
    if (rfqLines.some((line) => line.quantity !== line.suggestedQuantity && !line.adjustmentReason.trim())) {
      setRfqError("Explain each quantity change so the approval audit records your decision.");
      return;
    }
    if (rfqLeadTimeAcknowledgementRequired && !rfqLeadTimeAcknowledged) {
      setRfqError("Confirm that you understand the missing-lead-time assumption for this batch before creating the draft.");
      return;
    }
    rfqInFlight.current = true;
    setRfqSubmitting(true);
    setRfqError(null);
    try {
      const result = await createRetailDraftRfq({
        requestId: rfqRequestId.current,
        supplierId,
        coverageDays,
        method: data?.forecast?.modelSelection ?? "rules_v1_weighted_velocity",
        acknowledgeMissingLeadTime: rfqLeadTimeAcknowledgementRequired && rfqLeadTimeAcknowledged,
        lines: selectedRfqLines.map((line) => ({ productId: line.productId, quantity: line.quantity, suggestedQuantity: line.suggestedQuantity, reason: approvalReason(line) })),
      });
      setCreatedRfq(result);
      setRfqOpen(false);
      fetchReplenishmentApprovals()
        .then(setAuditEntries)
        .catch(() => { /* The order and server audit succeeded; the recent list can refresh later. */ });
    } catch (cause) {
      setRfqError(cause instanceof Error ? cause.message : "Could not create the draft RFQ.");
    } finally {
      rfqInFlight.current = false;
      setRfqSubmitting(false);
    }
  }

  const extraColumnCount = EXTRA_COLUMNS.filter((key) => columns[key]).length;
  const hasExtraColumns = extraColumnCount > 0;
  const tableColSpan = 5 + extraColumnCount;

  if (loading && !data) return <ReplenishmentSkeleton />;

  if (needsConnection && !data) return (
    <Container className="grid h-full place-items-center bg-[var(--oh-surface)] p-6">
      <section className="max-w-lg rounded-xl border border-[var(--oh-border)] bg-white p-8 text-center shadow-[var(--oh-shadow-card)]">
        <Store className="mx-auto text-amber-600" size={30} />
        <h1 className="mt-4 text-xl font-semibold text-[var(--oh-text)]">Connect Orithos to plan replenishment</h1>
        <p className="mt-2 text-sm leading-6 text-[var(--oh-muted)]">This view uses Orithos POS sales and on-hand stock for your current company.</p>
        <div className="mt-5 flex flex-wrap justify-center gap-2"><button type="button" onClick={() => void load()} className="inline-flex min-h-11 items-center gap-2 rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"><RefreshCw size={16} /> Retry</button><Link href="/settings/integrations" className="inline-flex min-h-11 items-center rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">Connect Orithos</Link></div>
      </section>
    </Container>
  );

  if (error && !data) return (
    <Container className="grid h-full place-items-center bg-[var(--oh-surface)] p-6">
      <section role="alert" className="w-full max-w-lg rounded-xl border border-red-200 bg-white p-8 text-center shadow-[var(--oh-shadow-card)]">
        <AlertCircle className="mx-auto text-red-700" size={30} />
        <h1 className="mt-4 text-xl font-semibold text-[var(--oh-text)]">Could not load replenishment</h1>
        <p className="mt-2 text-sm leading-6 text-red-800">{error}</p>
        <button type="button" onClick={() => void load()} className="mt-5 inline-flex h-11 items-center gap-2 rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"><RefreshCw size={16} /> Retry</button>
      </section>
    </Container>
  );

  return (
    <Container className={`relative flex h-full min-h-0 flex-col overflow-y-auto ${embedded ? "gap-3 p-3 md:p-4" : "gap-3 p-4 md:gap-4 md:p-6"}`}>
      <header className={`flex flex-wrap items-start justify-between gap-3 ${embedded ? "border-b border-[var(--oh-border)] pb-3" : ""}`}>
        <div className="min-w-0">
          <p className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-1 text-[13px] text-[var(--oh-muted)]">
            {!embedded && data?.company ? <span className="font-medium text-[var(--oh-text-secondary)]">{data.company}</span> : null}
            {alcoholOnly ? <span>Alcohol scope</span> : null}
            <span>{planCoverageDays}-day cover</span>
            {data?.generatedAt ? <span>· Updated {formatStoreDateTime(data.generatedAt, storeTimezone)}</span> : null}
            <button
              type="button"
              onClick={() => setStockDataOpen(true)}
              aria-haspopup="dialog"
              className={`rounded-full px-2 py-0.5 text-[13px] font-semibold outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] ${data?.inventoryHistory?.status === "FRESH" ? "bg-[var(--oh-tile-green-bg)] text-[var(--oh-tile-green-text)]" : "bg-[var(--oh-tile-orange-bg)] text-[var(--oh-tile-orange-text)]"}`}
            >
              Stock data {data?.inventoryHistory?.status === "FRESH" ? "current" : "check"}{inventoryQualityGaps ? " · review" : ""}
            </button>
            <span className={`rounded-full px-2 py-0.5 text-[13px] font-semibold ${draftRfqEnabled ? "bg-[var(--oh-tile-blue-bg)] text-[var(--oh-tile-blue-text)]" : "bg-[var(--oh-tile-orange-bg)] text-[var(--oh-tile-orange-text)]"}`}>{draftRfqEnabled ? "Draft RFQ" : "Ordering paused"}</span>
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            aria-pressed={exceptionOnly}
            onClick={() => setExceptionOnly((value) => !value)}
            className={`inline-flex h-11 items-center gap-2 rounded-md border px-3 text-sm font-medium outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] ${exceptionOnly ? "border-[var(--oh-tile-orange-border)] bg-[var(--oh-tile-orange-bg)] text-[var(--oh-tile-orange-text)]" : "border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] text-[var(--oh-text)] hover:bg-[var(--oh-surface)]"}`}
          >
            <AlertCircle size={16} aria-hidden="true" />
            {exceptionOnly ? "Exceptions only" : "Show exceptions"}
          </button>
          <label htmlFor="coverage-days" className="inline-flex h-11 items-center gap-2 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] pl-3 pr-2 text-sm font-medium text-[var(--oh-muted)]">
            <CalendarRange size={16} aria-hidden="true" />
            <span>Coverage</span>
            <select id="coverage-days" value={coverageDays} onChange={(event) => setCoverageDays(Number(event.target.value))} aria-label="Coverage target" className="h-full min-w-24 border-0 bg-transparent pl-1 pr-2 text-sm font-semibold text-[var(--oh-text)] outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--oh-primary)]">
              {coverageOptions.map((days) => <option key={days} value={days}>{days} days</option>)}
            </select>
          </label>
          <button type="button" onClick={() => void load(true)} disabled={loading || refreshing} className="inline-flex h-11 items-center gap-2 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-sm font-medium text-[var(--oh-text)] outline-none hover:bg-[var(--oh-surface)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)] disabled:opacity-60">{refreshing ? <LoaderCircle size={16} className="animate-spin" /> : <RefreshCw size={16} />} Refresh</button>
        </div>
      </header>

      {data && (
        <details className="rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 py-1 text-sm shadow-[var(--oh-shadow-card)]">
          <summary className="flex min-h-11 cursor-pointer items-center gap-2 font-medium text-[var(--oh-text-secondary)] outline-none focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
            <CircleHelp size={16} aria-hidden="true" />
            <span>Plan details</span>
            <span className="text-[13px] font-normal text-[var(--oh-muted)]">Forecast inputs, stockout loss &amp; method</span>
          </summary>
          <div className="space-y-3 border-t border-[var(--oh-border)] py-3 text-[13px] text-[var(--oh-muted)]">
            {data.forecast && (
              <div className="space-y-1 leading-5">
                <p>Forecast {data.forecast.status.toLowerCase()} · model {data.forecast.modelVersion ?? data.forecast.modelSelection ?? "unknown"}.</p>
                <p role="status">
                  Sales: {data.salesHistory?.source === "ORITHOS_COMPLETED_POS_SALES" ? "Orithos completed POS sales" : data.forecast.sourceVersion?.startsWith("odoo_pos_order_line_local_complete_days") ? "POS order lines" : "source unavailable"} · {data.salesHistory?.startDate ?? "—"} to before {data.salesHistory?.endDateExclusive ?? "—"} · {data.historyDays} {data.salesHistory?.completeDaysOnly ? "complete days" : "days, including today (possibly incomplete)"} · {data.salesHistory?.timezone ?? "—"}
                  {data.salesHistory?.refunds === "SIGNED_NET_UNITS" ? " · refunds netted" : ""}.
                </p>
                <p role="status">
                  Inventory: {({ FRESH: "current", STALE: "stale", REVIEW: "coverage needs review", UNAVAILABLE: "not verified" })[data.inventoryHistory?.status ?? "UNAVAILABLE"]} · last successful snapshot {data.inventoryHistory?.lastSuccessAt ? formatStoreEpoch(Date.parse(data.inventoryHistory.lastSuccessAt), data.inventoryHistory.businessTimezone ?? storeTimezone) : "unknown"} · {data.inventoryHistory?.capturedProducts?.toLocaleString("en-AU") ?? "—"}/{data.inventoryHistory?.expectedProducts?.toLocaleString("en-AU") ?? "—"} product quantities. This plan shows recorded on-hand and on-order quantities; separate sellable or reserved quantities are not reported.
                </p>
                <p role="status">
                  Supplier lead time: {knownLeadTimeCount} products with a recorded value · {unknownLeadTimeCount} unknown. Unknown values use the coverage target and must be confirmed before approval.
                </p>
                <p>Seasonal and store-event calendars are not included; explicit trading closures are applied.</p>
                {data.products.length > 0 && (
                  <p role="status">
                    History: {number.format(forecastReadinessSummary.valid)} valid · {number.format(forecastReadinessSummary.insufficientHistory)} need more history · {number.format(forecastReadinessSummary.lowConfidence)} low confidence.
                  </p>
                )}
                {data.forecast.costPolicy && (
                  <p>Assumptions: holding {number.format(data.forecast.costPolicy.annualHoldingRate * 100)}% / yr · slow-stock {number.format(data.forecast.costPolicy.annualObsolescenceRate * 100)}% / yr · service {number.format(data.forecast.costPolicy.serviceLevel * 100)}%.</p>
                )}
              </div>
            )}
            <StockoutLossSummary />
            <div className="flex justify-end">
              <button
                ref={helpButtonRef}
                type="button"
                onClick={() => setMethodOpen(true)}
                className="inline-flex min-h-11 items-center gap-2 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-3 text-[13px] font-semibold text-[var(--oh-text-secondary)] outline-none hover:bg-[var(--oh-surface)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
              >
                <CircleHelp size={16} aria-hidden="true" /> How this estimate works
              </button>
            </div>
          </div>
        </details>
      )}

      {data && (loading || refreshing) && <p role="status" aria-live="polite" className="inline-flex items-center gap-2 text-sm text-[var(--oh-muted)]"><LoaderCircle size={16} className="animate-spin" /> Updating replenishment…</p>}

      {data?.exceptionMode && <p role="status" className="rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-950">Showing {data.exceptionCount ?? data.products.length} exception items requiring attention. Purchase actions remain subject to manual review.</p>}

      {error && <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-red-200 bg-red-50 px-3 py-2.5 text-sm text-red-900"><span className="flex items-start gap-2"><AlertCircle size={17} className="mt-0.5 shrink-0" />{error} The plan below is the last successful result and may be out of date.</span><button type="button" onClick={() => void load(true)} disabled={refreshing} className="inline-flex min-h-11 items-center gap-2 rounded-md border border-red-300 bg-white px-3 font-semibold text-red-900 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-red-700 disabled:opacity-60">{refreshing ? <LoaderCircle size={14} className="animate-spin" /> : <RefreshCw size={14} />} Retry</button></div>}

      {data && data.products.length > 0 && !hasRecentSales && <div role="status" className="flex flex-wrap items-start justify-between gap-3 rounded-md border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-950"><div className="flex items-start gap-2"><AlertCircle size={17} className="mt-0.5 shrink-0" /><p><strong>No recent sales found.</strong> There are no completed POS sales in the last {data.historyDays} days, so this plan cannot forecast demand. Zero suggested orders does not mean stock is sufficient.</p></div><Link href="/history" className="shrink-0 font-semibold text-amber-950 underline underline-offset-2 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-amber-800">Review Orithos sales history</Link></div>}

      {data && (data.excludedProductCount ?? 0) > 0 && <div role="status" className="flex items-start gap-2 rounded-md border border-sky-200 bg-sky-50 px-4 py-3 text-sm text-sky-950"><AlertCircle size={17} className="mt-0.5 shrink-0" /><p><strong>{data.excludedProductCount} products excluded.</strong> Only stockable and purchasable Orithos products are eligible for replenishment suggestions.</p></div>}

      <LeadTimeBacklogPanel />
      <AiReplenishmentHandoffPanel />

      {createdRfq && (
        <div
          role={createdRfq.auditSaved && createdRfq.readbackVerified !== false && !createdRfq.warning ? "status" : "alert"}
          className={`flex flex-wrap items-center justify-between gap-3 rounded-md border px-4 py-3 text-sm ${createdRfq.auditSaved && createdRfq.readbackVerified !== false && !createdRfq.warning ? "border-emerald-200 bg-emerald-50 text-emerald-950" : "border-amber-300 bg-amber-50 text-amber-950"}`}
        >
          <span>
            <strong>{createdRfq.name}</strong> created as a draft RFQ for {createdRfq.supplier}. It has not been sent or confirmed.{" "}
            {createdRfq.warning || (createdRfq.auditSaved ? "Approval audit saved in Orithos." : "")}
          </span>
          <div className="flex flex-wrap items-center gap-2">
            <Link
              href={createdRfq ? `/purchases?orderId=${createdRfq.id}` : "/purchases"}
              className="inline-flex min-h-9 items-center gap-1.5 rounded-md border border-emerald-300 bg-white px-3 font-semibold text-emerald-900 hover:bg-emerald-100 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-800"
            >
              View Order
            </Link>
            <a href={createdRfq.url} target="_blank" rel="noreferrer" className="inline-flex min-h-9 items-center gap-1.5 rounded-md border border-emerald-300 bg-white px-3 font-semibold text-emerald-900 hover:bg-emerald-100">
              Open in Orithos <ExternalLink size={14} />
            </a>
          </div>
        </div>
      )}

      {data && leadTimeGap.count > 0 && (
        <section aria-label="Unconfirmed supplier lead times" className="rounded-lg border border-[var(--oh-tile-orange-border)] bg-[var(--oh-tile-orange-bg)] text-sm text-[var(--oh-tile-orange-text)]">
          <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-2 px-4 py-2.5">
            <p role="status" className="flex min-w-0 items-start gap-2">
              <AlertCircle size={17} className="mt-0.5 shrink-0" aria-hidden="true" />
              <span>
                <strong>{number.format(leadTimeGap.count)} SKUs need a confirmed lead time</strong>
                <span className="block text-[13px] sm:inline sm:pl-1">
                  · {number.format(leadTimeGap.units)} units · using {data.coverageDays}-day cover only
                </span>
              </span>
            </p>
            <Link
              href={leadTimeGap.singleSupplierId != null ? `/suppliers/${leadTimeGap.singleSupplierId}/edit` : "/suppliers"}
              className="inline-flex min-h-10 shrink-0 items-center rounded-md border border-[var(--oh-tile-orange-border)] bg-[var(--oh-surface-elevated)] px-3 text-[13px] font-semibold text-[var(--oh-tile-orange-text)] hover:bg-[var(--oh-surface-muted)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
            >
              {leadTimeGap.singleSupplierId != null ? "Set lead time" : "Review lead times"}
            </Link>
          </div>
          <details className="border-t border-[var(--oh-tile-orange-border)]">
            <summary className="cursor-pointer px-4 py-1.5 text-[13px] font-medium outline-none hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
              Why this matters &amp; affected SKUs ({number.format(leadTimeGap.count)})
            </summary>
            <div className="px-4 pb-3">
              <p className="text-[13px] leading-5">
                Shopfront does not record supplier lead times, and PO-date or legacy estimates are excluded until your team confirms them.
                These lines use only the {data.coverageDays}-day cover; no extra lead-time days are added. Confirm the lead time before approving the order.
              </p>
              <div className="mt-2 max-h-72 overflow-auto rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)]">
              <table aria-label="Recommended SKUs without a confirmed supplier lead time" className="w-full border-collapse text-left text-xs">
                <thead className="sticky top-0 bg-[var(--oh-surface-muted)] text-[var(--oh-text)]">
                  <tr>
                    <th scope="col" className="px-3 py-2 font-semibold">Product</th>
                    <th scope="col" className="px-3 py-2 font-semibold">Supplier</th>
                    <th scope="col" className="px-3 py-2 text-right font-semibold">Suggested units</th>
                  </tr>
                </thead>
                <tbody>
                  {leadTimeGap.products.map((product) => (
                    <tr key={product.id} className="border-t border-[var(--oh-border)] align-top">
                      <td className="px-3 py-2">
                        <div className="font-medium text-[var(--oh-text)]">{friendlyProductName(product.name)}</div>
                        <div className="mt-0.5 font-mono text-[11px] text-[var(--oh-text-secondary)]">{truncateSku(product.sku)}</div>
                      </td>
                      <td className="px-3 py-2 text-[var(--oh-text)]">
                        {product.supplierName || (product.supplierId != null ? `Supplier #${product.supplierId}` : "No primary supplier")}
                      </td>
                      <td className="px-3 py-2 text-right font-semibold tabular-nums text-[var(--oh-text)]">
                        {number.format(product.suggestedQuantity)}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </div>
            </div>
          </details>
        </section>
      )}

      {data && coverageDays !== SCENARIO_BASELINE_DAYS && (
        <CoverageScenarioPanel
          comparison={scenarioComparison}
          currentCoverageDays={coverageDays}
          baselineCoverageDays={SCENARIO_BASELINE_DAYS}
          loading={scenarioLoading}
          error={scenarioError}
          onRetry={() => setScenarioRetryNonce((value) => value + 1)}
        />
      )}

      {data && (
        <section aria-label="Replenishment summary" className="grid gap-px overflow-hidden rounded-lg border border-[var(--oh-border)] bg-[var(--oh-border)] shadow-[var(--oh-shadow-card)] sm:grid-cols-3">
          <button
            type="button"
            onClick={() => setListFilter("urgent")}
            aria-pressed={listFilter === "urgent"}
            className={`flex min-h-12 items-center justify-between gap-3 px-4 py-2 text-left outline-none transition-colors focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--oh-primary)] ${listFilter === "urgent" ? "bg-[var(--oh-orange-light)]" : "bg-[var(--oh-surface-elevated)] hover:bg-[var(--oh-surface)]"}`}
          >
            <span className="text-sm font-medium text-[var(--oh-text-secondary)]">Urgent stockouts</span>
            <span className="text-lg font-semibold tabular-nums text-[var(--oh-text)]">{number.format(urgentRiskCount)}</span>
          </button>
          <button
            type="button"
            onClick={() => setListFilter("suggestions")}
            aria-pressed={listFilter === "suggestions"}
            className={`flex min-h-12 flex-wrap items-center justify-between gap-x-3 gap-y-0.5 px-4 py-2 text-left outline-none transition-colors focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--oh-primary)] ${listFilter === "suggestions" ? "bg-[var(--oh-orange-light)]" : "bg-[var(--oh-surface-elevated)] hover:bg-[var(--oh-surface)]"}`}
          >
            <span className="text-sm font-medium text-[var(--oh-text-secondary)]">Ready to order</span>
            <span className="text-right text-lg font-semibold tabular-nums text-[var(--oh-text)]">{number.format(toOrderSkuCount)} <span className="text-[13px] font-medium text-[var(--oh-muted)]">SKUs · {number.format(toOrderUnits)} units</span></span>
          </button>
          <button
            type="button"
            onClick={() => setListFilter("review")}
            aria-pressed={listFilter === "review"}
            className={`flex min-h-12 items-center justify-between gap-3 px-4 py-2 text-left outline-none transition-colors focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--oh-primary)] ${listFilter === "review" ? "bg-[var(--oh-orange-light)]" : "bg-[var(--oh-surface-elevated)] hover:bg-[var(--oh-surface)]"}`}
          >
            <span className="text-sm font-medium text-[var(--oh-text-secondary)]">Needs review</span>
            <span className="text-lg font-semibold tabular-nums text-[var(--oh-text)]">{number.format(reviewRequiredCount)}</span>
          </button>
        </section>
      )}

      <section className="flex flex-col rounded-lg border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] shadow-[var(--oh-shadow-card)]">
        <header className="flex flex-col gap-2.5 border-b border-[var(--oh-border)] px-4 py-3 md:px-5">
          <div>
            <h2 className="text-sm font-semibold text-[var(--oh-text)]">
              {listFilter === "all" ? "All products" : listFilter === "urgent" ? "Urgent" : listFilter === "out_of_stock" ? "Out of stock with sales" : listFilter === "missing_data" ? "Missing cost or lead time" : listFilter === "negative_stock" ? "Negative stock review" : listFilter === "review" ? "Review data" : "Ready to order"}
            </h2>
            <p className="mt-0.5 text-xs text-[var(--oh-muted)]">
              {number.format(filteredItems.length)} lines
              {listFilter === "all" && demandShortfallUnits != null && candidateOrderUnits != null && demandShortfallUnits > 0
                ? ` · Gap ${number.format(demandShortfallUnits)} → candidate ${number.format(candidateOrderUnits)} across all lines before data checks`
                : ""}
              {listFilter === "suggestions" && data?.businessMetrics?.suggestedOrderValue != null
                ? ` · Est. order value ${data.businessMetrics.suggestedOrderValue.toLocaleString("en-AU", { style: "currency", currency: "AUD", minimumFractionDigits: 0, maximumFractionDigits: 0 })}`
                : ""}
              {selectedSuggested.length > 0 ? ` · ${number.format(selectedSuggested.length)} selected` : ""}
              {rfqSelectionTrimmed ? ` · draft uses top ${MAX_RFQ_LINES} by priority` : draftRfqEnabled ? ` · up to ${MAX_RFQ_LINES} per draft` : ""}
            </p>
            {selectedSuggested.length > 0 && selectedSupplierId == null && (
              <p className="mt-1 text-xs text-amber-800">Select products from one supplier for this draft RFQ.</p>
            )}
            {rfqSelectionTrimmed && (
              <p className="mt-1 text-xs text-amber-800">Only the highest-priority {MAX_RFQ_LINES} lines go into one draft RFQ. Deselect lines or run another draft for the rest.</p>
            )}
          </div>
          <div className="flex flex-col gap-2 lg:flex-row lg:items-center">
            <label className="flex h-10 min-w-0 flex-1 items-center gap-2 rounded-md border border-[var(--oh-border)] bg-white px-3 focus-within:border-[var(--oh-primary)] focus-within:ring-2 focus-within:ring-[var(--oh-primary)]/15">
              <Search size={16} className="shrink-0 text-[var(--oh-muted)]" aria-hidden="true" />
              <input
                value={query}
                onChange={(event) => setQuery(event.target.value)}
                placeholder="Search product or SKU"
                aria-label="Search product or SKU"
                className="min-w-0 flex-1 bg-transparent text-sm outline-none placeholder:text-[var(--oh-placeholder)]"
              />
              {query ? (
                <button type="button" onClick={() => setQuery("")} aria-label="Clear search" className="grid h-8 w-8 place-items-center rounded text-[var(--oh-muted)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">
                  <X size={14} />
                </button>
              ) : null}
            </label>
            <select
                value={supplierFilter}
                onChange={(event) => {
                  setSupplierFilter(event.target.value);
                  setSelectedIds(new Set());
                }}
                aria-label="Filter by supplier"
                className="h-11 w-full rounded-md border border-[var(--oh-border)] bg-white px-3 text-sm text-[var(--oh-text)] lg:w-[200px] lg:flex-none"
              >
                <option value="">All suppliers</option>
                {supplierGroups.map(([id, name]) => <option key={id} value={id}>{name}</option>)}
              </select>
            <select
                value={listFilter}
                onChange={(event) => setListFilter(event.target.value as ListFilter)}
                aria-label="Filter replenishment list"
                className="h-11 w-full rounded-md border border-[var(--oh-border)] bg-white px-3 text-sm text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15 lg:w-[220px] lg:flex-none"
              >
                <option value="suggestions">Ready to order</option>
                <option value="urgent">Urgent risks ({number.format(urgentRiskCount)})</option>
                <option value="out_of_stock">Out of stock with demand</option>
                <option value="negative_stock">Negative stock ({number.format(negativeStockCount)})</option>
                <option value="review">Review data ({number.format(reviewRequiredCount)})</option>
                <option value="missing_data">Missing cost or lead time ({number.format(missingDataCount)})</option>
                <option value="slow_stock">Slow or overstocked</option>
                <option value="all">All products</option>
              </select>
            <button
              type="button"
              onClick={() => setColumnsOpen((value) => !value)}
              aria-expanded={columnsOpen}
              aria-controls="replenishment-columns"
              className="inline-flex h-11 shrink-0 items-center justify-center gap-1.5 rounded-md border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-text)] outline-none hover:bg-[var(--oh-surface)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
            >
              <Columns3 size={15} aria-hidden="true" />
              Columns
            </button>
            <button
              type="button"
              onClick={() => setViewsOpen((value) => !value)}
              aria-expanded={viewsOpen}
              aria-controls="replenishment-views"
              className="inline-flex h-11 shrink-0 items-center justify-center gap-1.5 rounded-md border border-[var(--oh-border)] px-3 text-sm font-semibold text-[var(--oh-text)] outline-none hover:bg-[var(--oh-surface)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
            >
              <Bookmark size={15} aria-hidden="true" />
              Views
            </button>
            <button
              type="button"
              onClick={openRfqDialog}
              disabled={!canCreateRfq}
              title={!draftRfqEnabled
                ? data?.purchaseWorkflow?.disabledReason ?? "Draft RFQ creation is disabled in this environment"
                : undefined}
              className="inline-flex h-11 w-full shrink-0 items-center justify-center gap-2 whitespace-nowrap rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white outline-none hover:bg-[var(--oh-primary-hover)] focus-visible:ring-2 focus-visible:ring-offset-2 focus-visible:ring-[var(--oh-primary)] disabled:cursor-not-allowed disabled:opacity-50 lg:ml-auto lg:w-auto"
            >
              <ShoppingCart size={16} aria-hidden="true" /> {draftRfqEnabled ? "Review order draft" : "Ordering paused"} <span className="rounded-full bg-black/15 px-1.5 py-0.5 text-xs tabular-nums">{rfqLineCount}</span>
            </button>
          </div>
          {columnsOpen && (
            <div id="replenishment-columns" className="flex flex-wrap items-center gap-x-4 gap-y-2 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 py-2 text-sm">
              {EXTRA_COLUMNS.map((key) => (
                <label key={key} className="inline-flex items-center gap-2">
                  <input
                    type="checkbox"
                    checked={columns[key]}
                    onChange={() => toggleColumn(key)}
                    className="h-4 w-4 rounded border-[var(--oh-border)] text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                  />
                  {COLUMN_LABELS[key]}
                </label>
              ))}
              <span className="text-xs text-[var(--oh-muted)]">Saved on this device</span>
            </div>
          )}
          {viewsOpen && (
            <div id="replenishment-views" className="rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface)] p-3 text-sm">
              <div className="flex flex-wrap items-end gap-2">
                <label className="min-w-48 flex-1">
                  <span className="block text-xs font-medium text-[var(--oh-muted)]">Save current view</span>
                  <input
                    value={viewName}
                    onChange={(event) => setViewName(event.target.value)}
                    placeholder="e.g. Weekly spirits"
                    aria-label="View name"
                    className="mt-1 h-9 w-full rounded-md border border-[var(--oh-border)] bg-white px-2 text-sm text-[var(--oh-text)] outline-none focus:border-[var(--oh-primary)] focus:ring-2 focus:ring-[var(--oh-primary)]/15"
                  />
                </label>
                <button
                  type="button"
                  onClick={saveView}
                  disabled={!viewName.trim()}
                  className="inline-flex h-9 items-center rounded-md bg-[var(--oh-primary)] px-3 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] disabled:cursor-not-allowed disabled:opacity-50"
                >
                  Save
                </button>
              </div>
              {views.length ? (
                <ul className="mt-2 divide-y divide-[var(--oh-border)]">
                  {views.map((view) => (
                    <li key={view.id} className="flex items-center justify-between gap-2 py-1.5">
                      <button type="button" onClick={() => applyView(view)} className="font-medium text-[var(--oh-primary)] hover:underline">
                        {view.name}
                      </button>
                      <button type="button" onClick={() => deleteView(view.id)} aria-label={`Delete ${view.name}`} className="text-xs text-[var(--oh-muted)] hover:text-red-700">
                        Delete
                      </button>
                    </li>
                  ))}
                </ul>
              ) : (
                <p className="mt-2 text-xs text-[var(--oh-muted)]">No saved views yet.</p>
              )}
            </div>
          )}
        </header>

        <div className="divide-y divide-[var(--oh-border)] xl:hidden">
          {!filteredItems.length ? (
            <p className="px-4 py-12 text-center text-sm text-[var(--oh-muted)]">
              {data?.products.length
                ? query.trim()
                  ? "No products match this search."
                  : listFilter === "suggestions"
                    ? "No products need replenishment for this coverage target."
                    : listFilter === "urgent"
                      ? "No urgent stock risks were found."
                    : listFilter === "out_of_stock"
                      ? "No out-of-stock products with recent demand."
                    : listFilter === "missing_data"
                      ? "No products are missing a positive cost and lead time."
                      : listFilter === "slow_stock"
                        ? "No products match the slow or overstocked rule."
                      : "No POS products were returned by Orithos."
                : "No POS products were returned by Orithos."}
            </p>
          ) : visibleItems.map((product) => {
            const label = friendlyProductName(product.name);
            const skuShort = truncateSku(product.sku);
            const selectable = isRfqReady(product);
            const checked = selectedIds.has(product.id);
            return (
              <article key={product.id} className="p-4">
                <div className="flex items-start gap-3">
                  <input
                    type="checkbox"
                    checked={checked}
                    disabled={!selectable || !draftRfqEnabled}
                    onChange={() => toggleSelectProduct(product.id)}
                    aria-label={`Select ${label} for draft RFQ`}
                    className="mt-1 h-5 w-5 shrink-0 rounded border-[var(--oh-border)] text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-40"
                  />
                  <div className="min-w-0 flex-1">
                    <div className="flex items-start justify-between gap-3">
                      <div className="min-w-0">
                        <h3 className="break-words font-semibold leading-5 text-[var(--oh-text)]" title={product.name}>{label}</h3>
                        <p className="mt-1 text-xs text-[var(--oh-muted)]">{skuShort ? <span title={product.sku || undefined}>SKU {skuShort} · </span> : ""}{product.unit}{product.supplierName ? " · " + product.supplierName : ""}</p>
                        <div className="mt-2 flex flex-wrap gap-1.5">
                          <span className={`rounded-full px-2 py-0.5 text-[11px] font-semibold ${riskClass(product.risk)}`}>{riskLabel(product.risk)}</span>
                          {product.attentionLevel && <span className={`rounded-full px-2 py-0.5 text-[11px] font-semibold ${attentionClass(product.attentionLevel)}`} title={product.attentionReasons?.join(", ")}>{attentionLabel(product.attentionLevel)}</span>}
                          {product.confidence && <span className="rounded-full bg-slate-100 px-2 py-0.5 text-[11px] font-medium text-slate-700">{product.confidence.toLowerCase()} confidence</span>}
                          {product.forecastQuality === "CENSORED_DEMAND" && <span className="rounded-full bg-sky-50 px-2 py-0.5 text-[11px] font-medium text-sky-800" title="Historical stockout days are treated as censored demand.">Stockout-adjusted</span>}
                          {(product.warnings ?? []).map((code) => {
                            const short = productWarningLabel(code);
                            return short ? (
                              <span key={code} className="rounded-full bg-amber-50 px-2 py-0.5 text-[11px] font-medium text-amber-900" title={forecastWarningLabel(code) ?? undefined}>{short}</span>
                            ) : null;
                          })}
                        </div>
                      </div>
                      {product.suggestedQuantity > 0
                        ? <span className="shrink-0 rounded-full bg-[var(--oh-orange-light)] px-2.5 py-1 text-xs font-bold tabular-nums text-[var(--oh-orange-dark)]">{formatSuggestedPurchaseQuantity(product.suggestedQuantity, (product.caseQuantity ?? 0) > 1 ? product.caseQuantity : null, product.recommendationStatus)}</span>
                        : <span className="shrink-0 rounded-full bg-[var(--oh-surface)] px-2.5 py-1 text-xs font-medium text-[var(--oh-muted)]">{product.recommendationStatus === "REVIEW_DATA" ? "Review data" : "No order"}</span>}
                    </div>
                    {(product.shortReason ?? product.reason) && (
                      <p className="mt-2 text-sm leading-5 text-[var(--oh-text-secondary)]">{product.shortReason ?? product.reason}</p>
                    )}
                    <div className="mt-3 grid grid-cols-2 gap-x-4 gap-y-3 rounded-md bg-[var(--oh-surface)] p-3 text-sm">
                      <Metric label="Demand gap" value={product.demandShortfallQuantity == null ? "—" : number.format(product.demandShortfallQuantity)} />
                      <Metric label="Candidate order" value={product.candidateOrderQuantity == null ? "—" : number.format(product.candidateOrderQuantity)} />
                      <Metric label="Sold · 7d" value={number.format(product.soldUnits)} />
                      <Metric label="On hand" value={number.format(product.onHand)} danger={product.onHand <= 0 && product.soldUnits > 0} />
                      {hasExtraColumns && (
                        <>
                          <Metric label="Forecast / day" value={number.format(product.unitsPerDay)} />
                          <Metric label="On order" value={product.onOrder == null ? "—" : number.format(product.onOrder)} />
                          <Metric label="Stock cover" value={product.daysOfStock === null ? "—" : `${number.format(product.daysOfStock)} days`} />
                          <Metric label="After suggested order" value={product.daysOfStockAfterReplenishment === null || product.daysOfStockAfterReplenishment === undefined ? "—" : `${number.format(product.daysOfStockAfterReplenishment)} days`} />
                          <Metric label="Supplier lead time" value={product.leadTimeDays === null || product.leadTimeDays === undefined ? "Unknown" : `${number.format(product.leadTimeDays)} days`} />
                          <div>
                            <p className="text-xs text-[var(--oh-muted)]">Trend · {data?.periodDays}d</p>
                            <div className="mt-1">{trendLabel(product, data?.periodDays ?? 28)}</div>
                          </div>
                        </>
                      )}
                    </div>
                    <button
                      type="button"
                      onClick={() => openForecastDetail(product.id)}
                      aria-haspopup="dialog"
                      className="mt-2 inline-flex min-h-11 items-center rounded-sm text-sm font-semibold text-[var(--oh-orange-dark)] outline-none focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
                    >
                      View forecast &amp; why
                    </button>
                  </div>
                </div>
              </article>
            );
          })}
        </div>

        <div className="hidden overflow-x-auto xl:block">
          <table aria-label="Replenishment recommendations" className={`w-full border-collapse text-left text-sm ${hasExtraColumns ? "min-w-[980px]" : "min-w-[720px]"}`}>
            <thead className="bg-[var(--oh-surface-muted)] text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">
              <tr>
                <th scope="col" className="w-12 px-3 py-3">
                  <input
                    type="checkbox"
                    checked={allVisibleSelected}
                    ref={(element) => {
                      if (element) element.indeterminate = someVisibleSelected && !allVisibleSelected;
                    }}
                    onChange={toggleSelectAllVisible}
                     disabled={!draftRfqEnabled || !visibleSelectableIds.length}
                    aria-label="Select all visible suggestions for draft RFQ"
                    className="h-4 w-4 rounded border-[var(--oh-border)] text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-40"
                  />
                </th>
                <th scope="col" className="px-4 py-3">Product</th>
                <th scope="col" className="px-4 py-3 text-right">Sold · 7d</th>
                {columns.forecast && <th scope="col" className="px-4 py-3 text-right">Forecast / day</th>}
                {columns.trend && <th scope="col" className="px-4 py-3 text-right">Trend · {data?.periodDays}d</th>}
                <th scope="col" className="px-4 py-3 text-right">On hand</th>
                {columns.onOrder && <th scope="col" className="px-4 py-3 text-right">On order</th>}
                {columns.cover && <th scope="col" className="px-4 py-3 text-right">Stock cover</th>}
                <th scope="col" className="px-4 py-3 text-right">Suggested order</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[var(--oh-border)]">
              {!filteredItems.length ? (
                <tr>
                  <td colSpan={tableColSpan} className="px-4 py-5 text-center text-[var(--oh-muted)]">
                    {data?.products.length
                      ? query.trim()
                        ? "No products match this search."
                        : listFilter === "suggestions"
                          ? "No products need replenishment for this coverage target."
                          : listFilter === "urgent"
                            ? "No urgent stock risks were found."
                          : listFilter === "out_of_stock"
                            ? "No out-of-stock products with recent demand."
                          : listFilter === "missing_data"
                            ? "No products are missing a positive cost and lead time."
                            : "No POS products were returned by Orithos."
                      : "No POS products were returned by Orithos."}
                  </td>
                </tr>
              ) : visibleItems.map((product) => {
                const label = friendlyProductName(product.name);
                const skuShort = truncateSku(product.sku);
                const selectable = isRfqReady(product);
                return (
                  <Fragment key={product.id}>
                  <tr
                    className="cursor-pointer hover:bg-sky-50/40"
                    aria-expanded={forecastProductId === product.id}
                    onClick={(event) => {
                      const target = event.target as HTMLElement;
                      if (target.closest("input, button, a, select, label")) return;
                      openForecastDetail(product.id);
                    }}
                  >
                    <td className="px-3 py-2.5 align-top">
                      <input
                        type="checkbox"
                        checked={selectedIds.has(product.id)}
                         disabled={!selectable || !draftRfqEnabled}
                        onChange={() => toggleSelectProduct(product.id)}
                        aria-label={`Select ${label} for draft RFQ`}
                        className="h-4 w-4 rounded border-[var(--oh-border)] text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-40"
                      />
                    </td>
                    <td className="px-4 py-3 align-top">
                      <span className="block font-semibold leading-5 text-[var(--oh-text)]" title={product.name}>{label}</span>
                      <span className="mt-0.5 block text-[11px] text-[var(--oh-muted)]">{skuShort ? <span title={product.sku || undefined}>SKU {skuShort} · </span> : ""}{product.unit}</span>
                      {product.supplierName ? <span className="mt-0.5 block text-[11px] font-medium text-[var(--oh-text-secondary)]">{product.supplierName}</span> : null}
                      <div className="mt-1.5 flex flex-wrap gap-1">
                        <span className={`inline-flex rounded-full px-2 py-0.5 text-[11px] font-semibold leading-tight ${riskClass(product.risk)}`}>{riskLabel(product.risk)}</span>
                        {product.attentionLevel && product.attentionLevel !== "LOW" && (
                          <span className={`inline-flex rounded-full px-2 py-0.5 text-[11px] font-semibold leading-tight ${attentionClass(product.attentionLevel)}`} title={product.attentionReasons?.join(", ")}>{attentionLabel(product.attentionLevel)}</span>
                        )}
                        {product.confidence && <span className="inline-flex rounded-full bg-slate-100 px-2 py-0.5 text-[11px] font-medium leading-tight text-slate-700">{product.confidence.toLowerCase()} confidence</span>}
                        {product.forecastQuality === "CENSORED_DEMAND" && <span className="inline-flex rounded-full bg-sky-50 px-2 py-0.5 text-[11px] font-medium leading-tight text-sky-800" title="Historical stockout days are treated as censored demand.">Stockout-adjusted</span>}
                        {(product.warnings ?? []).map((code) => {
                          const short = productWarningLabel(code);
                          return short ? (
                            <span key={code} className="inline-flex rounded-full bg-amber-50 px-2 py-0.5 text-[11px] font-medium leading-tight text-amber-900" title={forecastWarningLabel(code) ?? undefined}>{short}</span>
                          ) : null;
                        })}
                      </div>
                      {(product.shortReason ?? product.reason) && (
                        <p className="line-clamp-2 mt-1.5 max-w-[320px] text-xs leading-5 text-[var(--oh-text-secondary)]" title={product.reason ?? product.shortReason ?? undefined}>{product.shortReason ?? product.reason}</p>
                      )}
                      <button
                        type="button"
                        onClick={() => openForecastDetail(product.id)}
                        aria-haspopup="dialog"
                        aria-expanded={forecastProductId === product.id}
                        aria-label={`View forecast and why for ${label}`}
                        className="mt-1.5 inline-flex min-h-7 items-center gap-0.5 rounded-sm text-xs font-semibold text-[var(--oh-orange-dark)] outline-none hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                      >
                        View forecast &amp; why
                        <ChevronRight size={13} aria-hidden="true" />
                      </button>
                    </td>
                    <td className="px-4 py-3 text-right align-middle tabular-nums text-[var(--oh-text-secondary)]">{number.format(product.soldUnits)}</td>
                    {columns.forecast && (
                      <td className="px-4 py-3 text-right tabular-nums text-[var(--oh-text-secondary)]">{number.format(product.unitsPerDay)}</td>
                    )}
                    {columns.trend && (
                      <td className="px-4 py-3 text-right">{trendLabel(product, data?.periodDays ?? 28)}</td>
                    )}
                    <td className={`px-4 py-3 text-right tabular-nums ${product.onHand <= 0 && product.soldUnits > 0 ? "font-semibold text-red-700" : "text-[var(--oh-text-secondary)]"}`}>{number.format(product.onHand)}</td>
                    {columns.onOrder && (
                      <td className="px-4 py-3 text-right tabular-nums text-[var(--oh-text-secondary)]" title="Units recorded as on order">{product.onOrder == null ? "—" : number.format(product.onOrder)}</td>
                    )}
                    {columns.cover && (
                      <td className="px-4 py-3 text-right tabular-nums text-[var(--oh-text-secondary)]">{product.daysOfStock === null ? "—" : `${number.format(product.daysOfStock)} days`}</td>
                    )}
                    <td className="px-4 py-3 text-right">
                      <div className="inline-flex flex-col items-end gap-1" title="Demand gap → candidate order after MOQ and pack rounding → suggested order after data checks">
                        {product.suggestedQuantity > 0
                          ? <span className="inline-flex min-w-16 justify-center rounded-full bg-[var(--oh-orange-light)] px-2.5 py-1 text-xs font-bold tabular-nums text-[var(--oh-orange-dark)]">{formatSuggestedPurchaseQuantity(product.suggestedQuantity, (product.caseQuantity ?? 0) > 1 ? product.caseQuantity : null, product.recommendationStatus)}</span>
                          : <span className="text-xs text-[var(--oh-muted)]">{product.recommendationStatus === "REVIEW_DATA" ? "Review data" : "No order"}</span>}
                        {(product.demandShortfallQuantity ?? 0) > 0 && (
                          <span className="whitespace-nowrap text-[11px] leading-4 text-[var(--oh-muted)]">
                            Gap {number.format(product.demandShortfallQuantity ?? 0)} · candidate {number.format(product.candidateOrderQuantity ?? 0)}
                          </span>
                        )}
                      </div>
                    </td>
                  </tr>
                  </Fragment>
                );
              })}
            </tbody>
          </table>
        </div>
        {filteredItems.length > 0 && (
          <div className="flex flex-col items-center gap-2 border-t border-[var(--oh-border)] px-4 py-3 text-center text-sm">
            <p role="status" aria-live="polite" className="text-[13px] text-[var(--oh-muted)]">
              Showing {number.format(visibleItems.length)} of {number.format(filteredItems.length)} products
            </p>
            {hasMoreItems ? (
              <div ref={loadMoreRef} className="flex flex-col items-center gap-1">
                <button
                  type="button"
                  onClick={loadMoreItems}
                  className="inline-flex min-h-11 items-center rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface-elevated)] px-4 text-sm font-semibold text-[var(--oh-text)] outline-none hover:bg-[var(--oh-surface)] focus-visible:ring-2 focus-visible:ring-[var(--oh-primary)]"
                >
                  Load more products ({number.format(filteredItems.length - visibleCount)} remaining)
                </button>
                <p className="text-[13px] text-[var(--oh-muted)]">Keep scrolling — the next batch loads automatically.</p>
              </div>
            ) : (
              <p role="status" className="text-[13px] text-[var(--oh-muted)]">End of list · all products shown</p>
            )}
          </div>
        )}
        {data?.salesHistory && !data.salesHistory.timezoneVerified && <p role="status" className="border-t border-amber-200 bg-amber-50 px-4 py-2 text-xs text-amber-950">Timezone fallback: {data.salesHistory.timezone}. Verify store settings.</p>}
         {!draftRfqEnabled && <p id="replenishment-gate-reason" role="status" className="border-t border-amber-200 bg-amber-50 px-4 py-2 text-xs text-amber-950">Ordering paused — {data?.purchaseWorkflow?.disabledReason ?? "draft RFQ creation is not available for this store."} <Link href="/purchases" className="font-semibold text-[var(--oh-primary)] underline-offset-2 hover:underline">Purchase Orders</Link></p>}
        {data?.truncated && <p role="status" className="border-t border-amber-200 bg-amber-50 px-4 py-2 text-xs text-amber-950">This plan has incomplete catalogue coverage. Refresh before relying on store totals.</p>}
      </section>

      {auditEntries.length > 0 && (
        <section className="rounded-lg border border-[var(--oh-border)] bg-white p-4 shadow-[var(--oh-shadow-card)]">
          <h2 className="text-sm font-semibold text-[var(--oh-text)]">Recent draft RFQs</h2>
          <p className="mt-1 text-xs text-[var(--oh-muted)]">Recent approvals saved in Orithos. Each RFQ keeps the forecast method, coverage target, suggested and ordered quantities, and reasons in the approval audit.</p>
          <ul className="mt-3 divide-y divide-[var(--oh-border)]">
            {auditEntries.slice(0, 8).map((entry) => {
              const edited = entry.lines.filter((line) => Math.abs(line.orderedQuantity - line.suggestedQuantity) > 0.001).length;
              const adopted = entry.lines.length - edited;
              return (
                <li key={entry.id} className="flex flex-wrap items-start justify-between gap-3 py-3 text-sm">
                  <div>
                    <p className="font-medium text-[var(--oh-text)]">{entry.rfqName} · {entry.supplierName}</p>
                    <p className="mt-0.5 text-xs text-[var(--oh-muted)]">
                      {formatStoreDateTime(entry.createdAt, storeTimezone)}
                      {" · "}{entry.lines.length} lines · {adopted} kept as suggested · {edited} edited · cover {entry.coverageDays}d
                    </p>
                    {entry.leadTimeAcknowledgment?.acknowledged && (
                      <p className="mt-1 text-xs font-medium text-amber-900">
                        Lead-time assumption acknowledged · {entry.leadTimeAcknowledgment.lineCount} lines · {number.format(entry.leadTimeAcknowledgment.units)} units ordered without a confirmed lead time
                      </p>
                    )}
                  </div>
                  <div className="flex items-center gap-3">
                    <Link href="/purchases" className="inline-flex items-center text-xs font-semibold text-[var(--oh-orange-dark)] hover:underline">Purchases</Link>
                    <a href={entry.rfqUrl} target="_blank" rel="noreferrer" className="inline-flex items-center gap-1 text-xs font-semibold text-[var(--oh-orange-dark)] hover:underline">Open RFQ <ExternalLink size={12} /></a>
                  </div>
                </li>
              );
            })}
          </ul>
        </section>
      )}

      {stockDataOpen && (
        <div className="fixed inset-0 z-50 flex justify-end bg-slate-950/40" onMouseDown={(event) => { if (event.target === event.currentTarget) setStockDataOpen(false); }}>
          <aside role="dialog" aria-modal="true" aria-labelledby="stock-data-title" className="flex h-full w-full max-w-md flex-col bg-white shadow-2xl">
            <header className="flex items-start justify-between gap-3 border-b border-[var(--oh-border)] px-5 py-4">
              <div>
                <h2 id="stock-data-title" className="text-lg font-semibold text-[var(--oh-text)]">Stock data</h2>
                <p className="mt-0.5 text-xs text-[var(--oh-muted)]">Snapshot coverage and data quality</p>
              </div>
              <button
                type="button"
                onClick={() => setStockDataOpen(false)}
                aria-label="Close stock data"
                className="grid h-10 w-10 place-items-center rounded-md text-[var(--oh-muted)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
              >
                <X size={18} />
              </button>
            </header>
            <div className="min-h-0 flex-1 space-y-3 overflow-y-auto px-5 py-4 text-sm text-[var(--oh-text-secondary)]">
              {data?.inventoryHistory ? (
                <>
                  <p className={`rounded-md px-3 py-2 font-semibold ${data.inventoryHistory.status === "FRESH" ? "bg-emerald-50 text-emerald-900" : "bg-amber-50 text-amber-950"}`}>
                    {({ FRESH: "Records updated", STALE: "Update overdue", REVIEW: "Coverage needs review", UNAVAILABLE: "Not verified" })[data.inventoryHistory.status] ?? "Not verified"}
                    {inventoryQualityGaps ? " · data quality needs review" : ""}
                  </p>
                  {data.inventoryHistory.lastSuccessAt ? (
                    <>
                      <dl className="space-y-2">
                        <div>
                          <dt className="text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Last update</dt>
                          <dd className="mt-0.5">{formatStoreEpoch(Date.parse(data.inventoryHistory.lastSuccessAt), data.inventoryHistory.businessTimezone ?? storeTimezone)}</dd>
                        </div>
                        <div>
                          <dt className="text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Products with a quantity</dt>
                          <dd className="mt-0.5">{data.inventoryHistory.capturedProducts?.toLocaleString("en-AU")} / {data.inventoryHistory.expectedProducts?.toLocaleString("en-AU")} ({Math.round((data.inventoryHistory.productCoverage ?? 0) * 100)}%)</dd>
                        </div>
                        <div>
                          <dt className="text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Daily observations</dt>
                          <dd className="mt-0.5">{hasDailyInventorySamples
                            ? `${data.inventoryHistory.observedDays} observations from ${data.inventoryHistory.firstBusinessDate} to ${data.inventoryHistory.latestBusinessDate}; ${data.inventoryHistory.gapDays ?? 0} missing dates · ${data.inventoryHistory.invalidSnapshots ?? 0} invalid snapshots`
                            : "No daily inventory series verified"}</dd>
                        </div>
                        <div>
                          <dt className="text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]">Business timezone</dt>
                          <dd className="mt-0.5">{data.inventoryHistory.businessTimezone}</dd>
                        </div>
                      </dl>
                      <p>Product data requiring review: {Object.entries(data.inventoryHistory.missingFields ?? {}).map(([field, count]) => `${inventoryHistoryFieldLabel(field)}: ${count}`).join(" · ") || "none"}. Warehouse quantity fields requiring review: {data.inventoryHistory.missingWarehouseQuantityFields ?? 0}.</p>
                      {data.inventoryHistory.supplierLeadTimeCoverage && <p>Supplier lead time: {data.inventoryHistory.supplierLeadTimeCoverage.productsWithLeadTime ?? 0} of {data.inventoryHistory.expectedProducts ?? 0} products have a value ({data.inventoryHistory.supplierLeadTimeCoverage.productsMissingLeadTime ?? 0} missing). Missing values use the coverage target.</p>}
                      {data.inventoryHistory.lastAttemptStatus === "FAILED" && <p className="font-semibold text-amber-950">The latest capture failed. The last successful history is retained; ask an administrator to check collection.</p>}
                    </>
                  ) : (
                    <p>A successful daily capture has not been verified for this store. Current stock readings do not replace a saved inventory history.</p>
                  )}
                </>
              ) : (
                <p>No stock data has been loaded yet.</p>
              )}
            </div>
          </aside>
        </div>
      )}

      {methodOpen && (
        <div className="fixed inset-0 z-50 grid place-items-center overflow-y-auto bg-slate-950/50 p-4" onMouseDown={(event) => { if (event.target === event.currentTarget) setMethodOpen(false); }}>
          <section role="dialog" aria-modal="true" aria-labelledby="method-title" className="my-auto w-full max-w-lg rounded-xl border border-[var(--oh-border)] bg-white p-5 shadow-2xl md:p-6">
            <header className="flex items-start justify-between gap-3">
              <h2 id="method-title" className="text-lg font-semibold text-[var(--oh-text)]">How this estimate works</h2>
              <button
                ref={methodCloseRef}
                type="button"
                onClick={() => setMethodOpen(false)}
                aria-label="Close"
                className="grid h-11 w-11 shrink-0 place-items-center rounded-md text-[var(--oh-muted)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
              >
                <X size={18} />
              </button>
            </header>
            <p className="mt-3 text-sm leading-6 text-[var(--oh-text-secondary)]">
              {data?.forecast?.enabled && data.forecast.status === "AVAILABLE"
                ? "AI forecast uses completed POS sales, verified stockout days and known trading closures. Products with enough history are assigned a model using rolling backtests; intermittent products can use Croston or TSB. Products without a valid forecast use the transparent rules fallback, and every forecast remains an estimate rather than a guarantee. "
                : `AI forecast is unavailable, so this page is a rules preview. Forecast daily demand combines the most recent ${data?.periodDays ?? 28} days (70%) with the previous ${data?.periodDays ?? 28} days (30%); if one period has no sales, the other period is used. `}
              Suggested order uses daily demand over {planCoverageDays} days, less units on hand and on order. A positive suggestion is raised to the supplier’s minimum quantity and rounded up to a full case when the pack size is known. Stock cover estimates how long shelf stock will last using the selected demand estimate. Use Explain for the inputs behind each suggestion.
            </p>
            <footer className="mt-5 flex justify-end">
              <button type="button" onClick={() => setMethodOpen(false)} className="min-h-11 rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]">Close</button>
            </footer>
          </section>
        </div>
      )}

      {rfqOpen && <div className="fixed inset-0 z-50 grid place-items-center overflow-y-auto bg-slate-950/50 p-4" onMouseDown={(event) => { if (event.target === event.currentTarget && !rfqSubmitting) setRfqOpen(false); }}>
        <section role="dialog" aria-modal="true" aria-labelledby="rfq-title" className="my-auto flex max-h-[92dvh] w-full max-w-3xl flex-col overflow-hidden rounded-xl border border-[var(--oh-border)] bg-white shadow-2xl">
          <header className="flex items-start justify-between gap-4 border-b border-[var(--oh-border)] p-5 md:px-6">
            <div><h2 id="rfq-title" className="text-lg font-semibold text-[var(--oh-text)]">Review draft RFQ</h2><p className="mt-1 text-sm text-[var(--oh-muted)]">Choose one supplier and check the quantities before creating a draft in Orithos.</p></div>
            <button type="button" onClick={() => setRfqOpen(false)} disabled={rfqSubmitting} aria-label="Close" className="grid h-11 w-11 shrink-0 place-items-center rounded-md text-[var(--oh-muted)] hover:bg-[var(--oh-surface)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50"><X size={18} /></button>
          </header>
          <form onSubmit={(event) => void submitRfq(event)} className="flex min-h-0 flex-1 flex-col">
            <div className="grid min-w-0 gap-4 overflow-y-auto p-5 md:px-6">
              <label className="grid gap-1.5 text-sm font-medium text-[var(--oh-text)]"><span>Supplier <span className="text-red-700">*</span></span>
                <select ref={rfqSupplierRef} value={rfqSupplierId} onChange={(event) => setRfqSupplierId(event.target.value)} required disabled={rfqLoadingSuppliers || rfqSubmitting} className="h-11 w-full min-w-0 rounded-md border border-[var(--oh-border)] bg-white px-3 text-sm font-normal text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60">
                  <option value="">{rfqLoadingSuppliers ? "Loading suppliers…" : rfqSuppliers.length ? "Select an Orithos supplier" : rfqSupplierError ? "Supplier list unavailable" : "No suppliers available"}</option>
                  {rfqSuppliers.map((supplier) => <option key={supplier.id} value={supplier.id}>{supplier.name}{supplier.email ? ` · ${supplier.email}` : ""}</option>)}
                </select>
              </label>
              {rfqSupplierError && <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-red-200 bg-red-50 px-3 py-2.5 text-sm text-red-900"><span>{rfqSupplierError}</span><button type="button" onClick={() => { if (selectedSupplierId != null) void loadRfqSuppliers(selectedSupplierId); }} disabled={rfqLoadingSuppliers} className="inline-flex min-h-11 items-center gap-2 rounded-md border border-red-300 bg-white px-3 font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-red-700 disabled:opacity-60"><RefreshCw size={15} /> Retry suppliers</button></div>}
              <div className="overflow-hidden rounded-lg border border-[var(--oh-border)]">
                <div className="flex flex-wrap items-center justify-between gap-2 bg-[#f7f8f8] px-3 py-2 text-xs font-semibold uppercase tracking-wide text-[var(--oh-muted)]"><span>Selected products</span><span>{selectedRfqLines.length} with quantity</span></div>
                <div className="max-h-[38dvh] divide-y divide-[var(--oh-border)] overflow-y-auto">
                  {rfqLines.map((line) => <div key={line.productId} className="grid min-w-0 grid-cols-[minmax(0,1fr)_minmax(96px,120px)] items-center gap-3 px-3 py-2.5 sm:grid-cols-[minmax(0,1fr)_140px_140px]">
                    <div className="min-w-0"><p className="break-words text-sm font-medium text-[var(--oh-text)]">{line.name}</p><p className="text-xs text-[var(--oh-muted)]">Suggested {number.format(line.suggestedQuantity)} {line.unit}</p></div>
                    <label className="grid gap-1 text-[13px] font-medium text-[var(--oh-muted)] sm:col-auto">Order quantity
                    <input type="number" min="0" max={MAX_RFQ_QUANTITY} step="0.01" value={line.quantity} onChange={(event) => { const value = Number(event.target.value); setRfqLines((current) => current.map((item) => item.productId === line.productId ? { ...item, quantity: Number.isFinite(value) ? value : 0 } : item)); setRfqLeadTimeAcknowledged(false); }} disabled={rfqSubmitting} className="h-11 w-full min-w-0 rounded-md border border-[var(--oh-border)] px-2 text-sm font-semibold tabular-nums text-[var(--oh-text)] outline-none focus:border-[var(--oh-orange)] focus:ring-2 focus:ring-[#f3920030] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60" />
                    </label>
                    <p className="hidden text-right text-sm text-[var(--oh-muted)] sm:block">{line.unit}</p>
                    {line.quantity !== line.suggestedQuantity && <label className="col-span-full grid gap-1 text-[13px] font-medium text-[var(--oh-muted)]">Reason for quantity change
                      <textarea required maxLength={300} value={line.adjustmentReason} onChange={(event) => setRfqLines((current) => current.map((item) => item.productId === line.productId ? { ...item, adjustmentReason: event.target.value } : item))} disabled={rfqSubmitting} rows={2} className="w-full rounded-md border border-[var(--oh-border)] px-2 py-2 text-sm text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-60" />
                    </label>}
                  </div>)}
                  {!rfqLines.length && <p className="px-4 py-8 text-center text-sm text-[var(--oh-muted)]">No products selected for this RFQ.</p>}
                </div>
              </div>
              {rfqLeadTimeAcknowledgementRequired && (
                <label className="flex cursor-pointer items-start gap-3 rounded-md border border-amber-300 bg-amber-50 px-3 py-3 text-sm text-amber-950">
                  <input
                    type="checkbox"
                    checked={rfqLeadTimeAcknowledged}
                    onChange={(event) => setRfqLeadTimeAcknowledged(event.target.checked)}
                    disabled={rfqSubmitting}
                    className="mt-0.5 h-4 w-4 shrink-0 rounded border-amber-700 text-[var(--oh-primary)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)]"
                  />
                  <span>
                    <strong>I understand {rfqLeadReview.count} SKU{rfqLeadReview.count === 1 ? "" : "s"} in this draft ({number.format(rfqLeadReview.units)} units) have no confirmed supplier lead time.</strong>
                    <span className="mt-1 block text-xs leading-5">Their demand target uses the review coverage only and adds no lead-time days. Confirm lead times and delivery dates with the supplier before sending this RFQ.</span>
                  </span>
                </label>
              )}
              {selectedRfqLines.length > 0 && (
                <p className="text-sm text-[var(--oh-text-secondary)]">
                  {draftEstimate.missingCosts === selectedRfqLines.length
                    ? "Estimated purchase cost unavailable"
                    : "Estimated " + (draftEstimate.missingCosts ? "subtotal " : "purchase cost ") + currency.format(draftEstimate.subtotal)}
                  {draftEstimate.missingCosts > 0 && " · " + draftEstimate.missingCosts + " at unverified cost"}
                  {draftEstimate.subtotal > 0 && " · Based on recorded stock costs"}
                </p>
              )}
              {selectedSuggested.length > MAX_RFQ_LINES && <p className="text-xs leading-5 text-amber-900">This RFQ includes the first {MAX_RFQ_LINES} selected suggestions. Create another RFQ for the remaining products.</p>}
              <div className="rounded-md bg-[var(--oh-surface)] px-3 py-2.5 text-xs leading-5 text-[var(--oh-muted)]"><p className="font-semibold text-[var(--oh-text-secondary)]">Draft only</p><p className="mt-1">This creates an Orithos RFQ in draft status. It will not email the supplier or confirm an order. Review the supplier prices, taxes, delivery dates and quantities in Orithos before sending.</p></div>
              {rfqError && <p role="alert" className="rounded-md border border-red-200 bg-red-50 px-3 py-2.5 text-sm text-red-900">{rfqError}</p>}
            </div>
            <footer className="flex flex-col gap-2 border-t border-[var(--oh-border)] p-4 sm:flex-row sm:justify-end md:px-6">
              <button type="button" onClick={() => setRfqOpen(false)} disabled={rfqSubmitting} className="min-h-11 rounded-md border border-[var(--oh-border)] px-4 text-sm font-semibold text-[var(--oh-text)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:opacity-50">Cancel</button>
              <button type="submit" disabled={rfqSubmitting || rfqLoadingSuppliers || !rfqSuppliers.length || !selectedRfqLines.length || (rfqLeadTimeAcknowledgementRequired && !rfqLeadTimeAcknowledged)} className="inline-flex min-h-11 items-center justify-center gap-2 whitespace-nowrap rounded-md bg-[var(--oh-primary)] px-4 text-sm font-semibold text-white hover:bg-[var(--oh-primary-hover)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[var(--oh-primary)] disabled:cursor-wait disabled:opacity-60">{rfqSubmitting ? <LoaderCircle size={15} className="animate-spin" /> : <Check size={15} />} {rfqSubmitting ? "Creating draft…" : "Create draft RFQ"}</button>
            </footer>
          </form>
        </section>
      </div>}

      {forecastProduct && (
        <ForecastDetailDrawer
          open={forecastProductId === forecastProduct.id}
          product={forecastProduct}
          detail={forecastDetail && forecastDetail.productId === forecastProduct.id ? forecastDetail : null}
          loading={forecastLoading}
          error={forecastError}
          requestedCoverage={coverageDays}
          canOrder={draftRfqEnabled && isRfqReady(forecastProduct)}
          disabledReason={data?.purchaseWorkflow?.disabledReason ?? (!draftRfqEnabled ? "Draft RFQ creation is disabled in this environment." : null)}
          selected={selectedIds.has(forecastProduct.id)}
          onToggleSelect={() => toggleSelectProduct(forecastProduct.id)}
          onClose={closeForecastDetail}
          onRetry={retryForecastDetail}
        />
      )}
    </Container>
  );
}

function ReplenishmentSkeleton() {
  return (
    <section aria-busy="true" aria-label="Loading replenishment" className="flex h-full min-h-0 flex-col gap-4 overflow-hidden bg-[var(--oh-surface)] p-4 md:gap-5 md:p-6">
      <header className="flex shrink-0 flex-wrap items-end justify-between gap-3">
        <div className="min-w-0">
          <p className="text-xs font-semibold uppercase text-[var(--oh-muted)]">Stock planning</p>
          <h1 className="mt-1 text-2xl font-semibold text-[var(--oh-text)]">Replenishment</h1>
          <p role="status" aria-live="polite" className="mt-1 text-sm text-[var(--oh-muted)]">Loading current stock and sales history…</p>
        </div>
        <div className="h-11 w-64 animate-pulse rounded-md bg-[var(--oh-border)]" />
      </header>
      <div className="h-12 animate-pulse rounded-lg border border-[var(--oh-border)] bg-white" />
      <section className="min-h-0 flex-1 animate-pulse rounded-lg border border-[var(--oh-border)] bg-white" />
    </section>
  );
}

function Metric({ label, value, danger = false }: { label: string; value: string; danger?: boolean }) {
  return <div><p className="text-xs text-[var(--oh-muted)]">{label}</p><p className={`mt-1 font-semibold tabular-nums ${danger ? "text-red-700" : "text-[var(--oh-text-secondary)]"}`}>{value}</p></div>;
}
