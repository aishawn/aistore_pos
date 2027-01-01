import type {
  AnalyticsDataQualityIssue,
  AnalyticsDataQualityIssueFilter,
  AnalyticsDataQualitySummary,
} from "@/lib/analytics-data-quality-contract";
import type { ReportDatePreset } from "@/lib/report-date-selection";

export type ReportPageSelection = {
  period: ReportDatePreset;
  from: string;
  to: string;
  outletId?: number | null;
};

export type DataQualityFilterState = {
  issue: AnalyticsDataQualityIssueFilter;
  productId: number | null;
  page: number;
};

export const DATA_QUALITY_ISSUE_LABELS: Record<AnalyticsDataQualityIssue, string> = {
  missingCost: "Missing usable cost",
  missingTax: "Missing GST",
};

/** Build a report URL while keeping the selected store and reporting period. */
export function reportPageHref(
  pathname: string,
  selection: ReportPageSelection,
  extra: Record<string, string | number | null | undefined> = {},
) {
  const params = new URLSearchParams();
  if (selection.period === "custom") {
    params.set("from", selection.from);
    params.set("to", selection.to);
  } else {
    params.set("period", selection.period);
  }
  if (selection.outletId != null) params.set("outlet", String(selection.outletId));
  for (const [key, value] of Object.entries(extra)) {
    if (value != null && value !== "") params.set(key, String(value));
  }
  return `${pathname}?${params.toString()}`;
}

export function readDataQualityFilterFromSearch(search: string): DataQualityFilterState {
  const params = new URLSearchParams(search.startsWith("?") ? search.slice(1) : search);
  const issueParam = params.get("issue");
  const issue: AnalyticsDataQualityIssueFilter = issueParam === "missingCost" || issueParam === "missingTax"
    ? issueParam
    : "all";
  const productParam = params.get("productId");
  const productId = productParam && /^[1-9]\d*$/.test(productParam) && Number.isSafeInteger(Number(productParam))
    ? Number(productParam)
    : null;
  const pageParam = params.get("page");
  const page = pageParam && /^\d+$/.test(pageParam) && Number.isSafeInteger(Number(pageParam))
    ? Number(pageParam)
    : 0;
  return { issue, productId, page };
}

/** Keep audit filters in the URL so a filtered gap view is shareable. */
export function syncDataQualityFilterToUrl(filter: DataQualityFilterState) {
  if (typeof window === "undefined") return;
  const url = new URL(window.location.href);
  if (filter.issue === "all") url.searchParams.delete("issue");
  else url.searchParams.set("issue", filter.issue);
  if (filter.productId == null) url.searchParams.delete("productId");
  else url.searchParams.set("productId", String(filter.productId));
  if (filter.page === 0) url.searchParams.delete("page");
  else url.searchParams.set("page", String(filter.page));
  window.history.replaceState(null, "", url);
}

export function dataQualityIssueCount(
  summary: AnalyticsDataQualitySummary,
  issue: AnalyticsDataQualityIssueFilter,
) {
  if (issue === "missingCost") return summary.missingCostLines;
  if (issue === "missingTax") return summary.missingTaxLines;
  return summary.affectedLines;
}

export function dataQualityDateRange(first: string, last: string) {
  return first === last ? first : `${first} → ${last}`;
}
