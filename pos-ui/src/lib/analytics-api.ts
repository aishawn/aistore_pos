import type { AnalyticsComparison, AnalyticsOverview } from "@/lib/analytics-contract";
import { parseAnalyticsOverview } from "@/lib/analytics-contract";
import {
  parseAnalyticsInsightEnvelope,
  type AnalyticsInsightEnvelope,
} from "@/lib/analytics-insight-contract";
import {
  parseAnalyticsProductResult,
  type AnalyticsProductResult,
} from "@/lib/analytics-product-contract";
import {
  parseAnalyticsDataQualityResult,
  type AnalyticsDataQualityIssueFilter,
  type AnalyticsDataQualityResult,
} from "@/lib/analytics-data-quality-contract";
import { fetchOrithosApi } from "@/lib/orithos-api-fetch";

export type AnalyticsOutletOption = { id: number; name: string };

function scopedParams(
  from: string,
  to: string,
  comparison: AnalyticsComparison,
  outletId?: number | null,
): URLSearchParams {
  const params = rangeParams(from, to, outletId);
  params.set("comparison", comparison);
  return params;
}

function rangeParams(from: string, to: string, outletId?: number | null): URLSearchParams {
  const params = new URLSearchParams({ from, to });
  if (outletId != null && Number.isInteger(outletId) && outletId > 0) {
    params.set("outletId", String(outletId));
  }
  return params;
}

/**
 * Reads the tenant-scoped analytics overview. The backend derives vendor and
 * default outlet scope from the authenticated session. An explicit store is
 * still checked against the caller's operable outlets by the backend.
 */
export async function fetchAnalyticsOverview(
  from: string,
  to: string,
  comparison: AnalyticsComparison = "none",
  signal?: AbortSignal,
  outletId?: number | null,
): Promise<AnalyticsOverview> {
  const params = scopedParams(from, to, comparison, outletId);
  const response = await fetchOrithosApi(`/analytics/overview?${params}`, { signal });
  const body = await response.json().catch(() => null) as { data?: unknown; message?: string } | null;
  const data = body?.data ? parseAnalyticsOverview(body.data) : null;
  if (!response.ok || !data) {
    throw new Error(body?.message || "Orithos analytics data is unavailable.");
  }
  return data;
}

/** Reads the server-built, versioned chart/insight envelope for the Overview page. */
export async function fetchAnalyticsInsightOverview(
  from: string,
  to: string,
  comparison: AnalyticsComparison = "none",
  outletId?: number | null,
  signal?: AbortSignal,
): Promise<AnalyticsInsightEnvelope> {
  const params = scopedParams(from, to, comparison, outletId);
  const response = await fetchOrithosApi(`/analytics/insights/overview?${params}`, { signal });
  const body = await response.json().catch(() => null) as { data?: unknown; message?: string } | null;
  const data = body?.data ? parseAnalyticsInsightEnvelope(body.data) : null;
  if (!response.ok || !data) {
    throw new Error(body?.message || "Orithos analytics insights are unavailable.");
  }
  return data;
}

/** Store choices for the report filter; the API returns only operable stores. */
export async function fetchAnalyticsOutlets(signal?: AbortSignal): Promise<AnalyticsOutletOption[]> {
  const response = await fetchOrithosApi("/analytics/outlets", { signal });
  const body = await response.json().catch(() => null) as { data?: unknown; message?: string } | null;
  const rows = Array.isArray(body?.data) ? body.data : null;
  const outlets = rows?.flatMap((row): AnalyticsOutletOption[] => {
    if (!row || typeof row !== "object") return [];
    const candidate = row as { id?: unknown; name?: unknown };
    return typeof candidate.id === "number" && Number.isInteger(candidate.id)
      && typeof candidate.name === "string" && candidate.name
      ? [{ id: candidate.id, name: candidate.name }]
      : [];
  }) ?? null;
  if (!response.ok || !outlets) {
    throw new Error(body?.message || "Store options are unavailable.");
  }
  return outlets;
}

/**
 * Reads product profitability for the authenticated store scope. The backend
 * checks both reporting and cost permissions; denial becomes a normal load
 * error on the Products page rather than an empty ranking.
 */
export async function fetchAnalyticsProducts(
  from: string,
  to: string,
  outletId?: number | null,
  signal?: AbortSignal,
): Promise<AnalyticsProductResult> {
  const params = rangeParams(from, to, outletId);
  const response = await fetchOrithosApi(`/analytics/products?${params}`, { signal });
  const body = await response.json().catch(() => null) as { data?: unknown; message?: string } | null;
  const data = body?.data ? parseAnalyticsProductResult(body.data) : null;
  if (!response.ok || !data) {
    throw new Error(body?.message || "Orithos product intelligence is unavailable.");
  }
  return data;
}

export type AnalyticsDataQualityQuery = {
  issue?: AnalyticsDataQualityIssueFilter;
  productId?: number | null;
  page?: number;
  pageSize?: number;
};

/**
 * Reads the cost/GST gap audit behind Product Intelligence. The backend
 * enforces both report and cost permissions and checks the requested outlet.
 */
export async function fetchAnalyticsDataQuality(
  from: string,
  to: string,
  outletId?: number | null,
  signal?: AbortSignal,
  query: AnalyticsDataQualityQuery = {},
): Promise<AnalyticsDataQualityResult> {
  const params = rangeParams(from, to, outletId);
  params.set("issue", query.issue ?? "all");
  if (query.productId != null && Number.isInteger(query.productId) && query.productId > 0) {
    params.set("productId", String(query.productId));
  }
  if (query.page != null) params.set("page", String(query.page));
  if (query.pageSize != null) params.set("pageSize", String(query.pageSize));
  const response = await fetchOrithosApi(`/analytics/products/data-quality?${params}`, { signal });
  const body = await response.json().catch(() => null) as { data?: unknown; message?: string } | null;
  const data = body?.data ? parseAnalyticsDataQualityResult(body.data) : null;
  if (!response.ok || !data) {
    throw new Error(body?.message || "Orithos data quality audit is unavailable.");
  }
  return data;
}
